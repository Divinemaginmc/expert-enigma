package com.wangzan101.vexia_zovex.channel

import android.content.Context
import android.net.Uri
import com.wangzan101.vexia_zovex.cap.sandbox.AndroidSandbox
import com.wangzan101.vexia_zovex.cap.sandbox.Attachments
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxState
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.workspace.SandboxTree
import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.min

/**
 * 四个渠道收图的同一套规则:
 * - **Up限**:一条Messages最多 [MAX_IMAGES] 张;单张不超过Settings里的AttachmentsUp限,渠道协议自己更Small的Up限另算([byteLimit])。
 * - **坏图**:任何一张Down不来", "空的", "超Up限", "解不开,整条Messages都不起任务,只回一句「Images没收Down来」;
 *   不悄悄丢掉其Medium一张让任务带着缺了的Attachments开跑。
 * - **Quoted图**:Messages本身没带图", "但Quoted(Reply)了一条带图的Messages时,用被QuotedMessages的图([withQuoted]);
 *   平台不在Messages里给出被QuotedMessages的图时(Slack 的Messages列Reply)只带Quoted的Text。
 */
object ChannelImagePolicy {
    const val MAX_IMAGES = 10

    fun byteLimit(settingBytes: Long, protocolCap: Long): Long = min(settingBytes, protocolCap).coerceAtLeast(1L)

    fun checkCount(count: Int) {
        if (count == 0 || count > MAX_IMAGES) throw IOException("Image count limit exceeded")
    }

    fun checkBytes(bytes: ByteArray, limit: Long) {
        if (bytes.isEmpty() || bytes.size.toLong() > limit) throw IOException("Image is empty or over the size limit")
    }

    fun <T> withQuoted(direct: List<T>, quoted: () -> List<T>): List<T> = direct.ifEmpty(quoted)
}

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(" ") { "%02x".format(it) }

/** 按 URL Download的一张入站图。[name] 给出WorkspaceFiles名(参数是处理后的Extensions名)。 */
class RemoteImage(
    val url: String,
    val contentType: String?,
    val filename: String,
    val name: (extension: String) -> String,
)

data class SavedChannelImage(
    val workspacePath: String,
    val bytes: Long,
)

/**
 * 按 URL 收图的渠道(Discord", "Slack)共用的落盘:按 [ChannelImagePolicy] 校验,缩到Model预算内,
 * 整批原子地放进任务Workspace;Send去的图从Workspace inbox orExport的 content:// 读。
 */
class StoredRemoteImages(
    private val tempDir: File,
    private val workspace: (String) -> File,
    private val gate: WorkspaceFileGate,
    private val tree: SandboxTree,
    private val download: suspend (String, Long) -> ByteArray,
    private val maxDownloadBytes: () -> Long,
    private val room: (String) -> Boolean,
    private val openExport: (String) -> InputStream?,
    /** 入库前缩到 read_file 的Images预算内(5 MiB),GIF 取首帧。 */
    private val prepare: (ByteArray, String) -> PreparedInboundImage = ::prepareInboundImage,
) {
    /** [fetch]:这一批用的Download方式(Slack 要带Current bot token),Default用构造时给的。 */
    suspend fun saveIncoming(
        images: List<RemoteImage>,
        peer: ChannelPeer,
        maxBytes: Long,
        fetch: suspend (String, Long) -> ByteArray = download,
    ): List<SavedChannelImage> =
        withContext(Dispatchers.IO) {
            if (images.isEmpty()) return@withContext emptyList()
            ChannelImagePolicy.checkCount(images.size)
            if (!room(peer.threadId)) throw IOException("Not enough space for images")
            val limit = ChannelImagePolicy.byteLimit(maxBytes, maxDownloadBytes())
            val batch = File(tempDir, "receive-${UUID.randomUUID()}")
            if (!batch.mkdirs()) throw IOException("Cannot stage images")
            try {
                val sources = images.mapIndexed { index, image ->
                    currentCoroutineContext().ensureActive()
                    if (image.url.isBlank()) throw IOException("Image has no download URL")
                    val bytes = fetch(image.url, limit)
                    ChannelImagePolicy.checkBytes(bytes, limit)
                    val prepared = prepare(bytes, inboundImageExtension(image.contentType, image.filename))
                    currentCoroutineContext().ensureActive()
                    // 暂存Files只用批内序号命名,与原始 ID / Files名的字符和长度彻底隔离,避免同名覆盖or超长写不进去。
                    // Workspace命名交给 withTaskFiles 编号。
                    image.name(prepared.extension) to File(batch, "img_$index").apply { writeBytes(prepared.bytes) }
                }
                val taskContext = currentCoroutineContext()
                Attachments.withTaskFiles(sources, workspace(peer.threadId), gate, tree, { room(peer.threadId) }) { stored ->
                    taskContext.ensureActive()
                    stored.map { (path, size) -> SavedChannelImage(path, size) }
                }
            } finally {
                batch.deleteRecursively()
            }
        }

    suspend fun verify(peer: ChannelPeer, image: Delivery.Image): Boolean = withContext(Dispatchers.IO) {
        val relative = image.uri.removePrefix("/workspace/").trimStart('/')
        if (relative.startsWith("inbox/")) {
            val root = workspace(peer.threadId)
            return@withContext runCatching {
                gate.openRead(root, relative, under = "inbox").use { file ->
                    val bytes = file.read(0, file.size.toInt())
                    file.size == image.size && (image.sha256 == null || sha256Hex(bytes).equals(image.sha256, ignoreCase = true))
                }
            }.getOrDefault(false)
        }
        // TaskService Export的 content:// 图
        image.uri.startsWith("content://") && image.size > 0L
    }

    suspend fun read(peer: ChannelPeer, image: Delivery.Image): ByteArray = withContext(Dispatchers.IO) {
        if (image.uri.startsWith("content://")) {
            return@withContext openExport(image.uri)?.use { it.readBytes() }
                ?: throw IOException("Cannot read exported image: ${image.uri}")
        }
        val relative = image.uri.removePrefix("/workspace/").trimStart('/')
        gate.openRead(workspace(peer.threadId), relative, under = "inbox").use { file ->
            file.read(0, file.size.toInt())
        }
    }

    companion object {
        /** 只留Files名安全字符", "去掉开头的点;空了用 [fallback]。 */
        fun safeName(raw: String, fallback: String): String =
            raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.').ifBlank { fallback }

        fun android(
            context: Context,
            cacheDir: String,
            download: suspend (String, Long) -> ByteArray,
            maxDownloadBytes: () -> Long,
        ): StoredRemoteImages {
            val dirs = SandboxDirs(context)
            val sandbox = AndroidSandbox(context, SandboxState.get(context))
            return StoredRemoteImages(
                tempDir = File(context.cacheDir, cacheDir),
                workspace = { thread -> dirs.workspace(WorkspaceResolver.resolveFor(context, thread)) },
                gate = dirs.gate,
                tree = dirs.tree,
                download = download,
                maxDownloadBytes = maxDownloadBytes,
                room = { thread -> sandbox.hasRoom(WorkspaceResolver.resolveFor(context, thread)) },
                openExport = { uri -> context.contentResolver.openInputStream(Uri.parse(uri)) },
            )
        }
    }
}

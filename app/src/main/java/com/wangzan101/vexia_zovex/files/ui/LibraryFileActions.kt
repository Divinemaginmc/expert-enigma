package com.wangzan101.vexia_zovex.files.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.chat.AttachFilesProvider
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.chat.SharedDraftCopy
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.core.cap.sandbox.ShareRules
import com.wangzan101.vexia_zovex.ui.viewer.FileViewer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import com.wangzan101.vexia_zovex.chat.ui.AttachFiles
import com.wangzan101.vexia_zovex.chat.ui.ChatViewModel
import com.wangzan101.vexia_zovex.chat.ui.PendingAttachment
import com.wangzan101.vexia_zovex.settings.ui.models.use
import com.wangzan101.vexia_zovex.voice.ui.nameOf

/** Files库的Source；Workspace路径必须是 /workspace/ Down的路径。 */
sealed interface LibraryFileHandle {
    data class Workspace(val conversationId: String, val path: String) : LibraryFileHandle
    data class Exported(val file: SharedFile) : LibraryFileHandle
}

enum class LibraryAttachmentResult { Added, Full, Unavailable, Failed }

/** 批量加入前的规划；[accepted] 已去掉重复Source并截到目标草稿的剩余槽位。 */
data class LibraryAddPlan(
    val accepted: List<LibraryFileHandle>,
    val duplicates: Int,
    val overLimit: Int,
)

/** 已经CopyOK", "等着合并的一项；[release] 在没被收Down时释放副本。 */
data class LibraryStaged(
    val attachment: PendingAttachment,
    val source: LibraryFileHandle,
    val release: () -> Unit,
)

/** 一批Files合并进草稿的结果；[unavailable] 表示目标草稿整批收不Down。 */
data class LibraryMergeResult(
    val added: Int,
    val duplicates: Int,
    val full: Int,
    val unavailable: Boolean = false,
)

/** Files库批量加入的最终结果，供界面汇总Notes。 */
data class LibraryBatchOutcome(
    val added: Int,
    val duplicates: Int,
    val overLimit: Int,
    val failed: List<String>,
    val unavailable: Boolean = false,
) {
    val accepted: Int get() = added + duplicates
}

/** Files库SelectShare的结果；[shared] 是交给系统Share面板的Files数。 */
data class LibraryShareOutcome(val shared: Int, val failed: List<String>)

/** Files库Actions。WorkspaceFiles经闸门Copy；ExportFilesPreview和ShareUse原 MediaStore URI。 */
object LibraryFileActions {
    private val startupLock = Any()
    private var orphanCleanupDone = false

    /** 普通Attachments草稿不跨进程Restore；本进程首次创建副本前ClearUp次进程遗留的副本。 */
    private fun cleanupOrphanedDraftCopies(context: Context) = synchronized(startupLock) {
        if (!orphanCleanupDone) {
            File(context.filesDir, "library-attachments").listFiles()?.forEach { it.deleteRecursively() }
            orphanCleanupDone = true
        }
    }

    /** 即时检查，只代表检查时可读；LaterActions仍会Open againSource。 */
    suspend fun isAvailable(context: Context, source: LibraryFileHandle): Boolean = withContext(Dispatchers.IO) {
        try {
            when (source) {
                is LibraryFileHandle.Workspace -> {
                    require(source.conversationId.isNotBlank())
                    val rel = requireNotNull(AttachFiles.relative(source.path))
                    val dirs = SandboxDirs(context)
                    dirs.gate.openRead(dirs.workspace(WorkspaceResolver.resolveFor(context, source.conversationId)), rel).use { it.input().read() }
                }
                is LibraryFileHandle.Exported -> {
                    val uri = Uri.parse(source.file.uri)
                    require(uri.scheme == "content" && (uri.authority == "media" || com.wangzan101.vexia_zovex.chat.KeptFiles.isKept(context, uri)))
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { it.read() }
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun preview(context: Context, source: LibraryFileHandle): Boolean =
        show(context, source) { uri, name -> FileViewer.open(context, uri, name) }

    suspend fun share(context: Context, source: LibraryFileHandle): Boolean =
        show(context, source) { uri, name -> FileViewer.share(context, uri, name) }

    /**
     * SelectShare：WorkspaceFiles先Copy到缓存并Use成 FileProvider URI，ExportFiles直接用原 URI。
     * 部分Files准备Error时仍然Share其余Files，Error项交给界面汇总。
     */
    suspend fun shareAll(
        context: Context,
        sources: List<LibraryFileHandle>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): LibraryShareOutcome {
        val caller = currentCoroutineContext()
        val staged = mutableListOf<File>()
        var opened = false
        return withContext(NonCancellable) {
            try {
                val uris = ArrayList<Uri>(sources.size)
                val failed = mutableListOf<String>()
                withContext(Dispatchers.Main.immediate) { onProgress(0, sources.size) }
                sources.forEachIndexed { index, source ->
                    caller.ensureActive()
                    val uri = prepareShare(context, source, staged)
                    if (uri == null) failed += nameOf(source) else uris += uri
                    withContext(Dispatchers.Main.immediate) { onProgress(index + 1, sources.size) }
                }
                if (uris.isEmpty()) return@withContext LibraryShareOutcome(0, failed)
                val started = withContext(Dispatchers.Main.immediate) {
                    caller.ensureActive()
                    startShare(context, uris)
                }
                if (!started) {
                    staged.forEach { runCatching { it.parentFile?.deleteRecursively() } }
                    return@withContext LibraryShareOutcome(0, sources.map(::nameOf))
                }
                opened = true
                LibraryShareOutcome(uris.size, failed)
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (!opened) staged.forEach { runCatching { it.parentFile?.deleteRecursively() } }
                throw e
            } catch (_: Exception) {
                if (!opened) staged.forEach { runCatching { it.parentFile?.deleteRecursively() } }
                LibraryShareOutcome(0, sources.map(::nameOf))
            }
        }
    }

    private suspend fun prepareShare(
        context: Context,
        source: LibraryFileHandle,
        staged: MutableList<File>,
    ): Uri? = when (source) {
        is LibraryFileHandle.Exported ->
            if (isAvailable(context, source)) Uri.parse(source.file.uri) else null
        is LibraryFileHandle.Workspace -> {
            val copy = stage(context, source, forDraft = false) ?: return null
            staged += copy.file
            Uri.parse(copy.attachment.uri)
        }
    }

    private fun startShare(context: Context, uris: List<Uri>): Boolean = try {
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }.setType(shareMime(uris.map { runCatching { context.contentResolver.getType(it) }.getOrNull() }))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // ClipData 让Grant覆盖所有 URI；部分接收方也靠它拿Files名和类型。
        val clip = runCatching { ClipData.newUri(context.contentResolver, " ", uris.first()) }
            .getOrElse { ClipData.newRawUri(" ", uris.first()) }
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        send.clipData = clip
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.file_library_share))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    } catch (_: Exception) {
        false
    }

    /** 先CopySource，再在主线程合并目标草稿；Copy期间切Use会话不会Change变目标。 */
    suspend fun addToDraft(context: Context, viewModel: ChatViewModel, targetConversationId: String,
                           source: LibraryFileHandle): LibraryAttachmentResult {
        val caller = currentCoroutineContext()
        return withContext(NonCancellable) {
            val copy = stage(context, source, forDraft = true) ?: return@withContext LibraryAttachmentResult.Failed
            var accepted = false
            try {
                val result = withContext(Dispatchers.Main.immediate) {
                    caller.ensureActive()
                    viewModel.addLibraryAttachment(targetConversationId, copy.attachment, source) { copy.file.parentFile?.deleteRecursively() }
                }
                accepted = result == LibraryAttachmentResult.Added
                result
            } finally {
                if (!accepted) copy.file.parentFile?.deleteRecursively()
            }
        }
    }

    /**
     * 批量加入:先按目标草稿规划,再逐个Copy,Last一次合并。
     * Copy期间Cancel时,CurrentFilesCopy完就停,没合并的副本All释放。
     */
    suspend fun addAllToDraft(
        context: Context,
        viewModel: ChatViewModel,
        targetConversationId: String,
        sources: List<LibraryFileHandle>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): LibraryBatchOutcome {
        val caller = currentCoroutineContext()
        return withContext(NonCancellable) {
            val plan = withContext(Dispatchers.Main.immediate) {
                caller.ensureActive()
                viewModel.planLibraryAttachments(targetConversationId, sources)
            } ?: return@withContext LibraryBatchOutcome(0, 0, 0, emptyList(), unavailable = true)
            val staged = mutableListOf<LibraryStaged>()
            val failed = mutableListOf<String>()
            // 合并Calls一旦Back,副本就归 ChatViewModel 管;Cancelor异常时只释放还没合并的。
            var committed = false
            try {
                withContext(Dispatchers.Main.immediate) { onProgress(0, plan.accepted.size) }
                plan.accepted.forEachIndexed { index, source ->
                    caller.ensureActive()
                    val copy = stage(context, source, forDraft = true)
                    if (copy == null) failed += nameOf(source)
                    else staged += LibraryStaged(copy.attachment, source) { copy.file.parentFile?.deleteRecursively() }
                    withContext(Dispatchers.Main.immediate) { onProgress(index + 1, plan.accepted.size) }
                }
                val merged = withContext(Dispatchers.Main.immediate) {
                    caller.ensureActive()
                    viewModel.addLibraryAttachments(targetConversationId, staged, plan.overLimit).also { committed = true }
                }
                LibraryBatchOutcome(
                    added = merged.added,
                    duplicates = plan.duplicates + merged.duplicates,
                    overLimit = plan.overLimit + merged.full,
                    failed = failed,
                    unavailable = merged.unavailable,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (!committed) staged.forEach { runCatching { it.release() } }
                throw e
            } catch (_: Exception) {
                if (!committed) staged.forEach { runCatching { it.release() } }
                LibraryBatchOutcome(0, plan.duplicates, plan.overLimit, failed, unavailable = false)
            }
        }
    }

    private fun nameOf(source: LibraryFileHandle): String = when (source) {
        is LibraryFileHandle.Workspace -> source.path.substringAfterLast('/')
        is LibraryFileHandle.Exported -> source.file.name
    }

    private suspend fun show(context: Context, source: LibraryFileHandle, open: (Uri, String) -> Unit): Boolean {
        if (source is LibraryFileHandle.Exported) {
            if (!isAvailable(context, source)) return false
            return try {
                withContext(Dispatchers.Main.immediate) {
                    open(Uri.parse(source.file.uri), source.file.name)
                }
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
        val caller = currentCoroutineContext()
        return withContext(NonCancellable) {
            val copy = stage(context, source, forDraft = false) ?: return@withContext false
            var opened = false
            try {
                withContext(Dispatchers.Main.immediate) {
                    caller.ensureActive()
                    open(Uri.parse(copy.attachment.uri), copy.attachment.name)
                }
                opened = true
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            } finally {
                if (!opened) copy.file.parentFile?.deleteRecursively()
            }
        }
    }

    /**
     * 副本的Files名:路径分隔符和控制字符Use成 `_`,按 UTF-8 字节截短(Files名Up限 255 字节,Copy时还要接 `.tmp`),
     * 保留Extensions名", "不劈开字(放进草稿", "Preview都按Extensions名认类型),和Export", "ImportAttachments用的是同一个函数。
     */
    internal fun copyName(raw: String): String =
        ShareRules.fitName(raw.replace(Regex("[\\\\/\\u0000-\\u001f]"), "_"))
            .takeUnless { it.isBlank() || it == "." || it == ".." } ?: "attachment"

    private data class Copy(val file: File, val attachment: PendingAttachment)

    private suspend fun stage(context: Context, source: LibraryFileHandle, forDraft: Boolean): Copy? =
        withContext(Dispatchers.IO + NonCancellable) {
            cleanupOrphanedDraftCopies(context)
            val name = copyName(when (source) {
                is LibraryFileHandle.Workspace -> source.path.substringAfterLast('/')
                is LibraryFileHandle.Exported -> source.file.name
            })
            val root = if (forDraft) File(context.filesDir, "library-attachments") else File(context.cacheDir, "library-viewing")
            if (!forDraft) {
                val cutoff = System.currentTimeMillis() - 24 * 60 * 60_000L
                root.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
            }
            val dir = File(root, UUID.randomUUID().toString())
            try {
                check(dir.mkdirs())
                val file = File(dir, name)
                val tmp = File(dir, "$name.tmp")
                when (source) {
                    is LibraryFileHandle.Workspace -> {
                        require(source.conversationId.isNotBlank())
                        val rel = requireNotNull(AttachFiles.relative(source.path))
                        val dirs = SandboxDirs(context)
                        dirs.gate.openRead(dirs.workspace(WorkspaceResolver.resolveFor(context, source.conversationId)), rel).use { gated ->
                            SharedDraftCopy.copy(gated.input(), tmp, file) { dir.usableSpace }
                        }
                    }
                    is LibraryFileHandle.Exported -> {
                        val uri = Uri.parse(source.file.uri)
                        require(uri.scheme == "content" && (uri.authority == "media" || com.wangzan101.vexia_zovex.chat.KeptFiles.isKept(context, uri)))
                        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            SharedDraftCopy.copy(input, tmp, file) { dir.usableSpace }
                        }
                    }
                }
                dir.setLastModified(System.currentTimeMillis())
                val uri = FileProvider.getUriForFile(context, AttachFilesProvider.authority(context.packageName), file)
                Copy(file, PendingAttachment(uri.toString(), name, file.length()))
            } catch (_: Exception) {
                dir.deleteRecursively()
                null
            }
        }
}

/** Share时用的 MIME：全是Images用 image/*，同一类型用具体类型，混合orUnknown用 */*。 */
internal fun shareMime(types: List<String?>): String {
    if (types.isEmpty() || types.any { it.isNullOrBlank() }) return "*/*"
    val known = types.filterNotNull()
    return when {
        known.size == 1 -> known.first()
        known.all { it.startsWith("image/") } -> "image/*"
        known.distinct().size == 1 -> known.first()
        else -> "*/*"
    }
}

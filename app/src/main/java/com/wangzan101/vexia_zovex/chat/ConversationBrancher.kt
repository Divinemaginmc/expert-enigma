package com.wangzan101.vexia_zovex.chat

import android.content.Context
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceKey
import com.wangzan101.vexia_zovex.core.workspace.SandboxPaths
import com.wangzan101.vexia_zovex.core.workspace.SandboxError
import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.util.UUID

/** Copy分支Workspace的结果:[skipped] 是没收Down的项(符号链接", "越界路径", "非常规Files);[truncated] 为 true 时有Directory超过Up限,那个Directory一个Files都没Copy。 */
data class BranchCopyResult(
    val copied: Int,
    val skipped: Int = 0,
    /** 超过Up限", "Medium止Copy。 */
    val truncated: Boolean = false,
    val missingHistoryFiles: List<String> = emptyList(),
)

/** 重New问时，每个请求的Attachments在本次CopyMedium的结果。 */
enum class RetryAttachmentStatus { COPIED, MISSING, OVER_LIMIT, FAILED }

data class RetryAttachmentResult(val path: String, val status: RetryAttachmentStatus, val sizeBytes: Long? = null)

/** 分支时Copy源Chat workspaces(Attachments inbox/ 和Generate的Audio", "Images", "Video out/audio", "out/images", "out/video);阶段 2 由Conversations视图注入。 */
interface BranchWorkspace {
    /**
     * Copy源Conversation workspaces的 inbox/ 和Generate的Audio", "Images", "Video(out/audio", "out/images", "out/video);目标Workspace不存在就建。
     * 四个Directory各自Copy,[maxBytes] 各算各的;源None的Directory", "CopyError的Directory不计入,不影响其余Directory;BackValue是其余Directory结果的合计。
     * 源和目标是同一个Workspace", "源Workspace/SandboxUnavailable", "四个Directory都None结果时Back null;目标已有的Directory不覆盖,每个记 skipped = 1。
     */
    suspend fun copyInbox(
        sourceId: String,
        targetId: String,
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ): BranchCopyResult?

    /** Copy一次 inbox，按Input顺序Back每个Sandbox路径的结果；只有本次实际Submit的Files才是 COPIED。 */
    suspend fun copyInboxForRetry(
        sourceId: String,
        targetId: String,
        paths: List<String>,
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ): List<RetryAttachmentResult> = paths.map { RetryAttachmentResult(it, RetryAttachmentStatus.FAILED) }

    /** Send前检查目标WorkspaceMedium的Files是否仍可安全Read。COPIED 表示Current可读。 */
    suspend fun checkInboxAttachments(targetId: String, paths: List<String>): List<RetryAttachmentResult> =
        paths.map { RetryAttachmentResult(it, RetryAttachmentStatus.FAILED) }

    companion object {
        /** 分支(每个Directory各算一份)和重New问(一次Copy的总量)Default的字节Up限。 */
        const val DEFAULT_MAX_BYTES = 200L * 1024 * 1024
    }
}

/** PhoneUp的实现:两个Workspace都在 files/sandbox/ 里,Copy时拿同一把树锁,和Reset", "任务共用Workspace互斥。 */
class AndroidBranchWorkspace(
    private val dirs: SandboxDirs,
    private val resolveWorkspace: (String) -> WorkspaceKey = WorkspaceKey::Conversation,
) : BranchWorkspace {
    constructor(context: Context) : this(SandboxDirs(context), WorkspaceResolver.resolver(context))

    override suspend fun copyInbox(sourceId: String, targetId: String, maxBytes: Long): BranchCopyResult? =
        dirs.tree.shared {
            withContext(Dispatchers.IO) {
                val src = resolveWorkspace(sourceId)
                val dst = resolveWorkspace(targetId)
                if (src == dst) return@withContext null
                val srcDir = dirs.workspace(src)
                val dstDir = dirs.workspace(dst)
                // 四个Directory各自Copy:源NoneorCopyError的那个Back null,不影响其余几个
                val results = listOfNotNull(
                    copyInboxTree(srcDir, dstDir, maxBytes),
                    copyGeneratedAudioTree(srcDir, dstDir, maxBytes),
                    copyGeneratedImagesTree(srcDir, dstDir, maxBytes),
                    copyGeneratedVideoTree(srcDir, dstDir, maxBytes),
                )
                if (results.isEmpty()) return@withContext null
                BranchCopyResult(
                    copied = results.sumOf { it.copied },
                    skipped = results.sumOf { it.skipped },
                    truncated = results.any { it.truncated },
                )
            }
        }

    override suspend fun copyInboxForRetry(
        sourceId: String, targetId: String, paths: List<String>, maxBytes: Long,
    ): List<RetryAttachmentResult> = dirs.tree.shared {
        withContext(Dispatchers.IO) {
            val src = resolveWorkspace(sourceId)
            val dst = resolveWorkspace(targetId)
            if (src == dst) return@withContext checkRetryAttachments(dirs.workspace(dst), paths, dirs.gate)
            val context = currentCoroutineContext()
            copyRetryAttachments(dirs.workspace(src), dirs.workspace(dst), paths, maxBytes, dirs.gate) { context.ensureActive() }
        }
    }

    override suspend fun checkInboxAttachments(targetId: String, paths: List<String>): List<RetryAttachmentResult> =
        dirs.tree.shared { withContext(Dispatchers.IO) { checkRetryAttachments(dirs.workspace(resolveWorkspace(targetId)), paths, dirs.gate) } }

    /**
     * Copy源Workspace inbox/ 里的AllFiles,规则和Up限同 [copyInboxForRetry];Back每个Files的结果(同一Directory里按Name排序)。
     * 源和目标是同一个Workspace时不Copy,只检查这些FilesNow读不读得到。
     */
    suspend fun copyWholeInbox(
        sourceId: String,
        targetId: String,
        maxBytes: Long = BranchWorkspace.DEFAULT_MAX_BYTES,
    ): List<RetryAttachmentResult> = dirs.tree.shared {
        withContext(Dispatchers.IO) {
            val src = resolveWorkspace(sourceId)
            val dst = resolveWorkspace(targetId)
            val context = currentCoroutineContext()
            val paths = inboxPaths(dirs.workspace(src)) { context.ensureActive() }
            if (src == dst) return@withContext checkRetryAttachments(dirs.workspace(dst), paths, dirs.gate)
            copyRetryAttachments(dirs.workspace(src), dirs.workspace(dst), paths, maxBytes, dirs.gate) { context.ensureActive() }
        }
    }
}

private const val INBOX = "inbox"
private const val INBOX_PREFIX = "${SandboxPaths.WORKSPACE}/inbox/"

private fun retryRelative(path: String): String? {
    if (!path.startsWith(INBOX_PREFIX)) return null
    val parts = path.removePrefix(INBOX_PREFIX).split('/')
    if (parts.any { it.isEmpty() || it == "." || it == ".." || '\\' in it || '\u0000' in it }) return null
    return "inbox/" + parts.joinToString("/")
}

private fun failureStatus(e: Exception): RetryAttachmentStatus =
    if (e is SandboxError && e.code == WorkspaceFileGate.FILE_NOT_FOUND) RetryAttachmentStatus.MISSING
    else RetryAttachmentStatus.FAILED

internal fun checkRetryAttachments(workspace: File, paths: List<String>, gate: WorkspaceFileGate): List<RetryAttachmentResult> =
    paths.map { path ->
        val rel = retryRelative(path)
        if (rel == null) RetryAttachmentResult(path, RetryAttachmentStatus.FAILED)
        else try {
            gate.openRead(workspace, rel).use { RetryAttachmentResult(path, RetryAttachmentStatus.COPIED, it.currentSize()) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            RetryAttachmentResult(path, failureStatus(e))
        }
    }

/** [workspace]/inbox DownAll普通Files的Sandbox路径,同一Directory里按Name排序;不跟随符号链接。 */
private fun inboxPaths(workspace: File, ensureActive: () -> Unit): List<String> {
    val all = mutableListOf<String>()
    fun collect(dir: File, prefix: String) {
        ensureActive()
        if (Files.isSymbolicLink(dir.toPath())) return
        for (child in dir.listFiles().orEmpty().sortedBy { it.name }) {
            if (Files.isSymbolicLink(child.toPath())) continue
            val path = "$prefix${child.name}"
            if (child.isDirectory) collect(child, "$path/")
            else if (child.isFile && retryRelative(path) != null) all.add(path)
        }
    }
    collect(File(workspace, INBOX), INBOX_PREFIX)
    return all
}

/** 优先Copy请求项，再Copy其余历史Attachments；每个目标Files独立Submit，Error仅Delete本次创建的Files。 */
internal fun copyRetryAttachments(
    source: File, target: File, paths: List<String>, maxBytes: Long, gate: WorkspaceFileGate,
    ensureActive: () -> Unit = {},
): List<RetryAttachmentResult> {
    val requested = paths.distinct()
    val all = LinkedHashSet(requested)
    all.addAll(inboxPaths(source, ensureActive))
    var remaining = maxBytes.coerceAtLeast(0)
    val results = mutableMapOf<String, RetryAttachmentResult>()
    for (path in all) {
        ensureActive()
        val rel = retryRelative(path)
        if (rel == null) {
            results[path] = RetryAttachmentResult(path, RetryAttachmentStatus.FAILED)
            continue
        }
        var sourceOpened = false
        try {
            gate.openRead(source, rel).use { input ->
                sourceOpened = true
                if (input.currentSize() > remaining) {
                    results[path] = RetryAttachmentResult(path, RetryAttachmentStatus.OVER_LIMIT)
                } else {
                    if (!target.isDirectory && !target.mkdirs()) throw IOException("cannot create target workspace")
                    gate.createNew(target, rel).use { output ->
                        try {
                            var written = 0L
                            val buffer = ByteArray(64 * 1024)
                            val stream = input.input()
                            while (true) {
                                ensureActive()
                                val n = stream.read(buffer)
                                if (n < 0) break
                                if (n.toLong() > remaining - written) throw RetryLimitException()
                                output.write(if (n == buffer.size) buffer else buffer.copyOf(n))
                                written += n
                            }
                            remaining -= written
                            results[path] = RetryAttachmentResult(path, RetryAttachmentStatus.COPIED, written)
                        } catch (e: Throwable) {
                            output.delete()
                            throw e
                        }
                    }
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: RetryLimitException) {
            results[path] = RetryAttachmentResult(path, RetryAttachmentStatus.OVER_LIMIT)
        } catch (e: Exception) {
            results[path] = RetryAttachmentResult(path, if (sourceOpened) RetryAttachmentStatus.FAILED else failureStatus(e))
        }
    }
    return paths.map { results.getValue(it) }
}

private class RetryLimitException : IOException()

/**
 * 把 [source]/inbox Copy到 [target]/inbox:只收普通Files,不跟随符号链接,路径规范化后必须仍在各自DirectoryDown;
 * 先Copy到 target/.inbox-tmp-<uuid>,AllOK后再Rename chat。超过 [maxBytes] 就Medium止", "删掉临时Directory,Back
 * `BranchCopyResult(copied = 0, truncated = true)`,不留半成品。
 * 源None inbox Back null;目标已有 inbox 不覆盖,Back `BranchCopyResult(copied = 0, skipped = 1)`;
 * CopyMediumError也Back null。不拿树锁,Phone实Now锁里调它。
 */
internal fun copyInboxTree(source: File, target: File, maxBytes: Long): BranchCopyResult? =
    copyTree(source, target, INBOX, maxBytes, ".inbox-tmp-")

/** 分支时把这一轮Generate的图也带Up:Copy [source]/out/images 到 [target]/out/images(规则同 inbox)。 */
internal fun copyGeneratedImagesTree(source: File, target: File, maxBytes: Long): BranchCopyResult? =
    copyTree(source, target, "out/images", maxBytes, ".images-tmp-")

private fun copyTree(source: File, target: File, sub: String, maxBytes: Long, tmpPrefix: String): BranchCopyResult? {
    val sourceDir = File(source, sub)
    if (!sourceDir.isDirectory || Files.isSymbolicLink(sourceDir.toPath())) return null
    val sourceRoot = sourceDir.canonicalFile.toPath()
    if (!target.isDirectory && !target.mkdirs()) return null
    val dest = File(target, sub)
    if (dest.exists() || Files.isSymbolicLink(dest.toPath())) return BranchCopyResult(copied = 0, skipped = 1)
    // New分支的WorkspaceNone yet out/,不先建的话LastRename chat会Error
    dest.parentFile?.let { mkdirs(it.toPath()) }
    val tmp = File(target, "$tmpPrefix${UUID.randomUUID()}")
    if (!tmp.mkdirs()) return null
    val tmpRoot = tmp.canonicalFile.toPath()
    var copied = 0
    var skipped = 0
    var bytes = 0L
    var truncated = false

    fun walk(dir: File, rel: Path) {
        val children = dir.listFiles() ?: throw IOException("cannot list: $dir")
        for (child in children.sortedBy { it.name }) {
            if (truncated) return
            if (Files.isSymbolicLink(child.toPath())) {
                skipped++
                continue
            }
            val real = child.canonicalFile.toPath()
            if (!real.startsWith(sourceRoot)) {
                skipped++
                continue
            }
            val dst = tmpRoot.resolve(rel.resolve(child.name)).normalize()
            if (!dst.startsWith(tmpRoot)) {
                skipped++
                continue
            }
            when {
                child.isDirectory -> {
                    mkdirs(dst)
                    walk(child, rel.resolve(child.name))
                }
                child.isFile -> {
                    val written = copyFile(child, dst, maxBytes - bytes)
                    if (written == null) {
                        truncated = true
                        return
                    }
                    bytes += written
                    copied++
                }
                // 管道", "套接字等AttachmentsNone的东西不Copy
                else -> skipped++
            }
        }
    }

    try {
        walk(sourceDir, Paths.get(" "))
    } catch (e: Exception) {
        tmp.deleteRecursively()
        return null
    }
    if (truncated) {
        tmp.deleteRecursively()
        return BranchCopyResult(copied = 0, truncated = true)
    }
    if (!tmp.renameTo(dest)) {
        tmp.deleteRecursively()
        return null
    }
    return BranchCopyResult(copied, skipped)
}

internal fun copyGeneratedAudioTree(source: File, target: File, maxBytes: Long): BranchCopyResult? =
    copyTree(source, target, "out/audio", maxBytes, ".audio-tmp-")

internal fun copyGeneratedVideoTree(source: File, target: File, maxBytes: Long): BranchCopyResult? =
    copyTree(source, target, "out/video", maxBytes, ".video-tmp-")

/** Copy一个普通Files,最多写 [max] 字节;超了Back null(临时Directory由Calls方整个删掉)。 */
private fun copyFile(source: File, dest: Path, max: Long): Long? {
    dest.parent?.let(::mkdirs)
    var total = 0L
    Files.newInputStream(source.toPath()).use { input ->
        Files.newOutputStream(dest, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > max) return null
                output.write(buf, 0, n)
            }
        }
    }
    return total
}

private fun mkdirs(path: Path) {
    val f = path.toFile()
    if (!f.isDirectory && !f.mkdirs()) throw IOException("cannot create directory: $path")
}

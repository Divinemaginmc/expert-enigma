package com.wangzan101.vexia_zovex.backup

import android.content.Context
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile

/** 「Backup & data」页Storage里的一项:各自对应 App 私有Directory里的一块。 */
enum class StorageItem { CONVERSATIONS, RUNS, WORKSPACES, SANDBOX, VOICE_PACKS, MINI_APPS, WEBVIEW, TRACES, CACHE,
    /** App 实际占用减去Up面各项:没单列出来的都算在这里,合计因此总是真实占用。 */
    OTHER }

data class StorageEntry(val item: StorageItem, val bytes: Long)

/** 按Directory求和 App 占的空间。读磁盘,要在 IO 线程调。 */
object StorageUsage {
    /** 每一项Package含哪些Directory(不存在的Directory算 0)。 */
    fun dirs(context: Context): Map<StorageItem, List<File>> {
        val files = context.filesDir
        val data = context.dataDir
        return mapOf(
            StorageItem.CONVERSATIONS to listOf(File(files, "conversations")),
            StorageItem.RUNS to listOfNotNull(File(files, "runs"), context.getExternalFilesDir(null)?.let { File(it, "runs") }),
            StorageItem.WORKSPACES to listOf(File(files, "sandbox/work")),
            StorageItem.SANDBOX to listOf(File(files, "sandbox/rootfs")),
            StorageItem.VOICE_PACKS to listOf(File(files, VoiceModelEnvironment.VOICE_PACK_DIR)),
            StorageItem.MINI_APPS to listOf(File(files, "miniapps")),
            StorageItem.WEBVIEW to data.listFiles { f -> f.name.startsWith("app_webview") }.orEmpty().toList(),
            StorageItem.TRACES to listOf(File(context.noBackupFilesDir, "harness-traces")),
            StorageItem.CACHE to listOfNotNull(context.cacheDir, context.externalCacheDir),
        )
    }

    /** App 的All私有存储:内部DataDirectory和外部存储里的 Android/data/Package名。 */
    fun roots(context: Context): List<File> =
        listOfNotNull(context.dataDir, context.getExternalFilesDir(null)?.parentFile)

    /**
     * 量出每一项的LargeSmall,Large的在前。给了 [roots] 时另加一项 [StorageItem.OTHER]:roots 的总LargeSmall减去各项之和,
     * 这样New加的Directory即使没单列,也会出Now「Other」里,合计不会少算。
     */
    fun measure(dirs: Map<StorageItem, List<File>>, roots: List<File> = emptyList()): List<StorageEntry> {
        val listed = dirs.map { (item, list) -> StorageEntry(item, list.sumOf { treeBytes(it.toPath()) }) }
        val other = if (roots.isEmpty()) emptyList()
        else listOf(StorageEntry(StorageItem.OTHER, (roots.sumOf { treeBytes(it.toPath()) } - listed.sumOf { it.bytes }).coerceAtLeast(0)))
        return (listed + other).sortedByDescending { it.bytes }
    }

    /**
     * 页面Up列哪几行:缓存并进「Other」,[showTraces] 为假(正式版)时Detailed trace 也并进去;0 字节的不列;从Large到Small。
     * 并进去的只是不单列,合计照旧是All之和。
     */
    fun shown(entries: List<StorageEntry>, showTraces: Boolean): List<StorageEntry> {
        val folded = setOfNotNull(StorageItem.CACHE, StorageItem.TRACES.takeUnless { showTraces })
        val other = entries.filter { it.item == StorageItem.OTHER || it.item in folded }.sumOf { it.bytes }
        return (entries.filter { it.item != StorageItem.OTHER && it.item !in folded } + StorageEntry(StorageItem.OTHER, other))
            .filter { it.bytes > 0 }
            .sortedByDescending { it.bytes }
    }

    /** Directory树里普通Files的LargeSmall之和,不跟进链接。 */
    fun treeBytes(root: Path): Long = when {
        root.isRegularFile(LinkOption.NOFOLLOW_LINKS) -> runCatching { Files.size(root) }.getOrDefault(0L)
        // 边量边有Files被删掉(缓存常这样)也接着量别的
        root.isDirectory(LinkOption.NOFOLLOW_LINKS) -> root.toFile().listFiles().orEmpty().sumOf { treeBytes(it.toPath()) }
        else -> 0L
    }
}

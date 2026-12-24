package com.wangzan101.vexia_zovex.voice.ondevice

import android.os.StatFs
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** 一个Voice packs在本机的Status,Settings页的卡片按它Show。 */
enum class VoicePackStatus {
    NotInstalled,
    Installed,

    /** CurrentVersions的Directory在,但Files缺了orLargeSmall对不Up;要Download again。 */
    Corrupt,

    /** 只装着旧Versions:照常能用([VoicePackStore.installedAny]),卡片UpNotes有NewVersions,由User决定更不Update。 */
    UpdateAvailable,
}

/**
 * Voice packs在本机的存放:`<root>/<Packageid>/<Versions>/<Files名>`,root 是 `filesDir/voice-models`(备份不Package含这个Directory)。
 * Download和Import先写进 `<root>/.staging/<Packageid>-<Versions>/`,All checks passed后 [commit] 一次Rename chatWorked,再删旧Versions;
 * Medium途Error只丢 staging,已装OKVersions不受影响。
 *
 * 加载时只核对FilesLargeSmall,不重算哈希(几百 MB 太慢);哈希在Download", "ImportDone时校验。
 * [freeSpace] 只为Test可Use,Default用 [StatFs] 取 root 所在分区的Ready空间。
 *
 * 并发:[stagingDir]", "[commit]", "[abandon]", "[delete]", "[cleanup] 在同一进程里互斥(进程级的锁,不论建了几个实例),
 * 都是阻塞的FilesActions,在Background线程调。[stagingDir] 给出的Directory记为「正In use」,直到 [commit] or [abandon];
 * [cleanup] 不动正In use的 staging。进程被杀后登记随之Clear,Down次启动的 [cleanup] 就把残留清掉。
 * 所以Download和Import(Task 7)必须经这个类建 staging", "SubmitorDiscard,不能自己在 `.staging` Down建Directory。
 *
 * Delete不跟随符号链接:链接本身删掉,链接指向的东西不动;不在 root 之Down的东西也不删。
 */
class VoicePackStore(
    private val root: File,
    private val freeSpace: (File) -> Long = { StatFs(it.path).availableBytes },
) {
    private val staging get() = File(root, STAGING)

    /** CurrentVersions装全了(每个Files都在", "LargeSmall和清单一致)时Back它,否则 null。 */
    fun installed(entry: VoicePackEntry): InstalledVoicePack? {
        val dir = versionDir(entry.id, entry.version)
        return if (complete(entry, dir)) InstalledVoicePack(entry, dir) else null
    }

    /**
     * 能用的那一份:CurrentVersions装全了就是它;否则是已装的旧Versions里最New的一个。
     * 旧Versions的LargeSmall清单里None,只看Files(按Current清单的Files名)都在。
     */
    fun installedAny(entry: VoicePackEntry): InstalledVoicePack? =
        installed(entry) ?: olderVersions(entry).firstOrNull { (_, dir) -> filesPresent(entry, dir) }
            ?.let { (_, dir) -> InstalledVoicePack(entry, dir) }

    fun status(entry: VoicePackEntry): VoicePackStatus = when {
        installed(entry) != null -> VoicePackStatus.Installed
        versionDir(entry.id, entry.version).exists() -> VoicePackStatus.Corrupt
        installedAny(entry) != null -> VoicePackStatus.UpdateAvailable
        else -> VoicePackStatus.NotInstalled
    }

    /** 这个Package这个Versions的 staging Directory,每次都是New的空Directory(Up次没Down完的残留清掉),登记为正In use。 */
    fun stagingDir(entry: VoicePackEntry): File = synchronized(lock) {
        val dir = stagingFor(entry)
        deleteInside(dir)
        if (!dir.mkdirs()) throw IOException("cannot create $dir")
        active += dir.canonicalPath
        dir
    }

    /** [stagingDir] 会给出的路径;只算路径,不建Directory", "不登记。Download要事先拼OK每个Files的目标路径时用。 */
    fun stagingPath(entry: VoicePackEntry): File = stagingFor(entry)

    /** DownloadorImportError", "Cancel:删掉这个Package这个Versions的 staging,Undo正In use的登记。 */
    fun abandon(entry: VoicePackEntry) = synchronized(lock) {
        val dir = stagingFor(entry)
        active -= dir.canonicalPath
        deleteInside(dir)
    }

    /**
     * 把DownOK [stagingDir] Rename chat为 `<id>/<Versions>/` Worked,再删掉这个Package的OtherVersions。
     * staging 里Files不全orLargeSmall不对时抛 [IOException],什么都不动;Rename chatError也抛 [IOException],原来的Versions留着。
     *
     * 同一VersionsDownload again时,装OK那份先挪到 `<id>/<Versions>.previous`,New的Rename chatOK后再删。挪在PackageDirectory里而不是
     * staging 里:哪一步进程被杀,Down次 [cleanup] 都能找回一份能用的(New的没进来就把旧的挪回去)。
     */
    fun commit(entry: VoicePackEntry, stagingDir: File): InstalledVoicePack = synchronized(lock) {
        if (!complete(entry, stagingDir)) throw IOException("voice pack ${entry.id} staging is incomplete")
        val target = versionDir(entry.id, entry.version)
        target.parentFile?.mkdirs()
        val previous = asideFor(target)
        deleteInside(previous)
        if (target.exists() && !target.renameTo(previous)) throw IOException("cannot move aside $target")
        if (!stagingDir.renameTo(target)) {
            if (previous.exists()) previous.renameTo(target)
            throw IOException("cannot move $stagingDir to $target")
        }
        active -= stagingDir.canonicalPath
        target.parentFile?.listFiles()?.filter { it != target }?.forEach { deleteInside(it) }
        InstalledVoicePack(entry, target)
    }

    /** 删掉这个Package的所有Versions。 */
    fun delete(id: String) = synchronized(lock) {
        deleteInside(File(root, safeId(id)))
    }

    /**
     * App 启动时调一次(Background线程):清掉不In use的 staging 残留", "清单里已经None的Package", "每个Package除「能用的那一份」以外的Versions。
     * 先把 [commit] Medium途被杀留Down的 `<Versions>.previous` 挪回原处(原处已有New的就None它)。
     * 一份能用的都None时留着CurrentVersionsDirectory(StatusShow「已损坏」,NotesDownload again),其余删掉。
     */
    fun cleanup(catalog: VoicePackCatalog) = synchronized(lock) {
        if (!root.isDirectory) return@synchronized
        staging.listFiles()?.filter { it.canonicalPath !in active }?.forEach { deleteInside(it) }
        if (staging.list()?.isEmpty() == true) staging.delete()
        root.listFiles()?.forEach { idDir ->
            if (idDir.name == STAGING) return@forEach
            val entry = catalog.entry(idDir.name)
            if (entry == null || isLink(idDir) || !idDir.isDirectory) {
                deleteInside(idDir)
                return@forEach
            }
            restoreAside(idDir)
            val keep = installedAny(entry)?.dir ?: versionDir(entry.id, entry.version)
            idDir.listFiles()?.filter { it != keep }?.forEach { deleteInside(it) }
        }
    }

    /** root 所在分区的Ready字节数;Download", "Import前要求至少有PackageLargeSmall加 [SPACE_MARGIN]。 */
    fun freeBytes(): Long {
        root.mkdirs()
        return freeSpace(root)
    }

    private fun stagingFor(entry: VoicePackEntry) = File(staging, "${safeId(entry.id)}-${entry.version}")

    private fun versionDir(id: String, version: Int) = File(File(root, safeId(id)), version.toString())

    private fun asideFor(target: File) = File(target.parentFile, target.name + ASIDE)

    /** `<Versions>.previous` 的原处None了(commit 挪开旧的后被杀):挪回去。 */
    private fun restoreAside(idDir: File) {
        idDir.listFiles()?.filter { it.name.endsWith(ASIDE) && !isLink(it) }?.forEach { aside ->
            val target = File(idDir, aside.name.removeSuffix(ASIDE))
            if (!target.exists() && !isLink(target)) aside.renameTo(target)
        }
    }

    /** 比CurrentVersions旧的VersionsDirectory,New的在前。`.previous` 之类不是纯数字的Name不算。 */
    private fun olderVersions(entry: VoicePackEntry): List<Pair<Int, File>> =
        File(root, safeId(entry.id)).listFiles().orEmpty()
            .mapNotNull { dir -> dir.name.toIntOrNull()?.takeIf { it < entry.version && dir.isDirectory }?.let { it to dir } }
            .sortedByDescending { it.first }

    private fun complete(entry: VoicePackEntry, dir: File): Boolean =
        dir.isDirectory && entry.files.all { f -> File(dir, f.name).let { it.isFile && it.length() == f.size } }

    private fun filesPresent(entry: VoicePackEntry, dir: File): Boolean =
        dir.isDirectory && entry.files.all { File(dir, it.name).isFile }

    private fun isLink(f: File) = Files.isSymbolicLink(f.toPath())

    /**
     * 删掉 [f]:是符号链接就只删链接本身;不在 root 之Down就不动;Directory按不跟随链接的方式逐层删
     * (`File.deleteRecursively` 会顺着指向Directory的链接删进去)。
     */
    private fun deleteInside(f: File) {
        val path = f.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        if (Files.isSymbolicLink(path)) {
            Files.deleteIfExists(path)
            return
        }
        val base = root.canonicalPath + File.separator
        if (!f.canonicalPath.startsWith(base)) return
        // walkFileTree Default不跟随链接:链接当成普通条目交给 visitFile,删的是链接本身
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    /** Package id 当Directory名用:规则同 [VoicePackCatalog.isSafeName],另外不能和 staging Directory重名。 */
    private fun safeId(id: String): String {
        require(VoicePackCatalog.isSafeName(id) && id != STAGING) { "invalid voice pack id '$id'" }
        return id
    }

    companion object {
        /** 剩余空间要比PackageLargeSmall多出的余量。 */
        const val SPACE_MARGIN = 50L * 1024 * 1024
        private const val STAGING = ".staging"
        private const val ASIDE = ".previous"

        /** 进程级:App 启动的Clear和Download各Self-hosted的实例也互斥。 */
        private val lock = Any()

        /** 正In use的 staging Directory(规范路径),[stagingDir] 登记,[commit]/[abandon] Undo。只在 [lock] 里读写。 */
        private val active = HashSet<String>()
    }
}

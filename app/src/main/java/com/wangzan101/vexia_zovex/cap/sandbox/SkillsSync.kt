package com.wangzan101.vexia_zovex.cap.sandbox

import androidx.annotation.VisibleForTesting
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.cap.sandbox.RootfsExtractor
import com.wangzan101.vexia_zovex.core.workspace.SandboxError
import com.wangzan101.vexia_zovex.core.workspace.SandboxPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

/**
 * 把随 App 打Package的SkillsScript(清单 + 清单列出的Files)同步到 `files/sandbox/skills/`,Sandbox里是 `/opt/vexia_zovex/skills`。
 * 这个Directory在Sandbox里写得动(PRoot 的绑定是可写的),所以每次都按磁盘Up实际的Content核对:和打Package的一模一样才不动;
 * 多出", "缺少", "Change过的Files,or出现链接等非普通Files,都先在旁边写一份New的再整体UseUp。
 *
 * 并行任务:同步由 [lock] 串行;UseDirectory的那一刻,另一个任务里正在启动的Script可能找不到Files而报错(照实Back),
 * 已经在跑的解释器早把Script读进去了,不受影响。run_bundled_script 跑之前还会再逐字节核对一次([matches])。
 */
object SkillsSync {
    private val lock = Mutex()
    private val packaged by lazy { GuideCatalog.loadBundled().scriptFiles() }

    /** 只给真机Test用:临时加一个TestSkills。正式代码不设它。 */
    @VisibleForTesting
    @Volatile var extraForTests: Map<String, ByteArray> = emptyMap()

    /** UserImportedStandardSkills(In use", "试用的)要放进 `imported/<name>/` 的Files;VexiaZovexApp 接Up个人Skills存储。 */
    @Volatile var imported: () -> Map<String, ByteArray> = { emptyMap() }

    val bundled: Map<String, ByteArray> get() {
        val extra = runCatching(imported).getOrDefault(emptyMap())
        return if (extraForTests.isEmpty() && extra.isEmpty()) packaged else packaged + extra + extraForTests
    }

    /**
     * 和安装", "Reset经 [SandboxTree] 互斥(安装里的这一步就在安装持有的License里跑);[proceed] 在拿到License后再看一次:
     * 等License期间Runtime被Reset了(不再就绪)就不写,免得在刚删空的Directory里又建出SkillsDirectory。
     */
    suspend fun sync(dirs: SandboxDirs, files: Map<String, ByteArray> = bundled, proceed: () -> Boolean = { true }) = dirs.tree.shared { lock.withLock {
        withContext(Dispatchers.IO) {
            if (!proceed()) return@withContext
            if (onDisk(dirs)?.let(::hashOf) == hashOf(files)) return@withContext
            val staging = File(dirs.root, "skills.new")
            RootfsExtractor.deleteTree(staging)
            staging.mkdirs()
            for ((rel, bytes) in files) {
                // 路径From打Package的清单;照样按规则解析,不让它写到Directory外面
                val f = SandboxPaths.resolveHost(staging, rel) ?: continue
                f.parentFile?.mkdirs()
                f.writeBytes(bytes)
            }
            // SkillsDirectorySandbox写得动:整棵删要按句柄走,Medium途被Use成链接的Directory不跟进去
            dirs.gate.deleteTree(dirs.root, dirs.skills.name)
            check(staging.renameTo(dirs.skills)) { "could not move synced skills into place" }
            // 旧Versions按MarkFiles判断,已不再Use
            File(dirs.root, "skills.sha256").delete()
        }
    } }

    /** [rel] 在磁盘Up(经关口读,不跟随链接)与打Package的 [expected] 逐字节相同。 */
    internal fun matches(dirs: SandboxDirs, rel: String, expected: ByteArray): Boolean = try {
        dirs.gate.openRead(dirs.skills, rel).use { g -> g.size == expected.size.toLong() && g.read(0, expected.size).contentEquals(expected) }
    } catch (e: SandboxError) {
        false
    } catch (e: IOException) {
        false
    }

    /** Directory里所有Files(相对路径 → Content);有链接", "特殊Files", "过Largeor读不了时为 null(一律当作不一致)。列Directory只为找Name,Content经关口读。 */
    private fun onDisk(dirs: SandboxDirs): Map<String, ByteArray>? {
        val base = dirs.skills.toPath()
        if (!Files.isDirectory(base, LinkOption.NOFOLLOW_LINKS)) return null
        val out = HashMap<String, ByteArray>()
        var total = 0L
        return try {
            Files.walk(base).use { paths ->
                for (p in paths) {
                    if (p == base || Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) continue
                    if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) return null
                    val rel = base.relativize(p).joinToString("/")
                    out[rel] = dirs.gate.openRead(dirs.skills, rel).use { g ->
                        total += g.size
                        if (total > MAX_ON_DISK) return null
                        g.read(0, g.size.toInt())
                    }
                }
            }
            out
        } catch (e: SandboxError) {
            null
        } catch (e: IOException) {
            null
        } catch (e: java.io.UncheckedIOException) {
            null
        }
    }

    /** 打Package的SkillsScript加UpImportedSkills(每份最多 10 MB)远Small于此;Sandbox里塞进来的LargeFiles不读进内存,直接当不一致重New同步。 */
    private const val MAX_ON_DISK = 256L shl 20

    internal fun hashOf(files: Map<String, ByteArray>): String {
        val md = MessageDigest.getInstance("SHA-256")
        for ((rel, bytes) in files.toSortedMap()) {
            md.update(rel.toByteArray(Charsets.UTF_8)); md.update(0)
            md.update(bytes.size.toString().toByteArray()); md.update(0)
            md.update(bytes)
        }
        return md.digest().joinToString(" ") { "%02x".format(it) }
    }
}

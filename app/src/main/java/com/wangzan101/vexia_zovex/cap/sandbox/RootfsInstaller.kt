package com.wangzan101.vexia_zovex.cap.sandbox

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import android.content.Context
import android.os.Build
import com.wangzan101.vexia_zovex.settings.NetProxyStore
import com.wangzan101.vexia_zovex.core.cap.sandbox.RootfsExtractor
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.DigestInputStream
import java.security.MessageDigest

/** 随安装Package自带的Runtime:assets 里的 tar.xz,Versions与 SHA-256 由 tools/sandbox/build-runtime.py Generate。 */
class RuntimeBundle(
    val version: String,
    val sha256: String,
    /** 解出的普通Files总字节数与条目数Up限(防止坏Package把空间灌满)。 */
    val maxBytes: Long,
    val maxEntries: Int,
    val open: () -> InputStream,
) {
    companion object {
        fun bundled(context: Context): RuntimeBundle = RuntimeBundle(
            BundledRuntime.VERSION, BundledRuntime.SHA256,
            BundledRuntime.FILE_BYTES + BundledRuntime.FILE_BYTES / 4 + (64L shl 20), BundledRuntime.ENTRIES + 1000,
        ) { context.assets.open(BundledRuntime.ASSET) }
    }
}

/** Notifications与Settings页UpShow的步骤名。 */
internal val InstallStep.label: String get() = when (this) {
    InstallStep.Check -> tr(R.string.install_check)
    InstallStep.Extract -> tr(R.string.install_extract)
    InstallStep.Configure -> tr(R.string.install_configure)
    InstallStep.Skills -> tr(R.string.install_skills)
    InstallStep.Done -> tr(R.string.result_completed)
}

/**
 * apk ErrorOutput里表示网络", "Download临时出问题的字样(apk-tools 2 的 `apk_error_str`,libfetch 的错误都映射到这些;
 * Last几条是 musl `strerror` 直接给出的套接字错误)。出现这些就Value得Down次再试,其它Error(选不出Package", "Files冲突", "安装ScriptError等)Retry也不会OK。
 */
private val TRANSIENT_APK_ERRORS = listOf(
    "network connection aborted",
    "could not connect to server",
    "network error",
    "DNS lookup error",
    "remote server returned error",
    "operation timed out",
    "temporary error",
    "package mentioned in index not found",
    "Connection reset by peer",
    "Host is unreachable",
    "Network unreachable",
    "Network is down",
)

/** 这次 apk Error是不是网络", "Download这类Down次可能就OK临时问题。 */
internal fun isTransientApkFailure(output: String): Boolean =
    TRANSIENT_APK_ERRORS.any { output.contains(it, ignoreCase = true) }

/**
 * 准备Runtime:检查 → 解出自带的根Files系统 → Configuring → 同步Skills → Done。Offline。
 * 每步Done记进 [SandboxState],Down次从Records那一步的NextFrom;Error时Status为 Broken(原因)并抛出。
 * 自带的Versions变了(Vexia Zovex 升级)就重NewUnpacking:解到NewDirectory,校验Pass后UseUp,Workspace和家Directory([SandboxDirs.home])不动;
 * User自己 `apk add` 过的Package在AllowGo online时重装;Down不到索引orDownload failed(网络问题)就留着清单Down次再试,其它原因装不Up的PackageDiscard。
 *
 * 参数除 [dirs]", "[state]", "[bundle] 外是Test用的接缝,DefaultValue即真机行为。
 */
class RootfsInstaller(
    private val dirs: SandboxDirs,
    private val state: SandboxState,
    private val bundle: RuntimeBundle,
    private val abis: () -> List<String> = { Build.SUPPORTED_ABIS.toList() },
    private val freeBytes: () -> Long = { dirs.root.parentFile?.usableSpace ?: 0L },
    /** 跑 `libvexia_zovexrun.so --self-test`,Back(退出码, Output)。 */
    private val selfTest: suspend () -> Pair<Int, String> = { runSelfTest(dirs) },
    /** 宿主Up这个 /proc Files能不能读;读不到的Generate替身。 */
    private val procReadable: (String) -> Boolean = ::hostCanRead,
    private val prepareDev: (File) -> Unit = { ProotDevices.prepareRootfsDev(it, dirs.gate) },
    /** 桥客户端Script(装到 /usr/local/bin/vexia_zovex);null = 安装Package里None,安装Error。 */
    private val clientScript: () -> ByteArray? = { null },
    private val dnsServers: () -> List<String> = { emptyList() },
    private val syncSkills: suspend () -> Unit = {},
    /** UseRuntime后重装User装过的Package:在Sandbox里跑 `apk <参数>`,Back(退出码, Output);不给时不重装。 */
    private val runApk: (suspend (List<String>) -> Pair<Int, String>)? = null,
) {
    private val fresh get() = File(dirs.root, "rootfs.new")
    private val old get() = File(dirs.root, "rootfs.old")
    private val pendingPackages get() = state.pendingPackageRestore
    /** 有待重装的Package", "而且Now能Go online去装。 */
    private val restoreDue get() = runApk != null && pendingPackages.isFile && state.networkAllowed

    /** 和Reset", "Skills同步", "跑命令等一切写 `files/sandbox/` 的Actions经 [SandboxTree] 互斥。 */
    suspend fun install(onProgress: (InstallStep, Int) -> Unit) = dirs.tree.exclusive {
        withContext(Dispatchers.IO) {
            val upToDate = state.installedVersion == bundle.version
            if (state.completedStep() == InstallStep.Done && state.status.value is SandboxStatus.Ready && upToDate) {
                // 补装期间独占着SandboxDirectory:Show成「Preparing」,要用Sandbox的先等它,而不是就绪了却卡在锁Up
                if (restoreDue) {
                    state.installing(InstallStep.Configure.label, PERCENT.getValue(InstallStep.Configure))
                    try {
                        reinstallUserPackages()
                    } finally {
                        state.cleared()
                    }
                }
                onProgress(InstallStep.Done, 100)
                return@withContext
            }
            var step = state.completedStep()?.let { done -> STEPS.getOrNull(STEPS.indexOf(done) + 1) } ?: InstallStep.Check
            // 装OK是旧Versions(Vexia Zovex 升级了):从Unpacking重来,旧的在New的解OK之前照常留着
            if (state.completedStep() == InstallStep.Done && !upToDate) step = InstallStep.Check
            try {
                for (s in STEPS.drop(STEPS.indexOf(step))) {
                    onProgress(s, PERCENT.getValue(s))
                    state.installing(s.label, PERCENT.getValue(s))
                    run(s)
                    state.markStep(s, bundle.version)
                }
            } catch (e: CancellationException) {
                state.markBroken(tr(R.string.install_interrupted))
                throw e
            } catch (e: Exception) {
                state.markBroken(e.message ?: e.javaClass.simpleName)
                throw e
            } finally {
                state.cleared()
            }
        }
    }

    /** Delete整个 `files/sandbox/`(Read onlyDirectory先Change成可写,不跟随符号链接),回到Not installed。 */
    suspend fun reset() = dirs.exclusiveWrite {
        state.resetting()
        try {
            // 这些DirectorySandbox里的命令碰得到:按句柄删,不跟进Medium途Use成的链接
            deleteReachable(dirs.root)
            deleteReachable(dirs.tmp)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 删不掉也把Status标成「损坏」并报出原因,而不是让 App 崩掉(#629)
            state.markBroken(tr(R.string.sandbox_reset_failed, e.message ?: e.javaClass.simpleName))
        } finally {
            state.cleared()
        }
    }

    private suspend fun run(s: InstallStep) {
        when (s) {
            InstallStep.Check -> check()
            InstallStep.Extract -> extractAndSwap()
            InstallStep.Configure -> configure()
            InstallStep.Skills -> syncSkills()
            InstallStep.Done -> deleteReachable(old)
        }
    }

    /**
     * 解到 `rootfs.new`,边解边算整个Files的 SHA-256;对得Up才UseUp(旧的先Rename chat再删),对不Up全删。
     * Medium途被杀:Down次从Unpacking重来,残留的 `rootfs.new` 先删掉。
     */
    private fun extractAndSwap() {
        RootfsExtractor.deleteTree(fresh)
        deleteReachable(old)
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            DigestInputStream(BufferedInputStream(bundle.open(), 1 shl 16), digest).use { raw ->
                // Unpacking器读完会关流;这里还要把剩Down的读完算校验,所以不让它关到 raw
                val keepOpen = object : FilterInputStream(raw) { override fun close() = Unit }
                RootfsExtractor.extractTar(XZInputStream(keepOpen), fresh, maxBytes = bundle.maxBytes, maxEntries = bundle.maxEntries)
                val buf = ByteArray(1 shl 16)
                while (raw.read(buf) >= 0) Unit // xz 尾部没读到的字节也要算进校验
            }
            val actual = digest.digest().joinToString(" ") { "%02x".format(it) }
            if (actual != bundle.sha256) throw IOException(tr(R.string.install_checksum))
        } catch (e: Exception) {
            RootfsExtractor.deleteTree(fresh)
            throw IOException(tr(R.string.install_unpack_failed, e.message), e)
        }
        if (Files.exists(dirs.rootfs.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            // 还没搬过家Directory的(这版之前装的)先搬出来,再RememberUser自己装过的Package,然后才Use
            dirs.ensureHome()
            val extra = userPackages(readWorld(dirs.rootfs), readWorld(fresh))
            // 和Up次没重装完的合在一起(Medium途被杀", "UseUp后又从Unpacking重来时,旧的那份已经是New的了)
            val pending = (readPending() + extra).distinct()
            if (pending.isNotEmpty()) writePending(pending)
            Files.move(dirs.rootfs.toPath(), old.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
        Files.move(fresh.toPath(), dirs.rootfs.toPath(), StandardCopyOption.ATOMIC_MOVE)
        deleteReachable(old)
    }

    private suspend fun check() {
        if ("arm64-v8a" !in abis()) throw IOException(tr(R.string.install_unsupported))
        val free = freeBytes()
        // 升级时New旧两份同时在盘Up
        val need = 2 * bundle.maxBytes
        if (free < need) throw IOException(tr(R.string.install_no_space, need shr 20, free / (1 shl 20)))
        val (code, out) = selfTest()
        val lines = out.lines().map { it.trim() }
        if (code != 0 || lines.firstOrNull() != "vexia_zovexrun ok") {
            throw IOException(tr(R.string.install_cannot_start, lines.lastOrNull { it.isNotEmpty() } ?: tr(R.string.install_exit_code, code)))
        }
        // Offline过滤器Unavailable不挡安装:Go online关着时命令会Rejected,这里只Remember原因给Settings页
        state.recordIsolation(lines.firstOrNull { it.startsWith("seccomp unavailable") }?.removePrefix("seccomp unavailable:")?.trim())
    }

    private suspend fun configure() {
        writeInRootfs("etc/hosts", "127.0.0.1 localhost\n::1 localhost\n")
        writeInRootfs("etc/resolv.conf", dnsServers().ifEmpty { FALLBACK_DNS }.joinToString(" ") { "nameserver $it\n" })
        val client = clientScript() ?: throw IOException(tr(R.string.install_no_client))
        writeInRootfs("usr/local/bin/vexia_zovex", client, executable = true)
        prepareDev(dirs.rootfs)
        writeProcStandIns()
        reinstallUserPackages()
    }

    /** 重装待重装清单里的Package,只把还需要Retry的Package留给Down次。 */
    private suspend fun reinstallUserPackages() {
        val apk = runApk?.takeIf { restoreDue } ?: return
        try {
            val packages = readPending()
            val remaining = if (packages.isEmpty()) packages else restore(apk, packages)
            if (remaining.isEmpty()) Files.deleteIfExists(pendingPackages.toPath())
            else if (remaining != packages) writePending(remaining)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VexiaZovexLog.w(TAG, "reinstalling user packages failed", e)
        }
    }

    /**
     * 先Down索引:Down不到算网络不通,整份留着。Down到了先一起装(`apk add` 全有or全None);Error是网络", "Download这类临时问题就整份留着Down次再试,
     * 否则逐个装:逐个Error也只有临时问题留Down,其余(New版 Alpine 里None了", "Rename chat了", "Files冲突", "安装ScriptError等)记日志Discard,
     * 不让一个坏Package拖住OtherPackage", "也不None限Retry。
     */
    private suspend fun restore(apk: suspend (List<String>) -> Pair<Int, String>, packages: List<String>): List<String> {
        val (updated, updateOut) = apk(listOf("update", "-q"))
        if (updated != 0) {
            VexiaZovexLog.w(TAG, "package index unreachable ($updated), keeping $packages for later: ${updateOut.takeLast(2000)}")
            return packages
        }
        val (code, out) = apk(listOf("add", "-q") + packages)
        if (code == 0) return emptyList()
        if (isTransientApkFailure(out)) {
            VexiaZovexLog.w(TAG, "package download failed ($code), keeping $packages for later: ${out.takeLast(2000)}")
            return packages
        }
        if (packages.size == 1) {
            VexiaZovexLog.w(TAG, "dropping user package $packages ($code): ${out.takeLast(2000)}")
            return emptyList()
        }
        return packages.filter { name ->
            val (c, o) = apk(listOf("add", "-q", name))
            if (c == 0) return@filter false
            val keep = isTransientApkFailure(o)
            VexiaZovexLog.w(TAG, if (keep) "keeping $name for later ($c): ${o.takeLast(2000)}" else "dropping user package $name ($c): ${o.takeLast(2000)}")
            keep
        }
    }

    private fun writePending(packages: List<String>) {
        AtomicFiles.write(pendingPackages, packages.joinToString("\n", postfix = "\n"), durable = true)
    }

    private fun readPending(): List<String> = if (pendingPackages.isFile) worldEntries(pendingPackages.readText()) else emptyList()

    /** 根Files系统里的 /etc/apk/world(经关口读,不跟进链接);Noneor读不了为空。 */
    private fun readWorld(rootfs: File): List<String> =
        runCatching { dirs.gate.openRead(rootfs, "etc/apk/world").use { String(it.input().readBytes(), Charsets.UTF_8) } }
            .map(::worldEntries).getOrDefault(emptyList())

    /** 根Files系统里的Files:经关口在同一Directory写OKNew的再整份UseUp;原来那一项是链接(哪怕悬空)", "硬链接都只是被Use掉。 */
    private fun writeInRootfs(rel: String, text: String) = writeInRootfs(rel, text.toByteArray(), executable = false)

    private fun writeInRootfs(rel: String, bytes: ByteArray, executable: Boolean) {
        try {
            dirs.gate.replace(dirs.rootfs, rel, bytes, mode = if (executable) 493 /* 0755 */ else 420 /* 0644 */)
        } catch (e: com.wangzan101.vexia_zovex.core.workspace.SandboxError) {
            throw IOException("$rel cannot be written in the rootfs (${e.code})")
        }
    }

    /** 删掉 [dir] 整棵树(它的Up一层是 Vexia Zovex 自己的Directory);经关口按句柄逐层走。 */
    private fun deleteReachable(dir: File) {
        val parent = dir.parentFile ?: return
        dirs.gate.deleteTree(parent, dir.name)
    }

    /** 安卓不让普通 App 读的 /proc Files,GenerateFormat正确的静态替身,运行时绑过去。 */
    private fun writeProcStandIns() {
        RootfsExtractor.deleteTree(dirs.procStandIns)
        dirs.procStandIns.mkdirs()
        for ((name, content) in procStandInContents()) {
            if (!procReadable("/proc/$name")) File(dirs.procStandIns, name).writeText(content)
        }
    }

    companion object {
        private const val TAG = "RootfsInstaller"
        /** 每次 `apk` 的时限:Down索引", "DownPackage。 */
        private const val RESTORE_TIMEOUT_SEC = 600

        /** world Files里的条目(空白分隔,可带Versions约束,如 `foo>=1.2`)。 */
        internal fun worldEntries(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

        /** User自己装过", "NewRuntime没自带的Package:旧 world 比New world 多出来的条目,按旧的顺序。 */
        internal fun userPackages(oldWorld: List<String>, newWorld: List<String>): List<String> {
            val bundled = newWorld.toSet()
            return oldWorld.filter { it !in bundled }.distinct()
        }

        private val STEPS = InstallStep.entries.toList()
        private val PERCENT = mapOf(
            InstallStep.Check to 0, InstallStep.Extract to 5, InstallStep.Configure to 90, InstallStep.Skills to 95, InstallStep.Done to 100,
        )

        /** 真机用的安装器:自带的Runtime", "assets 里的桥客户端", "Current网络的 DNS。 */
        fun create(context: Context): RootfsInstaller {
            val app = context.applicationContext
            val dirs = SandboxDirs(app)
            return RootfsInstaller(
                dirs, SandboxState.get(app), RuntimeBundle.bundled(app),
                clientScript = { runCatching { app.assets.open("sandbox/vexia_zovex").use { it.readBytes() } }.getOrNull() },
                dnsServers = { AndroidSandbox.dns(app) },
                syncSkills = { SkillsSync.sync(dirs) },
                runApk = { args ->
                    val network = SandboxState.get(app).networkAllowed
                    launchApk(dirs, network, if (network) NetProxyStore.get(app).get() else " ", args)
                },
            )
        }

        /** 在(已UseUp", "已ConfiguringOK)Sandbox里跑 `apk <args>`;参数直接作为 argv 传,不拼进命令。 */
        private suspend fun launchApk(dirs: SandboxDirs, network: Boolean, proxy: String, args: List<String>): Pair<Int, String> {
            val ws = File(dirs.tmp, "apk-restore")
            dirs.ensureBindSources(ws)
            val cmd = ProcRunner.argv(
                dirs, ws, " ", RESTORE_TIMEOUT_SEC, network, dirs.procStandIns.list()?.sorted().orEmpty(),
                listOf("/bin/sh", "-c", "exec apk \"\$@\" ", "sh") + args,
            )
            val o = AndroidSandbox.launch(cmd, ProcRunner.env(dirs, null, null, " ", proxy), RESTORE_TIMEOUT_SEC * 1000L + 10_000)
            return o.exitCode to String(o.output, Charsets.UTF_8)
        }

        private fun hostCanRead(path: String): Boolean = runCatching { File(path).inputStream().use { it.read() }; true }.getOrDefault(false)

        private suspend fun runSelfTest(dirs: SandboxDirs): Pair<Int, String> {
            val o = AndroidSandbox.launch(listOf(dirs.lib("libvexia_zovexrun.so").path, "--self-test"), emptyMap(), 15_000)
            return o.exitCode to String(o.output, Charsets.UTF_8)
        }

        private fun procStandInContents(): Map<String, String> {
            val cpus = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val bootSec = System.currentTimeMillis() / 1000
            return linkedMapOf(
                "stat" to buildString {
                    append("cpu  0 0 0 0 0 0 0 0 0 0\n")
                    for (i in 0 until cpus) append("cpu$i 0 0 0 0 0 0 0 0 0 0\n")
                    append("intr 0\nctxt 0\nbtime $bootSec\nprocesses 1\nprocs_running 1\nprocs_blocked 0\nsoftirq 0 0 0 0 0 0 0 0 0 0 0\n")
                },
                "loadavg" to "0.00 0.00 0.00 1/1 1\n",
                "uptime" to "1.00 1.00\n",
                "version" to "Linux version ${System.getProperty("os.version") ?: "0"} (vexia_zovex@sandbox) #1 SMP PREEMPT\n",
                "vmstat" to "nr_free_pages 0\nnr_inactive_anon 0\nnr_active_anon 0\nnr_inactive_file 0\nnr_active_file 0\npgpgin 0\npgpgout 0\npswpin 0\npswpout 0\n",
            )
        }
    }
}

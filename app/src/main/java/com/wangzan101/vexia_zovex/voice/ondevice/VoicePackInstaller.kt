package com.wangzan101.vexia_zovex.voice.ondevice

import android.content.Context
import android.net.ConnectivityManager
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.about.ApkIntegrity
import com.wangzan101.vexia_zovex.about.MirrorSettings
import com.wangzan101.vexia_zovex.about.UpdateMirrors
import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.download.DownloadFile
import com.wangzan101.vexia_zovex.download.DownloadProgress
import com.wangzan101.vexia_zovex.download.DownloadUrls
import com.wangzan101.vexia_zovex.download.VerifiedDownload
import com.wangzan101.vexia_zovex.voice.model.VoiceCatalogStore
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Voice packs的Download和Delete,Settings页的Voice packs行调它(本身None界面)。
 *
 * - **同一个Package同时只有一个Download**:第二个请求不Queue,`download` Back false;[busy] 可以给界面判断。
 *   Delete不算第二个请求:它先Cancel正在跑的Download,等任务彻底Until,再删。
 * - Download经 [VoicePackStore] 建 staging", "All checks passed后 [VoicePackStore.commit] 一次Worked,再把Model写进VoiceDirectory
 *   ([VoiceCatalogStore.installVoicePack])。Error", "Cancel都 [VoicePackStore.abandon],staging 不留;SubmitError时旧Versions照用", "Directory不变。
 *   `commit` 在NewVersionsRename chatWorked后删旧Versions时也可能抛错,这时重New看一眼 [VoicePackStore.installed]:装Up了就算OK
 *   (残留的旧Versions由Down次启动的 `cleanup` 清掉)。
 * - Download只在User点按时From([download] 不会被别处AutomaticCalls);走Apply代理,不绑定 Wi-Fi。From前界面先调 [preflight]。
 * - Delete时的FilesActions在 [io] Up。
 */
class VoicePackInstaller(
    private val catalog: VoicePackCatalog,
    private val store: VoicePackStore,
    private val download: VerifiedDownload,
    private val mirrors: () -> MirrorSettings,
    /** Current网络是否按流量计费;产品里是 `ConnectivityManager.isActiveNetworkMetered()`。 */
    private val metered: () -> Boolean,
    private val voiceCatalog: VoiceCatalogStore,
    private val engines: OnDeviceEngines,
    private val backends: OnDeviceBackends = OnDeviceBackends(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Download前检查的结果;顺序是DeviceNot supported → 空间不够 → 按流量计费要确认。 */
    sealed interface Preflight {
        data object Ready : Preflight
        /** 按流量计费的网络:先告诉User要Down [bytes] 字节,确认后再 [download]。 */
        data class ConfirmMetered(val bytes: Long) : Preflight
        data class NoSpace(val needed: Long, val free: Long) : Preflight
        data object UnsupportedDevice : Preflight
    }

    /** 每个Package一把锁:Download从From到任务彻底Until", "Delete时都拿着它。 */
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun lock(entry: VoicePackEntry) = locks.getOrPut(entry.id) { Mutex() }

    /** 这个Package有Download在进行。 */
    fun busy(entry: VoicePackEntry): Boolean = lock(entry).isLocked

    /**
     * 一个Files的DownloadSource,按顺序:User的镜像(开着时,User排的顺序)+ Release Address", "官方 Release Address", "Up游固定SubmitAddress。
     * 每个都过 [DownloadUrls.requireTrusted];不合格的(比如User填了个不是 HTTPS 的镜像)直接None。
     */
    fun sources(entry: VoicePackEntry, file: VoicePackFile): List<String> {
        val settings = mirrors()
        val release = catalog.releaseUrl(entry, file)
        val upstream = catalog.upstreamUrl(entry, file)
        val candidates = UpdateMirrors.candidates(release, settings).map { it to release } + (upstream to upstream)
        return candidates.filter { (url, official) ->
            try {
                DownloadUrls.requireTrusted(url, official, settings.mirrors, null)
                true
            } catch (_: IllegalArgumentException) {
                false
            }
        }.map { it.first }.distinct()
    }

    fun preflight(entry: VoicePackEntry): Preflight {
        if (!supported(entry)) return Preflight.UnsupportedDevice
        space(entry)?.let { (needed, free) -> return Preflight.NoSpace(needed, free) }
        if (metered()) return Preflight.ConfirmMetered(entry.totalBytes)
        return Preflight.Ready
    }

    /**
     * FromDownload(User点「Download」,[preflight] 之后)。这个Package已经有Download在进行时什么都不做,Back false;
     * 一个Ready的Source都None时也Back false。进度看 [progress]。
     *
     * 在Calls线程Up只拿这个Package的锁", "算Address(第一次会读镜像Settings),不碰 staging:建 staging(会删Up次的残留)在Download任务里", "
     * Background线程Up做。锁一直拿到任务彻底Until;Discard staging", "放开锁挂在任务自己的UntilUp([VerifiedDownload.start] 的 onEnd),
     * 不靠另起的协程,所以 scope 被Cancel也不会漏掉。
     */
    fun download(entry: VoicePackEntry): Boolean {
        val lock = lock(entry)
        if (!lock.tryLock()) return false
        var started = false
        try {
            val sources = entry.files.map { sources(entry, it) }
            if (sources.any { it.isEmpty() }) return false
            val staging = store.stagingPath(entry)
            val files = entry.files.mapIndexed { i, f ->
                DownloadFile(File(staging, f.name), sources[i], verify = { verify(it, f) }, size = f.size)
            }
            started = download.start(
                key(entry), files,
                prepare = {
                    // 空的NewDirectory,登记为正In use;只有锁住的这一个Actions会碰它
                    check(store.stagingDir(entry) == staging) { "unexpected staging dir" }
                },
                onEnd = {
                    // OK时 staging 已Rename chat走,这一步什么都不做;Error", "Cancel时清掉 staging", "Undo登记。
                    try {
                        store.abandon(entry)
                    } finally {
                        lock.unlock()
                    }
                },
            ) { install(entry, staging) }
        } finally {
            // 没From(没Source", "key 被占", "start 抛错):staging 还没建,只放开锁
            if (!started) lock.unlock()
        }
        return started
    }

    fun progress(entry: VoicePackEntry): StateFlow<DownloadProgress> = download.progress(key(entry))

    /** Cancel download;staging 在任务彻底Stop后清掉,之后 [busy] 变回 false。 */
    fun cancel(entry: VoicePackEntry) = download.cancel(key(entry))

    /**
     * 删掉这个Package:有Download先Cancel并等它彻底Stop;再释放加载的Model", "删Files", "从VoiceDirectory去掉
     * (选Medium的是它时Voice input回到「Automatic」)。删FilesError照样从Directory去掉,错误再往外抛。
     */
    suspend fun delete(entry: VoicePackEntry) {
        download.cancel(key(entry))
        val lock = lock(entry)
        lock.lock()
        try {
            download.join(key(entry))
            engines.release(entry.id)
            withContext(io) {
                try {
                    store.abandon(entry)
                    store.delete(entry.id)
                } finally {
                    voiceCatalog.removeVoicePack(entry.id)
                }
            }
        } finally {
            lock.unlock()
        }
    }

    /**
     * Submit staging 并写进VoiceDirectory,再释放这个Package已加载的Model(Use了Versions时旧Model不留在内存里,Down次用到加载New的)。
     * Submit抛错时,staging 已经不在(Rename chatWorked了)且NewVersions装全,Speak明是之后删旧VersionsError,算OK;
     * 否则往外抛,旧Versions和Directory不动。同一VersionsDownload again时Rename chatError,旧的那份会被挪回原处,`installed` 也不为空,
     * 所以只看 `installed` 不够,要看 staging 还在不在。
     */
    private fun install(entry: VoicePackEntry, staging: File) {
        try {
            store.commit(entry, staging)
        } catch (e: IOException) {
            if (staging.exists() || store.installed(entry) == null) throw e
        }
        voiceCatalog.installVoicePack(entry)
        engines.release(entry.id)
    }

    private fun verify(file: File, manifest: VoicePackFile) = ApkIntegrity.verify(file, manifest.size, "sha256:" + manifest.sha256)

    private fun supported(entry: VoicePackEntry): Boolean =
        backends.find(entry.backend)?.let { it.supports(entry.family) && it.abiSupported() } == true

    /** 空间不够时Back(需要, Ready)。 */
    private fun space(entry: VoicePackEntry): Pair<Long, Long>? {
        val needed = entry.totalBytes + VoicePackStore.SPACE_MARGIN
        val free = store.freeBytes()
        return if (free < needed) needed to free else null
    }

    companion object {
        fun key(entry: VoicePackEntry) = "voice-pack:${entry.id}"

        /**
         * App 启动时", "[VoicePackStore.cleanup] 之后调(Background线程):Files装着(哪个Versions都行)", "VoiceDirectory里却NoneModel的Package补登记。
         * Submit把NewVersionsRename chatWorked后", "写进VoiceDirectoryForward程被杀,就会是这样;不补的话Package装着却选不了。已登记的不动", "不写。
         */
        fun restoreInstalled(catalog: VoicePackCatalog, store: VoicePackStore, voiceCatalog: VoiceCatalogStore) {
            voiceCatalog.restoreVoicePacks(catalog.packs.filter { store.installedAny(it) != null })
        }

        @Volatile
        private var shared: VoicePackInstaller? = null

        /** App 里共用的一份(和 [VoiceModelEnvironment] 共用同一个 [VoicePackStore]", "清单和VoiceDirectory)。 */
        fun get(context: Context): VoicePackInstaller = shared ?: synchronized(this) {
            shared ?: create(context.applicationContext).also { shared = it }
        }

        private fun create(context: Context): VoicePackInstaller {
            val env = VoiceModelEnvironment.get(context)
            val app = context as VexiaZovexApp
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            return VoicePackInstaller(
                catalog = env.voicePackCatalog!!(),
                store = env.voicePacks!!,
                // 走Apply代理(含 SOCKS),不绑定 Wi-Fi:Download只在User点按时From
                download = VerifiedDownload(NetProxy.shared.client(OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS))),
                mirrors = app.updateMirrors::snapshot,
                // 拿不到网络信息时按计费处理,宁可多问一次
                metered = { connectivity?.isActiveNetworkMetered ?: true },
                voiceCatalog = env.catalog,
                engines = OnDeviceEngines.shared,
            )
        }
    }
}

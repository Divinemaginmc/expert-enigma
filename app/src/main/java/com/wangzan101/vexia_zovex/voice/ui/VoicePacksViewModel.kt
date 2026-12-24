package com.wangzan101.vexia_zovex.voice.ui

import android.content.Context
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.about.DownloadPhase
import com.wangzan101.vexia_zovex.about.UpdateMirrorStore
import com.wangzan101.vexia_zovex.download.DownloadProgress
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceCatalog
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceLanguage
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackCatalog
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackEntry
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackInstaller
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackInstaller.Preflight
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackStatus
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Voice packs页的一项。[progress] 只在Downloading", "orUp次Download failed(还没装Up)时有。
 */
data class VoicePackCard(
    val entry: VoicePackEntry,
    val status: VoicePackStatus,
    val progress: DownloadProgress?,
    val recommended: Boolean,
)

/** Download前要User确认的事。 */
sealed interface VoicePackPrompt {
    /** 按流量计费的网络:写明LargeSmall,User确认再Down。 */
    data class Metered(val entry: VoicePackEntry, val bytes: Long) : VoicePackPrompt
}

/** 卡片Up方的一句结果Notes(最New的一条)。 */
sealed interface VoicePackNotice {
    data class NoSpace(val needed: Long, val free: Long) : VoicePackNotice
    data object Unsupported : VoicePackNotice
    /** 已经在Download,or一个Ready的Source都None。 */
    data object NotStarted : VoicePackNotice
    data object DeleteFailed : VoicePackNotice
    /** 「Download via mirrors」开关没存Up。 */
    data object MirrorSaveFailed : VoicePackNotice
}

/** Voice packs卡片要用到的安装Actions;App 里是 [VoicePackInstaller] 加 [VoicePackStore],TestUse成假的。 */
interface VoicePackOps {
    /** 清单里的Package(CurrentVersions认得的引擎和Model族)。 */
    val packs: List<VoicePackEntry>
    /** 这台Device能不能跑这个Package(引擎认这个Model族", "处理器架构Supported)。 */
    fun runnable(entry: VoicePackEntry): Boolean
    fun status(entry: VoicePackEntry): VoicePackStatus
    fun preflight(entry: VoicePackEntry): Preflight
    fun download(entry: VoicePackEntry): Boolean
    fun progress(entry: VoicePackEntry): StateFlow<DownloadProgress>
    fun cancel(entry: VoicePackEntry)
    suspend fun delete(entry: VoicePackEntry)
    /** Download先走镜像(和关于页「Use mirrors for downloads」是同一个Settings,App Update和Voice packs共用)。 */
    val mirrorEnabled: StateFlow<Boolean>
    /** Change这个开关;没存UpBack false。会Write file,不要在主线程调。 */
    fun setMirrorEnabled(on: Boolean): Boolean
}

/**
 * Settings里「Offline voice packs」一节的Status和动作。[recommended] 是Recommended给Current界面Language的Package(见 [OnDeviceLanguage.recommended]),
 * 排在最前。Device一个Package都跑不了时 [visible] 为 false,整节不Show。
 * Download只在User点按时From:[download] 先过 [VoicePackOps.preflight],空间不够只Notes,按流量计费先问([prompt])。
 * 卡片的Status看Files(不是推送来的):Download进度一变", "ImportDelete做完", "[refresh](页面回到前台)时重算,算在 [io] Up。
 */
class VoicePacksViewModel(
    private val ops: VoicePackOps,
    private val recommended: VoicePackEntry?,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val packs = ops.packs.filter(ops::runnable)
        .sortedBy { if (it.id == recommended?.id) 0 else 1 }

    val visible: Boolean get() = packs.isNotEmpty()

    private val tick = MutableStateFlow(0)

    private val _prompt = MutableStateFlow<VoicePackPrompt?>(null)
    val prompt: StateFlow<VoicePackPrompt?> = _prompt.asStateFlow()

    private val _notice = MutableStateFlow<VoicePackNotice?>(null)
    val notice: StateFlow<VoicePackNotice?> = _notice.asStateFlow()

    val cards: StateFlow<List<VoicePackCard>> =
        if (packs.isEmpty()) MutableStateFlow(emptyList())
        else combine(combine(packs.map(ops::progress)) { it.toList() }, tick) { progress, _ -> progress }
            .map { build(it) }
            .flowOn(io)
            .stateIn(scope, SharingStarted.Eagerly, build(packs.map { ops.progress(it).value }))

    private fun build(progress: List<DownloadProgress>): List<VoicePackCard> =
        packs.mapIndexed { i, entry ->
            val status = ops.status(entry)
            val p = progress[i]
            val shown = when (p.phase) {
                DownloadPhase.Downloading, DownloadPhase.Paused -> p
                // Download failed:装Up之前一直Notes,可以Retry
                DownloadPhase.Failed -> p.takeIf { status != VoicePackStatus.Installed }
                DownloadPhase.Idle, DownloadPhase.Ready -> null
            }
            VoicePackCard(entry, status, shown, entry.id == recommended?.id)
        }

    /** 页面回到前台时调:Files可能在别处被删了", "装Up了。 */
    fun refresh() = tick.update { it + 1 }

    fun download(entry: VoicePackEntry) {
        _notice.value = null
        when (val p = ops.preflight(entry)) {
            Preflight.Ready -> start(entry)
            is Preflight.ConfirmMetered -> _prompt.value = VoicePackPrompt.Metered(entry, p.bytes)
            is Preflight.NoSpace -> _notice.value = VoicePackNotice.NoSpace(p.needed, p.free)
            Preflight.UnsupportedDevice -> _notice.value = VoicePackNotice.Unsupported
        }
    }

    fun confirmMetered() {
        val p = _prompt.value as? VoicePackPrompt.Metered ?: return
        _prompt.value = null
        start(p.entry)
    }

    fun dismissPrompt() {
        _prompt.value = null
    }

    private fun start(entry: VoicePackEntry) {
        if (!ops.download(entry)) _notice.value = VoicePackNotice.NotStarted
    }

    fun cancel(entry: VoicePackEntry) {
        ops.cancel(entry)
        refresh()
    }

    fun delete(entry: VoicePackEntry) {
        _notice.value = null
        scope.launch {
            try {
                ops.delete(entry)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _notice.value = VoicePackNotice.DeleteFailed
            }
            refresh()
        }
    }

    /** Download先走镜像:GitHub 很慢or连不Up时用。 */
    val mirrorEnabled: StateFlow<Boolean> get() = ops.mirrorEnabled

    fun setMirrorEnabled(on: Boolean) {
        scope.launch(io) {
            if (!ops.setMirrorEnabled(on)) _notice.value = VoicePackNotice.MirrorSaveFailed
        }
    }

    companion object {
        /** App 里的一份:清单", "存放和安装器都是进程里共用的那一份;Recommended按Current界面Language。 */
        fun forApp(context: Context, scope: CoroutineScope): VoicePacksViewModel {
            val ops = AppVoicePackOps.from(context)
            val recommended = ops.catalog?.let { OnDeviceLanguage.recommended(it, AppLanguage.current(context)) }
            return VoicePacksViewModel(ops, recommended, scope)
        }
    }
}

/** [VoicePackOps] 的 App 实现。清单读不出来时一个Package都None(整节不Show)。 */
internal class AppVoicePackOps(
    val catalog: VoicePackCatalog?,
    private val store: VoicePackStore?,
    private val environment: VoiceModelEnvironment,
    private val installer: () -> VoicePackInstaller,
    private val mirrors: UpdateMirrorStore,
) : VoicePackOps {
    override val packs: List<VoicePackEntry> = catalog?.packs.orEmpty()
    override fun runnable(entry: VoicePackEntry) = environment.runsVoicePack(entry)
    override fun status(entry: VoicePackEntry) = store?.status(entry) ?: VoicePackStatus.NotInstalled
    override fun preflight(entry: VoicePackEntry) = installer().preflight(entry)
    override fun download(entry: VoicePackEntry) = installer().download(entry)
    override fun progress(entry: VoicePackEntry) = installer().progress(entry)
    override fun cancel(entry: VoicePackEntry) = installer().cancel(entry)
    override suspend fun delete(entry: VoicePackEntry) = installer().delete(entry)
    override val mirrorEnabled: StateFlow<Boolean> get() = mirrors.enabled
    override fun setMirrorEnabled(on: Boolean) = mirrors.setEnabled(on) == null

    companion object {
        fun from(context: Context): AppVoicePackOps {
            val env = VoiceModelEnvironment.get(context)
            val mirrors = (context.applicationContext as VexiaZovexApp).updateMirrors.also { it.ensureLoaded() }
            return AppVoicePackOps(env.voicePackCatalogOrNull(), env.voicePacks, env, { VoicePackInstaller.get(context) }, mirrors)
        }
    }
}

/** 清单;NoneVoice packs环境(Test)or清单读不了时为 null。 */
internal fun VoiceModelEnvironment.voicePackCatalogOrNull(): VoicePackCatalog? = try {
    voicePackCatalog?.invoke()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/** 这台Device能不能跑 [entry]:有它的引擎", "引擎认这个Model族", "处理器架构Supported。 */
internal fun VoiceModelEnvironment.runsVoicePack(entry: VoicePackEntry): Boolean =
    voicePackBackends?.find(entry.backend)?.let { it.supports(entry.family) && it.abiSupported() } == true

/** 这台DeviceUp有能跑的Voice packs:「Offline voice packs」一节", "Choose页的入口和「Download an offline voice pack」Notes都按它Show。 */
internal fun VoiceModelEnvironment.hasRunnableVoicePacks(): Boolean =
    voicePackCatalogOrNull()?.packs?.any(::runsVoicePack) == true

/**
 * Choose列表里这一项是本机Voice packs", "Files却不在(从备份Restore", "被删):标「Needs download」,Choose照留,DownOK后None重New选。
 * 只看Files在不在(旧Versions也算,照样能用),不算校验和。
 */
internal fun VoiceModelEnvironment.voicePackNeedsDownload(ref: VoiceModelRef): Boolean {
    if (!OnDeviceCatalog.isOnDevice(ref)) return false
    val store = voicePacks ?: return false
    val entry = voicePackCatalogOrNull()?.entry(ref.modelId) ?: return true
    return store.installedAny(entry) == null
}

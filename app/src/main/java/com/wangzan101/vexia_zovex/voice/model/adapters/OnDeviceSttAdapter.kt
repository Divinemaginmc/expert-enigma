package com.wangzan101.vexia_zovex.voice.model.adapters

import android.content.Context
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.voice.FailedSession
import com.wangzan101.vexia_zovex.voice.PcmRecorder
import com.wangzan101.vexia_zovex.voice.ProviderSpeech
import com.wangzan101.vexia_zovex.voice.SpeechEngineSpec
import com.wangzan101.vexia_zovex.voice.SpeechFailure
import com.wangzan101.vexia_zovex.voice.SpeechSession
import com.wangzan101.vexia_zovex.voice.Wav
import com.wangzan101.vexia_zovex.voice.model.ResolvedVoiceModel
import com.wangzan101.vexia_zovex.voice.model.SttProtocol
import com.wangzan101.vexia_zovex.voice.model.VoiceCapability
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import com.wangzan101.vexia_zovex.voice.ondevice.InstalledVoicePack
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceBackends
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceCatalog
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceEngines
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceLanguage
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceSttException
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceTimeout
import com.wangzan101.vexia_zovex.voice.ondevice.UyghurSpeechText
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackCatalog
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackEntry
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 本机离线Speech input(Installed的Voice packs)。和整段Up传Speech input一样:按着录音,松手后整段转写,所以它能当备援链的链头,
 * 也能接在Cloud端Model后面。只认 [com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceSttBackend] /
 * [com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceSttEngine] 两个API type,不知道具体是哪个Reasoning库。
 *
 * Error都Use成 [VoiceModelError]:Package不在是 [VoiceModelError.PackMissing],其余是 [VoiceModelError.OnDeviceFailed],
 * 都会Use链Up的Next match,也都不是网络错误。[budgetMs] 只为Test可Use,Default按录音长短([OnDeviceTimeout.budgetMs])。
 */
class OnDeviceSttAdapter(
    private val catalog: () -> VoicePackCatalog,
    private val store: VoicePackStore,
    private val engines: OnDeviceEngines,
    private val backends: OnDeviceBackends,
    private val budgetMs: (samples: Int) -> Long = { OnDeviceTimeout.budgetMs(it) },
) : SttAdapter {
    override val protocol = SttProtocol.OnDevice

    override fun spec(model: ResolvedVoiceModel): SpeechEngineSpec {
        val packId = packId(model)
        val entry = entry(packId)
        if (backends.find(entry.backend)?.abiSupported() != true) {
            throw VoiceModelError.Unsupported(VoiceCapability.STT, protocol.name)
        }
        installed(entry)
        return SpeechEngineSpec.OnDevice(packId)
    }

    override fun start(context: Context, model: ResolvedVoiceModel, language: String?, hooks: SttHooks): SpeechSession {
        spec(model)
        // 通话的Sound从外面送进来;只有一次出整句的Model族够Fast(见 OnDeviceCatalog.CALL_FAMILIES),Whisper 这类通话None
        val recorder = hooks.recorder
        if (recorder != null && entry(packId(model)).family !in OnDeviceCatalog.CALL_FAMILIES) {
            return FailedSession(SpeechFailure.Unavailable(SpeechEngineSpec.Why.OnDeviceUnsupported))
        }
        prewarm(model)
        val transcribe = utterance(context, model, languageTag(context, language))
        // 转写的Up限由 utterance 自己按录音长短算,不套整段Up传那 30 秒(到点会被当成「连不Up」)
        return categorizedSession { ProviderSpeech(recorder ?: PcmRecorder(), transcribe, timeoutMs = Long.MAX_VALUE) }
    }

    /** 按DownTalk时就在BackgroundFrom加载Model,和录音同时进行;Error留到转写时再报。 */
    override fun prewarm(model: ResolvedVoiceModel) {
        val pack = runCatching { installed(entry(packId(model))) }.getOrNull() ?: return
        engines.prewarm(pack)
    }

    override fun utterance(context: Context, model: ResolvedVoiceModel, language: String?): UtteranceTranscribe {
        val packId = packId(model)
        return { wav ->
            // 每次现查:Files后来才DownOK也能直接用,删掉了就报「Needs download」
            val entry = entry(packId)
            val pack = installed(entry)
            try {
                val pcm = Wav.decode(wav)
                val code = OnDeviceLanguage.pick(language, entry.languages)
                // 等Model加载(有自己的Up限)不算在Speech input预算里
                val engine = engines.engine(pack)
                val budget = budgetMs(pcm.size)
                // 原生解码在 OnDeviceEngines 里单独跑,这里到点就能Back,不等它
                val text = withTimeoutOrNull(budget) { engine.transcribe(pcm, code) }
                    // 记成本机Error,不是网络超时:慢机器Up不该Show「连不Up」
                    ?: throw VoiceModelError.OnDeviceFailed("On-device recognition took longer than $budget ms")
                // the models write Uyghur in the Arabic script; the Latin interface (including system-following ug-Latn) gets Latin letters
                val shown = runCatching { AppLanguage.resolved(context) }.getOrNull()
                if (shouldTransliterateUyghur(code, shown)) UyghurSpeechText.toLatin(text) else text
            } catch (e: OnDeviceSttException) {
                throw mapped(e, entry)
            } catch (e: VoiceModelError) {
                throw e
            } catch (e: CancellationException) {
                // Calls方自己被Cancel就照常往外传;Calls方还在等,却拿到Cancel(比如加载被Cancel),算这一次本机Error,UseNext match
                currentCoroutineContext().ensureActive()
                throw VoiceModelError.OnDeviceFailed("On-device recognition was cancelled", e)
            } catch (e: Exception) {
                // Audio解不开", "选LanguageError等意外:也算本机Error,一定能UseNext match(否则会被当成协议错误停在这里)
                throw VoiceModelError.OnDeviceFailed("On-device recognition failed: ${e.message}", e)
            }
        }
    }

    /**
     * Files不在([OnDeviceSttException.Kind.Missing])只有Package这时真的没装才Speak「Needs download」;
     * Package还装着(Model被释放", "UseVersions时正在Speech input)就是这一次本机Error,UseNext match,不让User去Download again。
     */
    private fun mapped(error: OnDeviceSttException, entry: VoicePackEntry): VoiceModelError =
        if (error.kind == OnDeviceSttException.Kind.Missing && store.installedAny(entry) != null) {
            VoiceModelError.OnDeviceFailed(error.message ?: "On-device model was released", error)
        } else {
            VoiceModelError.from(error, entry.id)
        }

    private fun packId(model: ResolvedVoiceModel): String =
        model.sttBinding(protocol).endpoint.ifBlank { model.model.id }

    private fun entry(packId: String): VoicePackEntry {
        val packs = try {
            catalog()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 随 APK 的清单读不出来是打Package问题,算本机Unavailable,不当成网络错误
            throw VoiceModelError.OnDeviceFailed("Voice pack catalog is unavailable", e)
        }
        return packs.entry(packId) ?: throw VoiceModelError.PackMissing(packId)
    }

    private fun installed(entry: VoicePackEntry): InstalledVoicePack =
        store.installedAny(entry) ?: throw VoiceModelError.PackMissing(entry.id)
}

/** Whether recognition output for [code] is Arabic-script Uyghur while the effective interface language is Latin Uyghur. */
internal fun shouldTransliterateUyghur(code: String?, language: AppLanguage?): Boolean =
    code == "ug" && language == AppLanguage.UyghurLatin

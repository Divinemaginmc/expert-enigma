package com.wangzan101.vexia_zovex.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.withKeyRotationOnFailure
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.clientHeaders
import com.wangzan101.vexia_zovex.settings.keyRotation
import com.wangzan101.vexia_zovex.settings.providerKeys
import com.wangzan101.vexia_zovex.voice.model.SttProtocol
import com.wangzan101.vexia_zovex.voice.model.SttSelection
import com.wangzan101.vexia_zovex.voice.model.SttSelectionController
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import com.wangzan101.vexia_zovex.voice.model.adapters.SttHooks
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceAuto
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceCatalog
import kotlinx.coroutines.CancellationException

/** 界面(Input栏", "Floating capsule)拿Voice会话的地方;App 里是 [VoiceInput],界面TestUse成假的。 */
interface VoiceSource {
    fun spec(): SpeechEngineSpec
    fun start(language: String? = null): SpeechSession
}

/**
 * Voice input的入口:Conversations页Input框和Floating capsule只经这里拿会话。
 * 迁移前沿用旧Choose;迁移后由同一Directory解析显式Model,不再By providerorModel nameChoose实现。
 */
class VoiceInput(
    context: Context,
    private val settings: SpeechSettings,
    private val providers: ProviderStore,
    private val transcriber: (Provider) -> Transcriber = { p -> Transcriber(ProviderStore.modelHttp, providers.clientHeaders(p)) },
    private val voiceModels: VoiceModelEnvironment = VoiceModelEnvironment.get(context),
    private val systemCapability: () -> SystemCapability = {
        SystemSpeech.capability(context, settings.systemSilent.value)
    },
    private val systemCompatibility: () -> Boolean = { SystemSpeech.serviceCompatibility() },
    /** 「Automatic」在PhoneSpeech input不能Time taken退到哪个Installed的Voice packs(按Recognition language挑);None为 null。 */
    private val autoPack: (speechTag: String?) -> String? = { tag -> OnDeviceAuto.installedPack(voiceModels, tag) },
    /** 没指定Recognition language时用的Language:跟 App 界面Language。 */
    private val appSpeechTag: () -> String = { SystemSpeech.speechTag(AppLanguage.current(context)) },
) : VoiceSource {
    private val context = context.applicationContext

    /** 界面先问一Down能不能用", "用的是哪个(卡片顶Up那个Small标签)。 */
    override fun spec(): SpeechEngineSpec {
        if (!voiceModels.stt.migrated) return legacySpec()
        return try {
            migratedSpec(appSpeechTag)
        } catch (error: VoiceModelError) {
            SpeechEngineSpec.Unavailable(onDeviceWhy(error) ?: SpeechEngineSpec.Why.ProviderGone)
        }
    }

    /**
     * 本机Voice packs用不了时界面该Speak的原因:没装是「Needs download」(DownOK后None重New选),Device跑不了照实Speak;
     * 别的错误Back null,照原来的处理。
     */
    private fun onDeviceWhy(error: Throwable): SpeechEngineSpec.Why? = when {
        error is VoiceModelError.PackMissing -> SpeechEngineSpec.Why.VoicePackMissing
        error is VoiceModelError.Unsupported && error.protocol == SttProtocol.OnDevice.name ->
            SpeechEngineSpec.Why.OnDeviceUnsupported
        else -> null
    }

    private fun legacySpec(): SpeechEngineSpec =
        SpeechResolver.resolve(settings.choice.value, systemCapability(), providers.providers.value)

    /** [speechTag] 只在「Automatic」要挑Voice packs时才取(取界面Language要碰系统)。 */
    private fun migratedSpec(speechTag: () -> String?): SpeechEngineSpec {
        if (voiceModels.stt.catalog.state.value.error != null) {
            throw VoiceModelError.IncompleteConfig("Voice catalog is not readable")
        }
        return when (val selection = voiceModels.stt.current()) {
            SttSelection.Auto -> {
                val system = systemCapability()
                // 自带Speech input能Time taken不去看Voice packs:不让「Automatic」悄悄Use成离线Model
                val pack = if (system.usable) null else autoPack(speechTag())
                SpeechResolver.resolve(SpeechChoice.Auto, system, emptyList(), pack)
            }
            SttSelection.Off -> SpeechEngineSpec.Unavailable(SpeechEngineSpec.Why.Off)
            is SttSelection.Model -> if (selection.ref == SttSelectionController.SYSTEM_STT_REF) {
                SpeechResolver.resolve(SpeechChoice.System, systemCapability(), emptyList())
            } else {
                voiceModels.stt.spec(selection.ref)
            }
        }
    }

    /**
     * 开一次会话,按Down时调(要在主线程)。[language] 是Recognition language(BCP-47);null 跟 App 界面Language(Self-hosted流式Speech input不看它,用Server自己设的Language)。
     * None录音Permissions", "引擎用不了时,给出只发一个 Failed 的会话,界面按同一套处理。
     */
    override fun start(language: String?): SpeechSession =
        if (voiceModels.stt.migrated) startMigrated(language) else startLegacy(language)

    private fun startMigrated(language: String?): SpeechSession {
        val tag by lazy { language ?: appSpeechTag() }
        val spec = try {
            migratedSpec { tag }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            onDeviceWhy(error)?.let { return FailedSession(SpeechFailure.Unavailable(it)) }
            return FailedSession(SpeechFailure.Provider(VoiceModelError.from(error)))
        }
        if (spec is SpeechEngineSpec.Unavailable) return FailedSession(SpeechFailure.Unavailable(spec.why))
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return FailedSession(SpeechFailure.NoPermission)
        }
        val selection = voiceModels.stt.current()
        val ref = when (selection) {
            // Automatic退到Voice packs时用 spec 挑OK那个(同一个Recognition language挑的),否则是PhoneSpeech input
            SttSelection.Auto -> (spec as? SpeechEngineSpec.OnDevice)?.let { OnDeviceCatalog.ref(it.packId) }
                ?: SttSelectionController.SYSTEM_STT_REF
            SttSelection.Off -> return FailedSession(SpeechFailure.Unavailable(SpeechEngineSpec.Why.Off))
            is SttSelection.Model -> selection.ref
        }
        val hooks = if (ref == SttSelectionController.SYSTEM_STT_REF) {
            SttHooks(
                onNoResponse = settings::noteSystemSilent,
                onAnswered = settings::noteSystemAnswered,
                systemCapability = systemCapability(),
                rememberedService = settings.systemService,
                compatibility = systemCompatibility(),
                serviceWithoutMic = { named, onDevice -> SpeechServiceMic.missing(context, named, onDevice) },
            )
        } else {
            SttHooks()
        }
        return try {
            // AutomaticNone备援链:它自己在自带Speech input和Voice packs之间挑
            val backups = if (selection == SttSelection.Auto) emptyList() else voiceModels.stt.backupsFor(ref)
            voiceModels.stt.start(context, ref, tag, hooks, backups)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            FailedSession(SpeechFailure.Provider(VoiceModelError.from(error)))
        }
    }

    private fun startLegacy(language: String?): SpeechSession {
        val spec = legacySpec()
        if (spec is SpeechEngineSpec.Unavailable) return FailedSession(SpeechFailure.Unavailable(spec.why))
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return FailedSession(SpeechFailure.NoPermission)
        }
        val tag = language ?: SystemSpeech.speechTag(AppLanguage.current(context))
        return when (spec) {
            is SpeechEngineSpec.Doubao -> {
                val credentials = settings.doubaoCredentials()
                    ?: return FailedSession(SpeechFailure.Unavailable(SpeechEngineSpec.Why.DoubaoNotConfigured))
                DoubaoSpeech(PcmRecorder(streaming = true), { DoubaoTransport().connect(credentials, spec.resourceId) })
            }
            is SpeechEngineSpec.FunAsr -> LiveSpeech(PcmRecorder(streaming = true, unbounded = true), FunAsrProtocol(spec.language), { LiveAsrTransport().connect(spec.url) })
            is SpeechEngineSpec.Bailian -> {
                val key = settings.bailianKey(spec.region)
                    ?: return FailedSession(SpeechFailure.Unavailable(SpeechEngineSpec.Why.BailianNotConfigured))
                LiveSpeech(PcmRecorder(streaming = true, unbounded = true), BailianProtocol(spec.model, spec.language), {
                    LiveAsrTransport().connect(spec.region.endpoint(spec.workspace), mapOf("Authorization" to "Bearer $key"))
                })
            }
            is SpeechEngineSpec.System -> {
                val compatibility = SystemSpeech.serviceCompatibility()
                SystemSpeechSession(
                    context, spec.onDevice, tag,
                    onNoResponse = settings::noteSystemSilent, onAnswered = settings::noteSystemAnswered,
                    attempts = SystemSpeech.attempts(context, settings.systemService, compatibility),
                    compatibility = compatibility,
                    serviceWithoutMic = { named, onDevice -> SpeechServiceMic.missing(context, named, onDevice) },
                )
            }
            is SpeechEngineSpec.Provider -> {
                val iso = SystemSpeech.isoCode(tag)
                ProviderSpeech(PcmRecorder(), { wav ->
                    val provider = providers.provider(spec.provider.id)
                        ?: throw ModelError.BadResponse(tr(R.string.voice_unavailable_provider_gone))
                    // Providers存着多把 Key 时只发池里的一把,被拒(429/401/403)记账UseDown一把;
                    // 不能把逗号/Use行连起来的整串当成一把Send去
                    val pool = providers.keyRotation(provider.id)
                    withKeyRotationOnFailure(
                        pool?.nextKey ?: { providers.providerKeys(provider.id).firstOrNull() },
                        pool?.keyLedger,
                    ) { key ->
                        transcriber(provider).transcribe(provider, key, spec.model, spec.method, wav, iso)
                    }
                })
            }
            is SpeechEngineSpec.Unavailable -> FailedSession(SpeechFailure.Unavailable(spec.why))
            // Vendor and on-device recognition exist only in the catalog path; the legacy path never resolves to them.
            is SpeechEngineSpec.Vendor, is SpeechEngineSpec.OnDevice ->
                FailedSession(SpeechFailure.Unavailable(SpeechEngineSpec.Why.SystemGone))
        }
    }
}

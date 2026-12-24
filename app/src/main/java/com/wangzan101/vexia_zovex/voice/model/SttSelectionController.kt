package com.wangzan101.vexia_zovex.voice.model

import android.content.Context
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import com.wangzan101.vexia_zovex.voice.SpeechEngineSpec
import com.wangzan101.vexia_zovex.voice.SpeechSession
import com.wangzan101.vexia_zovex.voice.PcmRecorder
import com.wangzan101.vexia_zovex.voice.ProviderSpeech
import com.wangzan101.vexia_zovex.voice.model.adapters.SttHooks
import com.wangzan101.vexia_zovex.voice.model.adapters.UtteranceTranscribe
import com.wangzan101.vexia_zovex.voice.model.adapters.categorizedSession
import kotlinx.coroutines.withTimeoutOrNull
import com.wangzan101.vexia_zovex.core.model.ModelError
import java.net.SocketTimeoutException

/** Reads and writes only STT selection; resolution and protocol work happen when recognition is actually used. */
class SttSelectionController(private val environment: VoiceModelEnvironment) {
    internal val catalog: VoiceCatalogStore get() = environment.catalog
    internal val accounts: VoiceAccountResolver get() = environment.accountResolver
    val migrated: Boolean get() = environment.catalog.state.value.legacyMigrationComplete

    fun current(): SttSelection = environment.catalog.state.value.selections.stt

    fun select(choice: SpeechChoice) {
        val selection = when (choice) {
            SpeechChoice.Auto -> SttSelection.Auto
            SpeechChoice.Off -> SttSelection.Off
            SpeechChoice.System -> SttSelection.Model(SYSTEM_STT_REF)
            else -> throw IllegalArgumentException("Select a catalog model ref for this STT choice")
        }
        environment.catalog.setSttSelection(selection)
    }

    fun select(ref: VoiceModelRef) {
        environment.catalog.setSttSelection(SttSelection.Model(ref))
    }

    fun requireModel(ref: VoiceModelRef): ResolvedVoiceModel {
        if (ref == SYSTEM_STT_REF) {
            return environment.accountResolver.resolve(SYSTEM_STT_SERVICE, SYSTEM_STT_MODEL)
        }
        val snapshot = environment.catalog.state.value
        if (snapshot.error != null) throw VoiceModelError.IncompleteConfig("Voice catalog is not readable")
        if (ref.capability != VoiceCapability.STT) throw VoiceModelError.Unsupported(VoiceCapability.STT)
        val model = snapshot.models.firstOrNull { it.serviceId == ref.serviceId && it.id == ref.modelId }
            ?: throw VoiceModelError.IncompleteConfig("Selected STT model is not registered")
        if (model.stt == null) throw VoiceModelError.Unsupported(VoiceCapability.STT)
        val service = snapshot.services.firstOrNull { it.id == model.serviceId }
            ?: throw VoiceModelError.IncompleteConfig("Selected STT service is not registered")
        return environment.accountResolver.resolve(service, model)
    }

    fun spec(ref: VoiceModelRef): SpeechEngineSpec = spec(requireModel(ref))

    internal fun spec(model: ResolvedVoiceModel): SpeechEngineSpec = environment.registry.stt(model).spec(model)

    /**
     * 开一次Speech input。[backups] 是这一次的备援链(运行时由Calls方传 [backupsFor],Preview/Test不传,只试选Medium的那个)。
     * 链头是整段Up传Speech input", "且有备援or借用的ConversationsAccount有多把密钥时,松手后的这段录音按链和密钥池依次转写
     * ([transcribeChain]);其余照旧交给协议自己的会话。
     */
    fun start(
        context: Context,
        ref: VoiceModelRef,
        language: String?,
        hooks: SttHooks,
        backups: List<VoiceModelRef> = emptyList(),
    ): SpeechSession {
        val model = requireModel(ref)
        val adapter = environment.registry.stt(model)
        val chained = VoiceFallbacks.eligible(model.model, VoiceCapability.STT) &&
            (backups.isNotEmpty() || environment.accountResolver.pooled(model))
        if (!chained) return adapter.start(context, model, spokenLanguage(model, language), hooks)
        adapter.spec(model)
        // 链头是本机Voice packs时,按Down就From加载Model(备援链不经它自己的 start)
        adapter.prewarm(model)
        val candidates = listOf(ref) + backups.filter { it != ref }.take(VoiceFallbacks.MAX)
        // 通话(Sound从外面送进来)里本机Voice packs后面还有别的Model时,本机一句最多等 [CALL_ON_DEVICE_BUDGET_MS],
        // 到点UseNext match,不让Phone那头干等;Voice input照旧按录音长短限时
        val onDeviceBudgetMs = if (hooks.recorder != null && candidates.size > 1) CALL_ON_DEVICE_BUDGET_MS else null
        val transcribe = transcribeChain(context, candidates, language, first = model, onDeviceBudgetMs = onDeviceBudgetMs)
        // 链Up有本机Voice packs时不设总Up限:它按录音长短自己限时,慢机器Up可能超过 30 秒;Cloud端的每个仍各自限时
        val timeoutMs = if (candidates.any { isOnDevice(it) }) Long.MAX_VALUE
        else ProviderSpeech.TRANSCRIBE_TIMEOUT_MS * candidates.size
        return categorizedSession {
            ProviderSpeech(hooks.recorder ?: PcmRecorder(), transcribe, timeoutMs = timeoutMs)
        }
    }

    /**
     * 同一段录音按 [candidates] 依次转写:每个Model走自己Account的密钥池([VoiceAccountResolver.withPooledKey]),
     * Error了由 [VoiceFailover] 决定Use不UseNext match。每个Model最多等 [ProviderSpeech.TRANSCRIBE_TIMEOUT_MS],
     * 超时当这个Model连不Up,UseNext match。本机Voice packs不套这个Up限:它自己按录音长短限时,超时记成本机Error,
     * 不是网络错误。只收整段Up传Speech input的Model,别的Skipped。
     */
    internal fun transcribeChain(
        context: Context,
        candidates: List<VoiceModelRef>,
        language: String?,
        first: ResolvedVoiceModel? = null,
        attemptTimeoutMs: Long = ProviderSpeech.TRANSCRIBE_TIMEOUT_MS,
        /** 本机Voice packs这一次的Up限;null 按它自己按录音长短算的。 */
        onDeviceBudgetMs: Long? = null,
    ): UtteranceTranscribe = { wav ->
        VoiceFailover.run(
            candidates,
            resolve = { candidate ->
                val resolved = if (candidate == candidates.first() && first != null) first else requireModel(candidate)
                if (!VoiceFallbacks.eligible(resolved.model, VoiceCapability.STT)) {
                    throw VoiceModelError.Unsupported(VoiceCapability.STT, resolved.model.stt?.protocol?.name)
                }
                resolved
            },
        ) { resolved, _ ->
            environment.accountResolver.withPooledKey(resolved) { keyed ->
                val transcribe = environment.registry.stt(keyed).utterance(context, keyed, spokenLanguage(keyed, language))
                    ?: throw VoiceModelError.Unsupported(VoiceCapability.STT, keyed.model.stt?.protocol?.name)
                if (keyed.model.stt?.protocol == SttProtocol.OnDevice) {
                    if (onDeviceBudgetMs == null) transcribe(wav)
                    else withTimeoutOrNull(onDeviceBudgetMs) { transcribe(wav) }
                        // 记成本机Error(不是网络错误),Use链Up的Next match
                        ?: throw VoiceModelError.OnDeviceFailed("On-device recognition took longer than $onDeviceBudgetMs ms in a call")
                } else {
                    withTimeoutOrNull(attemptTimeoutMs) { transcribe(wav) }
                        // 和网络超时同一种错误:界面照「连不Up」处理,Use不UseNext match也按网络错误判断
                        ?: throw ModelError.Network(SocketTimeoutException("transcription timed out"))
                }
            }
        }
    }

    /** 提前准备 [ref](本机Voice packs在Background加载Model),None准备的什么也不做;Error留到Speech input时再报。 */
    fun prewarm(ref: VoiceModelRef) {
        val model = runCatching { requireModel(ref) }.getOrNull() ?: return
        runCatching { environment.registry.stt(model).prewarm(model) }
    }

    private fun isOnDevice(ref: VoiceModelRef): Boolean =
        environment.catalog.state.value.models.firstOrNull { it.serviceId == ref.serviceId && it.id == ref.modelId }
            ?.stt?.protocol == SttProtocol.OnDevice

    /** 这次Speech input交给Server的Language。 */
    private fun spokenLanguage(model: ResolvedVoiceModel, language: String?): String? {
        val binding = model.model.stt ?: throw VoiceModelError.Unsupported(VoiceCapability.STT)
        return when (binding.protocol) {
            // Language是这个Server自己的Settings(接入时在表单里选),不跟界面Language走;空 = Automatic,往Down传空串就是不指定
            in SERVICE_LANGUAGE_PROTOCOLS -> binding.language
            // None yet选Language的地方:设过的(旧Settings迁移来的)用设的,没设的跟Calls方给的Language
            in EXPLICIT_ASR_LANGUAGE_PROTOCOLS -> binding.language.ifBlank { null } ?: language
            else -> language
        }
    }

    /**
     * [ref] 的备援链:它是Voice input选Medium的那个Model时是 [VoiceSelections.sttFallbacks],否则(比如 AI calls自己选的Listen写Model)None。
     * 链头不是整段Up传Speech input的,也None。
     */
    fun backupsFor(ref: VoiceModelRef): List<VoiceModelRef> {
        val snapshot = environment.catalog.state.value
        val selections = snapshot.selections
        if ((selections.stt as? SttSelection.Model)?.ref != ref) return emptyList()
        val head = snapshot.models.firstOrNull { it.serviceId == ref.serviceId && it.id == ref.modelId } ?: return emptyList()
        if (!VoiceFallbacks.eligible(head, VoiceCapability.STT)) return emptyList()
        return selections.sttFallbacks
    }

    /** Only batch protocols can transcribe an existing file; system and streaming selections return null. */
    fun batchModel(): ResolvedVoiceModel? {
        if (!migrated) return null
        val ref = (current() as? SttSelection.Model)?.ref ?: return null
        val model = requireModel(ref)
        return model.takeIf { it.model.stt?.protocol in BATCH_PROTOCOLS }
    }

    companion object {
        /** 通话里本机Voice packs一句话最多等多久:Phone频宽的一句实测解码 0.06–0.25 秒,超了多半是卡住or机器太慢,Change走备援。 */
        const val CALL_ON_DEVICE_BUDGET_MS = 2_500L
        val SYSTEM_STT_REF = VoiceModelRef("android-system", "system-stt", VoiceCapability.STT)
        val SYSTEM_STT_SERVICE = VoiceService("android-system", "Android", VoiceAccount.None)
        val SYSTEM_STT_MODEL = VoiceModel(
            serviceId = "android-system",
            id = "system-stt",
            displayName = "Android system speech recognition",
            stt = SttBinding(SttProtocol.AndroidSystem),
        )

        private val BATCH_PROTOCOLS = setOf(
            SttProtocol.AudioTranscriptions,
            SttProtocol.ChatInputAudio,
            SttProtocol.GeminiInline,
        )
        /** The service's own language setting decides, blank meaning automatic; the app language is never used. */
        private val SERVICE_LANGUAGE_PROTOCOLS = setOf(SttProtocol.FunAsrStreaming)

        /** A language set on the binding wins; blank follows the caller's language. */
        private val EXPLICIT_ASR_LANGUAGE_PROTOCOLS = setOf(SttProtocol.BailianStreaming)
    }
}

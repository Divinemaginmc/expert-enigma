package com.wangzan101.vexia_zovex.voice.cascade

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.frontdesk.DeskBackground
import com.wangzan101.vexia_zovex.core.frontdesk.LlmBrain
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.StreamingTtsModel
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.model.TtsAudioPart
import com.wangzan101.vexia_zovex.core.model.TtsCapabilities
import com.wangzan101.vexia_zovex.core.model.TtsRequest
import com.wangzan101.vexia_zovex.core.model.usage.ConversationMeter
import com.wangzan101.vexia_zovex.frontdesk.deskModel
import com.wangzan101.vexia_zovex.frontdesk.phoneEffortCap
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.VoiceSettings
import com.wangzan101.vexia_zovex.settings.modelFor
import com.wangzan101.vexia_zovex.core.model.Pcm16
import com.wangzan101.vexia_zovex.voice.model.CallEngine
import com.wangzan101.vexia_zovex.voice.model.SttSelection
import com.wangzan101.vexia_zovex.voice.model.SttSelectionController
import com.wangzan101.vexia_zovex.voice.model.VoiceErrorCategory
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import com.wangzan101.vexia_zovex.voice.model.VoiceSelections
import com.wangzan101.vexia_zovex.voice.model.adapters.SttHooks
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Which call is asking: the in-app voice call or an AI phone call (which may have its own models). */
enum class CallUse { InApp, Phone }

/** Why a standard call cannot start; each one has a settings page that fixes it. */
enum class StandardBlocker { NoListenModel, ListenNotConfigured, NoSpeakModel, SpeakNotConfigured, NoThinkModel }

/**
 * Builds standard (listen → think → speak) calls from the voice selections. Device speech recognition cannot hear
 * a call's audio, so listening always uses a service model.
 */
class CascadeEngine(private val context: Context, private val environment: VoiceModelEnvironment = VoiceModelEnvironment.get(context)) {
    private val selections: VoiceSelections get() = environment.catalog.state.value.selections

    fun engine(use: CallUse): CallEngine = when (use) {
        CallUse.InApp -> selections.resolvedEngine
        CallUse.Phone -> selections.resolvedCallEngine
    }

    /**
     * 通话Listen写用哪个Model。PhoneSpeech inputListen不到通话的Sound;本机Voice packs只用一次出整句的([OnDeviceCatalog.callCapable]),
     * Whisper 这类逐字Generate的太慢(5 秒Voice要 4 秒LeftRight),只有它们时得到 [StandardBlocker.NoListenModel]。
     */
    fun listenRef(use: CallUse): VoiceModelRef? {
        val shared = (selections.stt as? SttSelection.Model)?.ref
            ?.takeIf { it != SttSelectionController.SYSTEM_STT_REF && listenableInCall(it) }
        return when (use) {
            CallUse.InApp -> shared
            CallUse.Phone -> when (val own = selections.callStt) {
                null -> shared
                // AI calls自己选的是通话用不了的Voice packs:照实SpeakNoneReady的,不悄悄SwitchVoice input那一个
                else -> own.takeIf(::listenableInCall)
            }
        }
    }

    private fun listenableInCall(ref: VoiceModelRef) = !OnDeviceCatalog.isOnDevice(ref) || OnDeviceCatalog.callCapable(ref)

    /**
     * 通话Listen写的备援链:照Voice input那条链,通话用不了的Voice packs不进链。链头是本机Voice packs时,Voice input选的Cloud端Model接在后面,
     * 本机Couldn\'t load", "一句超时(见 [SttSelectionController.CALL_ON_DEVICE_BUDGET_MS])orPackage被删了,这句Change走Cloud端,Phone不断。
     */
    private fun listenBackups(listen: VoiceModelRef): List<VoiceModelRef> {
        val chain = environment.stt.backupsFor(listen).filter(::listenableInCall)
        if (!OnDeviceCatalog.isOnDevice(listen)) return chain
        val cloud = (selections.stt as? SttSelection.Model)?.ref
            ?.takeIf { it != listen && it != SttSelectionController.SYSTEM_STT_REF && !OnDeviceCatalog.isOnDevice(it) && configured(it) }
        return (chain + listOfNotNull(cloud)).distinct()
    }

    fun speakRef(use: CallUse): VoiceModelRef? = when (use) {
        CallUse.InApp -> selections.tts
        CallUse.Phone -> selections.callTts ?: selections.tts
    }

    /** The phone's own voice when calls have their own speak model, else the voice chosen for reading aloud. */
    private fun voice(use: CallUse): String? =
        selections.callTtsVoice.takeIf { use == CallUse.Phone && selections.callTts != null && it.isNotBlank() }
            ?: VoiceSettings.get(context).state.value.voice.takeIf { it.isNotBlank() && !(use == CallUse.Phone && selections.callTts != null) }

    /** 和前台用同一个思考Model(见 [deskModel])。 */
    private fun thinkModel(): ChatModel? = deskModel(context)

    /**
     * 「嘴Up答应了却没开工」的检查(见 [LlmBrain])用的Light model,和Chat页的前台一样:一次性的Calls,自带这个Roles的备援链和Retry
     * (见 [modelFor])。没配Light model时为 null,[standardBrain] 用思考Model自己。
     */
    private fun judgeModel(): ChatModel? = ProviderStore.get(context).modelFor(ModelRole.Light)

    /**
     * Standard通话的前台。[judge] 判断思考Model是不是只答应了开工却没派任务;null 时用思考Model自己(没配Light model)。
     * 派不了活的那一套Tools(AI calls)不做这个检查,由 [LlmBrain] 看Tools决定。
     */
    internal fun standardBrain(
        think: ChatModel,
        system: String,
        tools: List<ToolSpec>,
        background: DeskBackground?,
        judge: ChatModel?,
        recordRequest: Boolean,
    ): LlmBrain = LlmBrain(think, system, tools, background = background, log = { VexiaZovexLog.w(TAG, it) }, recordRequest = recordRequest,
        judge = judge ?: think)

    /** The first thing missing, or null when a standard call can start. Reads no secrets. */
    fun blocker(use: CallUse): StandardBlocker? {
        val listen = listenRef(use) ?: return StandardBlocker.NoListenModel
        if (!configured(listen)) return StandardBlocker.ListenNotConfigured
        val speak = speakRef(use) ?: return StandardBlocker.NoSpeakModel
        if (!configured(speak)) return StandardBlocker.SpeakNotConfigured
        if (thinkModel() == null) return StandardBlocker.NoThinkModel
        return null
    }

    private fun configured(ref: VoiceModelRef): Boolean = runCatching {
        val snapshot = environment.catalog.state.value
        val service = snapshot.services.firstOrNull { it.id == ref.serviceId } ?: return false
        snapshot.models.any { it.serviceId == ref.serviceId && it.id == ref.modelId } &&
            environment.accountResolver.credentialsConfigured(service)
    }.getOrDefault(false)

    /**
     * Opens a standard call. [instructions] are the call's own rules (phone policy, or the in-app voice rules);
     * [tools] are offered to the thinking model and surface as function calls. Throws [VoiceModelError] when
     * something is missing. [prior] seeds the thinking model's history with the conversation so far (only when the
     * brain has none yet); [background] is fetched before every model call (the front desk's task board and memory).
     */
    fun open(
        use: CallUse,
        instructions: String,
        tools: List<ToolSpec>,
        language: String?,
        prior: List<Turn> = emptyList(),
        background: DeskBackground? = null,
        meter: ConversationMeter? = null,
        /** 外拨人设Phone的选句(见 [TurnPlanner]);由Calls方关。 */
        planner: TurnPlanner? = null,
        /** ModelReply以这些记号开头时整句不Speak(人设的专注规则)。 */
        ignoreMarks: List<String> = emptyList(),
    ): CascadeVoiceSession {
        blocker(use)?.let { throw VoiceModelError.IncompleteConfig("Standard call is not ready: $it") }
        val listen = listenRef(use)!!
        val speakRef = speakRef(use)!!
        // AI callsOther party在线Up等着:思考档位压到 low(沿用「Call mode › Think」选的Model,见 phoneEffortCap)
        val think = (if (use == CallUse.Phone) deskModel(context, effortCap = phoneEffortCap) else thinkModel())
            ?: throw VoiceModelError.IncompleteConfig("No chat model")
        // 选的就是Read aloud/Voice input那一个时带Up它的备援链(见 backupsFor),AI calls自己另选的Don’t send
        val tts = environment.tts.createSpeaker(context, speakRef, TtsCapabilities())
        val listenBackups = listenBackups(listen)
        // 本机Voice packsNow就在Background加载Model(约 2 秒),不压在Other party第一句话Up
        environment.stt.prewarm(listen)
        val voice = voice(use)
        val speed = VoiceSettings.get(context).state.value.speed.takeIf { it > 0f && it != 1f }
        // 口语Speak明只放一次:前台的口语Notes词自己已经带着。
        val system = if (instructions.startsWith(LlmBrain.SPOKEN_STYLE)) instructions else LlmBrain.SPOKEN_STYLE + "\n\n" + instructions
        val brain = standardBrain(think, system, tools, background, judgeModel(), recordRequest = use == CallUse.InApp)
        brain.seed(prior)
        val s = selections
        return CascadeVoiceSession(
            brain = brain,
            listen = { feed -> environment.stt.start(context, listen, language, SttHooks(recorder = feed), listenBackups) },
            speak = { text ->
                val response = tts.synthesize(TtsRequest(text, voice = voice, speed = speed, format = "wav"))
                val wav = Pcm16.parseWav(response.bytes)
                    ?: throw VoiceModelError.Protocol(VoiceErrorCategory.UNSUPPORTED, "Speech is not WAV audio")
                CascadeVoiceSession.PcmAudioOut(Pcm16.toBytes(wav.samples), wav.sampleRate)
            },
            // Phone里边合成边播(Read aloudServerSupported流式 PCM", "Speed是Default时),第一块Sound一到就FromSpeak
            speakStream = if (use == CallUse.Phone) streamSpeaker(speakRef, voice, speed) else null,
            // Settings里的Mute时长是给 App 里Voice call的;PhoneOther partySpeak完 0.7 秒就算一句,User设得Shorter时照User的
            silenceMs = (if (use == CallUse.Phone) minOf(s.silenceMs, PHONE_SILENCE_MS) else s.silenceMs)
                .coerceIn(VoiceSelections.MIN_SILENCE_MS, VoiceSelections.MAX_SILENCE_MS),
            bargeIn = s.bargeIn,
            // 运营商Phone会把 Vexia Zovex 自己的Sound晚一点传回来:真正播完(Play端回报进度)后这段Time内的Sound仍按 Vexia Zovex 在Speak判断,
            // 再过 [PHONE_STRICT_TAIL_MS] 只认更响", "更长的Sound(开口门槛放Low后,迟到的回声更容易被当成Other party开口)
            echoTailMs = if (use == CallUse.Phone) PHONE_ECHO_TAIL_MS else 0L,
            strictTailMs = if (use == CallUse.Phone) PHONE_STRICT_TAIL_MS else 0L,
            listenLevels = if (use == CallUse.Phone) PHONE_LEVELS else null,
            meter = meter,
            planner = planner,
            ignoreMarks = ignoreMarks,
        )
    }

    /**
     * 能边合成边出声的Read aloud(Server回 PCM 分块,见 [StreamingTtsModel]);Not supported流式", "orSpeed不是Default时为 null,照旧整句合成。
     * 流式请求被拒时 [StreamingTtsModel.streamAudio] 自己退回整句合成,交一份完整Audio。
     */
    private fun streamSpeaker(ref: VoiceModelRef, voice: String?, speed: Float?): ((String) -> Flow<CascadeVoiceSession.PcmAudioOut>)? {
        if (speed != null) return null
        val tts = runCatching { environment.tts.createSpeaker(context, ref, TtsCapabilities(formats = setOf("wav", "mp3", "pcm"))) }
            .getOrNull() as? StreamingTtsModel ?: return null
        return { text ->
            flow {
                tts.streamAudio(TtsRequest(text, voice = voice, format = "wav")).collect { part ->
                    when (part) {
                        is TtsAudioPart.Pcm -> emit(CascadeVoiceSession.PcmAudioOut(Pcm16.toBytes(Pcm16.downmix(Pcm16.toSamples(part.bytes), part.channels)), part.sampleRate))
                        is TtsAudioPart.Complete -> {
                            val wav = Pcm16.parseWav(part.response.bytes)
                                ?: throw VoiceModelError.Protocol(VoiceErrorCategory.UNSUPPORTED, "Speech is not WAV audio")
                            emit(CascadeVoiceSession.PcmAudioOut(Pcm16.toBytes(wav.samples), wav.sampleRate))
                        }
                    }
                }
            }
        }
    }

    internal companion object {
        const val TAG = "VexiaZovexCascade"
        /**
         * 线路回声晚到的量。Play进度到的是本机Play轨,Sound还要经基带编码", "网络到Other party(Other party话机or网络里的二四线转Use处反射)再回来:
         * 移动网络单程口到耳延迟常在 150–250ms(ITU-T G.114 建议单程不超过 150ms),往返 300–500ms,
         * 再加Down行录音缓冲和进度回报的Interval(约 100ms),取 600ms。Other party在 Vexia Zovex Speak完 600ms 后开口不受影响。
         */
        const val PHONE_ECHO_TAIL_MS = 600L
        /**
         * PhoneDown行录音(VOICE_DOWNLINK / 重定向)比PhoneMicrophoneSmall得多,实测Other partyTalk常在 0.004–0.02,Default 0.012 会漏掉Small声的Other party。
         * Down行是线路Up的数字信号,None房间里的环境噪声;线路底噪High时自适应底噪(floor × 倍数)照旧抬High门槛。保持门槛 / 维持比例与Default一致。
         */
        /**
         * PhoneDown行录音(VOICE_DOWNLINK / 重定向)比PhoneMicrophoneSmall得多:线路底噪约 3e-5,Other party轻声Talk只有 0.0015 UpDown,
         * 0.004 的开口门槛会把轻声的后半句整句漏掉。开口 0.0008(仍是底噪的 25 倍以Up)", "保持 0.00056;
         * Other party那头的电视", "马路声由相对门限挡住:TalkMediumLow于这句话自己音量的 5% 算Mute,不会把一句话一直拖着。
         * 底噪Down限放到 2e-5,自适应底噪才跟得Up线路的真实底噪。单测 UtterancePhoneLevelsTest 按实测电平Verify。
         */
        val PHONE_LEVELS = UtteranceDetector.Levels(start = 0.0008f, keep = 0.00056f, relativeKeep = 0.05f, minFloor = 0.00002f)
        /** Phone断句:Other partySpeak完这么久就算一句。 */
        const val PHONE_SILENCE_MS = 700
        /** 回声尾巴之后再这么久,只认更响", "更长的Sound(UtteranceDetector 的 strict 门槛)。 */
        const val PHONE_STRICT_TAIL_MS = 1_500L
    }
}

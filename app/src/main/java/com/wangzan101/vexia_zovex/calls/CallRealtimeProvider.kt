package com.wangzan101.vexia_zovex.calls

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

interface CallRealtimeSession : AutoCloseable {
    val events: Flow<VolcRealtimeEvent>
    val playbackTruncation: CallPlaybackTruncation? get() = null
    val inputSampleRate: Int get() = VolcRealtimeClient.INPUT_SAMPLE_RATE
    val outputSampleRate: Int get() = VolcRealtimeClient.OUTPUT_SAMPLE_RATE
    /** 待播AudioUp限;按RealtimeGenerate的协议 20 秒够用,比RealtimeFast的(OpenAI)要放宽。 */
    val playbackBufferBytes: Int get() = CallPlaybackQueue.MAX_PENDING_BYTES
    val inputChunkBytes: Int get() = VolcRealtimeClient.INPUT_CHUNK_BYTES
    fun sendPcm16(bytes: ByteArray, byteCount: Int = bytes.size): Boolean
    fun sendGreeting(text: String): Boolean
    fun setMuted(muted: Boolean): Boolean
    fun sendToolResult(callId: String, result: JsonObject): Boolean = false
    /** True when the provider has explicitly cancelled this call and a result must be dropped. */
    fun isToolCallCancelled(callId: String): Boolean = false
    /**
     * Background任务来了Messages:等手Up这句Speak完", "User也没在Talk时再Speak,不打断;Speak不了Back false(Calls方Change走别的路)。
     * 收Down的MessagesLast一定回一次 [ended]:Speak完了为 true;被插话打断", "or没轮到Speak通话就断了为 false。
     */
    fun sendNotice(text: String, ended: (spoken: Boolean) -> Unit = {}): Boolean = false
    /**
     * 交给Model的一条Notes(不是Other partySpeak的话,也不原样念):Model读了以后用自己的话接着Speak。Queue", "[ended] 的约定同 [sendNotice]。
     * 协议None能让Model接着回话的TextInput时Back false,Calls方Change走别的路。
     */
    fun sendCue(text: String, ended: (spoken: Boolean) -> Unit = {}): Boolean = false

    /** 只给Model当背景的一条Notes:加进Context,不让它为此开口;协议None这种Input时Back false。 */
    fun sendContext(text: String): Boolean = false

    /** 会话要不要Play端回报真实Play进度([playbackPending]);按RealtimeGenerate", "不自己估Play进度的协议不要。 */
    val tracksPlayback: Boolean get() = false

    /** Play端回报:Recent一次Clear之后送出的Sound,还有 [ms] 毫秒没真正播出去(排在桥接队列", "管道orPlay轨里)。 */
    fun playbackPending(ms: Long) {}

    /** 接Down来要Speak的这句话可以先准备(先合成OK,Speak的时候不再等);协议自己GenerateSound的什么也不做。 */
    fun prepareSpeech(text: String) {}

    /** UserTypeSpeak的话,当成一句话来回;Not supportedBack false。 */
    fun sendUserText(text: String): Boolean = false
    override fun close()
}

interface CallRealtimeProvider {
    /** Local validation only: invalid config must fail before an outgoing carrier call is placed. */
    fun validate(profile: CallVoiceProfile, systemPrompt: String, enablePhoneDtmf: Boolean = false) {}

    suspend fun connect(
        profile: CallVoiceProfile,
        credentials: VolcRealtimeCredentials,
        systemPrompt: String,
        enablePhoneDtmf: Boolean = false,
        /** PhoneToolsSpeak明用的Language,跟 [systemPrompt] 同一种;null 按Chinese。 */
        languageTag: String? = null,
    ): CallRealtimeSession
}

class ProfileRealtimeProvider : CallRealtimeProvider {
    private fun config(profile: CallVoiceProfile, systemPrompt: String, enablePhoneDtmf: Boolean, languageTag: String? = null): VolcRealtimeConfig {
        return VolcRealtimeConfig(systemPrompt = systemPrompt, speaker = profile.speaker, model = profile.model, enablePhoneDtmf = enablePhoneDtmf, protocol = profile.protocol, languageTag = languageTag)
    }

    override fun validate(profile: CallVoiceProfile, systemPrompt: String, enablePhoneDtmf: Boolean) {
        config(profile, systemPrompt, enablePhoneDtmf)
    }

    override suspend fun connect(
        profile: CallVoiceProfile,
        credentials: VolcRealtimeCredentials,
        systemPrompt: String,
        enablePhoneDtmf: Boolean,
        languageTag: String?,
    ): CallRealtimeSession {
        return VolcRealtimeClient(endpoint = profile.endpoint).connect(credentials, config(profile, systemPrompt, enablePhoneDtmf, languageTag))
    }
}

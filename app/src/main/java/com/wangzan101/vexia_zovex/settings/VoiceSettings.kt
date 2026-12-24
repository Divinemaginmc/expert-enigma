package com.wangzan101.vexia_zovex.settings

import android.content.Context
import android.content.SharedPreferences
import com.wangzan101.vexia_zovex.core.model.TtsCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** SoundServer的API type形态。存Name，只能往后加", "不能Rename chator删。 */
enum class TtsProtocol(val wire: String) {
    /** OpenAI Speech:POST /audio/speech。 */
    OpenAiSpeech("openai-speech"),

    /** Gemini TTS:generateContent + responseModalities AUDIO。 */
    GeminiTts("gemini-tts"),

    /** Built in Android system speech synthesis;只用于DirectoryCapabilitiesNotes,旧版Choose从不落成它。 */
    AndroidSystem("android-system");

    companion object {
        fun of(wire: String?): TtsProtocol? = entries.firstOrNull { it.wire == wire }
    }
}

internal fun normalizeVoiceSpeed(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0.25f, 4f) else 1f

/** User选的Sound", "Model和API type；Key 仍由 [ProviderStore] By providerSave。 */
data class VoiceChoice(
    val providerId: String,
    val model: String,
    val protocol: TtsProtocol,
    val voice: String = " ",
    val speed: Float = 1.0f,
)

/**
 * SoundSettings。DefaultAllowRead aloud（User点按钮才会合成），但不AutomaticRead aloud", "不给 speak Tools：
 * [enabled] 是总开关；[autoRead] Open后Done的AnswerAutomatic读；[speakTool] Open后Model可以主动Speak一句。
 * Read aloud不限字数（按句子分段读完），能流式的ModelAutomatic流式；Generate的AudioUser叫存就存，不另设开关。
 */
data class VoiceSettingsState(
    val enabled: Boolean = true,
    val choice: VoiceChoice? = null,
    /** 迁移后的Voice/SpeedUsePreferences;ModelChoose在Directory里,这里只留UsePreferences。 */
    val voice: String = " ",
    val speed: Float = 1.0f,
    val autoRead: Boolean = false,
    val speakTool: Boolean = false,
)

class VoiceSettings(private val prefs: SharedPreferences) {
    interface Owner {
        val voiceSettings: VoiceSettings
    }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<VoiceSettingsState> = _state.asStateFlow()

    /** Usage preferences remain in this store; migration reads but never rewrites them. */
    internal fun legacySnapshot(): VoiceSettingsState = state.value

    /** 旧版在Sound页直接填写Model。首次升级时保留这个Choose及其Voice和协议;Choose经统一Directory迁移,这里不再按Mark过滤。 */
    internal fun reconcileTtsChoice(store: ProviderStore) {
        val choice = state.value.choice
        if (!prefs.getBoolean(KEY_TTS_ROLE_MIGRATED, false)) {
            if (choice != null && store.provider(choice.providerId) != null) {
                val model = choice.model.trim()
                if (model != choice.model) setChoice(choice.copy(model = model))
            }
            prefs.edit().putBoolean(KEY_TTS_ROLE_MIGRATED, true).apply()
        }
    }

    fun setEnabled(on: Boolean) = update { copy(enabled = on) }

    fun setChoice(choice: VoiceChoice?) = update {
        val normalized = choice?.copy(speed = normalizeVoiceSpeed(choice.speed))
        copy(
            choice = normalized,
            voice = normalized?.voice.orEmpty(),
            speed = normalized?.speed ?: 1f,
        )
    }

    fun setVoice(voice: String) = update { copy(voice = voice, choice = choice?.copy(voice = voice)) }

    fun setSpeed(speed: Float) = update {
        val normalized = normalizeVoiceSpeed(speed)
        copy(speed = normalized, choice = choice?.copy(speed = normalized))
    }

    fun setAutoRead(on: Boolean) = update { copy(autoRead = on) }

    fun setSpeakTool(on: Boolean) = update { copy(speakTool = on) }

    /** 按Current协议给的Capabilities。Voice不限制（由Providers校验）；OpenAI Supported多种容器，Gemini 这里统一回到 WAV。 */
    fun capabilities(): TtsCapabilities? {
        val choice = _state.value.choice ?: return null
        return capabilities(choice.protocol)
    }

    /** 迁移后按DirectoryModel的协议给Capabilities;单次请求的字数用DefaultUp限(Read aloud按句子分段,每段都在Up限以内)。 */
    fun capabilities(protocol: TtsProtocol): TtsCapabilities = when (protocol) {
        TtsProtocol.OpenAiSpeech -> TtsCapabilities(
            voices = null,
            formats = setOf("wav", "mp3", "opus", "aac", "flac", "pcm"),
        )
        TtsProtocol.GeminiTts -> TtsCapabilities(
            voices = null,
            formats = setOf("wav"),
        )
        TtsProtocol.AndroidSystem -> TtsCapabilities(
            voices = null,
            formats = setOf("wav"),
        )
    }

    private fun update(block: VoiceSettingsState.() -> VoiceSettingsState) {
        val next = _state.value.block()
        prefs.edit().putString(KEY, encode(next).toString()).apply()
        _state.value = next
    }

    private fun read(): VoiceSettingsState {
        val raw = prefs.getString(KEY, null) ?: return VoiceSettingsState()
        return runCatching { decode(Json.parseToJsonElement(raw).jsonObject) }.getOrNull() ?: VoiceSettingsState()
    }

    private fun encode(state: VoiceSettingsState): JsonObject = buildJsonObject {
        put("enabled", state.enabled)
        put("autoRead", state.autoRead)
        put("speakTool", state.speakTool)
        put("voice", state.voice)
        put("speed", state.speed)
        state.choice?.let { c ->
            put("providerId", c.providerId)
            put("model", c.model)
            put("protocol", c.protocol.wire)
        }
    }

    private fun decode(obj: JsonObject): VoiceSettingsState {
        fun bool(key: String, fallback: Boolean) = (obj[key] as? JsonPrimitive)?.booleanOrNull ?: fallback
        val providerId = (obj["providerId"] as? JsonPrimitive)?.contentOrNull
        val model = (obj["model"] as? JsonPrimitive)?.contentOrNull
        val protocol = TtsProtocol.of((obj["protocol"] as? JsonPrimitive)?.contentOrNull)
        val voice = (obj["voice"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val speed = normalizeVoiceSpeed((obj["speed"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: 1f)
        val choice = if (providerId.isNullOrBlank() || model.isNullOrBlank() || protocol == null) null
        else VoiceChoice(
            providerId = providerId,
            model = model,
            protocol = protocol,
            voice = voice,
            speed = speed,
        )
        return VoiceSettingsState(
            enabled = bool("enabled", true),
            choice = choice,
            voice = voice,
            speed = speed,
            autoRead = bool("autoRead", false),
            speakTool = bool("speakTool", false),
        )
    }

    companion object {
        private const val KEY = "voice_settings"
        private const val KEY_TTS_ROLE_MIGRATED = "voice_tts_role_migrated"

        fun get(context: Context): VoiceSettings =
            (context.applicationContext as? Owner)?.voiceSettings
                ?: error("the Application must implement VoiceSettings.Owner")
    }
}

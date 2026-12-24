package com.wangzan101.vexia_zovex.settings

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * User选的VideoServer和Model;[providerId] 是Added的Providers id,or在Video页Add的 [VideoService.id]。
 * [backendId] 是 [com.wangzan101.vexia_zovex.core.model.VideoBackend.id]:ProvidersAddress后来Change了", "不再Speak这种协议时,
 * [VideoProviders.resolve] 认出来,不把请求发错地方。
 */
data class VideoChoice(val providerId: String, val model: String, val backendId: String)

/**
 * 只为VideoAdd的Server:只做Video的Server", "Medium转站。Address不必是官方的,协议由User在表单里选([backendId])。
 * 不进ConversationsProviders列表,Key 加密后单独存。
 */
data class VideoService(val id: String, val name: String, val baseUrl: String, val backendId: String) {
    companion object {
        const val ID_PREFIX = "video-service-"
    }
}

/**
 * VideoGenerateSettings:选了Server", "填了Model就提供 video_generate;[choice] 为 null 是「Don’t use」。
 * 时长", "比例", "清晰度由 Vexia Zovex 每次按User的话传给Tools,没Speak时用这里的兜底Value(ModelNot supported时Tools退到它Supported的Value);
 * 每个任务最多 [MAX_PER_TASK] 个。这些都不再是Settings。
 */
data class VideoSettingsState(
    val choice: VideoChoice? = null,
    val services: List<VideoService> = emptyList(),
) {
    /** 选了Server", "填了Model。 */
    val active: Boolean get() = choice != null && choice.model.isNotBlank()

    companion object {
        const val MAX_PER_TASK = 1
        const val DEFAULT_DURATION_SEC = 5
        const val DEFAULT_ASPECT = "16:9"
        const val DEFAULT_RESOLUTION = "720p"
    }
}

class VideoSettings(private val prefs: SharedPreferences, cipher: KeyCipher? = null) {
    private val keys = MediaServiceKeys(prefs, KEYS_KEY, cipher)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<VideoSettingsState> = _state.asStateFlow()

    fun setChoice(choice: VideoChoice?) = update { copy(choice = choice) }

    fun service(id: String): VideoService? = _state.value.services.firstOrNull { it.id == id }

    /** New加一个VideoServer并选Medium它;[model] 沿用页面Up已经填的Model name。 */
    fun addService(name: String, baseUrl: String, key: String?, backendId: String, model: String): VideoService {
        val service = VideoService(VideoService.ID_PREFIX + UUID.randomUUID(), name, baseUrl, backendId)
        keys.set(service.id, key)
        update { copy(services = services + service, choice = VideoChoice(service.id, model, backendId)) }
        return service
    }

    fun removeService(id: String) {
        keys.set(id, null)
        update { copy(services = services.filterNot { it.id == id }, choice = choice?.takeIf { it.providerId != id }) }
    }

    fun serviceKey(id: String): String? = keys.get(id)

    private fun update(block: VideoSettingsState.() -> VideoSettingsState) {
        val next = _state.value.block()
        prefs.edit().putString(KEY, encode(next).toString()).apply()
        _state.value = next
    }

    private fun read(): VideoSettingsState {
        val raw = prefs.getString(KEY, null) ?: return VideoSettingsState()
        return runCatching { decode(Json.parseToJsonElement(raw).jsonObject) }.getOrNull() ?: VideoSettingsState()
    }

    private fun encode(state: VideoSettingsState): JsonObject = buildJsonObject {
        state.choice?.let { c ->
            put("providerId", c.providerId)
            put("model", c.model)
            put("protocol", c.backendId)
        }
        put("services", buildJsonArray {
            state.services.forEach { s ->
                add(buildJsonObject {
                    put("id", s.id)
                    put("name", s.name)
                    put("baseUrl", s.baseUrl)
                    put("protocol", s.backendId)
                })
            }
        })
    }

    private fun decode(obj: JsonObject): VideoSettingsState {
        fun str(o: JsonObject, key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
        val providerId = str(obj, "providerId")
        // 认不认得这种协议", "Providers还对不对得Up,交给 [VideoProviders.resolve];这里原样读回来
        val backendId = str(obj, "protocol")
        val choice = if (providerId.isNullOrBlank() || backendId.isNullOrBlank()) null
        else VideoChoice(providerId, str(obj, "model").orEmpty(), backendId)
        val services = (obj["services"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = str(o, "id") ?: return@mapNotNull null
            val url = str(o, "baseUrl") ?: return@mapNotNull null
            val backend = str(o, "protocol") ?: return@mapNotNull null
            VideoService(id, str(o, "name").orEmpty(), url, backend)
        }
        return VideoSettingsState(choice = choice, services = services)
    }

    companion object {
        private const val KEY = "video_settings"
        /** 「Server id → Key 密文」的 JSON，备份按 [com.wangzan101.vexia_zovex.backup.BackupPrefs] 的登记逐项解密", "重加密。 */
        internal const val KEYS_KEY = "video_service_keys"

        fun get(context: Context) = VideoSettings(
            context.applicationContext.getSharedPreferences(FeatureFlags.PREFS, Context.MODE_PRIVATE),
            KeystoreKeyCipher(),
        )
    }
}

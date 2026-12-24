package com.wangzan101.vexia_zovex.settings

import android.content.Context
import android.content.SharedPreferences
import com.wangzan101.vexia_zovex.core.model.ImageAspect
import com.wangzan101.vexia_zovex.core.model.ImageCapabilities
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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** ImagesServer的API type形态。存Name，只能往后加", "不能Rename chator删，旧Settings才读得回来。 */
enum class ImageProtocol(val wire: String) {
    /** OpenAI Images：`/images/generations` 与 `/images/edits`。 */
    OpenAiImages("openai-images"),

    /** Gemini 图像Model：generateContent + responseModalities。 */
    GeminiImage("gemini-image"),

    /** 各家自己写法的ImagesAPI type,见 [com.wangzan101.vexia_zovex.core.model.ImageDialect]。 */
    DashScope("dashscope-image"),
    Seedream("ark-seedream"),
    Zhipu("zhipu-images"),
    SiliconFlow("siliconflow-images"),
    MiniMax("minimax-image"),
    Xai("xai-images");

    /** 不是 OpenAI / Gemini 的那几种,由 [com.wangzan101.vexia_zovex.core.model.VendorImageModel] 发。 */
    val dialect: com.wangzan101.vexia_zovex.core.model.ImageDialect?
        get() = when (this) {
            OpenAiImages, GeminiImage -> null
            DashScope -> com.wangzan101.vexia_zovex.core.model.ImageDialect.DashScope
            Seedream -> com.wangzan101.vexia_zovex.core.model.ImageDialect.Seedream
            Zhipu -> com.wangzan101.vexia_zovex.core.model.ImageDialect.Zhipu
            SiliconFlow -> com.wangzan101.vexia_zovex.core.model.ImageDialect.SiliconFlow
            MiniMax -> com.wangzan101.vexia_zovex.core.model.ImageDialect.MiniMax
            Xai -> com.wangzan101.vexia_zovex.core.model.ImageDialect.Xai
        }

    companion object {
        fun of(wire: String?): ImageProtocol? = entries.firstOrNull { it.wire == wire }
    }
}

/** User为ImagesGenerate选的Server和Model。[providerId] 是Added的Providers id，or以前在Images页自己Add的 [ImageService.id]。 */
data class ImageChoice(val providerId: String, val model: String, val protocol: ImageProtocol)

/**
 * 以前只为ImagesAdd的Server：只做生图的Server", "Medium转站。不进ConversationsProviders列表，Key 加密后单独存。
 * Now不再New加，老Data照样读", "能删；id 以 `image-service-` 开头，和Providers id 分得开。
 */
data class ImageService(val id: String, val name: String, val baseUrl: String, val protocol: ImageProtocol)

/**
 * Images相关的Settings，存在 [FeatureFlags] 那份Settings里，一个键", "一段 JSON；读不出来一律当DefaultValue。
 * 选了Server", "填了Model就会Generate image；[choice] 为 null 是「Don’t use」。
 * Change图一直提供", "每个任务最多 [MAX_PER_TASK] 张", "存Photos由User在Conversations里Speak，都不再是Settings。
 */
data class ImageSettingsState(
    val choice: ImageChoice? = null,
    val services: List<ImageService> = emptyList(),
) {
    /** 选了Server", "填了Model。 */
    val active: Boolean get() = choice != null && choice.model.isNotBlank()

    companion object {
        const val MAX_PER_TASK = 8
    }
}

class ImageModelSettings(private val prefs: SharedPreferences, private val cipher: KeyCipher? = null) {
    private val keys = MediaServiceKeys(prefs, KEYS_KEY, cipher)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<ImageSettingsState> = _state.asStateFlow()

    fun setChoice(choice: ImageChoice?) = update { copy(choice = choice) }

    fun service(id: String): ImageService? = _state.value.services.firstOrNull { it.id == id }

    fun removeService(id: String) {
        keys.set(id, null)
        update { copy(services = services.filterNot { it.id == id }, choice = choice?.takeIf { it.providerId != id }) }
    }

    fun serviceKey(id: String): String? = keys.get(id)

    /** 这次选的Server/ModelWhat it can do：按API type给，Change图一直提供。 */
    fun capabilities(): ImageCapabilities? {
        val choice = _state.value.choice ?: return null
        choice.protocol.dialect?.let { return it.capabilities(choice.model) }
        return when (choice.protocol) {
            ImageProtocol.OpenAiImages -> ImageCapabilities(
                supportsEdit = true, maxReferences = 4, maxCount = 4,
                aspects = setOf(ImageAspect.Square, ImageAspect.Portrait, ImageAspect.Landscape),
            )
            else -> ImageCapabilities(
                supportsEdit = true, maxReferences = 4, maxCount = 4,
                aspects = ImageAspect.entries.toSet(),
            )
        }
    }

    private fun update(block: ImageSettingsState.() -> ImageSettingsState) {
        val next = _state.value.block()
        prefs.edit().putString(KEY, encode(next).toString()).apply()
        _state.value = next
    }

    private fun read(): ImageSettingsState {
        val raw = prefs.getString(KEY, null) ?: return ImageSettingsState()
        return runCatching { decode(Json.parseToJsonElement(raw).jsonObject) }.getOrNull() ?: ImageSettingsState()
    }

    private fun encode(state: ImageSettingsState): JsonObject = buildJsonObject {
        state.choice?.let { choice ->
            put("providerId", choice.providerId)
            put("model", choice.model)
            put("protocol", choice.protocol.wire)
        }
        put("services", buildJsonArray {
            state.services.forEach { s ->
                add(buildJsonObject {
                    put("id", s.id)
                    put("name", s.name)
                    put("baseUrl", s.baseUrl)
                    put("protocol", s.protocol.wire)
                })
            }
        })
    }

    private fun decode(obj: JsonObject): ImageSettingsState {
        fun str(o: JsonObject, key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
        val providerId = str(obj, "providerId")
        val model = str(obj, "model")
        val protocol = ImageProtocol.of(str(obj, "protocol"))
        val choice = if (providerId.isNullOrBlank() || model == null || protocol == null) null
        else ImageChoice(providerId, model, protocol)
        val services = (obj["services"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = str(o, "id") ?: return@mapNotNull null
            val url = str(o, "baseUrl") ?: return@mapNotNull null
            val p = ImageProtocol.of(str(o, "protocol")) ?: return@mapNotNull null
            ImageService(id, str(o, "name").orEmpty(), url, p)
        }
        return ImageSettingsState(choice = choice, services = services)
    }

    companion object {
        private const val KEY = "image_settings"
        /** 「Server id → Key 密文」的 JSON，备份按 [com.wangzan101.vexia_zovex.backup.BackupPrefs] 的登记逐项解密", "重加密。 */
        internal const val KEYS_KEY = "image_service_keys"

        fun get(context: Context) = ImageModelSettings(
            context.applicationContext.getSharedPreferences(FeatureFlags.PREFS, Context.MODE_PRIVATE),
            KeystoreKeyCipher(),
        )
    }
}

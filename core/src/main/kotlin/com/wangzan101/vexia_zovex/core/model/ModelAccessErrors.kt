package com.wangzan101.vexia_zovex.core.model

import com.wangzan101.vexia_zovex.core.net.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 各适配器共用:HTTP 400 / 403 / 404 的报错ContentSpeak的是「这个Model不行」,而不是 Key or请求本身不对时,认出是哪一种。
 * 各家的报错Format", "措辞不同,这里只看Content里有None这几类Speak法(不分LargeSmall写):
 * - Not supportedCallsTools(「does not support tools」「function calling is not supported」「Not supportedTools」…)→ [ModelError.ToolsUnsupported];
 * - 这个Model不能走Current这个API type(Providers要求另一套API type形状,如「Model … must be called via /messages」", "
 *   「unsupported_model」…,见 [ENDPOINT_MISMATCH])→ [ModelError.ModelNotAvailable],带UpServer端的原话:
 *   New codeModelorUseAPI type类型才行,和「这个Account用不了它」一样处理,接着试Next match;
 * - 这个Account用不了这个Model(「not activated」「not authorized to access this model」「does not have access to the model」
 *   「Model.AccessDenied」「未开通」「NonePermissions」…),or这个Model已经Down线(「no longer available」「has been retired」
 *   「model … is deprecated」「已Down线」…)→ [ModelError.ModelNotAvailable],带UpServer端的原话;
 * - None这个Model(「model_not_found」「model not found」「model does not exist」「not found for API version」「Model不存在」…)
 *   → [ModelError.ModelNotFound],带Up JSON 里的原话([jsonDetail])。
 * 404 没Speak前两类时由Calls方照旧按找不到Model处理(同样带Up [jsonDetail]);认不出为 null,Calls方按Status码处理。401 一律是 Key 的问题,不看。
 *
 * HTTP 429 一般是限流or额度用完,由Calls方处理;只有ContentSpeak这个Account在这个ModelUp的额度是零(「limit: 0」
 * 「doesn't have a free quota tier」…,见 [QUOTA_ZERO])时算这个Model用不了,给 [ModelError.ModelNotAvailable]:等多久也不会OK,New codeModel才行。
 */
object ModelAccessErrors {
    private val json = Json { ignoreUnknownKeys = true }

    private val TOOLS_UNSUPPORTED = listOf(
        "does not support tools", "does not support tool", "doesn't support tools", "tools is not supported", "tools are not supported",
        "tool use is not supported", "tool calling is not supported", "function calling is not supported",
        "does not support function calling", "Not supportedTools", "Not supported函数Calls", "Not supported function call",
    )

    private val NOT_AVAILABLE = listOf(
        "not activated", "not been activated", "model.accessdenied", "model access denied", "accessdenied.unpurchased",
        "not authorized to access this model", "not authorized to use this model", "not authorized to access the model",
        "do not have access to the model", "does not have access to the model", "does not have access to model",
        "do not have access to model", "no access to model", "no permission to access the model", "no permission to use the model",
        "model_not_available", "model is not available", "model not available", "not available for your account",
        "is not available on", "not available on", "not allowed to access", "require_workers_paid",
        "has been deprecated", "was deprecated",
        "未开通", "None开通", "尚未开通", "NonePermissions", "NonePermissionsUse", "None权访问", "None权Use",
        // Model已经Down线
        "no longer available", "has been retired", "has been discontinued", "has been shut down",
        "已Down线", "Paused", "已Down架", "StoppedServer",
    )

    /**
     * Speak「这个Model不能走这个API type」的:一家Providers把Model按API type形状分开放(如某一系Model只挂在 `/messages`,
     * 在 OpenAI-compatible的那条路UpCalls它一律 400 「must be called via /provider/v1/messages」),Use一种API type类型", "
     * orUseDown面一个Model才通。这不是 Key", "Addressor网络的问题,当这个Model用不了,接着试Next match。
     * 只在报错Speak的是Model时才算(见 [aboutTheModel]):「Your API key is not supported for this endpoint」这类Speak的是 Key,
     * 照旧交给Calls方按Status码处理(403 是 Key 的问题,整次Save照旧挡住)。
     */
    private val ENDPOINT_MISMATCH = listOf(
        "unsupported_model",
        "must be called via",
        "only supported in v1/",
        "not supported for this endpoint",
        "unsupported for this endpoint",
    )

    /** Speak「Model … 已弃用 / 已Down线」:单Speak deprecated 也可能是某个参数弃用了,要和 model 连着Speak才算。 */
    private val MODEL_RETIRED = Regex(" ""\bmodels?\b[^;,\n]{0,80}?\b(?:is|has been|was)\s+(?:deprecated|retired)|\bdeprecated\s+models?\b" "")

    /** 429 里Speak这个Account在这个ModelUp的额度为零:数到 `limit: 0`", "`"quotaValue": "0"`,or明SpeakNoneFree额度档。 */
    private val QUOTA_ZERO = Regex(
        " ""\blimit\s*:\s*0(?![\d.])|"quotavalue"\s*:\s*"?0"?\s*[,}]|(?:doesn't|does not|don't|do not) have (?:a |any )?free quota tier|has no free quota tier" "",
    )

    private val NOT_FOUND = listOf(
        "model_not_found", "model not found", "model does not exist", "model not exist", "no such model", "unknown model",
        "not found for api version", "Model不存在", "找不到Model",
    )

    /** [model] 是请求的Model name。 */
    fun of(status: Int, body: String, model: String): ModelError? {
        val lower = body.lowercase()
        if (status == 429) return if (QUOTA_ZERO.containsMatchIn(lower)) ModelError.ModelNotAvailable(model, detail(body), status) else null
        if (status != 400 && status != 403 && status != 404) return null
        return when {
            TOOLS_UNSUPPORTED.any { it in lower } -> ModelError.ToolsUnsupported(model)
            ENDPOINT_MISMATCH.any { it in lower } && aboutTheModel(lower, body, model) -> ModelError.ModelNotAvailable(model, detail(body), status)
            NOT_AVAILABLE.any { it in lower } || MODEL_RETIRED.containsMatchIn(lower) -> ModelError.ModelNotAvailable(model, detail(body), status)
            status != 404 && NOT_FOUND.any { it in lower } -> ModelError.ModelNotFound(model, jsonDetail(body))
            else -> null
        }
    }

    /** 报错Speak的是Model本身:提到 model(含 `unsupported_model`", "`"param":"model"`),or原话里直接点了请求的Model name。 */
    private fun aboutTheModel(lower: String, body: String, model: String): Boolean =
        "model" in lower || (model.isNotBlank() && model.lowercase() in (said(body) ?: body).lowercase())

    /** Server端的原话:JSON 里的([said]),不是 JSON 就是整段;太长的截短([clip])。 */
    internal fun detail(body: String): String = clip(said(body) ?: body)

    /** 同 [detail],但只要 JSON 里的原话:不是 JSON 的(Address不对时反向代理回的 HTML 页", "空Content)为空。 */
    internal fun jsonDetail(body: String): String = said(body)?.let(::clip).orEmpty()

    /** 去掉首尾空白;超过 [DETAIL_MAX] 个字时截短,末尾加「…」,看得出后面还有。 */
    internal fun clip(text: String): String =
        text.trim().let { if (it.length <= DETAIL_MAX) it else it.takeWhole(DETAIL_MAX).trimEnd() + "…" }

    /** JSON 对象(有的Server回数组,取第一个)里的 `error.message`", "`error`(是字符串时)", "`message`", "`msg`", "`detail`;都None为 null。 */
    private fun said(body: String): String? {
        val parsed = runCatching { json.parseToJsonElement(body) }.getOrNull()
        val root = parsed as? JsonObject ?: (parsed as? JsonArray)?.firstOrNull() as? JsonObject
        val err = root?.get("error")
        val errorsArray = (root?.get("errors") as? JsonArray)?.firstOrNull() as? JsonObject
        return (err as? JsonObject)?.str("message") ?: (err as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?: errorsArray?.str("message")
            ?: root?.str("message") ?: root?.str("msg") ?: root?.str("detail")
    }


    private const val DETAIL_MAX = 160
}

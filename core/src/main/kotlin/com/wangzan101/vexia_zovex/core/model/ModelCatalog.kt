package com.wangzan101.vexia_zovex.core.model

import com.wangzan101.vexia_zovex.core.net.jsonObjectOrNull
import com.wangzan101.vexia_zovex.core.net.str
import com.wangzan101.vexia_zovex.core.net.ProxyFailure
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Providers列出的一个Model。Capabilities字段为 null 表示API type没给,由Calls方沿用自己的初Value,这里不猜。
 *
 * 有的Providers一个 Key Down的Model走不同的API type协议,列表里给每个Model写明协议和Address(`api` 表)。
 * [endpoint] 是其Medium Vexia Zovex 会Speak的那一种,Calls这个Model时按它选适配器和Address;为 null 时By provider的API type类型。
 * [unsupportedApis] 是写明了", "但 Vexia Zovex 一种也不会Speak的协议名:这样的Model calls必然Error,不给选(见 [usable])。
 * [chat] 是API typeSpeak没Speak它是ConversationsModel(`type` 是 chat / embedding / rerank…,orOutput模态里有NoneText);没Speak为 null。
 */
data class ListedModel(
    val id: String,
    val displayName: String = " ",
    val toolCalls: Boolean? = null,
    val vision: Boolean? = null,
    val contextTokens: Int? = null,
    val reasoning: Boolean? = null,
    val endpoint: ModelEndpoint? = null,
    val unsupportedApis: List<String> = emptyList(),
    val chat: Boolean? = null,
    /** Providers明确给出的思考档位;null 表示Unknown,空列表表示None可选档位。保留Providers的顺序。 */
    val reasoningEfforts: List<String>? = null,
    /**
     * Providers写明这个Model接受的思考方式(Anthropic 列表 `capabilities.thinking.types` 里Supported的那几种,
     * 如 `adaptive`", "`enabled`", "`disabled`);null 表示没Speak。
     */
    val thinkingTypes: List<String>? = null,
    /**
     * API type写明了这个Model能走哪几种协议(有的聚合Server用 `supported_endpoints` 给出,如 `/chat/completions`", "
     * `/messages`);null 表示没Speak。用不在其Medium的API type类型Calls必然Error,见 [ModelProtocol.ofPath]。
     */
    val protocols: List<ModelProtocol>? = null,
    /** API type明确标明能Generate image(如 `type: "image"`", "`output_modalities` 含 `image`", "Supported `/images/generations`);未标明为 null。 */
    val imageOutput: Boolean? = null,
    /** API type明确标明能Generate video(如 `type: "video"`", "`output_modalities` 含 `video`", "Supported `/videos`);未标明为 null。 */
    val videoOutput: Boolean? = null,
) {
    val usable: Boolean get() = endpoint != null || unsupportedApis.isEmpty()
}

/** Model list里 `api` 表认得的API type协议;[wire] 是表里的键名。 */
enum class ModelProtocol(val wire: String) {
    /** OpenAI Chat Completions,由 [OpenAiCompatModel] Calls。 */
    ChatCompletions("chat-completions"),
    /** Anthropic Messages,由 [AnthropicModel] Calls。 */
    Messages("messages"),
    /** Gemini generateContent,由 [GeminiModel] Calls。 */
    GenerateContent("generate-content"),
    /** OpenAI Responses,由 [ResponsesModel] Calls。排在Last:同一个Model也写了前几种的,照旧用前几种。 */
    Responses("responses");

    companion object {
        fun of(wire: String?): ModelProtocol? = entries.firstOrNull { it.wire == wire }

        /**
         * 按端点路径认协议:有的聚合Server用 `supported_endpoints` 给每个Model能走哪些端点(`/chat/completions`", "
         * `/messages`", "`/responses`", "`/v1beta/models/{Model}:generateContent`),只写路径不写协议名。认不出为 null。
         *
         * 只认 `…:generateContent` 这一种 Gemini Generate端点:裸的 `/models`(or `/v1/models`", "`/provider/v1/models`)
         * 是列Model的端点,列得出来不等于调得动,按它认定「能Generate」会让不该试的Model被试一次,所以宁可认不出。
         */
        fun ofPath(path: String?): ModelProtocol? {
            val p = path?.trim()?.trimEnd('/')?.lowercase() ?: return null
            return when {
                p.endsWith("/chat/completions") -> ChatCompletions
                p.endsWith("/messages") -> Messages
                p.endsWith("/responses") -> Responses
                p.endsWith(":generatecontent") -> GenerateContent
                else -> null
            }
        }
    }
}

/**
 * 一个Model单独指定的API type:协议", "列表里给的Address([baseUrl],是这个协议的根,如 `…/anthropic/v1`),
 * 以及兼容API type把思考Content放在哪个字段([reasoningField],如 `reasoning_content`;没Speak为 null)。
 */
data class ModelEndpoint(val protocol: ModelProtocol, val baseUrl: String, val reasoningField: String? = null) {
    /**
     * 交给适配器的 Base URL。适配器自己接Versions路径:[AnthropicModel] 接 `/v1/messages`", "[GeminiModel] 接
     * `/v1beta/models/…`,所以列表Address末尾已带的这一段去掉,免得重复;Chat Completions 只接 `/chat/completions`", "
     * Responses 只接 `/responses`,原样用。
     */
    val adapterBaseUrl: String
        get() {
            val url = baseUrl.trim().trimEnd('/')
            return when (protocol) {
                ModelProtocol.ChatCompletions, ModelProtocol.Responses -> url
                ModelProtocol.Messages -> url.removeSuffix("/v1")
                ModelProtocol.GenerateContent -> url.removeSuffix("/v1beta")
            }
        }
}

/** 列Model为什么Error;[text] 是给人看的原因。 */
enum class ListFailure(val text: String) {
    BadUrl("Endpoint不对，要以 http:// or https:// 开头"),
    Auth("The API key is invalid or has no permission"),
    /** Paste进来的 Key 含有放不进 HTTP 头的字符。请求NoneSend。 */
    IllegalKey("API key 含有None法Use的字符，请只Paste密钥本身"),
    Quota("This account’s quota is used up"),
    RateLimited("Too many requests, try again later"),
    Network("Couldn’t reach this address, check the network and the base URL"),
    ProxyUnreachable("连不UpNetwork proxy，or代理None转发这个请求；请检查Settings › Network proxy"),
    ProxyAuth("Network proxyRefuse了AccountorPassword，请检查Settings › Network proxy"),
    NotSupported("This service doesn’t offer a model list"),
    Server("The service is temporarily failing, try again later"),
    BadResponse("The response couldn’t be understood, check the base URL and API type"),
    ;

    companion object {
        /** 请求没发成:代理那一段的问题照实Speak,别的算连不Up。 */
        fun of(e: Throwable): ListFailure = when ((e as? ModelError.Proxy)?.failure) {
            ProxyFailure.Unreachable -> ProxyUnreachable
            ProxyFailure.AuthFailed -> ProxyAuth
            null -> Network
        }
    }
}

sealed interface ModelListResult {
    /** [fromCatalog]:这家列不出Model,[models] 是 Vexia Zovex Built in的这家的Model清单(见 [ModelFacts.listed])。 */
    data class Ok(val models: List<ListedModel>, val fromCatalog: Boolean = false) : ModelListResult
    data class Failed(val reason: ListFailure, val detail: String = " ") : ModelListResult {
        val message: String get() = if (detail.isEmpty()) reason.text else "${reason.text}($detail)"
    }
}

/**
 * 用各家公开的「列出Model」API type取ReadyModel:
 * - OpenAI-compatible:`GET {base}/models`(Bearer)。只给 id 的照实Back;带 `context_length`", "
 *   `architecture.input_modalities`", "`supported_parameters` 等字段的(部分聚合Server会给)才填Capabilities。
 *   也认另一种写法:`capabilities.tools.supported`", "`capabilities.reasoning.supported`", "`limit.context`", "
 *   `modalities.input`(有 `image/…` 即Can see images),以及按协议给Address的 `api` 表(见 [ListedModel.endpoint])。
 *   用 ChatGPT Account列出的是 `models` 表:Name在 `slug`", "Show名在 `display_name`,只留 `visibility` 为 `list` 的", "保持Server端的次序;
 *   给了 `input_modalities`", "`context_window`", "`supported_reasoning_levels` 的照填。
 * - Anthropic:`GET {base}/v1/models`,按 `after_id` 翻页;`max_input_tokens` 是Context,
 *   `capabilities.image_input` / `capabilities.thinking` 是View image和Reasoning。不给Tool calling信息。
 *   思考档位按 `capabilities.effort` 和 `capabilities.thinking.types` 逐项照填(见 [anthropicEfforts])。
 * - Gemini:`GET {base}/v1beta/models`,按 `pageToken` 翻页;只留能 `generateContent` 的,
 *   `inputTokenLimit` 是Context,`thinking` 是Reasoning。不给Tool calling和View image信息,也不给思考档位。
 */
class ModelCatalog(private val http: OkHttpClient) {
    // 各方法的 headers:每个请求都带的头(见 [ClientHeaders]);Key 的头由这里自己加
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun openAiCompat(baseUrl: String, apiKey: String?, headers: Map<String, String> = emptyMap()): ModelListResult = run {
        if (isCloudflareWorkersAi(baseUrl)) {
            val cfResult = cloudflareWorkersAi(baseUrl, apiKey, headers)
            if (cfResult is ModelListResult.Ok && cfResult.models.isNotEmpty()) {
                return@run cfResult
            }
        }
        val url = endpoint(baseUrl, "/models") ?: return@run badUrl()
        val req = buildRequest {
            Request.Builder().url(url).get()
                .build().withHeaders(headers, apiKey)
        } ?: return@run illegalKey()
        val root = fetch(req).getOrElse { return@run it.asFailure() }
        val data = (root["data"] ?: root["models"]) as? JsonArray ?: return@run ModelListResult.Failed(ListFailure.BadResponse)
        ModelListResult.Ok(data.mapNotNull { (it as? JsonObject)?.let(::openAiModel) }.distinctBy { it.id })
    }

    suspend fun anthropic(baseUrl: String, apiKey: String, headers: Map<String, String> = emptyMap()): ModelListResult = run {
        val base = endpoint(baseUrl.trim().trimEnd('/').removeSuffix("/v1"), "/v1/models") ?: return@run badUrl()
        val all = mutableListOf<ListedModel>()
        var after: String? = null
        // 有的Medium转网关不认 `limit` or干脆None列ModelAPI type,回一个笼统的 400:先去掉参数再要一次,还是 400 就当Not supported列Model,让UserTyped in
        var limit = true
        repeat(MAX_PAGES) {
            val url = base.newBuilder().apply { if (limit) addQueryParameter("limit", "1000") }
                .apply { if (after != null) addQueryParameter("after_id", after) }.build()
            val req = buildRequest {
                Request.Builder().url(url).get()
                    .header("anthropic-version", "2023-06-01").build().withHeaders(headers, apiKey, "x-api-key")
            } ?: return@run illegalKey()
            var page = fetch(req)
            if (after == null && page.isBadRequest()) {
                limit = false
                page = fetch(req.newBuilder().url(url.newBuilder().removeAllQueryParameters("limit").build()).build())
                if (page.isBadRequest()) return@run ModelListResult.Failed(ListFailure.NotSupported, page.exceptionOrNull()!!.asFailure().detail)
            }
            val root = page.getOrElse { return@run it.asFailure() }
            val data = root["data"] as? JsonArray ?: return@run ModelListResult.Failed(ListFailure.BadResponse)
            all += data.mapNotNull { (it as? JsonObject)?.let(::anthropicModel) }
            after = root.str("last_id")
            if (root.bool("has_more") != true || after == null) return@run ModelListResult.Ok(all.distinctBy { it.id })
        }
        ModelListResult.Ok(all.distinctBy { it.id })
    }

    suspend fun gemini(baseUrl: String, apiKey: String, headers: Map<String, String> = emptyMap()): ModelListResult = run {
        val base = endpoint(baseUrl.trim().trimEnd('/').removeSuffix("/v1beta"), "/v1beta/models") ?: return@run badUrl()
        val all = mutableListOf<ListedModel>()
        var token: String? = null
        repeat(MAX_PAGES) {
            val url = base.newBuilder().addQueryParameter("pageSize", "1000")
                .apply { if (token != null) addQueryParameter("pageToken", token) }.build()
            val req = buildRequest {
                Request.Builder().url(url).get().build().withHeaders(headers, apiKey, "x-goog-api-key")
            } ?: return@run illegalKey()
            val root = fetch(req).getOrElse { return@run it.asFailure() }
            val data = root["models"] as? JsonArray ?: JsonArray(emptyList())
            all += data.mapNotNull { (it as? JsonObject)?.let(::geminiModel) }
            token = root.str("nextPageToken")?.takeIf { it.isNotEmpty() }
            if (token == null) return@run ModelListResult.Ok(all.distinctBy { it.id })
        }
        ModelListResult.Ok(all.distinctBy { it.id })
    }

    private fun openAiModel(o: JsonObject): ListedModel? {
        // 用 ChatGPT Account列Model时(`models` 表)Name在 `slug`", "Show名在 `display_name`,只留 `visibility` 为 list 的
        o.str("visibility")?.let { if (it != "list") return null }
        val id = (o.str("id") ?: o.str("slug"))?.takeIf { it.isNotBlank() } ?: return null
        val arch = o["architecture"] as? JsonObject
        val inputs = (arch?.get("input_modalities") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val modality = arch?.str("modality")?.substringBefore("->")
        val outputs = (
            (arch?.get("output_modalities") as? JsonArray)
                ?: (o.obj("modalities")?.get("output") as? JsonArray)
                ?: (o["output_modalities"] as? JsonArray)
            )?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?: arch?.str("modality")?.takeIf { "->" in it }?.substringAfter("->")?.split('+')
        val params = (o["supported_parameters"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.takeIf { it.isNotEmpty() }
        val caps = o["capabilities"] as? JsonObject
        val modalIn = ((o.obj("modalities")?.get("input") ?: o["input_modalities"]) as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        // DeepSeek 的列表写在 `effort.supported_levels`(另有 `default_level`,这里None)
        val reasoningLevels = (o["supported_reasoning_levels"] ?: caps?.obj("reasoning")?.get("effort")
            ?: o.obj("effort")?.get("supported_levels")) as? JsonArray
        val efforts = reasoningLevels?.mapNotNull { level ->
            (((level as? JsonObject)?.get("effort") ?: level) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                ?.trim()?.takeIf { it.isNotEmpty() }
        }?.distinct()
        val api = o.obj("api")
        // 有的聚合Server不给 `api` 表,Switch `supported_endpoints` 写这个Model能走哪几个端点
        val rawEndpoints = (o["supported_endpoints"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.trimEnd('/')?.lowercase() }
        val protocols = rawEndpoints
            ?.mapNotNull(ModelProtocol::ofPath)
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
        val rawType = o.str("type")?.lowercase()
        val subType = o.str("sub_type")?.lowercase()
        val hasImageOutput = rawType in IMAGE_TYPES ||
            subType in IMAGE_SUB_TYPES ||
            outputs?.any { it.equals("image", ignoreCase = true) || it.startsWith("image/", ignoreCase = true) } == true ||
            rawEndpoints?.any { it.endsWith("/images/generations") || it.endsWith("/images/edits") } == true
        val hasVideoOutput = rawType in VIDEO_TYPES ||
            subType in VIDEO_SUB_TYPES ||
            outputs?.any { it.equals("video", ignoreCase = true) || it.startsWith("video/", ignoreCase = true) } == true ||
            rawEndpoints?.any { it.endsWith("/videos") || it.endsWith("/videos/generations") || it.endsWith("/video/submit") } == true
        // 一个Model可能写了几种协议:按 Chat Completions", "Messages", "generateContent", "Responses 的次序取第一种会Speak的
        val endpoint = api?.let { a ->
            ModelProtocol.entries.firstNotNullOfOrNull { p ->
                val e = a.obj(p.wire) ?: return@firstNotNullOfOrNull null
                val url = e.str("base_url")?.takeIf { it.isNotBlank() } ?: return@firstNotNullOfOrNull null
                ModelEndpoint(p, url, e.obj("compatibility")?.str("reasoning_field"))
            }
        }
        return ListedModel(
            id = id,
            displayName = (o.str("name") ?: o.str("display_name")).orEmpty(),
            // 有的网关只列思考参数,这时没列 tools 不能Speak明No tool calling。
            toolCalls = caps?.obj("tools")?.bool("supported") ?: caps?.bool("tools")
                ?: caps?.bool("function_calling") ?: caps?.bool("tool_calls")
                ?: params?.takeUnless { it.all(::isReasoningParam) }?.let { "tools" in it },
            vision = inputs?.let { "image" in it } ?: modalIn?.let { m -> m.any { it == "image" || it.startsWith("image/") } }
                ?: modality?.let { "image" in it } ?: o.bool("supports_image_in") ?: caps?.bool("vision"),
            contextTokens = o.int("context_length") ?: o.int("context_window") ?: o.int("max_context_length")
                ?: o.obj("limit")?.int("context"),
            reasoning = params?.any(::isReasoningParam) ?: caps?.obj("reasoning")?.bool("supported")
                ?: o.bool("supports_reasoning") ?: reasoningLevels?.let { it.isNotEmpty() },
            endpoint = endpoint,
            reasoningEfforts = efforts,
            unsupportedApis = if (endpoint == null) api?.keys?.toList().orEmpty() else emptyList(),
            protocols = protocols,
            imageOutput = if (hasImageOutput) true else null,
            videoOutput = if (hasVideoOutput) true else null,
            chat = when (rawType) {
                in CHAT_TYPES -> true
                in NON_CHAT_TYPES -> false
                // 只Images", "出Sound的不是ConversationsModel;出Text的不另记
                else -> outputs?.takeIf { oList -> oList.none { it.equals("text", ignoreCase = true) } }?.let { false }
            },
        )
    }

    private fun isReasoningParam(name: String): Boolean =
        name == "reasoning" || name == "include_reasoning" || name.startsWith("reasoning_") || name.startsWith("reasoning.")

    private fun anthropicModel(o: JsonObject): ListedModel? {
        val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val caps = o["capabilities"] as? JsonObject
        val thinking = caps?.obj("thinking")
        val types = thinking?.obj("types")?.supportedKeys()
        return ListedModel(
            id = id,
            displayName = o.str("display_name").orEmpty(),
            vision = (caps?.get("image_input") as? JsonObject)?.bool("supported"),
            contextTokens = o.int("max_input_tokens"),
            reasoning = thinking?.bool("supported"),
            reasoningEfforts = types?.let { anthropicEfforts(caps?.obj("effort"), it) },
            thinkingTypes = types,
        )
    }

    /**
     * Anthropic Model可选的思考档位:只在它接受自适应思考(`adaptive`,档位放 `output_config.effort`)时给,
     * 档位是 `capabilities.effort` 里标了Supported的那几级;也接受关掉思考(`disabled`)的,前面加一档 `none`。
     * 只接受按预算思考(`enabled` + `budget_tokens`)or不分档位的,None可选档位。
     */
    private fun anthropicEfforts(effort: JsonObject?, types: List<String>): List<String> {
        val levels = effort?.takeIf { it.bool("supported") == true }?.supportedKeys().orEmpty()
            .sortedBy { EFFORT_ORDER.indexOf(it).takeIf { i -> i >= 0 } ?: EFFORT_ORDER.size }
        if ("adaptive" !in types || levels.isEmpty()) return emptyList()
        return listOfNotNull("none".takeIf { "disabled" in types }) + levels
    }

    /** `{"a":{"supported":true},"b":{"supported":false},"supported":true}` 里标了Supported的子项:`[a]`。 */
    private fun JsonObject.supportedKeys(): List<String> = keys.filter { (this[it] as? JsonObject)?.bool("supported") == true }

    private fun geminiModel(o: JsonObject): ListedModel? {
        val id = o.str("name")?.removePrefix("models/")?.takeIf { it.isNotBlank() } ?: return null
        val methods = (o["supportedGenerationMethods"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        if (methods != null && "generateContent" !in methods) return null
        return ListedModel(
            id = id,
            displayName = o.str("displayName").orEmpty(),
            contextTokens = o.int("inputTokenLimit"),
            reasoning = o.bool("thinking"),
        )
    }

    private fun isCloudflareWorkersAi(baseUrl: String): Boolean {
        val trimmed = baseUrl.trim()
        return trimmed.contains("/accounts/", ignoreCase = true) &&
            (trimmed.contains("api.cloudflare.com", ignoreCase = true) || trimmed.contains("/ai", ignoreCase = true))
    }

    private suspend fun cloudflareWorkersAi(baseUrl: String, apiKey: String?, headers: Map<String, String>): ModelListResult = run {
        val trimmed = baseUrl.trim().trimEnd('/')
        val searchUrl = trimmed.removeSuffix("/v1").trimEnd('/') + "/models/search?task=Text%20Generation"
        val url = searchUrl.toHttpUrlOrNull() ?: return@run badUrl()
        val req = buildRequest {
            Request.Builder().url(url).get()
                .build().withHeaders(headers, apiKey)
        } ?: return@run illegalKey()
        val root = fetch(req).getOrElse { return@run it.asFailure() }
        val result = root["result"] as? JsonArray ?: return@run ModelListResult.Failed(ListFailure.BadResponse)
        val models = result.mapNotNull { (it as? JsonObject)?.let(::cloudflareModel) }
            .sortedWith(compareByDescending<ListedModel> { it.toolCalls == true }.thenBy { it.id })
            .distinctBy { it.id }
        ModelListResult.Ok(models)
    }

    private fun cloudflareModel(o: JsonObject): ListedModel? {
        val id = (o.str("name") ?: o.str("id"))?.takeIf { it.isNotBlank() } ?: return null
        val props = (o["properties"] as? JsonArray)?.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val pid = obj.str("property_id") ?: return@mapNotNull null
            pid to obj["value"]
        }?.toMap().orEmpty()

        if (props.containsKey("planned_deprecation_date")) return null

        fun propStr(pid: String): String? = (props[pid] as? JsonPrimitive)?.contentOrNull
        fun propBool(pid: String): Boolean? = propStr(pid)?.toBooleanStrictOrNull()

        val context = propStr("context_window")?.toIntOrNull()
        val tools = propBool("function_calling")
        val vision = propBool("vision")
        val reasoning = propBool("reasoning")

        val efforts = (props["reasoning_effort"] as? JsonObject)?.obj("value")?.let { effortObj ->
            (effortObj["supported_efforts"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        }

        return ListedModel(
            id = id,
            displayName = id.removePrefix("@cf/"),
            toolCalls = tools,
            vision = vision,
            contextTokens = context,
            reasoning = reasoning,
            reasoningEfforts = efforts,
            chat = true,
        )
    }

    private class Failure(val result: ModelListResult.Failed) : Exception(result.message)

    /** 归不进已知原因的 400(见 [failureFor] 的Last一档)。 */
    private fun Result<JsonObject>.isBadRequest(): Boolean = (exceptionOrNull() as? Failure)?.result?.let {
        it.reason == ListFailure.BadResponse && (it.detail == "HTTP 400" || it.detail.startsWith("HTTP 400:"))
    } == true

    private fun Throwable.asFailure(): ModelListResult.Failed =
        (this as? Failure)?.result ?: ModelListResult.Failed(ListFailure.Network)

    private suspend fun fetch(req: Request): Result<JsonObject> {
        val raw = try {
            HttpSupport.execute(http, req)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.failure(Failure(ModelListResult.Failed(ListFailure.of(e))))
        }
        if (raw.status !in 200..299) return Result.failure(Failure(failureFor(raw.status, raw.body)))
        val root = json.jsonObjectOrNull(raw.body)
            ?: return Result.failure(Failure(ModelListResult.Failed(ListFailure.BadResponse)))
        return Result.success(root)
    }

    private fun failureFor(status: Int, body: String): ModelListResult.Failed = when {
        status == 401 -> ModelListResult.Failed(ListFailure.Auth)
        // 403 带 insufficient_quota 是额度用尽,不是 Key None效;和 [ModelHttp.openAiError] 保持同一顺序(额度先于 403)。
        status == 402 || body.contains("insufficient_quota") -> ModelListResult.Failed(ListFailure.Quota)
        // Gemini 对None效 Key 回 400 INVALID_ARGUMENT,原因写在Content里
        ModelHttp.isGeminiInvalidKey(status, body) -> ModelListResult.Failed(ListFailure.Auth)
        status == 429 -> ModelListResult.Failed(ListFailure.RateLimited)
        status == 404 || status == 405 || status == 501 -> ModelListResult.Failed(ListFailure.NotSupported)
        status in 500..599 -> ModelListResult.Failed(ListFailure.Server, "HTTP $status")
        status == 403 -> ModelListResult.Failed(ListFailure.Auth)
        // 归不进Up面任何一种:带UpServer端 JSON 里的原话;不是 JSON 的(反向代理的 HTML 页)只留Status码
        else -> ModelListResult.Failed(
            ListFailure.BadResponse,
            "HTTP $status" + ModelAccessErrors.jsonDetail(body).let { if (it.isEmpty()) " " else ": $it" },
        )
    }

    private fun badUrl() = ModelListResult.Failed(ListFailure.BadUrl)

    private fun illegalKey() = ModelListResult.Failed(ListFailure.IllegalKey)

    /**
     * 构造请求。头Value放不进 OkHttp 时Back null,不让 [IllegalArgumentException] 逃出去
     * (那条异常的Messages里带着头的原文)。
     */
    private fun buildRequest(build: () -> Request): Request? = try {
        build()
    } catch (e: ModelError.IllegalHeader) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun endpoint(baseUrl: String, path: String) = (baseUrl.trim().trimEnd('/') + path).toHttpUrlOrNull()

    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }

    private companion object {
        /** 翻页Up限:防止Server端一直给Down一页。 */
        const val MAX_PAGES = 10
        /** Anthropic 的 `capabilities.effort` 按字母排;界面按由浅到深排,不认得的排Last。 */
        val EFFORT_ORDER = listOf("low", "medium", "high", "xhigh", "max")
        /** 列表里 `type` 一项的写法:是ConversationsModel的,和不是的(向量", "重排", "画图", "Voice", "审核)。 */
        val CHAT_TYPES = setOf("chat", "llm", "language", "text", "vlm", "code")
        val NON_CHAT_TYPES = setOf(
            "embedding", "embeddings", "rerank", "reranker", "image", "images", "text-to-image", "image-generation",
            "video", "videos", "text-to-video", "image-to-video", "video-generation",
            "audio", "tts", "stt", "asr", "speech", "transcription", "moderation",
        )
        val IMAGE_TYPES = setOf("image", "images", "text-to-image", "image-generation")
        val IMAGE_SUB_TYPES = setOf("image", "text-to-image", "image-to-image")
        val VIDEO_TYPES = setOf("video", "videos", "text-to-video", "image-to-video", "video-generation")
        val VIDEO_SUB_TYPES = setOf("video", "text-to-video", "image-to-video")
    }
}

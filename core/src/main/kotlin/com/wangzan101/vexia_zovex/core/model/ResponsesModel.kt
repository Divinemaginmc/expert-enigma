package com.wangzan101.vexia_zovex.core.model

import com.wangzan101.vexia_zovex.core.net.jsonObjectOrNull
import com.wangzan101.vexia_zovex.core.net.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 请求时带的 Bearer 令牌。[fresh] 为真表示Previous match被拒了(HTTP 401),要先New codeNew的;Use不到抛 [ModelError]。
 * None令牌(本地Server)为 null。[refreshable] 为假的(固定的 API key)被拒后不再Retry。
 */
interface BearerToken {
    val refreshable: Boolean get() = false
    suspend fun get(fresh: Boolean): String?

    companion object {
        /** 固定的 API key。 */
        fun fixed(key: String?): BearerToken = object : BearerToken {
            override suspend fun get(fresh: Boolean): String? = key
        }
    }
}

/** OpenAI Responses 的显式速度档位;不选时由Server端决定。 */
enum class OpenAiServiceTier(val requestValue: String) {
    Fast("priority"),
    Ultrafast("ultrafast"),
}

/**
 * OpenAI Responses API type(`POST {base}/responses`),一律流式", "不在Server端存Conversations(`store:false`):每次把要用的Context都放在
 * `input` 数组里发,系统Notes词放 `instructions`,Conversations里的系统MessagesChange成 developer Messages(system Messages条目有的Server端不收)。
 * Tools是 function Tools(`strict:false`,Vexia Zovex 的参数 schema 不按严格模式写);结果按 `function_call_output` 回给Model。
 * Thinking effort和速度仅在UserChoose时分别发 `reasoning.effort`", "`service_tier`。温度不发;ReplyUp限(`max_output_tokens`)
 * 只在Model资料写明了Up限时发([OutputLimit.known]),ChatGPT 套餐那条路不收,不发。
 *
 * ReasoningModel的思考:请求加密后的思考Content(`include: reasoning.encrypted_content`),原样存在这一回合第一个Tool calling的
 * [Part.ToolCall.opaque] 里,回放时放回Tool calling前面,Model接着Previous的思路做;只给TextAnswer的回合不需要接着Think,不存。
 * Server端Speak不收 `include` 时去掉再发一次。
 * Calls方每轮只执行一个Tool calling时([SingleToolCall]),带Tools的请求发 `parallel_tool_calls: false`;Server端回 400 点了它的名时
 * 去掉再发,这个Model之后都Don’t send([parallelRejected])。
 * 给了 [promptCacheKey](Conversations的会话号 [ModelSession.id])时发 `prompt_cache_key`:OpenAI 按Notes词开头和这个键把请求路由到同一处,
 * 所有User的系统Notes词和Tools都一样,Don’t send键时同一段Conversations的各步落在不同机器Up,缓存几乎不Medium;Server端回 400 点了它的名时同样去掉再发", "之后Don’t send。
 *
 * 只有收到 `response.completed`(or `response.incomplete`)才算OK;流在这之前断开当作网络故障(会Retry)。
 * [chatGptPlan] 为真时请求用的是User的 ChatGPT 套餐额度:HTTP 429 是额度到了Up限", "403 是Account不能这样用,都不Retry。
 * [accountLogin] 是用别家AccountSign in(如 xAI)时那一家的Name:HTTP 403 是订阅档位不能用这个API type([ModelError.AccountPlanNotAllowed])。
 */
class ResponsesModel(
    baseUrl: String,
    private val token: BearerToken,
    private val model: String,
    override val capabilities: Capabilities,
    private val http: OkHttpClient,
    private val chatGptPlan: Boolean = false,
    /** 每个请求都带的头(见 [ClientHeaders]);令牌的头由适配器自己加。 */
    private val headers: Map<String, String> = emptyMap(),
    /** null UseServer端Default;Server端Refuse所选档位时照常报错,不悄悄Use档Retry。 */
    private val reasoningEffort: String? = null,
    private val accountLogin: String? = null,
    private val serviceTier: OpenAiServiceTier? = null,
    /** 固定 API key 那条路:每次请求现取密钥池里的一把;null 表示用 [token](订阅Sign in", "AccountSign in)。 */
    private val keySupplier: (() -> String?)? = null,
    /** 每把密钥的结果交给密钥池记账:被拒(429/401/403)带Up HTTP Status码,用OK了报一声(见 [KeyLedger])。 */
    private val keyLedger: KeyLedger? = null,
    /** 发作 `prompt_cache_key` 的Conversations会话号;null 不发。 */
    private val promptCacheKey: String? = null,
) : StreamingChatModel {
    override val name: String get() = model
    private val endpoint = baseUrl.trim().trimEnd('/') + "/responses"
    private val json = Json { ignoreUnknownKeys = true }
    private val maxOutputTokens = if (chatGptPlan) null else OutputLimit.known(capabilities)
    /** Server端拒过 `parallel_tool_calls`:之后不再发。 */
    @Volatile private var parallelRejected = false
    /** Server端拒过 `prompt_cache_key`:之后不再发。 */
    @Volatile private var cacheKeyRejected = false

    override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply =
        completeStreaming(system, messages, tools) {}

    override suspend fun completeStreaming(
        system: String, messages: List<Message>, tools: List<ToolSpec>, onText: (String) -> Unit,
    ): ModelReply {
        var includeReasoning = true
        var fresh = false
        val single = SingleToolCall.active() && tools.isNotEmpty()
        val supplier = keySupplier
        while (true) {
            var stream = ResponsesStream(onText, ::errorOf)
            val serial = single && !parallelRejected
            val cacheKey = promptCacheKey?.takeUnless { cacheKeyRejected }
            val bearer = token.get(fresh)
            val (status, retryAfter, text) = if (supplier == null) {
                HttpSupport.stream(http, request(bearer, system, messages, tools, includeReasoning, serial, cacheKey), stream::accept)
            } else {
                // 固定 Key:先按适配器自己的Speak法分类(401 是这把密钥被拒,余额不足", "ModelNone权等不算),
                // 只有真鉴权/真限流才照池里的记账UseDown一把Resend,和别的Conversations适配器同一套
                requestWithKeyRotation({ supplier.invoke()?.takeIf { it.isNotBlank() } ?: bearer }, keyLedger,
                    { status, retryAfter, text -> httpError(status, retryAfter, text, errorBody(text)) }) { key ->
                    stream = ResponsesStream(onText, ::errorOf)
                    HttpSupport.stream(http, request(key, system, messages, tools, includeReasoning, serial, cacheKey), stream::accept)
                }
            }
            if (status in 200..299) {
                if (text.isNotEmpty()) return stream.fromBody(text).also { reply ->
                    reply.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }.takeIf(String::isNotEmpty)?.let(onText)
                }
                return stream.finish()
            }
            val err = errorBody(text)
            when {
                // 固定 Key 的 401 是这把密钥被拒,已经在Up面Use过池里的Down一把;None别的Ready密钥才走到这里,照常报错
                status == 401 && token.refreshable && !fresh -> fresh = true
                status == 400 && includeReasoning && (err?.param == "include" || text.contains("reasoning.encrypted_content")) ->
                    includeReasoning = false
                status == 400 && serial && (err?.param == PARALLEL_TOOL_CALLS || text.contains(PARALLEL_TOOL_CALLS)) ->
                    parallelRejected = true
                status == 400 && cacheKey != null && (err?.param == PROMPT_CACHE_KEY || text.contains(PROMPT_CACHE_KEY)) ->
                    cacheKeyRejected = true
                else -> throw httpError(status, retryAfter, text, err)
            }
        }
    }

    internal fun body(
        system: String, messages: List<Message>, tools: List<ToolSpec>, includeReasoning: Boolean = true, serial: Boolean = false,
        cacheKey: String? = null,
    ): JsonObject =
        buildJsonObject {
            put("model", model)
            if (system.isNotEmpty()) put("instructions", system)
            put("input", JsonArray(messages.flatMap(::serialize)))
            if (tools.isNotEmpty()) putJsonArray("tools") { tools.forEach { add(toolJson(it)) } }
            if (serial && tools.isNotEmpty()) put(PARALLEL_TOOL_CALLS, false)
            put("store", false)
            put("stream", true)
            cacheKey?.let { put(PROMPT_CACHE_KEY, it) }
            maxOutputTokens?.let { put("max_output_tokens", it) }
            reasoningEffort?.let { effort -> putJsonObject("reasoning") { put("effort", effort) } }
            serviceTier?.let { put("service_tier", it.requestValue) }
            if (includeReasoning) putJsonArray("include") { add(ENCRYPTED_REASONING) }
        }

    private suspend fun request(
        bearer: String?, system: String, messages: List<Message>, tools: List<ToolSpec>, includeReasoning: Boolean, serial: Boolean,
        cacheKey: String?,
    ): Request =
        Request.Builder().url(endpoint)
            .header("Accept", "text/event-stream")
            .postInference(InferenceProtocol.Responses, body(system, messages, tools, includeReasoning, serial, cacheKey)) {
                if (chatGptPlan || endpoint.toHttpUrlOrNull()?.host == "api.openai.com") "openai" else "openai_compatible"
            }
            .build().withHeaders(headers, bearer)

    private fun toolJson(t: ToolSpec): JsonObject = buildJsonObject {
        put("type", "function")
        put("name", t.name)
        put("description", t.description)
        put("parameters", try { json.parseToJsonElement(t.parametersJsonSchema) } catch (e: Exception) {
            throw IllegalArgumentException("Tools ${t.name} 的参数 schema 不是合法 JSON", e)
        })
        put("strict", false)
    }

    /** 一条内部MessagesExpand成若干 `input` 条目:助手的话", "思考", "Tool calling;Tools结果各占一条;Text和Images合成一条Messages。 */
    private fun serialize(m: Message): List<JsonObject> {
        if (m.role == Role.Assistant) return assistantItems(m)
        val out = mutableListOf<JsonObject>()
        m.parts.filterIsInstance<Part.ToolResult>().forEach { r ->
            out += buildJsonObject { put("type", "function_call_output"); put("call_id", r.callId); put("output", r.content) }
        }
        val rest = m.parts.filter { it is Part.Text || it is Part.Image }
        if (rest.isNotEmpty()) out += buildJsonObject {
            put("type", "message")
            put("role", if (m.role == Role.System) "developer" else "user")
            putJsonArray("content") {
                rest.forEach { p ->
                    addJsonObject {
                        if (p is Part.Image && capabilities.vision) {
                            put("type", "input_image"); put("image_url", "data:${p.mime};base64,${p.pngBase64}")
                        } else {
                            put("type", "input_text"); put("text", if (p is Part.Text) p.text else IMAGE_OMITTED)
                        }
                    }
                }
            }
        }
        return out
    }

    private fun assistantItems(m: Message): List<JsonObject> {
        val calls = m.parts.filterIsInstance<Part.ToolCall>()
        val reasoning = calls.mapNotNull { it.opaque }.flatMap { o ->
            runCatching { json.parseToJsonElement(o) as? JsonArray }.getOrNull().orEmpty().filterIsInstance<JsonObject>()
        }
        val text = m.parts.filterIsInstance<Part.Text>().joinToString("\n") { it.text }
        return buildList {
            addAll(reasoning)
            if (text.isNotEmpty()) add(buildJsonObject {
                put("type", "message"); put("role", "assistant")
                putJsonArray("content") { addJsonObject { put("type", "output_text"); put("text", text) } }
            })
            calls.forEach { c ->
                add(buildJsonObject { put("type", "function_call"); put("call_id", c.id); put("name", c.name); put("arguments", ToolArgs.wire(c.argsJson)) })
            }
        }
    }

    internal data class ErrorBody(val code: String?, val message: String, val param: String?)

    private fun errorBody(text: String): ErrorBody? {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val e = root["error"] as? JsonObject
        if (e != null) return ErrorBody(e.str("code") ?: e.str("type"), e.str("message").orEmpty(), e.str("param"))
        return root.str("detail")?.let { ErrorBody(null, it, null) }
    }

    /** 流里的 `response.failed` / `error`,以及 HTTP Error时Content里的 `error.code`。认不出的代码为 null。 */
    private fun errorOf(code: String?, message: String, param: String?): ModelError? {
        if (serviceTier != null && param == "service_tier") {
            return ModelError.ServiceTierRejected(ModelAccessErrors.clip(message))
        }
        return when (code) {
            "subscription_sharing_usage_limit_exceeded" -> ModelError.ChatGptLimitReached()
            "subscription_sharing_user_not_eligible" -> ModelError.ChatGptNotEligible(message.take(200))
            // Server端一时Unavailable:保留Sign in,过一会儿再试
            "subscription_sharing_usage_unavailable", "subscription_sharing_user_unavailable" -> ModelError.Server(503)
            "subscription_sharing_unsupported_capability" -> ModelError.BadResponse("Server端Not supported请求里的 ${param ?: "某项Content"}")
            "subscription_sharing_route_not_supported" -> ModelError.BadResponse("Server端Not supported这个API type")
            "subscription_sharing_invalid_user", "chatpass_v2_scope_not_authorized", "chatpass_v2_invalid_authorization_context" ->
                ModelError.Auth()
            "context_length_exceeded" -> ModelError.ContextTooLong()
            "insufficient_quota" -> ModelError.QuotaExceeded()
            "rate_limit_exceeded" -> if (chatGptPlan) ModelError.ChatGptLimitReached() else ModelError.RateLimited(null)
            "model_not_found" -> ModelError.ModelNotFound(model, ModelAccessErrors.clip(message))
            in Refusal.ERROR_CODES -> ModelError.ContentRefused()
            "server_error" -> ModelError.Server(500)
            else -> null
        }
    }

    private fun httpError(status: Int, retryAfter: String?, body: String, err: ErrorBody?): ModelError =
        err?.let { errorOf(it.code, it.message, it.param) }
            // AccountSign in已经核对过身份:None认得出的错误代码的 403 是档位不够,不当成 Key 不对or某个Model没开通
            ?: (if (status == 403 && accountLogin != null) ModelError.AccountPlanNotAllowed(accountLogin, err?.message.orEmpty().take(200)) else null)
            ?: ModelHttp.reasoningEffortRejected(status, body)
            ?: ModelAccessErrors.of(status, body, model) ?: when {
            status == 401 -> ModelError.Auth()
            status == 403 -> if (chatGptPlan) ModelError.ChatGptNotEligible(err?.message.orEmpty().take(200)) else ModelError.Auth()
            status == 429 -> if (chatGptPlan) ModelError.ChatGptLimitReached() else ModelError.RateLimited(HttpSupport.retryAfterMs(retryAfter))
            status == 402 -> ModelError.QuotaExceeded()
            ModelHttp.contextTooLong(status, body) -> ModelError.ContextTooLong()
            status == 404 -> ModelError.ModelNotFound(model, ModelAccessErrors.jsonDetail(body))
            else -> ModelHttp.fallback(status, body)
        }

    private companion object {
        const val ENCRYPTED_REASONING = "reasoning.encrypted_content"
        const val PARALLEL_TOOL_CALLS = "parallel_tool_calls"
        const val PROMPT_CACHE_KEY = "prompt_cache_key"
        const val IMAGE_OMITTED = "[screenshot omitted: the current model cannot see images]"
    }
}


/**
 * 读 Responses 的事件流:`response.output_text.delta` 是逐段Text,`response.output_item.done` 是做完的一项
 * (Messages", "Tool calling", "思考),`response.completed` / `response.incomplete` 收尾,`response.failed` / `error` 是Error。
 */
private class ResponsesStream(
    private val onText: (String) -> Unit,
    private val errorOf: (String?, String, String?) -> ModelError?,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val visible = StringBuilder()
    private val items = mutableListOf<JsonObject>()
    private var final: JsonObject? = null
    private var incomplete = false

    fun accept(data: String): Boolean {
        if (data == "[DONE]") return false
        val root = json.jsonObjectOrNull(data)
            ?: throw ModelError.BadResponse("流式响应不是合法 JSON", inStream = true)
        when (root.str("type")) {
            "response.output_text.delta" -> root.str("delta")?.takeIf { it.isNotEmpty() }?.let {
                visible.append(it)
                onText(visible.toString())
            }
            "response.output_item.done" -> (root["item"] as? JsonObject)?.let { items += it }
            "response.completed" -> final = root["response"] as? JsonObject ?: JsonObject(emptyMap())
            "response.incomplete" -> {
                final = root["response"] as? JsonObject ?: JsonObject(emptyMap())
                incomplete = true
            }
            "response.failed" -> throw failure((root["response"] as? JsonObject)?.get("error") as? JsonObject)
            "error" -> throw failure(root["error"] as? JsonObject ?: root)
        }
        return final != null
    }

    private fun failure(e: JsonObject?): ModelError {
        val code = e?.str("code")
        val message = e?.str("message").orEmpty()
        return errorOf(code, message, e?.str("param")) ?: ModelError.BadResponse(listOfNotNull(code, message.take(200)).joinToString(" "))
    }

    /** Server端没按流式回", "直接给了整个 response 对象。 */
    fun fromBody(text: String): ModelReply {
        val root = json.jsonObjectOrNull(text)
            ?: throw ModelError.BadResponse("BackContent不是合法 JSON")
        (root["error"] as? JsonObject)?.let { throw failure(it) }
        final = root
        incomplete = root.str("status") == "incomplete"
        return finish(streamed = false)
    }

    /** [streamed]:Content是从事件流里攒的(读不懂算流里的问题,见 [ModelError.BadResponse.inStream]),不是整份给的。 */
    fun finish(streamed: Boolean = true): ModelReply {
        // 没等到 response.completed / response.incomplete 是Connecting途被断开
        val response = final ?: throw ModelError.StreamCut()
        val output = items.ifEmpty { (response["output"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty() }
        val reasoning = mutableListOf<JsonObject>()
        val thinking = StringBuilder()
        val text = StringBuilder()
        var refusal = false
        val calls = mutableListOf<Part.ToolCall>()
        output.forEach { item ->
            when (item.str("type")) {
                "reasoning" -> {
                    (item["summary"] as? JsonArray)?.forEach { s -> (s as? JsonObject)?.str("text")?.let(thinking::append) }
                    // 回放用:去掉只在Server端有意义的编号和Status,留Down加密的思考
                    if (item["encrypted_content"] != null) reasoning += JsonObject(item - "id" - "status")
                }
                "message" -> (item["content"] as? JsonArray)?.forEach { c ->
                    val o = c as? JsonObject ?: return@forEach
                    when (o.str("type")) {
                        "output_text" -> o.str("text")?.let(text::append)
                        "refusal" -> refusal = true
                    }
                }
                "function_call" -> {
                    val id = item.str("call_id") ?: throw ModelError.BadResponse("Tool calling缺少编号", inStream = streamed)
                    val name = item.str("name") ?: throw ModelError.BadResponse("Tool calling缺少Name", inStream = streamed)
                    calls += Part.ToolCall(id, name, item.str("arguments")?.ifEmpty { null } ?: "{}")
                }
            }
        }
        if (text.isEmpty() && visible.isNotEmpty()) text.append(visible)
        val reason = (response["incomplete_details"] as? JsonObject)?.str("reason")
        Refusal.check(refusal || (incomplete && reason == Refusal.CHAT_FINISH))
        val withReasoning = if (reasoning.isNotEmpty() && calls.isNotEmpty()) {
            listOf(calls.first().copy(opaque = JsonArray(reasoning).toString())) + calls.drop(1)
        } else calls
        val parts = buildList {
            if (thinking.isNotEmpty()) add(Part.Thinking(thinking.toString()))
            if (text.isNotEmpty()) add(Part.Text(text.toString()))
            addAll(withReasoning)
        }
        val stop = when {
            calls.isNotEmpty() -> StopReason.ToolUse
            incomplete && reason == "max_output_tokens" -> StopReason.MaxTokens
            incomplete -> StopReason.Other
            else -> StopReason.EndTurn
        }
        return ModelReply(parts, stop, usageOf(response["usage"]))
    }

    private fun usageOf(el: JsonElement?): Usage? {
        val u = el as? JsonObject ?: return null
        fun int(o: JsonObject?, k: String) = (o?.get(k) as? JsonPrimitive)?.intOrNull
        val input = int(u, "input_tokens") ?: return null
        val cached = int(u["input_tokens_details"] as? JsonObject, "cached_tokens")
        val output = int(u, "output_tokens") ?: 0
        val reasoning = (int(u["output_tokens_details"] as? JsonObject, "reasoning_tokens") ?: 0).coerceIn(0, output)
        return Usage(input, output, (cached ?: 0).coerceAtMost(input), reasoning, cacheReported = cached != null)
    }
}

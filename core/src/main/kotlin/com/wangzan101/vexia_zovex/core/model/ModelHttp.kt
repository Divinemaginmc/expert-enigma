package com.wangzan101.vexia_zovex.core.model

import com.wangzan101.vexia_zovex.core.net.jsonObjectOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Conversations适配器以外也要照同一套Speak法报错的地方(比如Speech to text)用:发一个请求,把 HTTP Status和报错Content转成 [ModelError]。
 * 映射本身从各适配器原样搬来,适配器Change成调这里,避免两份各Change各的。
 */
object ModelHttp {
    class Reply(val status: Int, val retryAfter: String?, val body: String) {
        val ok: Boolean get() = status in 200..299
    }

    /** Send请求并读完Reply;网络Error抛 [ModelError.Network],Cancel协程会Cancel请求。 */
    suspend fun send(http: OkHttpClient, request: Request): Reply =
        HttpSupport.execute(http, request).let { Reply(it.status, it.retryAfter, it.body) }

    /**
     * OpenAI-compatibleAPI type(Conversations", "转写同一套)的错误映射。[model] 是请求的Model name。
     * None更具体Speak法的 HTTP 错误(>= 400)一律归 [ModelError.Server](MK-1 第 2 批:分类依Status码,不依 body 能否解析,
     * 备援链接得住);只有 HTTP 200 的Content解析不了才是 [ModelError.BadResponse]。
     */
    fun openAiError(status: Int, retryAfter: String?, body: String, model: String): ModelError =
        ModelAccessErrors.of(status, body, model) ?: reasoningEffortRejected(status, body) ?: when {
            status == 400 && errorCode(body) in Refusal.ERROR_CODES -> ModelError.ContentRefused()
            status == 401 -> ModelError.Auth()
            status == 402 || body.contains("insufficient_quota") -> ModelError.QuotaExceeded()
            status == 429 -> ModelError.RateLimited(HttpSupport.retryAfterMs(retryAfter, body))
            contextTooLong(status, body) -> ModelError.ContextTooLong()
            status == 404 -> ModelError.ModelNotFound(model, ModelAccessErrors.jsonDetail(body))
            status == 403 -> ModelError.Auth()
            else -> fallback(status, body)
        }

    /** 各家错误映射认不出具体原因时的收尾:5xx 是Server端错,其余 >= 400 带Up错误Details,不是错误码就是Reply读不懂。 */
    fun fallback(status: Int, body: String): ModelError = when {
        status in 500..599 -> ModelError.Server(status)
        status >= 400 -> ModelError.Server(status, ModelAccessErrors.detail(body))
        else -> ModelError.BadResponse("HTTP $status ${body.take(200)}")
    }

    /** 报错Content里的 `error.code`(None时取 `error.type`);读不出为 null。 */
    private fun errorCode(body: String): String? {
        val error = json.jsonObjectOrNull(body)?.get("error") as? JsonObject ?: return null
        return ((error["code"] ?: error["type"]) as? JsonPrimitive)?.contentOrNull
    }

    /** HTTP 200 SSE Medium的错误帧也按 HTTP 错误的分类交给Retry和备援。 */
    fun streamError(root: JsonObject): ModelError? {
        val error = root["error"] ?: return null
        val errorObject = error as? JsonObject
        val type = (errorObject?.get("type") as? JsonPrimitive)?.contentOrNull
            ?: (root["type"] as? JsonPrimitive)?.contentOrNull
        val detail = (errorObject?.get("message") as? JsonPrimitive)?.contentOrNull
        val code = (errorObject?.get("code") as? JsonPrimitive)?.contentOrNull
        if (code in Refusal.ERROR_CODES || type in Refusal.ERROR_CODES) return ModelError.ContentRefused()
        return when (type) {
            "rate_limit_error", "rate_limit_exceeded" -> ModelError.RateLimited(null)
            "overloaded_error" -> ModelError.Server(529, detail)
            // OpenAI-compatible的 server_error", "Anthropic 的 api_error 都是偶发的Up游故障,和 HTTP 5xx 一样可Retry。
            "server_error", "api_error" -> ModelError.Server(500, detail)
            else -> if (saysContextTooLong(error.toString())) ModelError.ContextTooLong()
            else ModelError.BadResponse(error.toString().take(200))
        }
    }

    /** HTTP 400 的报错Speak请求超出了Model的Context(见 [saysContextTooLong])。OpenAI-compatible", "Responses", "Anthropic 三种API type共用;本机跑的Server三种API type都可能开。 */
    fun contextTooLong(status: Int, body: String): Boolean = status == 400 && saysContextTooLong(body)

    /** HTTP 400 明确指出Thinking effort参数None效。只认参数名or完整的协议字段,不从任意“unsupported”Text猜。 */
    fun reasoningEffortRejected(status: Int, body: String): ModelError.ReasoningEffortRejected? {
        if (status != 400) return null
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val error = root?.get("error") as? JsonObject
        val param = (error?.get("param") as? JsonPrimitive)?.contentOrNull ?: (root?.get("param") as? JsonPrimitive)?.contentOrNull
        val lower = body.lowercase()
        val namesParameter = param in setOf("reasoning.effort", "reasoning_effort") ||
            (param == null && ("reasoning.effort" in lower || "reasoning_effort" in lower))
        val rejected = listOf("invalid", "unsupported", "not supported", "unknown").any { it in lower }
        return if (namesParameter && rejected) ModelError.ReasoningEffortRejected(ModelAccessErrors.detail(body)) else null
    }

    /**
     * 报错ContentSpeak请求超出了Model的Context。各家原话不同(`context_length_exceeded`", "「maximum context length」", "
     * 「exceeds the available context size」", "「is longer than the model's context length」", "「exceeds the context window」", "
     * 「is greater than the context length」", "带图时的「is longer than the maximum model length」…):
     * 认「超出 / 长于 / Large于 / max」后面不远处(同一句里)跟着Context的长度", "LargeSmall", "Up限", "窗口orModel长度,不分LargeSmall写;
     * 原来认的 `context_length`", "「maximum context」照旧;另认一个本机Server旧版的「loaded with context length of only」。
     * 只提到「context window」这类词不算:报错里可能回显了请求里的话。
     */
    internal fun saysContextTooLong(text: String): Boolean = CONTEXT_TOO_LONG.containsMatchIn(text)

    private val CONTEXT_TOO_LONG = Regex(
        " ""(?:exceed|longer than|larger than|greater than|max)[^.\n]{0,40}?(?:context[ _](?:length|size|limit|window)|model[ _]length)|context_length|maximum context|context length of only" "",
        RegexOption.IGNORE_CASE,
    )

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Gemini 对失效的 Key 回 HTTP 400(INVALID_ARGUMENT),原因写在Content里:`error.details[*].reason` 是
     * `API_KEY_INVALID`,or `error.message` 明Speak「API key not valid」。只有这两种才算 Key 失效;
     * 别的 400(参数非法", "Model name写错", "Content被拒等)不能被误判成鉴权问题。
     */
    fun isGeminiInvalidKey(status: Int, body: String): Boolean {
        if (status != 400) return false
        val error = json.jsonObjectOrNull(body)?.get("error") as? JsonObject
        val reasons = (error?.get("details") as? JsonArray)?.mapNotNull { detail ->
            ((detail as? JsonObject)?.get("reason") as? JsonPrimitive)?.contentOrNull
        }.orEmpty()
        if (reasons.any { it == "API_KEY_INVALID" }) return true
        val message = (error?.get("message") as? JsonPrimitive)?.contentOrNull ?: body
        return "API_KEY_INVALID" in message || "API key not valid" in message
    }

    /** Gemini 原生API type的错误映射。 */
    fun geminiError(status: Int, retryAfter: String?, body: String, model: String): ModelError {
        val err = json.jsonObjectOrNull(body)?.get("error") as? JsonObject
        val st = (err?.get("status") as? JsonPrimitive)?.contentOrNull.orEmpty()
        val msg = (err?.get("message") as? JsonPrimitive)?.contentOrNull ?: body
        val lower = msg.lowercase()
        ModelAccessErrors.of(status, body, model)?.let { return it }
        return when {
            status == 401 || status == 403 -> ModelError.Auth()
            // 失效的 Key 回的是 400 + API_KEY_INVALID,不是请求本身有问题:按鉴权Error处理,坏 Key 才会被耗尽并UseDown一把
            isGeminiInvalidKey(status, body) -> ModelError.Auth()
            // 这个Model额度为零的 429 Up面已认成用不了;其余 429 按可Retry限流处理(其限流与额度文案混用,None法可靠区分)
            status == 429 || st == "RESOURCE_EXHAUSTED" -> ModelError.RateLimited(HttpSupport.retryAfterMs(retryAfter, msg))
            status == 404 -> ModelError.ModelNotFound(model, ModelAccessErrors.jsonDetail(body))
            status == 413 || (status == 400 && lower.contains("token") &&
                (lower.contains("exceed") || lower.contains("too long") || lower.contains("maximum"))) -> ModelError.ContextTooLong()
            else -> fallback(status, body)
        }
    }
}

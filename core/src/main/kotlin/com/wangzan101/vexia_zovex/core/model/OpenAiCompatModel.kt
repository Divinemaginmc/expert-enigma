package com.wangzan101.vexia_zovex.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * OpenAI Chat Completions 兼容端点(DeepSeek/Qwen/Kimi/GLM/OpenRouter/本地Server等)。差异只放在 [capabilities]。
 *
 * 思考Content各家放的地方不同:`reasoning_content`", "`reasoning`,or者 `content` 是分块数组", "思考在 `thinking` 块里。
 * 收到的思考Remember从哪个Address", "哪个Location来的([ReasoningVia],存在 [Part.Thinking.opaque]),带Tools的请求原样放回原处:
 * 有的Providers要求Tool calling前后的思考接着回传,不回传就Refuse。只回传从这个Address收到的,别家给的思考不发
 * (不认这个字段的Providers不会收到它)。[reasoningField] 是Model list里写明的思考字段(`reasoning_content` or
 * `reasoning`):写明了的,来历不明的思考(旧Versions存Down的历史)也按它回传。
 * 选了Thinking effort时另发 `reasoning_effort`;Providers没在列表里写档位的,这里不会收到Value。
 *
 * ReplyUp限只在Model资料写明了Up限时发 `max_tokens`([OutputLimit.known]),没写明的按Server端Default。各家对它认法不一
 * (o 系列只认 `max_completion_tokens`,有的Providers有自己的Up限)。Calls方每轮只执行一个Tool calling时([SingleToolCall])
 * 带Tools的请求发 `parallel_tool_calls: false`,不少非官方Providers不认。这类可有可None的字段([OPTIONAL_FIELDS])Server端回 400(or 422,如 Mistral 不收多余字段)
 * 点了名时去掉再发一次,这个Model之后都Don’t send(见 [withoutRejectedFields]),不会因为它们让请求Error。
 * 给了 [promptCacheKey](Conversations的会话号)时发 `prompt_cache_key`,OpenAI 一系据此把同一段Conversations的请求路由到一处", "命MediumNotes词缓存;
 * 它也是可选字段,不认的Providers照Up面去掉。
 */
class OpenAiCompatModel(
    baseUrl: String,
    private val apiKey: String?,
    private val model: String,
    override val capabilities: Capabilities,
    private val http: OkHttpClient,
    reasoningField: String? = null,
    /** 每个请求都带的头(客户端标识", "Providers要的会话号等,见 [ClientHeaders]);Key 的头由适配器自己加。 */
    private val headers: Map<String, String> = emptyMap(),
    /** User选的Thinking effort(`reasoning_effort`);null 不发。 */
    private val reasoningEffort: String? = null,
    private val keySupplier: (() -> String?)? = null,
    /** 每把密钥的结果交给密钥池记账:被拒(429/401/403)带Up HTTP Status码,用OK了报一声(见 [KeyLedger])。 */
    private val keyLedger: KeyLedger? = null,
    /** 发作 `prompt_cache_key` 的Conversations会话号;null 不发。 */
    private val promptCacheKey: String? = null,
) : StreamingChatModel {
    override val name: String get() = model
    private val endpoint = baseUrl.trimEnd('/') + "/chat/completions"
    private val declaredVia = ReasoningVia.ofField(reasoningField)
    private val json = Json { ignoreUnknownKeys = true }
    private val maxTokens = OutputLimit.known(capabilities)
    /** Server端拒过的可选字段([OPTIONAL_FIELDS]),之后不再发。每个任务建一个Model,可能几个协程同时用。 */
    private val rejectedFields: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /**
     * 这个端点的非流式Reply认了「要CallsTools」(`finishReason: tool_calls`)却给不出 `tool_calls`
     * (AgentScope Platform 一类兼容端点的非流式通道转Use有缺陷)。置位后所有请求都走流式,流式通道是完整的。
     */
    private val streamForToolCalls = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun resolveKey(): String? = keySupplier?.invoke()?.takeIf { it.isNotBlank() } ?: apiKey

    private companion object {
        val MARKABLE_ROLES = setOf("system", "user", "tool")
        val EPHEMERAL = buildJsonObject { put("type", "ephemeral") }
        /** SSE 的Last一件:收到它才算Speak完。 */
        const val STREAM_DONE = "[DONE]"
        const val MAX_TOKENS = "max_tokens"
        const val PARALLEL_TOOL_CALLS = "parallel_tool_calls"
        const val PROMPT_CACHE_KEY = "prompt_cache_key"
        /** 不发也能用", "Server端不认时可以去掉的字段。 */
        val OPTIONAL_FIELDS = listOf(MAX_TOKENS, PARALLEL_TOOL_CALLS, PROMPT_CACHE_KEY)
    }

    override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
        // 这个端点认了「要CallsTools」却不给 tool_calls(见 [streamForToolCalls]):流式通道是完整的,
        // Switch流式Resend一次,并把这点的请求都Change走流式,之后不再浪费这一次非流式请求。
        if (streamForToolCalls.get()) return completeStreaming(system, messages, tools) {}
        val reply = completeOnce(system, messages, tools)
        if (reply.stopReason == StopReason.ToolUse && reply.parts.none { it is Part.ToolCall }) {
            streamForToolCalls.set(true)
            return completeStreaming(system, messages, tools) {}
        }
        return reply
    }

    /** 一次非流式请求;Reply其实是 SSE 时按流读完再拼。 */
    private suspend fun completeOnce(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
        val single = SingleToolCall.active()
        val response = requestWithKeyRotation(::resolveKey, keyLedger, ::mapError) { key ->
            withoutRejectedFields(tools, single) { omit -> HttpSupport.execute(http, request(system, messages, tools, stream = false, omit = omit, single = single, key = key)) }
        }
        val (status, retryAfter, text) = response
        if (status !in 200..299) throw mapError(status, retryAfter, text)
        // 有的兼容端点不守 OpenAI 的DefaultValue:没让流式也照样回 SSE(本地", "局域网Up的Self-hostedServer常见)。按流读完再拼,别把 `data:` 当成坏 JSON。
        if (!looksLikeEvents(text)) return parse(text)
        val stream = OpenAiStream({}, ::parseUsage, ::thinking)
        response.replay(eventsOf(text), stream::accept)
        return stream.finish()
    }

    override suspend fun completeStreaming(
        system: String, messages: List<Message>, tools: List<ToolSpec>, onText: (String) -> Unit,
    ): ModelReply {
        var stream = OpenAiStream(onText, ::parseUsage, ::thinking)
        val single = SingleToolCall.active()
        val response = requestWithKeyRotation(::resolveKey, keyLedger, ::mapError) { key ->
            withoutRejectedFields(tools, single) { omit ->
                stream = OpenAiStream(onText, ::parseUsage, ::thinking)
                var raw = HttpSupport.stream(http, request(system, messages, tools, stream = true, omit = omit, single = single, key = key), stream::accept)
                if (raw.status == 400 && raw.body.contains("stream_options")) {
                    // 一些兼容端点能流式Generate，却None用量选项。
                    stream = OpenAiStream(onText, ::parseUsage, ::thinking)
                    raw = HttpSupport.stream(http, request(system, messages, tools, stream = true, includeUsage = false, omit = omit, single = single, key = key), stream::accept)
                }
                raw
            }
        }
        val (status, retryAfter, text) = response
        if (status !in 200..299) {
            // Not supported流式传输的兼容端点仍可按原API typeDone任务;但已经因为非流式缺 tool_calls Switch流式的端点
            // 两条路都不成,直接报错,别在两者之间来回Resend
            if (status == 400 && text.contains("stream", ignoreCase = true) && !streamForToolCalls.get()) {
                return complete(system, messages, tools).also {
                    it.parts.filterIsInstance<Part.Text>().joinToString(" ") { part -> part.text }.takeIf(String::isNotEmpty)?.let(onText)
                }
            }
            throw mapError(status, retryAfter, text)
        }
        if (text.isNotEmpty()) return parse(text).also { reply ->
            reply.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }.takeIf(String::isNotEmpty)?.let(onText)
        }
        return stream.finish()
    }

    /**
     * 发一次;这次带了的可选字段([OPTIONAL_FIELDS])被Server端回 400 or 422 点了名(不认这个字段,or数超过这个Model的Up限)时,
     * 去掉它再发,之后的请求都Don’t send,按Server端Default。每个字段最多去一次。[send] 收到的是这次不发的字段。
     */
    private suspend fun withoutRejectedFields(
        tools: List<ToolSpec>, single: Boolean, send: suspend (omit: Set<String>) -> RawResponse,
    ): RawResponse {
        val sent = OPTIONAL_FIELDS.filter { field ->
            when (field) {
                MAX_TOKENS -> maxTokens != null
                PARALLEL_TOOL_CALLS -> single && tools.isNotEmpty()
                PROMPT_CACHE_KEY -> promptCacheKey != null
                else -> false
            }
        }
        while (true) {
            val omit = rejectedFields.toSet()
            val response = send(omit)
            if (response.status != 400 && response.status != 422) return response
            val named = sent.firstOrNull { it !in omit && response.body.contains(it) } ?: return response
            rejectedFields += named
        }
    }

    private suspend fun request(
        system: String, messages: List<Message>, tools: List<ToolSpec>, stream: Boolean, includeUsage: Boolean = true,
        omit: Set<String>, single: Boolean, key: String? = resolveKey(),
    ): Request {
        val payload = buildJsonObject {
            put("model", model)
            if (MAX_TOKENS !in omit) maxTokens?.let { put(MAX_TOKENS, it) }
            reasoningEffort?.let { put("reasoning_effort", it) }
            // 思考只在带Tools的请求里回传(Tool calling一步接一步时要接着Think);Don’t sendTools的旁路Calls不需要
            val replayReasoning = tools.isNotEmpty()
            // 末尾每次都变的 uncached Messages不参与Mark:移动的缓存Mark落在它们前面
            val stable = messages.size - messages.takeLastWhile { it.uncached }.size
            val wire = listOf(buildJsonObject { put("role", "system"); put("content", system) }) +
                messages.take(stable).flatMap { serialize(it, replayReasoning) }
            val tail = messages.drop(stable).flatMap { serialize(it, replayReasoning) }
            put("messages", JsonArray((if (capabilities.promptCaching == PromptCaching.Explicit) withCacheMarks(wire) else wire) + tail))
            if (tools.isNotEmpty()) putJsonArray("tools") { tools.forEach { add(toolJson(it)) } }
            if (single && tools.isNotEmpty() && PARALLEL_TOOL_CALLS !in omit) put(PARALLEL_TOOL_CALLS, false)
            if (PROMPT_CACHE_KEY !in omit) promptCacheKey?.let { put(PROMPT_CACHE_KEY, it) }
            if (stream) {
                put("stream", true)
                if (includeUsage) putJsonObject("stream_options") { put("include_usage", true) }
            } else {
                // 写明不要流式:省掉这一项时有的兼容端点Default按 SSE 回
                put("stream", false)
            }
        }
        return Request.Builder().url(endpoint)
            .header("Accept", if (stream) "text/event-stream" else "application/json")
            .postInference(InferenceProtocol.Chat, payload)
            .build().withHeaders(headers, key)
    }

    /**
     * 显式缓存:标在系统Notes词Up(每次都一样),再标在Last一条能标的MessagesUp(缓存到这次为止的整段Conversations,
     * Down一次请求的开头与它相同时就从缓存取)。Server端从Mark往回找相同的开头,所以较早的Messages不能被Change写。
     * Content是字符串的Use成一段Text块再标;助手Messages(可能只有Tool calling)不标。
     */
    private fun withCacheMarks(wire: List<JsonObject>): List<JsonObject> {
        val last = wire.indexOfLast { (it["role"] as? JsonPrimitive)?.contentOrNull in MARKABLE_ROLES && it["content"] !is JsonNull }
        return wire.mapIndexed { i, m -> if (i == 0 || i == last) marked(m) else m }
    }

    private fun marked(m: JsonObject): JsonObject {
        val blocks = when (val c = m["content"]) {
            is JsonPrimitive -> listOf(buildJsonObject { put("type", "text"); put("text", c.content) })
            is JsonArray -> c.map { it.jsonObject }
            else -> return m
        }
        if (blocks.isEmpty()) return m
        val withMark = blocks.dropLast(1) + JsonObject(blocks.last() + ("cache_control" to EPHEMERAL))
        return JsonObject(m + ("content" to JsonArray(withMark)))
    }

    private fun mapError(status: Int, retryAfter: String?, body: String): ModelError = ModelHttp.openAiError(status, retryAfter, body, model)

    private fun toolJson(t: ToolSpec): JsonObject = buildJsonObject {
        put("type", "function")
        putJsonObject("function") {
            put("name", t.name)
            put("description", t.description)
            put("parameters", try { json.parseToJsonElement(t.parametersJsonSchema) } catch (e: Exception) {
                throw IllegalArgumentException("Tools ${t.name} 的参数 schema 不是合法 JSON", e)
            })
        }
    }

    /** 一条内部Messages可能Expand成多条线UpMessages(tool 结果各占一条,Images只能放 user Messages)。 */
    private fun serialize(m: Message, replayReasoning: Boolean): List<JsonObject> {
        if (m.role == Role.Assistant) return listOf(assistantJson(m, replayReasoning))
        val out = mutableListOf<JsonObject>()
        m.parts.filterIsInstance<Part.ToolResult>().forEach { r ->
            out += buildJsonObject {
                put("role", "tool"); put("tool_call_id", r.callId); put("content", r.content)
            }
        }
        val rest = m.parts.filter { it is Part.Text || it is Part.Image }
        if (rest.isNotEmpty()) {
            val role = if (m.role == Role.System) "system" else "user"
            val hasImage = rest.any { it is Part.Image } && capabilities.vision
            out += buildJsonObject {
                put("role", role)
                if (!hasImage) {
                    put("content", rest.joinToString("\n") { textOf(it) })
                } else {
                    putJsonArray("content") {
                        rest.forEach { p ->
                            add(buildJsonObject {
                                if (p is Part.Image) {
                                    put("type", "image_url")
                                    putJsonObject("image_url") { put("url", "data:${p.mime};base64,${p.pngBase64}") }
                                } else {
                                    put("type", "text"); put("text", textOf(p))
                                }
                            })
                        }
                    }
                }
            }
        }
        return out
    }

    private fun textOf(p: Part): String = when (p) {
        is Part.Text -> p.text
        is Part.Image -> "[screenshot omitted: the current model cannot see images]"
        else -> " "
    }

    /** 收到的一段思考:Remember这个Address和收到它的Location,回放时认得。 */
    private fun thinking(text: String, via: ReasoningVia) = Part.Thinking(text, via.tag(endpoint))

    /** 这条助手Messages里能回传给这个Address的思考和放回哪里:从这里收到的按收到的Location;来历不明的按列表写明的字段;都None为 null。 */
    private fun replayable(m: Message): Pair<String, ReasoningVia>? {
        val parts = m.parts.filterIsInstance<Part.Thinking>()
        val own = parts.mapNotNull { p -> ReasoningVia.of(p.opaque, endpoint)?.let { p.text to it } }
        if (own.isNotEmpty()) return own.joinToString(" ") { it.first } to own.first().second
        val declared = declaredVia ?: return null
        val untagged = parts.filter { it.opaque == null }.joinToString(" ") { it.text }
        return if (untagged.isEmpty()) null else untagged to declared
    }

    private fun assistantJson(m: Message, replayReasoning: Boolean): JsonObject {
        val text = m.parts.filterIsInstance<Part.Text>().joinToString("\n") { it.text }
        val calls = m.parts.filterIsInstance<Part.ToolCall>()
        val replay = if (replayReasoning) replayable(m) else null
        return buildJsonObject {
            put("role", "assistant")
            when {
                // 分块的那家要整条原样放回:思考块在前,Text块在后
                replay?.second == ReasoningVia.ThinkingChunks -> putJsonArray("content") {
                    addJsonObject {
                        put("type", "thinking")
                        putJsonArray("thinking") { addJsonObject { put("type", "text"); put("text", replay.first) } }
                    }
                    if (text.isNotEmpty()) addJsonObject { put("type", "text"); put("text", text) }
                }
                text.isEmpty() && calls.isNotEmpty() -> put("content", JsonNull)
                else -> put("content", text)
            }
            replay?.second?.field?.let { put(it, replay.first) }
            if (calls.isNotEmpty()) putJsonArray("tool_calls") {
                calls.forEach { c ->
                    add(buildJsonObject {
                        put("id", c.id); put("type", "function")
                        putJsonObject("function") { put("name", c.name); put("arguments", ToolArgs.wire(c.argsJson)) }
                    })
                }
            }
        }
    }

    /** 整份Reply是 SSE(`data: …` 一件件)还是一份 JSON。 */
    private fun looksLikeEvents(body: String): Boolean {
        val head = body.trimStart()
        return head.startsWith("data:") || head.startsWith("event:")
    }

    /** 把整份 SSE Reply拆成一件件事件;Content已经收完,缺UntilMark时补一个,当作WorksSpeak完。 */
    private fun eventsOf(body: String): List<String> {
        val out = mutableListOf<String>()
        val framer = SseFramer()
        body.lineSequence().forEach { line -> framer.feed(line)?.let { out += it } }
        framer.flush()?.let { out += it }
        if (out.lastOrNull() != STREAM_DONE) out += STREAM_DONE
        return out
    }

    private fun parse(text: String): ModelReply {
        try {
            val root = json.parseToJsonElement(text).jsonObject
            val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: throw ModelError.BadResponse("缺少 choices")
            val msg = choice["message"]?.jsonObject ?: throw ModelError.BadResponse("缺少 message")
            val parts = mutableListOf<Part>()
            ReasoningVia.fields.firstNotNullOfOrNull { via ->
                (msg[via.field!!] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { it to via }
            }?.let { (t, via) -> parts += thinking(t, via) }
            // 有的兼容端点(AgentScope Platform)的非流式Reply用 camelCase 字段:正文在 `stringContent`,
            // `content` 给的是空串(不是 null),所以按「空就UseNext match」取
            val content = when (val c = msg["content"]) {
                is JsonPrimitive -> c.takeIf { !it.contentOrNull.isNullOrEmpty() } ?: msg["stringContent"]
                else -> c ?: msg["stringContent"]
            }
            when (content) {
                is JsonArray -> {
                    val chunks = ContentChunks.of(content)
                    if (chunks.thinking.isNotEmpty() && parts.isEmpty()) parts += thinking(chunks.thinking, ReasoningVia.ThinkingChunks)
                    if (chunks.text.isNotEmpty()) parts += Part.Text(chunks.text)
                }
                is JsonPrimitive -> content.contentOrNull?.takeIf { it.isNotEmpty() }?.let { parts += Part.Text(it) }
                else -> {}
            }
            ((msg["tool_calls"] ?: msg["toolCalls"]) as? JsonArray)?.forEach { el ->
                val c = el.jsonObject
                val fn = c["function"]!!.jsonObject
                parts += Part.ToolCall(
                    c["id"]!!.jsonPrimitive.content,
                    fn["name"]!!.jsonPrimitive.content,
                    // 有的适配器对None参数的Tools给空串:当成 `{}`,否则Calls方按 JSON 解析会Error
                    fn["arguments"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "{}",
                )
            }
            // 同Up:认 `finish_reason`,也认 camelCase 的 `finishReason`
            val finish = ((choice["finish_reason"] ?: choice["finishReason"]) as? JsonPrimitive)?.contentOrNull
            Refusal.check(finish == Refusal.CHAT_FINISH || !(msg["refusal"] as? JsonPrimitive)?.contentOrNull.isNullOrEmpty())
            val stop = when (finish) {
                "stop" -> StopReason.EndTurn
                "tool_calls", "function_call" -> StopReason.ToolUse
                "length" -> StopReason.MaxTokens
                else -> if (parts.any { it is Part.ToolCall }) StopReason.ToolUse else StopReason.Other
            }
            // 有的Model会把Tool callingMark直接吐进正文:先还原成Calls,还原不了就剥掉,别把乱码交给界面(见 LeakedToolMarkup)
            return LeakedToolMarkup.repair(ModelReply(parts, stop, parseUsage(root["usage"])))
        } catch (e: ModelError) {
            throw e
        } catch (e: Exception) {
            throw ModelError.BadResponse(e.message.orEmpty().take(200), e)
        }
    }

    private fun parseUsage(el: JsonElement?): Usage? {
        val u = el as? JsonObject ?: return null
        // snake_case 是 OpenAI 的写法,camelCase(AgentScope Platform 一类的非流式Reply)一起认
        fun int(o: JsonObject?, vararg keys: String): Int? =
            keys.firstNotNullOfOrNull { k -> (o?.get(k) as? JsonPrimitive)?.intOrNull }
        // 兼容API type有两种命Medium字段名;按字段是否存在取Value
        val hit = int(u, "prompt_cache_hit_tokens")
        val miss = int(u, "prompt_cache_miss_tokens")
        val inT = int(u, "prompt_tokens", "promptTokens") ?: if (hit != null && miss != null) hit + miss else return null
        val outT = int(u, "completion_tokens", "completionTokens") ?: 0
        val detail = int(u["prompt_tokens_details"] as? JsonObject ?: u["promptTokensDetails"] as? JsonObject, "cached_tokens", "cachedTokens")
        val cached = maxOf(detail ?: 0, hit ?: 0).coerceAtMost(inT)
        // completion_tokens 含思考;有的Providers在 completion_tokens_details.reasoning_tokens 里单独报
        val reasoning = (int(u["completion_tokens_details"] as? JsonObject ?: u["completionTokensDetails"] as? JsonObject, "reasoning_tokens", "reasoningTokens") ?: 0).coerceIn(0, outT)
        return Usage(inT, outT, cached, reasoning, cacheReported = detail != null || hit != null)
    }
}

/** Chat Completions 的 delta 可以把同一个Tools的Name与参数拆成多帧。 */
private class OpenAiStream(
    private val onText: (String) -> Unit,
    private val usageOf: (JsonElement?) -> Usage?,
    private val thinkingOf: (String, ReasoningVia) -> Part.Thinking,
) {
    private data class Call(val id: StringBuilder = StringBuilder(), val name: StringBuilder = StringBuilder(),
        val args: StringBuilder = StringBuilder())

    private val json = Json { ignoreUnknownKeys = true }
    private val visible = StringBuilder()
    private val thinking = StringBuilder()
    private var thinkingVia: ReasoningVia? = null
    private val calls = sortedMapOf<Int, Call>()
    private var usage: Usage? = null
    private var reason: String? = null
    private var done = false
    private var chunks = 0
    private var refused = false

    fun accept(data: String): Boolean {
        if (data == "[DONE]") { done = true; return true }
        val root = try { json.parseToJsonElement(data).jsonObject }
        catch (e: Exception) { throw ModelError.BadResponse("流式响应不是合法 JSON", e, inStream = true) }
        // 有的Server流式请求一开头就Error时回 200,也要按错误类型接入Retry与备援
        ModelHttp.streamError(root)?.let { throw it }
        chunks++
        usageOf(root["usage"])?.let { usage = it }
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return false
        (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotEmpty)?.let { reason = it }
        val delta = choice["delta"] as? JsonObject ?: return false
        if (!(delta["refusal"] as? JsonPrimitive)?.contentOrNull.isNullOrEmpty()) refused = true
        ReasoningVia.fields.forEach { via ->
            (delta[via.field!!] as? JsonPrimitive)?.contentOrNull?.let { appendThinking(it, via) }
        }
        when (val content = delta["content"]) {
            is JsonArray -> {
                val chunks = ContentChunks.of(content)
                if (chunks.thinking.isNotEmpty()) appendThinking(chunks.thinking, ReasoningVia.ThinkingChunks)
                appendVisible(chunks.text)
            }
            is JsonPrimitive -> content.contentOrNull?.let(::appendVisible)
            else -> {}
        }
        (delta["tool_calls"] as? JsonArray)?.forEach { item ->
            val obj = item as? JsonObject ?: return@forEach
            val index = (obj["index"] as? JsonPrimitive)?.intOrNull ?: return@forEach
            val call = calls.getOrPut(index, ::Call)
            (obj["id"] as? JsonPrimitive)?.contentOrNull?.let { call.id.append(it) }
            val fn = obj["function"] as? JsonObject
            (fn?.get("name") as? JsonPrimitive)?.contentOrNull?.let { call.name.append(it) }
            (fn?.get("arguments") as? JsonPrimitive)?.contentOrNull?.let { call.args.append(it) }
        }
        return done
    }

    /** 一次Reply里思考只按最先收到的Location记(同一家不会UseLocation;两个字段都给时只记一份)。 */
    private fun appendThinking(t: String, via: ReasoningVia) {
        if (t.isEmpty()) return
        if (thinkingVia == null) thinkingVia = via
        if (via == thinkingVia) thinking.append(t)
    }

    private fun appendVisible(t: String) {
        if (t.isEmpty()) return
        visible.append(t)
        // Preview也先剥一遍:Model把Tool callingMark吐进正文时,别让User看着乱码流过去
        onText(LeakedToolMarkup.stripMarkup(visible.toString()))
    }

    fun finish(): ModelReply {
        // 收到 finish_reason 就算Reply完整:有的兼容端点不发 [DONE]。两样都None是Connecting途被断开
        if (!done && reason == null) throw ModelError.StreamCut()
        if (chunks == 0) throw ModelError.BadResponse("流式响应NoneContent", inStream = true)
        Refusal.check(refused || reason == Refusal.CHAT_FINISH)
        val parts = buildList<Part> {
            thinkingVia?.takeIf { thinking.isNotEmpty() }?.let { add(thinkingOf(thinking.toString(), it)) }
            if (visible.isNotEmpty()) add(Part.Text(visible.toString()))
            calls.values.forEach { c ->
                if (c.name.isEmpty() || c.id.isEmpty()) throw ModelError.BadResponse("Tool calling流缺少Nameor编号", inStream = true)
                add(Part.ToolCall(c.id.toString(), c.name.toString(), c.args.toString().ifEmpty { "{}" }))
            }
        }
        val stop = when (reason) {
            "stop" -> StopReason.EndTurn
            "tool_calls", "function_call" -> StopReason.ToolUse
            "length" -> StopReason.MaxTokens
            else -> if (calls.isNotEmpty()) StopReason.ToolUse else StopReason.Other
        }
        return LeakedToolMarkup.repair(ModelReply(parts, stop, usage))
    }
}

/**
 * 兼容API type把思考放在哪:[field] 是助手MessagesUp的字段名;[ThinkingChunks] 是 `content` 为分块数组", "思考在 `thinking` 块里。
 * 记在 [Part.Thinking.opaque] 里的是 `{"endpoint":…,"via":…}`。
 */
internal enum class ReasoningVia(val wire: String, val field: String?) {
    ReasoningContent("reasoning_content", "reasoning_content"),
    Reasoning("reasoning", "reasoning"),
    ThinkingChunks("thinking_chunks", null);

    fun tag(endpoint: String): String = buildJsonObject { put("endpoint", endpoint); put("via", wire) }.toString()

    companion object {
        /** 放在Messages字段Up的几种,按这个次序认(两个都给时取 `reasoning_content`)。 */
        val fields = listOf(ReasoningContent, Reasoning)

        fun ofField(name: String?): ReasoningVia? = fields.firstOrNull { it.field == name }

        /** [opaque] 是从 [endpoint] 收到的思考时给出它的Location;别处来的", "认不出的为 null。 */
        fun of(opaque: String?, endpoint: String): ReasoningVia? {
            val o = opaque?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return null
            if ((o["endpoint"] as? JsonPrimitive)?.contentOrNull != endpoint) return null
            val via = (o["via"] as? JsonPrimitive)?.contentOrNull
            return entries.firstOrNull { it.wire == via }
        }
    }
}

/** `content` 是分块数组时:`text` 块拼成Answer,`thinking` 块(里面又是 `text` 块)拼成思考。别的块不认。 */
private class ContentChunks(val text: String, val thinking: String) {
    companion object {
        fun of(content: JsonArray): ContentChunks {
            val text = StringBuilder()
            val thinking = StringBuilder()
            content.forEach { el ->
                val c = el as? JsonObject ?: return@forEach
                when ((c["type"] as? JsonPrimitive)?.contentOrNull) {
                    "text" -> (c["text"] as? JsonPrimitive)?.contentOrNull?.let(text::append)
                    "thinking" -> when (val t = c["thinking"]) {
                        is JsonArray -> t.forEach { inner ->
                            ((inner as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull?.let(thinking::append)
                        }
                        is JsonPrimitive -> t.contentOrNull?.let(thinking::append)
                        else -> {}
                    }
                }
            }
            return ContentChunks(text.toString(), thinking.toString())
        }
    }
}

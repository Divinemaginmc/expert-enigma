package com.wangzan101.vexia_zovex.core.model.usage

import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.StreamingChatModel
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.model.Usage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.time.Instant

/** 一次Calls是为哪个Roles发的。存储里记 [key];认不出的 key(以后的Versions写的)读成 [Other]。 */
enum class UsagePurpose(val key: String) {
    Main("main"), Vision("vision"), Light("light"), Other("other"), Proactive("proactive");

    companion object {
        fun of(role: ModelRole): UsagePurpose = when (role) {
            ModelRole.Main -> Main
            ModelRole.Vision -> Vision
            ModelRole.Light -> Light
        }

        fun of(key: String): UsagePurpose = entries.firstOrNull { it.key == key } ?: Other
    }
}

/** 一个Model是谁的", "为哪个Roles建的:记用量时原样带Up。[providerName] 是建Model时Providers的Name(Providers删了也留着)。 */
data class UsageSource(
    val providerId: String, val providerName: String, val model: String, val purpose: UsagePurpose,
    /** 这个Model走的Providers的计价(见 [Tariffs]);None价目为 null。 */
    val tariff: Tariff? = null,
)

/**
 * 一次逻辑Calls的结果:[usage] 为 null 表示ProvidersNo usage reported(orCallsError),不估 token。
 * [httpAttempts] 是这次Calls实际Send的Reasoning请求数;两参数形式保留给不关心请求数的观察者。
 */
fun interface UsageSink {
    fun record(source: UsageSource, usage: Usage?)

    fun record(source: UsageSource, usage: Usage?, httpAttempts: Int) = record(source, usage)
}

/**
 * 给Model套Up计量:每次 [ChatModel.complete](及逐段Text的那一路)Until都记一笔,OK且带用量的记 token。
 * 适配器为兼容Server而Resend的每个 HTTP 请求都计入次数,最终Reply的 token 只记一次;没发请求的本地Error不算 HTTP 请求。
 * 对Calls方透明:Name", "Capabilities照旧,异常原样抛出,逐段Text照常回调;原ModelSupported逐段Text,套Up的也Supported。
 * 记账本身Error不影响Calls。
 */
fun ChatModel.metered(
    source: UsageSource, sink: UsageSink,
    /**
     * 适配器在同一次Calls里再发一个请求(兼容Retry", "Refresh令牌后Resend)之前调,第二个参数是这次Calls已经Send的请求数——
     * 它们要等这次CallsUntil才记进账本,按次数设Up限的Calls方得自己把它们加Up。抛出就不再发,这次Calls以这个错误Until。
     */
    beforeRetry: (UsageSource, Int) -> Unit = { _, _ -> },
    beforeCall: (UsageSource) -> Unit = {},
): ChatModel =
    if (this is StreamingChatModel) MeteredStreamingModel(this, source, sink, beforeCall, beforeRetry)
    else MeteredModel(this, source, sink, beforeCall, beforeRetry)

private open class MeteredModel(
    private val inner: ChatModel,
    protected val source: UsageSource,
    protected val sink: UsageSink,
    private val beforeCall: (UsageSource) -> Unit,
    private val beforeRetry: (UsageSource, Int) -> Unit,
) : ChatModel {
    override val capabilities get() = inner.capabilities
    override val name: String get() = inner.name

    override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply =
        counted(system, messages, tools) { inner.complete(system, messages, tools) }

    protected suspend fun counted(system: String, messages: List<Message>, tools: List<ToolSpec>, call: suspend () -> ModelReply): ModelReply {
        // 在一次运行里Calls的,也记到这次运行名Down(见 RunUsageTally)
        val context = currentCoroutineContext()
        val tally = context[RunUsageTally]
        val conversation = context[ConversationMeter]
        beforeCall(source)
        val step = context[ConversationMeter.MainRequest]?.step
        if (step != null && conversation != null) {
            runCatching { conversation.request(RequestComposition.estimate(name, step, capabilities.contextTokens, system, tools, messages)) }
        }
        val attempts = ModelHttpAttempts { started -> beforeRetry(source, started) }
        val startedAt = tally?.cost?.let { Instant.now() }
        val reply = try {
            withContext(attempts) { call() }
        } catch (e: Throwable) {
            runCatching { conversation?.record(null, attempts.started) }
            note(null, tally, attempts.started, startedAt)
            throw e
        }
        runCatching { conversation?.record(reply.usage, attempts.started) }
        note(reply.usage, tally, attempts.started, startedAt)
        return reply
    }

    private fun note(usage: Usage?, tally: RunUsageTally?, httpAttempts: Int, startedAt: Instant?) {
        runCatching { sink.record(source, usage, httpAttempts) }
        tally?.add(usage, httpAttempts)
        if (startedAt != null) tally?.cost?.add(source.tariff, source.model, startedAt, usage, httpAttempts)
    }
}

private class MeteredStreamingModel(
    private val inner: StreamingChatModel,
    source: UsageSource,
    sink: UsageSink,
    beforeCall: (UsageSource) -> Unit,
    beforeRetry: (UsageSource, Int) -> Unit,
) : MeteredModel(inner, source, sink, beforeCall, beforeRetry), StreamingChatModel {
    override suspend fun completeStreaming(
        system: String, messages: List<Message>, tools: List<ToolSpec>, onText: (String) -> Unit,
    ): ModelReply = counted(system, messages, tools) { inner.completeStreaming(system, messages, tools, onText) }
}

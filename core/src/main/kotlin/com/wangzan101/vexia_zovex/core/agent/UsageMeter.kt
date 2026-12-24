package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.TokenEstimate
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.Usage
import kotlin.math.ceil

/**
 * Down一次请求整份有多Large(系统Notes词 + Tools定义 + Messages,和 [ContextLimits] 同一口径),固定开销只算一次:
 *
 * - 有锚点(同一ModelRecent一条带真实用量的Reply):那次请求的Input token(Providers报的,已含当时的Notes词和Tools定义)
 *   + 这条Reply里会再Send去的Output(Output减去Providers单独报出的思考 token,思考不算Context增长)
 *   + 其后Messages的估算 + 固定开销自那次以来的变化(Expand了一组Tools之类)的估算。
 * - None锚点(第一步", "Use了Model", "刚压缩过):Messages + 固定开销,All估算。
 *
 * 估算一律是 [TokenEstimate] 乘同一个校准比Value [scale](见 [ContextCompressor.scale])。
 */
internal object UsageMeter {
    /** 一条Reply的真实用量,和Send那次请求时固定开销的估算(未乘比Value)。 */
    data class Anchor(val usage: Usage, val overhead: Int)

    fun of(messages: List<Message>, overhead: Int, scale: Double, anchorOf: (Message) -> Anchor? = { null }): Int {
        val at = messages.indexOfLast { it.role == Role.Assistant && anchorOf(it) != null }
        if (at < 0) return estimate(TokenEstimate.of(messages) + overhead, scale)
        val a = anchorOf(messages[at])!!
        val later = TokenEstimate.of(messages.subList(at + 1, messages.size)) + (overhead - a.overhead)
        return a.usage.inputTokens + resent(a.usage) + estimate(later, scale)
    }

    /** Reply里Down一次会作为Input再Send去的部分:Output减去单独报出的思考 token。 */
    fun resent(u: Usage): Int = (u.outputTokens - u.reasoningTokens).coerceAtLeast(0)

    fun estimate(tokens: Int, scale: Double): Int = ceil(tokens * scale).toInt()
}

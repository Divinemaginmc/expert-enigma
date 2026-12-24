package com.wangzan101.vexia_zovex.core.model

/**
 * 一次Reply最多给多少 token:四个Conversations适配器的ReplyUp限", "Context给Output的预留([com.wangzan101.vexia_zovex.core.agent.ContextLimits])
 * 都从这里取同一个数,主任务和旁路Calls(判意图", "判结局", "摘要…)走的是同一批适配器,也就同一个数。
 *
 * - Model资料写明了Up限([Capabilities.maxOutputTokens])的用它;不知道的用 [DEFAULT]。
 * - 都不超过 [CAP],也不超过Context窗口的四分之一:ReplyUp限越Large,能给Input的窗口越Small(多数Server端要求Input + ReplyUp限不超过窗口),
 *   [CAP] 已经足够一次写Down整个Files", "存一个Mini apps,思考开着时思考也占这份额度。
 *
 * 协议Up必须给数的(Anthropic 的 `max_tokens` 必填)用 [of];可以不给的(Chat Completions", "generateContent", "Responses)
 * 只在资料写明了Up限时用 [known] Send,没写明的按Server端Default,免得超过某个Model的Up限被拒。
 */
object OutputLimit {
    /** 不知道ModelUp限时的ReplyUp限:主流Model的Up限都不Low于它(此前 4096 会把Write file一类的Large参数Tool calling截断)。 */
    const val DEFAULT = 32_000

    /** ReplyUp限的封顶:资料写的Up限再Large也不超过它,免得为Output预留太多窗口。 */
    const val CAP = 64_000

    /** 资料写明了Up限时的ReplyUp限(限在 [CAP] 和窗口四分之一以内);不知道为 null。 */
    fun known(caps: Capabilities): Int? = known(caps.contextTokens, caps.maxOutputTokens)

    /** 一定要给一个数时的ReplyUp限:[known],不知道用 [DEFAULT](同样限在窗口四分之一以内)。 */
    fun of(caps: Capabilities): Int = of(caps.contextTokens, caps.maxOutputTokens)

    fun known(window: Int, maxOutput: Int?): Int? = maxOutput?.takeIf { it > 0 }?.let { clamp(it, window) }

    fun of(window: Int, maxOutput: Int?): Int = known(window, maxOutput) ?: clamp(DEFAULT, window)

    private fun clamp(tokens: Int, window: Int): Int {
        val capped = minOf(tokens, CAP)
        return if (window > 0) minOf(capped, window / 4) else capped
    }
}

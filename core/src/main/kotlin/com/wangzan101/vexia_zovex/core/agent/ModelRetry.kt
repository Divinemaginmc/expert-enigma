package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.net.RateLimitGovernor
import kotlinx.coroutines.delay

/**
 * 一次Calls里同一个ModelUp一时的故障要不要再试", "等多久。任务主循环([ModelCaller])和前台([RetryingChatModel])共用这一份,
 * 不各写一套。
 *
 * - 限流(429)记进进程级冷却([RateLimitGovernor]),别的任务", "前台", "子代理一起等;Down次发之前 [beforeSend] 等够,不另外睡。
 *   后面还有Membersor备援可Use([hasNext])时只给一次机会,Retry-After 超过 [RATE_LIMIT_FAILOVER_WAIT_BUDGET_MS] 就直接交出去Use;
 *   Down一次Calls开头这个Model还要冷却这么久", "后面有None等这么久的,也先Use([skipCooling])。
 * - 其余一时的故障(5xx", "网络", "流断", "流里坏帧", "代理连不Up)按 [RetryPolicy.delayFor] 退避,由 [pause] 等。
 * - 都受 [RetryPolicy.taskWaitBudgetMs] 管:Calls方传进这一轮已经等过多久。
 */
internal class ModelRetry(
    private val policy: RetryPolicy,
    private val maxRetries: Int = policy.maxRetries,
    private val hasNext: Boolean = false,
) {
    /** 这次Calls在这个ModelUp已Retry几次。 */
    var retries = 0
        private set

    /** 出了 [e] 之后再试前要等的毫秒;不再试(不是一时的故障", "次数orWait到了Up限)为 null。[waited] 是这一轮已为Retry等过的Time。 */
    fun waitAfter(e: ModelError, model: String, waited: Long): Long? {
        val wait = if (e is ModelError.RateLimited) {
            val wait = RateLimitGovernor.reportRateLimited(model, e.retryAfterMs)
            val withinRetryLimit = retries < maxRetries && (!hasNext || retries < RATE_LIMIT_FAILOVER_RETRIES)
            val withinWaitLimit = !hasNext || wait <= RATE_LIMIT_FAILOVER_WAIT_BUDGET_MS
            if (!withinRetryLimit || !withinWaitLimit || waited + wait > policy.taskWaitBudgetMs) return null
            wait
        } else {
            policy.delayFor(e, retries, waited, maxRetries) ?: return null
        }
        retries += 1
        return wait
    }

    /** 等 [waitAfter] 给的Time:限流的冷却由Down次发之前的 [beforeSend] 等,这里只等其余的退避。Cancel协程就此Until。 */
    suspend fun pause(e: ModelError, wait: Long) {
        if (e !is ModelError.RateLimited) delay(wait)
    }

    companion object {
        /** 后面还有组内Membersor备援可Use时，只给the current model一次 429 Retry机会，避免在单Model冷却里耗尽Wait预算。 */
        private const val RATE_LIMIT_FAILOVER_RETRIES = 1
        /** 后面还有组内Membersor备援可Use时，超过这段 Retry-After 就直接切Use。 */
        private const val RATE_LIMIT_FAILOVER_WAIT_BUDGET_MS = 5_000L

        /**
         * [model] 的冷却还要等超过 [RATE_LIMIT_FAILOVER_WAIT_BUDGET_MS],而它后面的 [later] 里有冷却不超过这段的:先不等它,问后面的。
         * 后面的冷却都更久时不Skipped,免得Change去等更久的那个。
         */
        fun skipCooling(model: String, later: List<String>): Boolean =
            RateLimitGovernor.remainingMs(model) > RATE_LIMIT_FAILOVER_WAIT_BUDGET_MS &&
                later.any { RateLimitGovernor.remainingMs(it) <= RATE_LIMIT_FAILOVER_WAIT_BUDGET_MS }

        /** 发请求之前:这个Model撞过 429 的话等全局冷却窗口过去(不在冷却立即Back)。 */
        suspend fun beforeSend(model: String) = RateLimitGovernor.awaitClear(model)

        /** 请求OK:清掉这个Model的冷却。 */
        fun succeeded(model: String) = RateLimitGovernor.reportSuccess(model)
    }
}

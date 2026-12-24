package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.net.ProxyFailure
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelErrors
import kotlin.random.Random

/**
 * Model calls遇到一时的故障要不要再试", "等多久。一时的故障:限流(429)", "Server端Error(5xx)", "连不Up / Connection被断 / 超时", "
 * 流式Reply没收尾Connection就断了(这时Reply还没写进历史", "也没执行任何Tools,Resend是安全的)。
 * 其余错误(Key", "额度", "Model name", "Content被拒", "Other 4xx", "解析不了)再试也一样,不Retry;Context超长另由压缩处理。
 * 限流带了 Retry-After 就照它等(有Up限);其余按指数退避加抖动,每次Calls最多Retry [maxRetries] 次。
 * 一个任务里花在等RetryUp的总Time有Up限 [taskWaitBudgetMs](Default 5 分钟,只是安全网):用完之后再Error就直接交出,不再等。
 * 纯函数:抖动由 [jitter] 给(0..1),Test里Use成定Value。
 */
class RetryPolicy(
    val maxRetries: Int = 3,
    private val baseMs: Long = 1_000,
    private val maxBackoffMs: Long = 8_000,
    private val retryAfterCapMs: Long = 30_000,
    /** 一个任务里所有RetryWait加起来的Up限。 */
    val taskWaitBudgetMs: Long = 5 * 60_000,
    private val jitter: () -> Double = { Random.nextDouble() },
) {
    init {
        require(maxRetries >= 0 && baseMs > 0 && maxBackoffMs >= baseMs && retryAfterCapMs >= MIN_RETRY_AFTER_MS && taskWaitBudgetMs >= 0)
    }

    /**
     * 这次Calls已Retry [retriesSoFar] 次后又遇到 [e],本任务已为Retry等了 [waitedInTaskMs]:Back再试前要等的毫秒数;
     * 不该再试(不是一时的故障", "次数到了", "等这一次会超出任务的WaitUp限)为 null。
     * [maxRetries] 可以在这一次Calls里临时压Low(组里有Next matchMembers时,同一Members只试一次)。
     */
    fun delayFor(e: Throwable, retriesSoFar: Int, waitedInTaskMs: Long = 0, maxRetries: Int = this.maxRetries): Long? {
        if (retriesSoFar >= maxRetries || !transient(e)) return null
        val wait = (e as? ModelError.RateLimited)?.retryAfterMs?.coerceIn(MIN_RETRY_AFTER_MS, retryAfterCapMs) ?: run {
            val ceiling = minOf(maxBackoffMs, baseMs shl minOf(retriesSoFar, 20))
            // 一半固定", "一半随机:同时Error的几个任务不会在同一刻再撞Up去
            ceiling / 2 + (ceiling / 2 * jitter().coerceIn(0.0, 1.0)).toLong()
        }
        return wait.takeIf { waitedInTaskMs + it <= taskWaitBudgetMs }
    }

    companion object {
        private const val MIN_RETRY_AFTER_MS = 1_000L

        /** 不Retry:Error就交出(Light modelError时这一步直接Change问Main model)。 */
        val NONE = RetryPolicy(maxRetries = 0)

        /** 一时的故障,过一会儿再发同一个请求可能就OK了。 */
        fun transient(e: Throwable): Boolean = ModelErrors.transient(e)

        /** Run records里这次故障的Name。 */
        fun label(e: Throwable): String = when (e) {
            is ModelError.RateLimited -> "rate_limited"
            is ModelError.Network -> "network"
            is ModelError.StreamCut -> "stream_cut"
            is ModelError.BadResponse -> if (e.inStream) "stream_bad_response" else "BadResponse"
            is ModelError.Server -> "server_${e.status}"
            is ModelError.Proxy -> if (e.failure == ProxyFailure.Unreachable) "proxy_unreachable" else "proxy_auth"
            else -> e::class.simpleName.orEmpty()
        }
    }
}

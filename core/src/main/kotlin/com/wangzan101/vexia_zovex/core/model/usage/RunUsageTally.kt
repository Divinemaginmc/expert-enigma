package com.wangzan101.vexia_zovex.core.model.usage

import com.wangzan101.vexia_zovex.core.model.Usage
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * 一次运行里经计量的Model calls与实际 HTTP 请求合计。运行把它放进自己的协程Context,[metered] 套Up的Model每次CallsUntil顺手加一笔,
 * 所以主循环之外的旁路Calls(意图判断", "Check", "View image", "压缩……)和ErrorRetry的每一次都算在这次运行名Down;
 * 适配器内部的兼容Resend增加实际请求数,但不增加逻辑Calls数。不在这个Context里的Calls(交出Answer后的结局判定", "Memory提取)不算,
 * Token usage页照样都记。只在内存里加,多线程安全。
 */
class RunUsageTally(val cost: RunCost? = null) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<RunUsageTally>

    private val logicalCalls = AtomicInteger()
    private val calls = AtomicInteger()
    private val unreported = AtomicInteger()
    private val httpUnreported = AtomicInteger()
    private val input = AtomicLong()
    private val output = AtomicLong()
    private val cached = AtomicLong()

    /** 记一次逻辑Calls及其 [httpAttempts] 次实际请求;只有最终OKReply的 [usage] 可记 token。 */
    fun add(usage: Usage?, httpAttempts: Int) {
        logicalCalls.incrementAndGet()
        if (usage == null) unreported.incrementAndGet()
        val attempts = httpAttempts.coerceAtLeast(0)
        calls.addAndGet(attempts)
        httpUnreported.addAndGet((attempts - if (usage == null) 0 else 1).coerceAtLeast(0))
        if (usage == null) return
        input.addAndGet(usage.inputTokens.toLong())
        output.addAndGet(usage.outputTokens.toLong())
        cached.addAndGet(usage.cachedInputTokens.toLong())
    }

    /** 此刻的合计,作为Run records里的一条 [RunEvent.ModelCalls]。 */
    fun event(atMs: Long, cost: TaskCost? = null) = RunEvent.ModelCalls(
        atMs, logicalCalls.get(), unreported.get(), input.get(), output.get(), cached.get(), calls.get(), httpUnreported.get(), cost = cost,
    )
}

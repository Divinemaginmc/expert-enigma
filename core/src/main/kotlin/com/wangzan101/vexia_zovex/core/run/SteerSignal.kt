package com.wangzan101.vexia_zovex.core.run

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * 本次运行里「有User插话还没交给Model」的信号([RunInbox] 给出),装在运行的协程Context里。
 * 撤掉也什么都不丢的Calls(纯Wait", "动作之前的停留与Interval", "只问Vision model)经 [waitOrSteer] Package起来,插话一到就提前Until,
 * 让Model马Up读到这句话;已经From的动作不受它影响。
 */
class SteerSignal internal constructor(internal val pending: StateFlow<Boolean>) : AbstractCoroutineContextElement(SteerSignal) {
    companion object Key : CoroutineContext.Key<SteerSignal>
}

/** 撤掉的Calls给Model的错误码:这次什么也没做(Wait被截断", "动作之前的停留没走完),先读User的New话。 */
const val SKIPPED_FOR_NEW_MESSAGE = "skipped_for_new_message"

/**
 * 跑一段撤掉也什么都不丢的 [block]:User插话已在等or在它Running到达,就撤掉它", "Back null;否则Back它的结果。
 * 不在运行里(None [SteerSignal])时照常跑完。
 */
suspend fun <T : Any> waitOrSteer(block: suspend () -> T): T? {
    val pending = coroutineContext[SteerSignal]?.pending ?: return block()
    if (pending.value) return null
    return coroutineScope {
        val work = async { block() }
        val steer = async { pending.first { it } }
        select<T?> {
            work.onAwait { steer.cancel(); it }
            steer.onAwait { work.cancel(); null }
        }
    }
}

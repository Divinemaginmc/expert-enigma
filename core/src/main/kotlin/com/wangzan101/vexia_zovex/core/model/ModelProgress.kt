package com.wangzan101.vexia_zovex.core.model

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * 一次Model calls还在动的迹象:每发一个 HTTP 请求", "收到Reply", "正文(不分流的和流式的)每来一块字节,[HttpSupport] 都记一Down。
 * 放在Calls的协程Context里(Retry", "Use密钥", "组里转移都在同一个协程里,一起算);Read only计数,不ChangeCalls怎么跑。
 */
internal class ModelProgress : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ModelProgress>

    private val count = AtomicLong()
    val ticks: Long get() = count.get()

    fun tick() {
        count.incrementAndGet()
    }
}

/**
 * 跑 [block],只在它整整 [quietMs] 毫秒None任何进展(见 [ModelProgress])时截掉并Back null。
 * 在动的Calls(还在Retry", "在组里转移", "流式在出字)一直等;能截掉的只有一直没动静", "本来会永远挂着的。
 * Calls方按要用的Model一次请求的读超时加余量给 [quietMs]:每个请求自己最多等一个读超时,所以以前能答完的不会被截。
 */
internal suspend fun <T : Any> untilQuiet(quietMs: Long, block: suspend () -> T): T? = coroutineScope {
    val progress = ModelProgress()
    val call = async(progress) { block() }
    var seen: Long
    var done: T?
    do {
        seen = progress.ticks
        done = withTimeoutOrNull(quietMs) { call.await() }
    } while (done == null && progress.ticks != seen)
    if (done == null) call.cancel()
    done
}

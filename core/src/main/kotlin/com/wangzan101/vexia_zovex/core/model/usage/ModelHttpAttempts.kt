package com.wangzan101.vexia_zovex.core.model.usage

import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * 一次逻辑Model calls里实际交给 HTTP 客户端的Reasoning请求数。
 * 适配器内部的兼容Retry和外层Retry都经过同一计数点；只存在于CurrentCalls的协程Context，不跨Calls累计。
 */
internal class ModelHttpAttempts(
    /** 同一次逻辑Calls里第二个及以后的请求Send之前调(参数:这次Calls已经发了几个);抛出就不发。 */
    private val beforeRetry: ((started: Int) -> Unit)? = null,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ModelHttpAttempts>

    private val count = AtomicInteger()
    val started: Int get() = count.get()

    fun start() {
        count.get().let { if (it > 0) beforeRetry?.invoke(it) }
        count.incrementAndGet()
    }
}

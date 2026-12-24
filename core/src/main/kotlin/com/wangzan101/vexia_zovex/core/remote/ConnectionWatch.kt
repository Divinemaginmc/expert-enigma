package com.wangzan101.vexia_zovex.core.remote

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 一次请求的Connection还在不在:Other party(or替它转发的 Tailscale", "adb)Discard这次Calls", "关掉Connection时 [awaitGone] Back。
 * 只有要久等的Calls才看([awaitGone] 头一次被调时才From盯),普通请求不多花一个线程。经网关转来的请求NoneConnection可盯,为 null。
 */
class ConnectionWatch(private val begin: (ConnectionWatch) -> Unit) {
    private val gone = CompletableDeferred<Unit>()
    private val started = AtomicBoolean(false)

    val isGone: Boolean get() = gone.isCompleted

    suspend fun awaitGone() {
        if (started.compareAndSet(false, true)) begin(this)
        gone.await()
    }

    fun markGone() {
        gone.complete(Unit)
    }
}

package com.wangzan101.vexia_zovex.core.model

import java.net.SocketTimeoutException

/**
 * 流式Reply的读超时按Data计,补Up套接字读超时管不到的一种停滞(见 [HttpSupport.stream])。
 * 套接字的读超时只看有None字节到:Server端(or途Medium的网关)在等Up游时Scheduled发 SSE 注释保活,字节一直在来,它就永远不触发。
 * 这里记Recent一行带Content的 `data:` 的时刻;之后再来别的行(注释", "空行", "event / id / retry", "Data为空白的事件)时对照,
 * 超过 [limitMs] 就报和套接字读超时同一个异常,由Calls方按网络超时处理(Retry", "Use备援)。
 * [limitMs] 取两倍读超时而不是一倍:网关在Model thinking期间也会保活(OpenRouter 的注释就是为了让客户端别超时),
 * 经这类网关用思考久的ReasoningModel不能掐。读超时为 0(不设)时 [limitMs] 也是 0,不查。
 * 纯逻辑:时刻由 [now] 给(单调,毫秒),Test里Use成定Value。
 */
internal class SseStallWatch(
    readTimeoutMs: Long,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val limitMs = readTimeoutMs * KEEP_ALIVE_PATIENCE
    private val readTimeoutSec = readTimeoutMs / 1000
    private var lastDataAt = now()

    /** 读到一行带Content的 `data:` 之后调。 */
    fun onData() {
        lastDataAt = now()
    }

    /** 读到一行不是Data的之后调:自Up一行Data起已经超过 [limitMs] 就Back要抛的异常,否则 null。 */
    fun stalled(): SocketTimeoutException? {
        if (limitMs <= 0) return null
        val withoutDataMs = now() - lastDataAt
        if (withoutDataMs < limitMs) return null
        return SocketTimeoutException(
            "no SSE data for ${withoutDataMs / 1000} s (read timeout ${readTimeoutSec} s, keep-alive lines only)",
        )
    }

    private companion object {
        /** 保活行最多把Wait撑到读超时的几倍。 */
        const val KEEP_ALIVE_PATIENCE = 2L
    }
}

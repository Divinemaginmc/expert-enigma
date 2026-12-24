package com.wangzan101.vexia_zovex.cap.phone.a11y

/**
 * Agent 屏画面的New鲜度(帧时刻见 [AgentDisplay.lastFrameAt]):启动一个 App 之后交给Model的画面必须From该次启动之后的渲染帧,
 * 比较Virtual display生产者的Time戳和启动时Records的同源单调时钟（纳秒），避免放行启动前已入队", "启动后才Read的旧帧。
 * Wait预算单独用毫秒计时。
 * 时钟", "Wait", "最New帧时刻都由Calls方注入,便于在 JVM Up测(同 [StillFrameRead])。
 */
internal object FrameFreshness {
    /** 启动收尾时等这次启动之后第一帧的Up限:冷启动首帧", "启动页动画绝Large多数在这之内。 */
    const val FRAME_WAIT_MS = 1_500L
    const val POLL_MS = 60L

    /** 等到比 [since] 晚的帧Back true;到 [timeoutMs] 仍None(or一直None过帧)Back false。 */
    suspend fun awaitNewFrame(
        now: () -> Long, sleep: suspend (Long) -> Unit, frameAt: () -> Long?, since: Long, timeoutMs: Long = FRAME_WAIT_MS,
    ): Boolean {
        val deadline = now() + timeoutMs
        while (true) {
            if ((frameAt() ?: 0L) > since) return true
            if (now() >= deadline) return false
            sleep(minOf(POLL_MS, deadline - now()))
        }
    }

    /** 此刻能不能把现有最New帧交给Model:[Fresh] 可以;[Guarded] 是启动后None yetNew帧,不给旧帧。 */
    fun serve(frameAt: () -> Long?, since: Long?): Serve = when {
        since == null || (frameAt() ?: 0L) > since -> Serve.Fresh
        else -> Serve.Guarded
    }

    enum class Serve { Fresh, Guarded }
}

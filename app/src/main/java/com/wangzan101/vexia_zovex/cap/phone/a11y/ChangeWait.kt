package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.cap.phone.display.FrameMath

/**
 * 动作之后等界面稳定再判断有没Changed a little。只看事件安静不够:反应慢的页面安静时可能Not started yet画,
 * 会被误判为没变,Model就会重复点。
 *
 * - 控件树变了", "画面也和动作前不同且前后两帧已经停稳:事件安静 [SETTLED_QUIET_MS] 就判为变了(过渡画完了,不必再等满 [QUIET_MS])。
 * - None障碍事件安静 [QUIET_MS] 且控件树变了:立即判为变了,不Waiting for the screen停(Video", "直播的画面永远在动)。
 * - 只有画面变了(自绘界面):还要前后两帧相近,才判为变了,免得把画到一半的过渡当结果。
 * - 判「没变」要事件安静且画面稳定,在此之前一直等到 [CAP_MS]。
 * - 到 [CAP_MS] 时不管事件是否还在来", "画面是否还在动,都按当时的StatusDownConclusion:
 *   控件树or画面与动作前不同就是变了。事件一直不停的页面(进度条", "计时器)也不会让动作卡住超过Up限。
 * - 给了备用动作 [fallback] 时:若到 [PROBE_MS] 仍None树or画面变化", "且事件安静画面稳定(第一条通道没引起反应),
 *   就执行一次 [fallback];若它OKSend则从此刻起重New按 [CAP_MS] 等变化,否则Resume等完原来的窗口。
 *
 * 只差事件安静时按剩余的安静Time睡,普通页面在Last一个事件之后约 [QUIET_MS] 就能Back。
 * 时钟", "Wait", "取帧都由Calls方注入,便于在 JVM Up测。
 */
internal object ChangeWait {
    const val POLL_MS = 150L
    const val QUIET_MS = 400L
    const val SETTLED_QUIET_MS = 200L
    const val PROBE_MS = 550L
    const val CAP_MS = 2_500L
    private const val MIN_SLEEP_MS = 10L

    /**
     * @param frame CurrentPreview帧的亮度格子,None画面时为 null(此时只靠控件树和事件安静)
     * @param quietForMs 距Recent一次界面事件过了多久
     * @param treeChanged 控件树指纹是否与动作前不同
     * @param beforeFrame 动作前的亮度格子
     * @param fallback 第一条通道在 [PROBE_MS] 后仍安静None变化时尝试一次的备用通道;Back true 表示已Send备用动作
     */
    suspend fun awaitStableChange(
        now: () -> Long,
        sleep: suspend (Long) -> Unit,
        frame: () -> IntArray?,
        quietForMs: () -> Long,
        treeChanged: () -> Boolean,
        beforeFrame: IntArray?,
        fallback: (suspend () -> Boolean)? = null,
    ): Boolean {
        val start = now()
        var deadline = start + CAP_MS
        val probeDeadline = start + PROBE_MS
        var probePending = fallback != null
        var prev = frame()
        var wait = POLL_MS
        while (true) {
            val wake = if (probePending) minOf(deadline, probeDeadline) else deadline
            sleep(minOf(wait, (wake - now()).coerceAtLeast(0)))
            val cur = frame()
            val quietFor = quietForMs()
            val quiet = quietFor >= QUIET_MS
            val treeDiff = treeChanged()
            if (quiet && treeDiff) return true
            val stable = if (prev == null || cur == null) prev == null && cur == null else !FrameMath.differs(prev, cur)
            val frameChanged = FrameMath.differs(beforeFrame, cur)
            // 树和画面都变了", "画面也停稳了:过渡已经画完,短一点的安静就够
            if (treeDiff && frameChanged && stable && cur != null && quietFor >= SETTLED_QUIET_MS) return true
            if (quiet && stable && frameChanged) return true
            if (treeDiff || frameChanged) probePending = false
            if (probePending && now() >= probeDeadline) {
                probePending = false
                if (quiet && stable && fallback != null && fallback()) {
                    deadline = now() + CAP_MS
                    prev = frame()
                    wait = POLL_MS
                    continue
                }
            }
            if (now() >= deadline) return frameChanged || treeDiff
            // 还差安静:按Recent的那道门槛睡(画面已变", "树已变时先看短门槛)
            val target = if (treeDiff && frameChanged && quietFor < SETTLED_QUIET_MS) SETTLED_QUIET_MS else QUIET_MS
            wait = if (quiet) POLL_MS else minOf(POLL_MS, target - quietFor).coerceAtLeast(MIN_SLEEP_MS)
            prev = cur
        }
    }
}

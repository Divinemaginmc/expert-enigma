package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.cap.phone.display.FrameMath

/**
 * 认屏UpText(OCR)前后对画面的要求。自绘界面几乎不发None障碍事件,「事件安静」不等于画完:
 * 刚进页面", "键盘在升起时认,认到的是过渡帧,or者认完画面已经Use了", "只OK丢掉。
 *
 * - 认之前Waiting for the screen停稳:前后两帧相近([FrameMath.differs] 为假),最多等 [STILL_CAP_MS];一直有局部在动(动图头像", "光标)也到时就认。
 * - 认完整页变了([FrameMath.pageChanged]):字的Location已经对不Up,按New的一页再认一次,最多 [ATTEMPTS] 次;局部变化不影响字的Location,照用。
 *
 * 时钟", "Wait", "取帧都由Calls方注入,便于在 JVM Up测。
 */
internal object StillFrameRead {
    const val POLL_MS = 120L
    const val STILL_CAP_MS = 1_200L
    const val ATTEMPTS = 2

    /** [recognize] 认Current一帧;它给 null(None画面)时直接Back null。每次都整页变了也Back null。 */
    suspend fun <T : Any> read(now: () -> Long, sleep: suspend (Long) -> Unit, frame: () -> IntArray?, recognize: suspend () -> T?): T? {
        repeat(ATTEMPTS) {
            awaitStill(now, sleep, frame)
            val before = frame()
            val result = recognize() ?: return null
            if (!FrameMath.pageChanged(before, frame())) return result
        }
        return null
    }

    /** 等到前后两帧相近;到时限还在动Back false。None画面时不等。 */
    suspend fun awaitStill(now: () -> Long, sleep: suspend (Long) -> Unit, frame: () -> IntArray?): Boolean {
        val deadline = now() + STILL_CAP_MS
        var prev = frame() ?: return true
        while (true) {
            sleep(minOf(POLL_MS, (deadline - now()).coerceAtLeast(0)))
            val cur = frame() ?: return true
            if (!FrameMath.differs(prev, cur)) return true
            if (now() >= deadline) return false
            prev = cur
        }
    }
}

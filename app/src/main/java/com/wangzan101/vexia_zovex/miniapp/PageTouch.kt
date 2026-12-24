package com.wangzan101.vexia_zovex.miniapp

import android.os.SystemClock
import com.wangzan101.vexia_zovex.core.miniapp.PageCaller
import java.util.concurrent.atomic.AtomicLong

/**
 * 一个Mini apps页面Up「User刚点过」的Records（设计稿 §6：ask_vexia_zovex 是User在场时的派活）。
 * 只由原生在收到真的触摸", "确认键", "None障碍Tap时调 [touched]（见 MiniAppActivity 的 PageView），页面Script碰不到，也造不出来。
 * [takeTouch] 在 [WINDOW_MS] 内有点按就拿走这一Down并Back true：一Down点按只放行一次派活；过期的也一并清掉。
 * Time用开机以来的毫秒（[now]），Change系统Time不影响。
 */
class PageTouch(private val now: () -> Long = SystemClock::uptimeMillis) : PageCaller {
    private val last = AtomicLong(NONE)

    fun touched() {
        last.set(now())
    }

    override fun takeTouch(): Boolean {
        val at = last.getAndSet(NONE)
        return at != NONE && now() - at in 0..WINDOW_MS
    }

    companion object {
        /** 点按之后多久内页面发起的派活还算User点的：按钮的Tap处理通常几十毫秒内就调桥，给足慢Phone的余量。 */
        const val WINDOW_MS = 2_000L
        private const val NONE = Long.MIN_VALUE
    }
}

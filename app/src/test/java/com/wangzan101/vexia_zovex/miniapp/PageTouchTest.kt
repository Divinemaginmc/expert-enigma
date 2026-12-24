package com.wangzan101.vexia_zovex.miniapp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 原生Remember的「User刚点过页面」：约 2 秒内有效，一Down点按只放行一次派活。 */
class PageTouchTest {
    private var now = 10_000L
    private val touch = PageTouch { now }

    @Test fun neverTouchedIsNoTouch() {
        assertFalse(touch.takeTouch())
    }

    @Test fun freshTouchCountsOnce() {
        touch.touched()
        now += 1_500
        assertTrue(touch.takeTouch())
        // 同一Down点按不能派第二次（页面Script趁机连发）
        assertFalse(touch.takeTouch())
    }

    @Test fun staleTouchDoesNotCount() {
        touch.touched()
        now += PageTouch.WINDOW_MS + 1
        assertFalse(touch.takeTouch())
        // 过期的也拿走了，再Tapping才算
        touch.touched()
        assertTrue(touch.takeTouch())
    }

    @Test fun latestTouchWins() {
        touch.touched()
        now += 5_000
        touch.touched()
        now += 100
        assertTrue(touch.takeTouch())
    }
}

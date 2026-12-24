package com.wangzan101.vexia_zovex.core.proactive

/**
 * 解锁后补收:Notifications栏里还在的Notifications,只取锁屏之后(且在Open功能之后)Send的。
 * 锁屏前Send的在解锁StatusDown已经Realtime收过;Open功能之前就在的积压一条都不收。
 */
object CatchUp {
    fun select(active: List<NoticeRecord>, enabledAtMs: Long, lastLockedAtMs: Long): List<NoticeRecord> {
        val since = maxOf(enabledAtMs, lastLockedAtMs)
        return active.filter { it.postedAtMs > since }.sortedBy { it.postedAtMs }
    }
}

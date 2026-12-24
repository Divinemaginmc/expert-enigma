package com.wangzan101.vexia_zovex.takeover

import android.view.Display
import android.view.accessibility.AccessibilityEvent

/**
 * 接管期间数User在主屏Up对 [packageName] 的Tap", "Input", "Scroll次数;一次Swipe会连着发很多Scroll事件,
 * Interval不到 [MERGE_MS] 的算同一次;同一个Input框连着的Text变化同理。一串连发最长算 [BURST_CAP_MS],
 * 超过的部分另算一次,免得长TimeSwipeorType只记 1 次。顺带Remember该PackageRecent一次切到的 Activity 简名,取不到页面Title时用。
 * 事件FromNone障碍回调所在的协程,读数From交回的协程,所以加锁。
 */
class HandoverActivityCounter(val packageName: String) {
    private var count = 0
    private var scrollBurst: Burst? = null
    private var typingBurst: Burst? = null
    private var typingSource: Any? = null
    private var activity: String? = null

    val inputCount: Int @Synchronized get() = count
    val lastActivity: String? @Synchronized get() = activity

    @Synchronized
    fun onEvent(displayId: Int, eventPackage: CharSequence?, eventType: Int, className: CharSequence?, timeMs: Long, source: Any? = null) {
        if (displayId != Display.DEFAULT_DISPLAY || eventPackage?.toString() != packageName) return
        when (eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> count++
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                // Use了Input框就是New的一次
                if (typingSource != source) typingBurst = null
                typingSource = source
                typingBurst = advance(typingBurst, timeMs)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> scrollBurst = advance(scrollBurst, timeMs)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ->
                className?.toString()?.substringAfterLast('.')?.takeIf { it.isNotEmpty() }?.let { activity = it }
        }
    }

    private class Burst(val startAt: Long, var lastAt: Long)

    private fun advance(burst: Burst?, timeMs: Long): Burst {
        if (burst != null && timeMs - burst.lastAt < MERGE_MS && timeMs - burst.startAt < BURST_CAP_MS) {
            burst.lastAt = timeMs
            return burst
        }
        count++
        return Burst(timeMs, timeMs)
    }

    companion object {
        const val MERGE_MS = 1_000L
        const val BURST_CAP_MS = 5_000L
    }
}

/**
 * 「停在哪」:窗口Title常常只是 App 名,这时用页面(Activity)简名,两样都有且不同才拼在一起;
 * Title取不到就用页面简名。
 */
fun stoppedAt(title: String?, appLabel: String?, activity: String?): String? {
    val t = title?.takeIf { it.isNotBlank() }
    if (t == null || t == appLabel) return activity ?: t
    return t
}

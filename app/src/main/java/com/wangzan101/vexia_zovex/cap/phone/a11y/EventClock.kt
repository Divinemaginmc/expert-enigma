package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.core.tool.StepTimer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * 某块屏UpRecent一次None障碍界面事件的持久时钟。
 * 持续Records该屏Recent的活跃时刻,并在New事件到来时即时唤醒Waiting的协程,不再靠Scheduled轮询重头冷等。
 */
internal class EventClock(
    private val now: () -> Long,
) {
    private val lastAt = AtomicLong(UNSET)
    private val version = MutableStateFlow(0L)

    /** Remember此刻发生了一次界面事件or动作,并即时唤醒正在等安静的Calls方。 */
    fun mark() {
        val t = now()
        lastAt.updateAndGet { prev -> if (prev == UNSET || t > prev) t else prev }
        version.update { it + 1L }
    }

    /** Server断开", "重连or屏释放时Clear历史Time戳,防止把失明期间误算成安静。 */
    fun reset() {
        lastAt.set(UNSET)
        version.update { it + 1L }
    }

    /** 距Recent一次事件过了多久;None yet观察基准时Back 0。 */
    fun quietForMs(): Long {
        val last = lastAt.get()
        if (last == UNSET) return 0L
        return (now() - last).coerceAtLeast(0L)
    }

    /**
     * 等到连续 [quietMs] NoneNew界面事件;[capMs] 内等到Back true。
     * [fromNow] 为 true 时至少从此刻起算(用于纯Reading the screen二次观察等需要New窗口的场景),不Change写持久Time戳。
     */
    suspend fun awaitQuiet(quietMs: Long, capMs: Long, fromNow: Boolean = false): Boolean =
        StepTimer.settle { quiet(quietMs, capMs, fromNow) }

    private suspend fun quiet(quietMs: Long, capMs: Long, fromNow: Boolean): Boolean {
        val target = quietMs.coerceAtLeast(0L)
        if (target == 0L) return true
        val cap = capMs.coerceAtLeast(0L)
        val start = now()
        while (true) {
            // 先读 version 再读 lastAt:任何在此之后的 mark()/reset() 都会推进 version,避免唤醒丢失。
            val seen = version.value
            val current = now()
            var last = lastAt.get()
            if (last == UNSET) {
                lastAt.compareAndSet(UNSET, current)
                last = lastAt.get()
                if (last == UNSET) last = current
            }
            val baseline = if (fromNow) maxOf(last, start) else last
            val quietFor = (current - baseline).coerceAtLeast(0L)
            if (quietFor >= target) return true
            val remainingCap = cap - (current - start)
            if (remainingCap <= 0L) return false
            val waitMs = minOf(target - quietFor, remainingCap)
            if (waitMs > 0L) {
                withTimeoutOrNull(waitMs) { version.first { it != seen } }
            }
        }
    }

    companion object {
        private const val UNSET = Long.MIN_VALUE
    }
}

/**
 * 按屏号持久维护各自的 [EventClock]。
 * 不同屏互不串扰;None活跃追踪的屏时不触发额外事件查询。
 */
internal class DisplayEventClocks(
    private val now: () -> Long,
) {
    private val clocks = ConcurrentHashMap<Int, EventClock>()

    /** 是否存在正在追踪的屏。 */
    fun hasActive(): Boolean = clocks.isNotEmpty()

    /** 这块屏是不是正在追踪(Vexia Zovex 正在它Up面Actions)。 */
    fun tracks(displayId: Int): Boolean = clocks.containsKey(displayId)

    /** Back [displayId] 对应的持久时钟;None效屏号Back不登记的本地时钟。 */
    fun clockFor(displayId: Int): EventClock {
        if (displayId < 0) return EventClock(now)
        return clocks.computeIfAbsent(displayId) { EventClock(now) }
    }

    /** Records [displayId] Up到来的None障碍界面事件;未登记的屏Ignore,不分配Records。 */
    fun onEvent(displayId: Int) {
        if (displayId < 0) return
        clocks[displayId]?.mark()
    }

    /** 屏释放时Remove其时钟,并Reset已持有的Quoted以防Later误判为安静。 */
    fun release(displayId: Int) {
        if (displayId < 0) return
        clocks.remove(displayId)?.reset()
    }

    /** Accessibility service断开or重连时Reset所有已登记屏的时钟,不丢弃Quoted以便重连后Resume接收事件。 */
    fun resetAll() {
        clocks.values.forEach(EventClock::reset)
    }
}

/**
 * API 33 以Down用的 windowId → displayId 轻量缓存。
 * 窗口列表稳定期间High频Content事件直接命Medium内存映射,避免在None障碍主线程Up反复做 Binder IPC;
 * 窗口变化", "Server断开/重连or屏释放时整表失效。未命Medium的 windowId 在每次失效周期内受控Refresh,
 * 未找到时RecordsNone效屏号,避免Off窗口的残留事件反复触发 IPC。
 */
internal class WindowDisplayCache(
    private val invalidDisplay: Int = -1,
    private val maxMissRefreshes: Int = 8,
) {
    private class Snapshot(val displays: Map<Int, Int>, val missRefreshes: Int)

    private val epoch = AtomicLong()
    @Volatile private var current: Snapshot? = null

    fun invalidate() {
        epoch.incrementAndGet()
        current = null
    }

    fun resolve(windowId: Int, load: () -> Map<Int, Int>): Int {
        if (windowId < 0) return invalidDisplay
        current?.displays?.get(windowId)?.let { return it }
        synchronized(this) {
            val snap = current
            snap?.displays?.get(windowId)?.let { return it }
            if (snap != null && snap.missRefreshes >= maxMissRefreshes) return invalidDisplay
            val beforeEpoch = epoch.get()
            val fresh = load()
            val found = fresh[windowId]
            if (epoch.get() == beforeEpoch) {
                val next = if (found != null && snap == null) fresh else HashMap<Int, Int>(fresh.size + maxMissRefreshes + 1).apply {
                    snap?.displays?.forEach { (id, display) -> if (display == invalidDisplay) put(id, display) }
                    putAll(fresh)
                    if (found == null) put(windowId, invalidDisplay)
                }
                val misses = if (snap == null) 0 else snap.missRefreshes + 1
                current = Snapshot(next, misses)
            }
            return found ?: invalidDisplay
        }
    }
}

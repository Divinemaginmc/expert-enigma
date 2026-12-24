package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.view.accessibility.AccessibilityEvent
import com.wangzan101.vexia_zovex.core.device.access.AppAccessState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class EventTextCacheTest {
    private data class FakeEvent(
        val id: Int,
        val nodeKey: String?,
        val windowId: Int = 10,
        val packageName: String? = "com.oem.calculator",
        val password: Boolean = false,
        val allowed: Boolean = true,
    )

    private fun newCache(
        maxPending: Int = 64,
        maxEntries: Int = 64,
        resolvedCount: AtomicInteger = AtomicInteger(0),
        disposed: MutableList<Int> = mutableListOf(),
        onResolve: ((FakeEvent) -> Unit)? = null,
    ): EventTextCache<FakeEvent, String> = EventTextCache(
        maxPending = maxPending,
        maxEntries = maxEntries,
        resolve = { event ->
            resolvedCount.incrementAndGet()
            onResolve?.invoke(event)
            event.nodeKey?.let { key ->
                EventTextCache.ResolvedNode(
                    key = key,
                    windowId = event.windowId,
                    packageName = event.packageName,
                    password = event.password,
                    allowed = event.allowed,
                )
            }
        },
        dispose = { event -> synchronized(disposed) { disposed += event.id } },
    )

    @Test fun resolvesLazilyAndReturnsLatestTextForEmptyNodes() {
        val resolves = AtomicInteger(0)
        val disposed = mutableListOf<Int>()
        val cache = newCache(resolvedCount = resolves, disposed = disposed)

        cache.record(10, "com.oem.calculator", "12", FakeEvent(1, "display"))
        cache.record(10, "com.oem.calculator", "12+34", FakeEvent(2, "display"))

        // 仅入队时不触发源节点解析，避免阻塞事件回调线程
        assertEquals(0, resolves.get())
        assertTrue(disposed.isEmpty())

        // Reading the screen遇到空文本节点时才懒解析并补出最New文本
        assertEquals("12+34", cache.textFor("display", "com.oem.calculator"))
        assertEquals(2, resolves.get())
        assertEquals(listOf(1, 2), disposed)

        // LaterNoneNew事件时直接命Medium缓存，不再重复解析
        assertEquals("12+34", cache.textFor("display", "com.oem.calculator"))
        assertEquals(2, resolves.get())
    }

    @Test fun extractsTextAndClearSemanticsForTextAndSelectionEvents() {
        assertEquals(
            EventTextCache.Extraction.Update("42"),
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED, listOf("  42  ")),
        )
        assertEquals(
            EventTextCache.Extraction.Update("12 + 3"),
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, listOf("12", "+", "3"), itemCount = 6),
        )
        // 文本变化事件Text为空时必须视为Clear，覆盖旧缓存
        assertEquals(
            EventTextCache.Extraction.Clear,
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED, emptyList()),
        )
        assertEquals(
            EventTextCache.Extraction.Clear,
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED, listOf("   ")),
        )
        // 选区变化事件：None文本且 itemCount <= 0 or显式空串视为Clear；有 itemCount > 0 且未附带 text 则Ignore，不误清旧文本
        assertEquals(
            EventTextCache.Extraction.Clear,
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, emptyList(), itemCount = 0),
        )
        assertEquals(
            EventTextCache.Extraction.Clear,
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, emptyList(), itemCount = -1),
        )
        assertEquals(
            EventTextCache.Extraction.Clear,
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, listOf(" "), itemCount = 5),
        )
        assertEquals(
            EventTextCache.Extraction.Ignore,
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, emptyList(), itemCount = 5),
        )
        assertEquals(
            EventTextCache.Extraction.Ignore,
            EventTextCache.extractText(AccessibilityEvent.TYPE_VIEW_CLICKED, listOf("7")),
        )
    }

    @Test fun clearingTextOverwritesOldCachedValue() {
        val cache = newCache()
        cache.record(10, "com.oem.calculator", "579", FakeEvent(1, "display"))
        assertEquals("579", cache.textFor("display", "com.oem.calculator"))

        // 显式Clear事件必须Remove旧缓存，不能保留陈旧Content
        cache.record(10, "com.oem.calculator", null, FakeEvent(2, "display"))
        assertNull(cache.textFor("display", "com.oem.calculator"))

        // Clear后再写入NewValue可Works补盲
        cache.record(10, "com.oem.calculator", "8", FakeEvent(3, "display"))
        assertEquals("8", cache.textFor("display", "com.oem.calculator"))
    }

    @Test fun unresolvedClearEventInvalidatesWindowToPreventStaleText() {
        val cache = newCache()
        cache.record(10, "com.oem.calculator", "999", FakeEvent(1, "display", windowId = 10))
        cache.record(20, "com.other.app", "keep", FakeEvent(2, "other", windowId = 20, packageName = "com.other.app"))
        assertEquals("999", cache.textFor("display", "com.oem.calculator"))
        assertEquals("keep", cache.textFor("other", "com.other.app"))

        // Clear事件若None法解析源节点，保守作废对应窗口缓存，但不影响Other窗口
        cache.record(10, "com.oem.calculator", null, FakeEvent(3, nodeKey = null, windowId = 10))
        assertNull(cache.textFor("display", "com.oem.calculator"))
        assertEquals("keep", cache.textFor("other", "com.other.app"))
    }

    @Test fun respectsPrivacyBoundariesForPasswordSensitiveUiAndBlockedApps() {
        val access = AppAccessState(blocked = setOf("com.bank.app"))
        // Password事件Skipped
        assertFalse(
            EventTextCache.shouldCapture(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                isPassword = true,
                packageName = "com.oem.calculator",
                ownPackage = "com.wangzan101.vexia_zovex",
                sensitiveUi = false,
                access = access,
            ),
        )
        // 敏感界面DownSkipped本Apply与UnknownPackage名
        assertFalse(
            EventTextCache.shouldCapture(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                isPassword = false,
                packageName = "com.wangzan101.vexia_zovex",
                ownPackage = "com.wangzan101.vexia_zovex",
                sensitiveUi = true,
                access = AppAccessState(),
            ),
        )
        assertFalse(
            EventTextCache.shouldCapture(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
                isPassword = false,
                packageName = null,
                ownPackage = "com.wangzan101.vexia_zovex",
                sensitiveUi = true,
                access = AppAccessState(),
            ),
        )
        // 禁用Package及存在禁用名单时的UnknownPackage名Skipped
        assertFalse(
            EventTextCache.shouldCapture(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                isPassword = false,
                packageName = "com.bank.app",
                ownPackage = "com.wangzan101.vexia_zovex",
                sensitiveUi = false,
                access = access,
            ),
        )
        assertFalse(
            EventTextCache.shouldCapture(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                isPassword = false,
                packageName = null,
                ownPackage = "com.wangzan101.vexia_zovex",
                sensitiveUi = false,
                access = access,
            ),
        )
        // Allow的ApplyWorks放行文本变化与选区变化
        assertTrue(
            EventTextCache.shouldCapture(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                isPassword = false,
                packageName = "com.oem.calculator",
                ownPackage = "com.wangzan101.vexia_zovex",
                sensitiveUi = false,
                access = access,
            ),
        )
        assertTrue(
            EventTextCache.shouldCapture(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
                isPassword = false,
                packageName = "com.oem.calculator",
                ownPackage = "com.wangzan101.vexia_zovex",
                sensitiveUi = false,
                access = access,
            ),
        )
    }

    @Test fun lazyResolveAndReadTimeRecheckBlockPasswordAndNewlyDisabledApps() {
        val cache = newCache()
        cache.record(10, "com.app.one", "visible", FakeEvent(1, "field", packageName = "com.app.one"))
        assertEquals("visible", cache.textFor("field", "com.app.one"))

        // 源节点解析出 isPassword=true 时不仅不写入，还Clear该节点旧Value
        cache.record(10, "com.app.one", "secret123", FakeEvent(2, "field", packageName = "com.app.one", password = true))
        assertNull(cache.textFor("field", "com.app.one"))

        // 源节点解析出RestrictedPackage时不写入
        cache.record(10, "com.app.blocked", "private", FakeEvent(3, "blockedField", packageName = "com.app.blocked", allowed = false))
        assertNull(cache.textFor("blockedField", "com.app.blocked"))

        // 缓存后Strategy收紧（Apply被禁用），Read时复核拦截并Remove旧缓存
        cache.record(10, "com.app.one", "cached", FakeEvent(4, "field", packageName = "com.app.one"))
        assertEquals("cached", cache.textFor("field", "com.app.one"))
        assertNull(cache.textFor("field", "com.app.one", allowRead = { it != "com.app.one" }))
        assertNull(cache.textFor("field", "com.app.one"))
    }

    @Test fun pendingOverflowInvalidatesDroppedWindowCacheOnly() {
        val disposed = mutableListOf<Int>()
        val cache = newCache(maxPending = 2, disposed = disposed)

        cache.record(10, "com.oem.calculator", "stale-in-w10", FakeEvent(1, "display", windowId = 10))
        cache.record(20, "com.other.app", "keep-in-w20", FakeEvent(2, "other", windowId = 20, packageName = "com.other.app"))
        assertEquals("stale-in-w10", cache.textFor("display", "com.oem.calculator"))
        assertEquals("keep-in-w20", cache.textFor("other", "com.other.app"))

        // 窗口 10 的Clear事件先入队，随后连续涌入New事件把Clear事件顶出队列
        cache.record(10, "com.oem.calculator", null, FakeEvent(3, "display", windowId = 10))
        cache.record(10, "com.oem.calculator", "fresh-b1", FakeEvent(4, "second", windowId = 10))
        cache.record(10, "com.oem.calculator", "fresh-b2", FakeEvent(5, "second", windowId = 10))

        // 被丢弃的 3 号事件属于窗口 10：窗口 10 旧缓存立即作废，不再残留 stale-in-w10；
        // 窗口 10 队列Medium存活的New事件（4/5）WorksWorked，窗口 20 不受影响
        assertNull(cache.textFor("display", "com.oem.calculator"))
        assertEquals("fresh-b2", cache.textFor("second", "com.oem.calculator"))
        assertEquals("keep-in-w20", cache.textFor("other", "com.other.app"))
        assertTrue(3 in disposed)
    }

    @Test fun unknownWindowOverflowInvalidatesAllWindows() {
        val cache = newCache(maxPending = 2)
        cache.record(10, "com.app.a", "a", FakeEvent(1, "nodeA", windowId = 10, packageName = "com.app.a"))
        cache.record(20, "com.app.b", "b", FakeEvent(2, "nodeB", windowId = 20, packageName = "com.app.b"))
        assertEquals("a", cache.textFor("nodeA", "com.app.a"))
        assertEquals("b", cache.textFor("nodeB", "com.app.b"))

        cache.record(EventTextCache.NO_WINDOW, "com.app.x", null, FakeEvent(3, "nodeX", windowId = EventTextCache.NO_WINDOW))
        cache.record(30, "com.app.c", "c1", FakeEvent(4, "nodeC", windowId = 30, packageName = "com.app.c"))
        cache.record(30, "com.app.c", "c2", FakeEvent(5, "nodeC", windowId = 30, packageName = "com.app.c"))

        assertNull(cache.textFor("nodeA", "com.app.a"))
        assertNull(cache.textFor("nodeB", "com.app.b"))
        assertEquals("c2", cache.textFor("nodeC", "com.app.c"))
    }

    @Test fun windowOverflowAlsoInvalidatesCachedEntriesWithoutWindowId() {
        val cache = newCache(maxPending = 2)
        cache.record(EventTextCache.NO_WINDOW, "com.app.u", "unknown-win", FakeEvent(1, "nodeU", windowId = EventTextCache.NO_WINDOW, packageName = "com.app.u"))
        cache.record(20, "com.app.b", "keep", FakeEvent(2, "nodeB", windowId = 20, packageName = "com.app.b"))
        assertEquals("unknown-win", cache.textFor("nodeU", "com.app.u"))
        assertEquals("keep", cache.textFor("nodeB", "com.app.b"))

        cache.record(10, "com.app.a", null, FakeEvent(3, "nodeA", windowId = 10, packageName = "com.app.a"))
        cache.record(10, "com.app.a", "a1", FakeEvent(4, "nodeA2", windowId = 10, packageName = "com.app.a"))
        cache.record(10, "com.app.a", "a2", FakeEvent(5, "nodeA2", windowId = 10, packageName = "com.app.a"))

        assertNull(cache.textFor("nodeU", "com.app.u"))
        assertEquals("keep", cache.textFor("nodeB", "com.app.b"))
        assertEquals("a2", cache.textFor("nodeA2", "com.app.a"))
    }

    @Test fun concurrentOverflowDuringFlushRejectsStaleInFlightCommit() {
        val enteredResolve = CountDownLatch(1)
        val allowResolveFinish = CountDownLatch(1)
        val cache = newCache(
            maxPending = 2,
            onResolve = { event ->
                if (event.id == 1) {
                    enteredResolve.countDown()
                    assertTrue(allowResolveFinish.await(5, TimeUnit.SECONDS))
                }
            },
        )

        cache.record(10, "com.oem.calculator", "old-in-flight", FakeEvent(1, "display", windowId = 10))
        var firstRead: String? = "uninitialized"
        val reader = Thread {
            firstRead = cache.textFor("display", "com.oem.calculator")
        }
        reader.start()
        assertTrue(enteredResolve.await(5, TimeUnit.SECONDS))

        // 在工作线程解析 1 号事件期间，主线程写入并溢出窗口 10 的待解析队列
        cache.record(10, "com.oem.calculator", null, FakeEvent(2, "display", windowId = 10))
        cache.record(20, "com.other.app", "x", FakeEvent(3, "other", windowId = 20, packageName = "com.other.app"))
        cache.record(20, "com.other.app", "y", FakeEvent(4, "other", windowId = 20, packageName = "com.other.app"))

        allowResolveFinish.countDown()
        reader.join(5_000)

        assertNull(firstRead)
        assertNull(cache.textFor("display", "com.oem.calculator"))
        assertEquals("y", cache.textFor("other", "com.other.app"))
    }

    @Test fun clearDropsPendingAndPreventsCrossPackageOrEvictedReads() {
        val disposed = mutableListOf<Int>()
        val cache = newCache(maxPending = 4, maxEntries = 2, disposed = disposed)

        cache.record(10, "com.app.a", "a", FakeEvent(1, "n1", windowId = 10, packageName = "com.app.a"))
        cache.record(10, "com.app.a", "b", FakeEvent(2, "n2", windowId = 10, packageName = "com.app.a"))
        cache.record(10, "com.app.a", "c", FakeEvent(3, "n3", windowId = 10, packageName = "com.app.a"))

        // maxEntries = 2：最旧的 n1 被淘汰，n2/n3 保留；跨Package查询不会误命Medium
        assertNull(cache.textFor("n1", "com.app.a"))
        assertEquals("b", cache.textFor("n2", "com.app.a"))
        assertEquals("c", cache.textFor("n3", "com.app.a"))
        assertNull(cache.textFor("n3", "com.app.other"))

        cache.record(10, "com.app.a", "pending", FakeEvent(4, "n4", windowId = 10, packageName = "com.app.a"))
        cache.clear()
        assertTrue(4 in disposed)
        assertNull(cache.textFor("n2", "com.app.a"))
        assertNull(cache.textFor("n4", "com.app.a"))
    }

    @Test fun truncatesOversizedEventTextWithoutSplittingSurrogatePairs() {
        val prefix = "a".repeat(EventTextCache.MAX_TEXT_CHARS - 1)
        val emoji = "\uD83D\uDE00"
        val extracted = EventTextCache.extractText(
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            listOf(prefix + emoji + "tail"),
        )
        assertEquals(EventTextCache.Extraction.Update(prefix), extracted)
    }

    @Test fun screenReaderFallbackRespectsOwnTextDescriptionPasswordAndHint() {
        var calls = 0
        val fallback: () -> String? = { calls++; "579" }

        // 节点自身有 text 时不查询补盲", "不受干扰
        assertNull(ScreenReader.resolveFallbackText("123", null, isPassword = false, fallback = fallback))
        assertEquals(0, calls)
        assertEquals("123", ScreenReader.ownLabelFrom("123", null, "0", fallbackText = null))

        // 节点自身有 contentDescription 时不查询补盲", "不受干扰
        assertNull(ScreenReader.resolveFallbackText(null, "Result 123", isPassword = false, fallback = fallback))
        assertEquals(0, calls)
        assertEquals("Result 123", ScreenReader.ownLabelFrom(null, "Result 123", "0", fallbackText = null))

        // Password节点绝不查询补盲
        assertNull(ScreenReader.resolveFallbackText(null, null, isPassword = true, fallback = fallback))
        assertEquals(0, calls)

        // 节点自身None text 与 contentDescription 时走事件补盲，且优于 hintText
        val fb = ScreenReader.resolveFallbackText("   ", " ", isPassword = false, fallback = fallback)
        assertEquals(1, calls)
        assertEquals("579", fb)
        assertEquals("579", ScreenReader.ownLabelFrom("   ", " ", "0", fallbackText = fb))
        assertFalse(ScreenReader.isShowingHint(false, null, null, "0", fallbackText = fb))

        // None补盲文本时回退到 hintText 并保持 showingHint=true
        assertEquals("0", ScreenReader.ownLabelFrom(null, null, "0", fallbackText = null))
        assertTrue(ScreenReader.isShowingHint(false, null, null, "0", fallbackText = null))
    }

    @Test fun windowScopedFlushSkipsUnrelatedWindowsAndPreservesOtherInvalidations() {
        val resolvedIds = mutableListOf<Int>()
        val cache = newCache(onResolve = { resolvedIds += it.id })

        // 主屏窗口 20 有UserInput事件，Virtual display窗口 10 仅有自己的事件；窗口 10 Reading the screen不应触发窗口 20 的 resolve
        cache.record(20, "com.user.chat", "typing", FakeEvent(1, "chatInput", windowId = 20, packageName = "com.user.chat"))
        cache.record(10, "com.oem.calculator", "42", FakeEvent(2, "display", windowId = 10, packageName = "com.oem.calculator"))
        cache.record(EventTextCache.NO_WINDOW, "com.oem.calculator", "42+1", FakeEvent(3, "display", windowId = 10, packageName = "com.oem.calculator"))

        assertEquals("42+1", cache.textFor("display", "com.oem.calculator", windowId = 10))
        assertEquals(listOf(2, 3), resolvedIds)

        // 窗口 10 再次查询时None待解析事件，不触发窗口 20 解析
        assertNull(cache.textFor("emptyLayout", "com.oem.calculator", windowId = 10))
        assertEquals(listOf(2, 3), resolvedIds)

        // 切回查询窗口 20 时才懒解析窗口 20 的积压事件
        assertEquals("typing", cache.textFor("chatInput", "com.user.chat", windowId = 20))
        assertEquals(listOf(2, 3, 1), resolvedIds)

        // Verify按窗口局部排空不会误清Other窗口尚未消费完的作废水位：
        // 事件 4（较旧，暂挂窗口 30，解析后归属窗口 20）早于窗口 20 的未解析Clear事件 5；
        // 先排空窗口 20（Records窗口 20 作废水位），再排空窗口 10，Last排空窗口 30 时事件 4 仍须被拦截
        cache.record(30, "com.user.chat", "stale-after-clear", FakeEvent(4, "chatInput", windowId = 20, packageName = "com.user.chat"))
        cache.record(20, "com.user.chat", null, FakeEvent(5, nodeKey = null, windowId = 20, packageName = "com.user.chat"))
        cache.record(10, "com.oem.calculator", "99", FakeEvent(6, "display", windowId = 10, packageName = "com.oem.calculator"))

        assertNull(cache.textFor("chatInput", "com.user.chat", windowId = 20))
        assertEquals("99", cache.textFor("display", "com.oem.calculator", windowId = 10))
        assertNull(cache.textFor("other", "com.user.chat", windowId = 30))
        assertNull(cache.textFor("chatInput", "com.user.chat", windowId = 20))
    }

    @Test fun emptyCacheFastPathSkipsResolveAndAllowReadChecks() {
        val resolves = AtomicInteger(0)
        val allowChecks = AtomicInteger(0)
        val cache = newCache(resolvedCount = resolves)

        assertTrue(cache.isEmpty)
        assertNull(
            cache.textFor("layout", "com.oem.calculator", windowId = 10) {
                allowChecks.incrementAndGet()
                true
            },
        )
        assertEquals(0, resolves.get())
        assertEquals(0, allowChecks.get())

        cache.record(10, "com.oem.calculator", "123", FakeEvent(1, "display", windowId = 10))
        assertFalse(cache.isEmpty)
        assertEquals("123", cache.textFor("display", "com.oem.calculator", windowId = 10))

        // Clear事件覆盖Remove唯一缓存项后回到空缓存Fast路径
        cache.record(10, "com.oem.calculator", null, FakeEvent(2, "display", windowId = 10))
        assertNull(cache.textFor("display", "com.oem.calculator", windowId = 10))
        assertTrue(cache.isEmpty)

        val resolvesAfterClear = resolves.get()
        assertNull(
            cache.textFor("layout", "com.oem.calculator", windowId = 10) {
                allowChecks.incrementAndGet()
                true
            },
        )
        assertEquals(resolvesAfterClear, resolves.get())
        assertEquals(0, allowChecks.get())
    }

    @Test fun showingHintNodeSkipsEventTextFallback() {
        var calls = 0
        val fallback: () -> String? = { calls++; "stale-event-text" }

        // 节点已显式标出 isShowingHintText=true 时，绝不查询or回填历史事件文本，保持Notes语语义一致
        val fb = ScreenReader.resolveFallbackText(
            text = null,
            description = null,
            isPassword = false,
            isShowingHintText = true,
            fallback = fallback,
        )
        assertNull(fb)
        assertEquals(0, calls)
        assertEquals("Search", ScreenReader.ownLabelFrom(null, null, "Search", fallbackText = fb))
        assertTrue(ScreenReader.isShowingHint(true, null, null, "Search", fallbackText = fb))
    }
}

package com.wangzan101.vexia_zovex.core.screen.uistate

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccuracyTest {
    private fun loc(
        name: String, x: Int = 100, y: Int = 100, ctx: String? = "Up一项", role: String = "TextView", rid: String? = null,
        hint: Boolean = false, inList: Boolean = false,
    ) = ElementLocator(role, name, rid, x, y, ctx, hint, inList)

    @Test fun findsSameElementAfterSmallShift() {
        val prev = loc("蓝牙")
        val after = listOf(loc("WLAN", ctx = null), loc("蓝牙", y = 150))
        assertEquals(Relocation.Found(1), relocate(prev, listOf(prev), after, 720))
    }

    @Test fun goneWhenNotInNewList() {
        assertEquals(Relocation.Gone, relocate(loc("蓝牙"), listOf(loc("蓝牙")), listOf(loc("WLAN")), 720))
    }

    @Test fun ambiguousWhenDuplicatedOrNameless() {
        val prev = loc("Delete")
        assertEquals(Relocation.Ambiguous, relocate(prev, listOf(prev), listOf(prev, prev.copy(centerY = 300)), 720))
        assertEquals(Relocation.Ambiguous, relocate(prev, listOf(prev, prev.copy(centerY = 300)), listOf(prev), 720))
        assertEquals(Relocation.Ambiguous, relocate(loc(" "), listOf(loc(" ")), listOf(loc(" ")), 720))
    }

    @Test fun namelessWithResourceIdCanBeFound() {
        val prev = loc(" ", rid = "com.x:id/cart")
        assertEquals(Relocation.Found(0), relocate(prev, listOf(prev), listOf(prev.copy(centerX = 120)), 720))
    }

    @Test fun movedWhenContextChangesOrShiftTooFar() {
        val prev = loc("加入购物车", ctx = "商品 A")
        assertEquals(Relocation.Moved, relocate(prev, listOf(prev), listOf(prev.copy(context = "商品 B")), 720))
        // 0.15 × 720 = 108px
        assertEquals(Relocation.Moved, relocate(prev, listOf(prev), listOf(prev.copy(centerY = 100 + 109)), 720))
        assertEquals(Relocation.Found(0), relocate(prev, listOf(prev), listOf(prev.copy(centerY = 100 + 108)), 720))
    }

    // 页面其余部分不动(底栏三项),只有目标自己在变:倒计时", "轮播的预置词", "轮播导致的Context变化
    private val tabs = listOf(loc("首页", 100, 1500, null), loc("Messages", 360, 1500, "首页"), loc("我的", 620, 1500, "Messages"))

    @Test fun sameSpotFoundWhenOnlyItsTextChangedOnAStillPage() {
        val prev = loc("Skipped 3", 600, 50, ctx = "广告", role = "Button", rid = "com.x:id/skip")
        val after = tabs + prev.copy(name = "Skipped 2")
        assertEquals(Relocation.Found(3), relocate(prev, tabs + prev, after, 720))
    }

    @Test fun countdownOnASparseSplashPageIsFound() {
        // 开屏广告页只有寥寥几个有名元素
        val prev = loc("Skipped 3", 600, 50, ctx = null, role = "TextView", rid = "com.x:id/skip")
        val rest = listOf(loc("广告", 600, 1500, "Skipped 3"), loc("Browser", 360, 1550, "广告"))
        assertEquals(Relocation.Found(0), relocate(prev, listOf(prev) + rest, listOf(prev.copy(name = "Skipped 2")) + rest, 720))
    }

    @Test fun rotatingPlaceholderInSearchBarIsFound() {
        val prev = loc("宝安租房", 360, 200, ctx = "定位", role = "EditText", rid = "com.x:id/search_bar", hint = true)
        val after = tabs + prev.copy(name = "平板Computer")
        assertEquals(Relocation.Found(3), relocate(prev, tabs + prev, after, 720))
    }

    @Test fun differentControlInTheSameSpotIsNeverTaken() {
        // Name变了", "去掉数字和空白后也对不Up:是另一个控件(or同一控件Use了含义),不能替Model点
        val follow = loc("关注", 600, 300, role = "Button", rid = "com.x:id/follow")
        assertEquals(Relocation.Gone, relocate(follow, tabs + follow, tabs + follow.copy(name = "已关注"), 720))
        val next = loc("Next", 360, 1300, role = "Button", rid = "com.x:id/primary")
        assertEquals(Relocation.Gone, relocate(next, tabs + next, tabs + next.copy(name = "确认支付"), 720))
        // None资源 ID 时连倒计时也不放宽
        val skip = loc("Skipped 3", 600, 50, role = "Button")
        assertEquals(Relocation.Gone, relocate(skip, tabs + skip, tabs + skip.copy(name = "Skipped 2"), 720))
        // New旧任一方None资源 ID 也不放宽
        val skipRid = skip.copy(resourceId = "com.x:id/skip")
        assertEquals(Relocation.Gone, relocate(skipRid, tabs + skipRid, tabs + skip.copy(name = "Skipped 2"), 720))
        // 不是Notes语的普通TextUse了也不算
        val plain = loc("宝安租房", 360, 200, role = "TextView", rid = "com.x:id/title")
        assertEquals(Relocation.Gone, relocate(plain, tabs + plain, tabs + plain.copy(name = "平板Computer"), 720))
    }

    @Test fun contextChangeInsideAListIsNotRelaxed() {
        val prev = loc("购买", 360, 200, ctx = "商品 A", role = "Button", inList = true)
        assertEquals(Relocation.Moved, relocate(prev, tabs + prev, tabs + prev.copy(context = "商品 B"), 720))
    }

    @Test fun contextChangedByCarouselOnAStillPageIsFound() {
        val prev = loc("Search", 360, 200, ctx = "轮播图 A", role = "Button")
        val after = tabs + prev.copy(context = "轮播图 B")
        assertEquals(Relocation.Found(3), relocate(prev, tabs + prev, after, 720))
    }

    @Test fun sameSpotNotTrustedWhenThePageScrolledOrChanged() {
        val prev = loc("加入购物车", 360, 400, ctx = "商品 A", role = "Button")
        val rows = listOf(loc("商品 A", 100, 300, null), loc("商品 B", 100, 500, "商品 A"), loc("商品 C", 100, 700, "商品 B"))
        // 列表Move up一行:别的商品的按钮刚OK挪到原Location
        val scrolled = rows.map { it.copy(centerY = it.centerY - 200) } + prev.copy(context = "商品 B")
        assertEquals(Relocation.Moved, relocate(prev, rows + prev, scrolled, 720))
        // Use了一页:同Location的按钮Name也变了
        val otherPage = listOf(loc("Settings", 100, 300, null), loc("关于", 100, 500, "Settings"), prev.copy(name = "Sign out"))
        assertEquals(Relocation.Gone, relocate(prev, rows + prev, otherPage, 720))
    }

    /** 模拟Input框:[accepts] 为 false 时写入被Ignore;[clearable] 为 false 时Clear被Ignore;[format] 模拟Input框自己Change写Text。 */
    private class FakeField(
        var text: String?,
        val accepts: Boolean = true,
        val clearable: Boolean = true,
        val writeResult: Boolean = true,
        val format: (String) -> String = { it },
    ) : TextField {
        var writes = 0
        override fun read() = text
        override fun write(text: String): Boolean {
            writes++
            if (text.isEmpty()) { if (clearable && this.text != null) this.text = " " }
            else if (accepts && this.text != null) this.text = format(text)
            return writeResult
        }
    }

    private fun type(f: FakeField, t: String) = runBlocking { typeAndVerify(f, t) }

    @Test fun matchWhenTextLands() {
        assertEquals(Verification.MATCH, type(FakeField(" "), "WLAN"))
        assertEquals(Verification.MATCH, type(FakeField("旧Content"), "WLAN"))
        // 号码分组加的空格不影响
        assertEquals(Verification.MATCH, type(FakeField(" ", format = { "138 0013 8000" }), "13800138000"))
    }

    @Test fun retriesOnlyOnceAndOnlyWhenTheTextDidNotLand() {
        val landed = FakeField(" ")
        assertEquals(Verification.MATCH, type(landed, "WLAN"))
        assertEquals(1, landed.writes)
        val first = object : TextField {
            var writes = 0; var text = " "
            override fun read() = text
            override fun write(text: String): Boolean { writes++; if (writes == 2) this.text = text; return true }
        }
        assertEquals(Verification.MATCH, runBlocking { typeAndVerify(first, "WLAN") })
        assertEquals(2, first.writes)
    }

    @Test fun passwordFieldIsWrittenOnceAndNeverRetried() {
        // Password框哪怕读得出东西(圆点)", "对不Up,也只写一次
        val f = FakeField(" ", accepts = false)
        assertEquals(Verification.UNKNOWN, runBlocking { typeAndVerify(f, "pw123456", secret = true) })
        assertEquals(1, f.writes)
    }

    @Test fun ignoredWriteIsNotMatch() {
        val f = FakeField(" ", accepts = false)
        assertEquals(Verification.MISMATCH, type(f, "WLAN"))
        assertEquals(2, f.writes) // Retry了一次
    }

    @Test fun writeReportedFailedIsAFailedAttempt() {
        // 框里Text变了但动作报Error:不算OK,Retry后仍按Error处理
        assertEquals(Verification.MISMATCH, type(FakeField(" ", accepts = false, writeResult = false), "WLAN"))
    }

    @Test fun containsIsNotEqual() {
        assertEquals(Verification.MISMATCH, type(FakeField(" ", format = { "${it}Settings" }), "WLAN"))
    }

    @Test fun baselineAlreadyTargetAndWriteIgnoredIsNotMatch() {
        // 清不掉也写不进:前后一样,None从判断
        assertEquals(Verification.UNKNOWN, type(FakeField("WLAN", accepts = false, clearable = false), "WLAN"))
        // 能Clear但写不进:Clear后读回为空,写入后仍为空
        assertEquals(Verification.MISMATCH, type(FakeField("WLAN", accepts = false), "WLAN"))
        // 能Clear也能写:真的写进去了
        assertEquals(Verification.MATCH, type(FakeField("WLAN"), "WLAN"))
    }

    @Test fun fieldStuckOnSameTextButAppReactedIsUnknown() {
        // 框对None障碍一直报同一段Text(如Notes语),但界面Up出现了联Think词:App 收到了字,只是读不回
        fun run(f: FakeField, reacted: Boolean) = runBlocking { typeAndVerify(f, "天气", reacted = { reacted }) }
        assertEquals(Verification.UNKNOWN, run(FakeField("请Input关键词", accepts = false), reacted = true))
        assertEquals(Verification.MISMATCH, run(FakeField("请Input关键词", accepts = false), reacted = false))
        // 每次写入都Error:界面再怎么变也不是我们打进去的
        assertEquals(Verification.MISMATCH, run(FakeField("请Input关键词", accepts = false, writeResult = false), reacted = true))
        // 框里的字变了但不对:不是「读不回」,仍是没打对
        assertEquals(Verification.MISMATCH, run(FakeField(" ", format = { "${it}Settings" }), reacted = true))
    }

    /** 写进去了但字不对 → 先Clear(读回确认是空的)再重打一次;清不空最多试 CLEAR_TRIES 次,照旧重打一次", "照实回报;全角半角不算不对。 */
    @Test fun wrongTextIsClearedUntilEmptyThenRetypedOnce() {
        var first = true
        val garbled = FakeField(" ", format = { if (first) { first = false; "WW$it" } else it })
        assertEquals(Verification.MATCH, type(garbled, "WLAN"))
        assertEquals(3, garbled.writes)   // 打 1 次 + Clear 1 次(读回空)+ 重打 1 次

        val stubborn = FakeField(" ", clearable = false, format = { "${it}Settings" })
        assertEquals(Verification.MISMATCH, type(stubborn, "WLAN"))
        assertEquals(2 + CLEAR_TRIES, stubborn.writes)   // 打 1 次 + 清 CLEAR_TRIES 次 + 重打 1 次:框里留着打OK字

        assertEquals(Verification.MATCH, type(FakeField(" ", format = { "ＷＬＡＮ" }), "WLAN"))
    }

    @Test fun retryUsesTheOtherWriteChannel() {
        val f = object : TextField {
            var text = " "
            var directWrites = 0
            var pasteWrites = 0
            override fun read() = text
            override fun write(text: String): Boolean {
                directWrites++
                return true // 动作被接受,但ShowText没变
            }
            override fun retry(text: String): Boolean {
                pasteWrites++
                this.text = text
                return true
            }
        }
        assertEquals(Verification.MATCH, runBlocking { typeAndVerify(f, "WLAN") })
        assertEquals(1, f.directWrites)
        assertEquals(1, f.pasteWrites)
    }

    @Test fun unreadableFieldCannotHideARejectedWrite() {
        val f = FakeField(null, writeResult = false)
        assertEquals(Verification.MISMATCH, type(f, "secret"))
        assertEquals(1, f.writes)
        assertEquals(Verification.MISMATCH, runBlocking { typeAndVerify(f, "secret", secret = true) })
    }

    @Test fun unreadableFieldIsUnknown() {
        val f = FakeField(null)
        assertEquals(Verification.UNKNOWN, type(f, "secret"))
        assertEquals(1, f.writes)
    }

    @Test fun emptyTextMeansClear() {
        assertEquals(Verification.MATCH, type(FakeField("旧Content"), " "))
        assertEquals(Verification.MISMATCH, type(FakeField("旧Content", clearable = false), " "))
    }

    @Test fun labelReadbackIsAmbiguousWithoutChangingTheUsersText() {
        assertEquals(true, ambiguousFieldReadback("Search results", "Search", "results"))
        assertEquals(true, ambiguousFieldReadback("Search\n\tresults", "Search", "results"))
        assertEquals(true, ambiguousFieldReadback("  Search  results  ", "Search", "results"))
        assertEquals(false, ambiguousFieldReadback("Searchresults", "Search", "results"))
        assertEquals(false, ambiguousFieldReadback("Search results", "Search", "Search results"))
        assertEquals(false, ambiguousFieldReadback("Search results", "Search", "result"))
        assertEquals(false, ambiguousFieldReadback("Search results", null, "results"))
        assertEquals(false, ambiguousFieldReadback("Search results", "Search", " "))
        // User正文恰OK等于目标时由Calls方优先按精确读回处理,不走这个歧义判断。
        assertEquals(false, ambiguousFieldReadback("results", "Search", "results"))
    }

    @Test fun ambiguousReadbackStopsBeforeTheSecondWrite() {
        val f = object : TextField {
            var writes = 0
            override fun read(): String? = if (writes == 0) " " else null
            override fun write(text: String): Boolean { writes++; return true }
        }
        assertEquals(Verification.UNKNOWN, runBlocking { typeAndVerify(f, "results") })
        assertEquals(1, f.writes)
    }

    /** 没Name的控件(原版数字滚轮", "图标按钮)只挪了一Small段还是它;Use了类型", "挪太远", "在列表里", "有Name的都不走这条。 */
    @Test fun namelessControlsSurviveASmallMove() {
        val wheel = ElementLocator("NumberPicker", " ", null, 223, 411, context = "分")
        assertTrue(nudged(wheel, wheel.copy(centerX = 180, centerY = 346, context = null), 720))
        assertFalse(nudged(wheel, wheel.copy(centerY = 700), 720))
        assertFalse(nudged(wheel, wheel.copy(role = "View", centerX = 180), 720))
        assertFalse(nudged(wheel, wheel.copy(name = "确认支付", centerX = 180), 720))
        assertFalse(nudged(wheel.copy(inList = true), wheel.copy(inList = true, centerX = 180), 720))
        val named = wheel.copy(name = "确认")
        assertFalse(nudged(named, named.copy(centerX = 180), 720))
    }
}

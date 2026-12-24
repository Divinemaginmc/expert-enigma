package com.wangzan101.vexia_zovex.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerNavTest {
    private val keys = listOf("connect", "channels", "saved", "plans", "files", "browser", "mini", "calls", "teach")

    @Test
    fun firstOpenUsesDefaultOrder() {
        assertEquals(DefaultNavOrder, normalizeNavOrder(null, keys))
    }

    /** 存Down的顺序里不认识的功能丢掉;后来New加的功能接在Last,也就是收在「More」里。 */
    @Test
    fun savedOrderDropsUnknownAndAppendsNew() {
        val saved = listOf("connect", "calls", "gone", NAV_DIVIDER, "saved")
        assertEquals(
            listOf("connect", "calls", NAV_DIVIDER, "saved", "channels", "plans", "files", "browser", "mini", "teach"),
            normalizeNavOrder(saved, keys),
        )
    }

    /** 以前存过顺序的人:让 AI 用 Vexia Zovex", "Messaging channels", "Browser挪到最Up面一次,其余照他排的。 */
    @Test
    fun earlierSavedOrderGetsTheNewOnesOnTopOnce() {
        val before = listOf("saved", "plans", "files", NAV_DIVIDER, "browser", "mini", "calls", "teach")
        val raised = normalizeNavOrder(before, keys)
        assertEquals(listOf("connect", "channels", "browser", "saved", "plans", "files", NAV_DIVIDER, "mini", "calls", "teach"), raised)
        // 之后他把它们拖进「More」,存Down来就照他的
        val moved = unpinNav(unpinNav(raised, "connect"), "channels")
        assertEquals(moved, normalizeNavOrder(moved, keys))
        assertEquals(listOf("browser", "saved", "plans", "files", NAV_DIVIDER, "channels", "connect", "mini", "calls", "teach"), moved)
    }

    /** 拖动:挪到哪一位就在哪一位,越过分界线就是放进or拿出Sidebar。 */
    @Test
    fun movingAcrossDividerPinsAndUnpins() {
        val order = DefaultNavOrder
        val pinned = moveNav(order, "calls", 1)
        assertEquals(listOf("connect", "calls", "channels", "browser", "saved", "plans", NAV_DIVIDER, "files", "mini", "teach"), pinned)
        val unpinned = moveNav(order, "saved", order.size - 1)
        assertEquals(listOf("connect", "channels", "browser", "plans", NAV_DIVIDER, "files", "mini", "calls", "teach", "saved"), unpinned)
    }

    /** None障碍:放到Sidebar是Sidebar里Last一个,移走是「More」里第一个。 */
    @Test
    fun pinAndUnpinLandNextToDivider() {
        assertEquals(listOf("connect", "channels", "browser", "saved", "plans", "teach", NAV_DIVIDER, "files", "mini", "calls"), pinNav(DefaultNavOrder, "teach"))
        assertEquals(listOf("connect", "channels", "browser", "plans", NAV_DIVIDER, "saved", "files", "mini", "calls", "teach"), unpinNav(DefaultNavOrder, "saved"))
    }
}

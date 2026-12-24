package com.wangzan101.vexia_zovex.core.frontdesk

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskBoardTest {
    private fun steps(vararg s: String) = s.map { DeskStep(it, 0L) }

    @Test
    fun rendersEachPhaseOnItsOwnLine() {
        val views = listOf(
            DeskTaskView("t1", "订会议室", DeskTaskPhase.Running, "找日程", null, steps = steps("Open日历", "找日程")),
            DeskTaskView("t2", "查Delivery", DeskTaskPhase.Queued, null, 2),
            DeskTaskView("t3", "订餐", DeskTaskPhase.NeedsYou, "要订哪一间?", null, steps = steps("a", "b", "要订哪一间?")),
            DeskTaskView("t4", "叫车", DeskTaskPhase.Done, "订OK了 A 间", null, steps = steps("叫车Medium", "订OK了 A 间")),
            DeskTaskView("t5", "买票", DeskTaskPhase.Failed, "会议室都满了", null),
            DeskTaskView("t6", "发邮件", DeskTaskPhase.Cancelled, null, null),
        )
        assertEquals(
            listOf(
                "- task_id t1 · 订会议室 · running · Open日历 → 找日程",
                "- task_id t2 · 查Delivery · queued (position 2)",
                "- task_id t3 · 订餐 · needs_you · a → b → 要订哪一间?",
                "- task_id t4 · 叫车 · done · 订OK了 A 间",
                "- task_id t5 · 买票 · failed · 会议室都满了",
                "- task_id t6 · 发邮件 · cancelled",
            ).joinToString("\n"),
            DeskBoard.render(views),
        )
    }

    // 要User做的事(问题", "接手", "前提)原文照列,带选项时连选项
    @Test
    fun whatTheTaskIsWaitingOnIsListedInFull() {
        val question = "Mini apps已经建OK了（t27e-取件码，Versions 1）。NotificationsSource只能You自己开：Open mini app，Menu里点「Data source」，把「取件码Notifications」Open，再点「Turn on notification access」给 Vexia Zovex Notification access。要Now去开吗？"
        val asking = DeskTaskView("t1", "取件码", DeskTaskPhase.NeedsYou, deskLine(question), null, steps = steps(*listOfNotNull(deskLine(question)).toTypedArray()),
            need = DeskNeed(question, listOf("Now去开", "Not now")))
        val board = DeskBoard.render(listOf(asking))!!
        assertTrue(board, "waiting on the user for: $question (options: Now去开 | Not now)" in board)
        val takeover = DeskTaskView("t2", "Pay", DeskTaskPhase.NeedsYou, "要You本人确认", null, need = DeskNeed("要You本人在「支付」页确认Pay", action = ActionKind.Takeover))
        assertTrue(DeskBoard.render(listOf(takeover))!!.endsWith("waiting on the user for: 要You本人在「支付」页确认Pay"))
    }

    @Test
    fun runningWithoutRecentFallsBackToLine() {
        assertEquals(
            "- task_id t1 · 订会议室 · running · Open日历",
            DeskBoard.render(listOf(DeskTaskView("t1", "订会议室", DeskTaskPhase.Running, "Open日历", null))),
        )
    }

    @Test
    fun tasksHeadingPointsToTaskCard() {
        assertTrue(DeskBackground.TASKS_HEADING.contains("task card"))
    }

    @Test
    fun memoryLookedUpOncePerUserText() = runBlocking {
        var views = listOf(DeskTaskView("t1", "订会议室", DeskTaskPhase.Running, null, null))
        val asked = mutableListOf<String>()
        val background = deskBackground({ views }, { asked += it; "Memory ${asked.size}" })
        val first = background.render("帮我订位子")!!
        views = listOf(DeskTaskView("t1", "订会议室", DeskTaskPhase.Done, "订OK了", null))
        val second = background.render("帮我订位子")!!
        assertEquals(listOf("帮我订位子"), asked)
        assertTrue(first.contains("Memory 1") && second.contains("Memory 1"))
        // 任务板每次Redraw:第二次已经是 done。
        assertTrue(second.contains("· done · 订OK了"))
        assertTrue(background.render("几点？")!!.contains("Memory 2"))
        assertEquals(listOf("帮我订位子", "几点？"), asked)
    }

    @Test
    fun queuedWithoutKnownPositionSaysQueued() {
        assertEquals("- task_id t1 · 查Delivery · queued", DeskBoard.render(listOf(DeskTaskView("t1", "查Delivery", DeskTaskPhase.Queued, null, null))))
    }

    @Test
    fun emptyBoardIsNull() {
        assertNull(DeskBoard.render(emptyList()))
    }

    @Test
    fun backgroundJoinsBoardAndMemory() = runBlocking {
        val views = listOf(DeskTaskView("t1", "订会议室", DeskTaskPhase.Running, null, null))
        val asked = mutableListOf<String>()
        val both = deskBackground({ views }, { asked += it; "喜欢靠窗" }).render("帮我订位子")!!
        assertEquals(listOf("帮我订位子"), asked)
        assertEquals(
            DeskBackground.TASKS_HEADING + "\n- task_id t1 · 订会议室 · running\n\n" + DeskBackground.MEMORY_HEADING + "\n喜欢靠窗",
            both,
        )
        assertEquals(DeskBackground.MEMORY_HEADING + "\n喜欢靠窗", deskBackground({ emptyList() }, { "喜欢靠窗" }).render("x"))
        assertNull(deskBackground({ emptyList() }, { null }).render("x"))
        assertNull(deskBackground({ emptyList() }, { " " }).render("x"))
    }

    @Test
    fun failingMemoryLeavesBoard() = runBlocking {
        val views = listOf(DeskTaskView("t1", "订会议室", DeskTaskPhase.Running, null, null))
        assertEquals(
            DeskBackground.TASKS_HEADING + "\n- task_id t1 · 订会议室 · running",
            deskBackground({ views }, { error("index broken") }).render("帮我订位子"),
        )
    }

    @Test
    fun noMemoryLookupWithoutUserWords() = runBlocking {
        var asked = false
        assertNull(deskBackground({ emptyList() }, { asked = true; "x" }).render(" "))
        assertEquals(false, asked)
    }
}

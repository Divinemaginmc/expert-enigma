package com.wangzan101.vexia_zovex.settings.ui

import org.junit.Rule
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.core.agent.RunProgress
import com.wangzan101.vexia_zovex.core.agent.TaskState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.Problem
import org.junit.Test
import com.wangzan101.vexia_zovex.chat.ui.ChatViewModel
import com.wangzan101.vexia_zovex.chat.ui.Exchange
import com.wangzan101.vexia_zovex.chat.ui.ExchangeStatus
import com.wangzan101.vexia_zovex.chat.ui.StepRow
import com.wangzan101.vexia_zovex.ui.firstThatStarts

class StatusCopyTest {
    @get:Rule val texts = EnglishTexts()

    // 频道Settings页打不开时依次退回,第一个能开的就停
    @Test
    fun firstThatStartsFallsBack() {
        val tried = mutableListOf<String>()
        assertTrue(firstThatStarts(listOf("channel", "app")) { tried += it; it == "app" })
        assertEquals(listOf("channel", "app"), tried)
        tried.clear()
        assertTrue(firstThatStarts(listOf("channel", "app")) { tried += it; true })
        assertEquals(listOf("channel"), tried)
        assertFalse(firstThatStarts(listOf("channel", "app")) { false })
    }

    @Test
    fun unavailableAccessibilityDistinguishesEnabledFromOff() {
        assertEquals("Vexia Zovex 的Accessibility serviceNoneTurn on：请在系统Settings的None障碍里Open Vexia Zovex。", StatusCopy.accessibilityUnavailable(enabled = false))
        val enabled = StatusCopy.accessibilityUnavailable(enabled = true)
        assertTrue(enabled.contains("On"))
        assertTrue(enabled.contains("Turn off后重NewTurn on"))
        assertTrue(enabled.contains("AllowRestricted制的Settings"))
        assertFalse(enabled.contains("NoneTurn on"))
    }

    @Test
    fun restrictedAccessibilityPointsToAppInfoInsteadOfOnlyToggling() {
        val p = Problem.Accessibility(AccessibilityState.EnabledNotRunning, restrictedSettings = true)
        assertTrue(StatusCopy.banner(p).detail.contains("AllowRestricted制的Settings"))
        val e = StatusCopy.explain(p, "14")
        assertEquals(Fix.OpenAppInfo, e.fix)
        assertTrue(e.body.contains("Apply信息"))
        assertTrue(e.body.contains("AllowRestricted制的Settings"))
    }

    @Test
    fun lockedAccessibilityKeepsTheUnlockGuidanceEvenWhenRestricted() {
        val p = Problem.Accessibility(
            AccessibilityState.EnabledNotRunning,
            userLocked = true,
            restrictedSettings = true,
        )
        assertTrue(StatusCopy.banner(p).detail.contains("解锁一次"))
        val e = StatusCopy.explain(p, "14")
        assertNull(e.fix)
        assertNull(e.action)
        assertTrue(e.body.contains("解锁一次"))
    }

    @Test
    fun paymentLinesOnePerField() {
        assertEquals("商品：拿铁 Large杯\n金额：¥18\nAddress：公司前台", StatusCopy.paymentLines("拿铁 Large杯", "¥18", "公司前台"))
        assertEquals("金额：¥18", StatusCopy.paymentLines(null, "¥18", " "))
        assertNull(StatusCopy.paymentLines(null, null, null))
    }

    // 照着记住的路线做", "一次做几步时,卡片Up写明在干什么
    @Test
    fun replayAndBatchCopy() {
        assertEquals("按以往的How-tosFast速Running（第 2/5 步）", StatusCopy.progress(RunProgress.Replay(2, 5)))
        assertEquals("一次执行 3 步", StatusCopy.progress(RunProgress.Batch(3)))
        assertEquals("已收集 · 12/36 · 2026-10-31", StatusCopy.progress(RunProgress.Task("已收集", 12, 36, "2026-10-31")))

        val ex = Exchange("查电量", emptyList(), ExchangeStatus.Working, live = true)
        val replaying = ChatViewModel.reduce(ex, TaskState.Running(0, "按以往的How-tosActions", progress = RunProgress.Replay(2, 5)))
        assertEquals("按以往的How-tosFast速Running（第 2/5 步）", replaying.line)
        val batching = ChatViewModel.reduce(replaying, TaskState.Running(1, "一起做", "do_steps", RunProgress.Batch(3)))
        assertEquals("一次执行 3 步", batching.line)
        // 步骤列表只列实际做过的事
        assertEquals(emptyList<StepRow>(), batching.steps)
    }

    @Test
    fun headsUpCopyForEachCombination() {
        val both = Problem.AttentionLowered(attention = true, result = true)
        val b = StatusCopy.banner(both)
        assertEquals("「Needs you」的Notifications不会弹出", b.title)
        assertEquals(
            "When you need to take over or approve，这类NotificationsNow只安静地进Notifications栏，容易错过。「Task results」的Notifications也一样。点「Turn on」，Open「在屏幕Up弹出」。\n" +
                "系统Settings › Apply › Vexia Zovex › Notifications › Needs you › 在屏幕Up弹出（有的系统叫「横幅」「悬浮Notifications」）",
            b.detail,
        )
        assertEquals("Turn on", b.link)
        assertEquals(Fix.OpenAttentionChannel, StatusCopy.directFix(both))
        assertEquals(Fix.OpenAttentionChannel, StatusCopy.explain(both, "14").fix)

        val attentionOnly = StatusCopy.banner(Problem.AttentionLowered(true, false))
        assertFalse(attentionOnly.detail.contains("也一样"))

        val resultOnly = Problem.AttentionLowered(attention = false, result = true)
        assertEquals("「Task results」的Notifications不会弹出", StatusCopy.banner(resultOnly).title)
        assertTrue(StatusCopy.banner(resultOnly).detail.contains("Notifications › Task results › 在屏幕Up弹出"))
        assertEquals(Fix.OpenResultChannel, StatusCopy.directFix(resultOnly))
        val e = StatusCopy.explain(resultOnly, "14")
        assertEquals("Turn on", e.action)
        assertEquals(Fix.OpenResultChannel, e.fix)
    }
}

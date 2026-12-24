package com.wangzan101.vexia_zovex.core.frontdesk

import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.GateReason
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeskEventTest {
    private fun running(narration: String?) = TaskState.Running(step = 1, note = "tap", narration = narration)

    private fun classify(previous: TaskState?, next: TaskState) = DeskEvents.classify("t1", previous, next)

    @Test
    fun idleToRunningIsStarted() {
        assertEquals(DeskEvent.Started("t1"), classify(TaskState.Idle, running("OpenSettings")))
    }

    @Test
    fun firstSeenRunningIsStarted() {
        assertEquals(DeskEvent.Started("t1"), classify(null, running("OpenSettings")))
    }

    @Test
    fun queuedToRunningIsStarted() {
        assertEquals(DeskEvent.Started("t1"), classify(TaskState.Held(GateReason.queued("前面还有 1 件")), running(null)))
    }

    @Test
    fun seatWaitThenRunningIsNotStartedAgain() {
        val seat = TaskState.Held(GateReason.waitingSeat("等「买菜」用完Phone", "c2"))
        assertNull(classify(running("OpenSettings"), seat))
        assertNull(classify(seat, running("OpenSettings")))
    }

    @Test
    fun seatWaitIsStillRunningPhase() {
        assertEquals(DeskTaskPhase.Running, deskPhaseOf(TaskState.Held(GateReason.waitingSeat("Waiting for another task to finish with the phone", null))))
    }

    @Test
    fun narrationChangeIsCleanedProgress() {
        val event = classify(running("OpenSettings"), running("点了「张三的生日会」 [120,340] 那一行"))
        assertEquals(DeskEvent.Progress("t1", "点了「张三的生日会」 那一行"), event)
    }

    @Test
    fun progressLineIsNotCut() {
        val event = classify(running("a"), running("字".repeat(500))) as DeskEvent.Progress
        assertEquals(500, event.line.length)
    }

    @Test
    fun narrationUnchangedAfterCleaningIsNull() {
        assertNull(classify(running("Tap [1,2]"), running("Tap [3,4]")))
    }

    @Test
    fun narrationBlankAfterCleaningIsNull() {
        assertNull(classify(running("OpenSettings"), running("[120, 340]")))
        assertNull(classify(running("OpenSettings"), running(null)))
    }

    @Test
    fun otherRunningFieldsChangingIsNull() {
        assertNull(classify(running("OpenSettings"), TaskState.Running(step = 2, note = "swipe", narration = "OpenSettings")))
    }

    @Test
    fun waitingInputIsNeedsAnswer() {
        assertEquals(
            DeskEvent.NeedsAnswer("t1", "选哪家?", listOf("A", "B")),
            classify(running("找店"), TaskState.WaitingInput("选哪家?", listOf("A", "B"))),
        )
    }

    @Test
    fun waitingConfirmationIsConfirmAction() {
        val next = TaskState.WaitingConfirmation(ConfirmationRequest(IrrevAction.send, target = "张三", content = "到了", amount = null, app = "chat"))
        assertEquals(DeskEvent.NeedsAction("t1", ActionKind.Confirm), classify(running("发Messages"), next))
    }

    @Test
    fun waitingTakeoverIsTakeoverAction() {
        assertEquals(
            DeskEvent.NeedsAction("t1", ActionKind.Takeover),
            classify(running("Sign in"), TaskState.WaitingTakeover("login", "请Sign in")),
        )
    }

    @Test
    fun heldNeedingYouIsPrerequisiteAction() {
        val held = TaskState.Held(GateReason("unlock", needsYou = true))
        assertEquals(DeskEvent.NeedsAction("t1", ActionKind.Prerequisite), classify(running("Open"), held))
    }

    @Test
    fun heldNotNeedingYouIsNull() {
        assertNull(classify(running("Open"), TaskState.Held(GateReason("network"))))
    }

    @Test
    fun terminalStatesMapToTerminalEvents() {
        assertEquals(DeskEvent.Succeeded("t1", "订OK了"), classify(running("Place order"), TaskState.Succeeded("订OK了")))
        assertEquals(
            DeskEvent.Failed("t1", "没找到"),
            classify(running("找"), TaskState.Failed("没找到", FailKind.GaveUp)),
        )
        assertEquals(DeskEvent.Cancelled("t1"), classify(running("找"), TaskState.Cancelled))
    }

    @Test
    fun succeededAnswerKeepsTheWholeResult() {
        val event = classify(running("读"), TaskState.Succeeded("x".repeat(20_000))) as DeskEvent.Succeeded
        assertEquals(20_000, event.answer.length)
    }

    @Test
    fun unchangedStateIsNull() {
        val waiting = TaskState.WaitingInput("选哪家?", listOf("A", "B"))
        assertNull(classify(waiting, waiting))
        assertNull(classify(TaskState.Cancelled, TaskState.Cancelled))
        assertNull(classify(running("OpenSettings"), running("OpenSettings")))
    }

    @Test
    fun idleIsNull() {
        assertNull(classify(null, TaskState.Idle))
    }

    @Test
    fun stripDetailsRemovesCoordinatesOnly() {
        assertEquals("点 『Title』 \"x\" 再点", stripDetails("点 [1, 2]（3，4） 『Title』 \"x\" 再点"))
    }
}

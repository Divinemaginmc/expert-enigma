package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.core.agent.GateReason
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.task.TaskGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 主Chat的问题卡按正On it的那件事此刻的Status画按钮:接管", "要You先办OK一件事画出来,Queue", "锁屏", "在跑不画。 */
class DeskNeedStatusTest {
    @Test fun takeoverKeepsReasonMessageAndPaymentLines() {
        val status = ChatReduce.needStatus(TaskState.WaitingTakeover("payment", "确认Pay", "电影票", "¥45", "万达影城"), { it })
        assertEquals(ExchangeStatus.NeedsTakeover("payment", "确认Pay", "电影票", "¥45", "万达影城"), status)
    }

    @Test fun heldThatNeedsYouIsAPausedCard() {
        val status = ChatReduce.needStatus(TaskState.Held(GateReason("x", "先Turn on accessibility", resumable = true, needsYou = true)), { it })
        assertEquals(ExchangeStatus.Paused("先Turn on accessibility", true), status)
    }

    @Test fun queuedLockedAndRunningDrawNothing() {
        assertNull(ChatReduce.needStatus(TaskState.Held(GateReason(GateReason.QUEUED, "排第 2")), { it }))
        assertNull(ChatReduce.needStatus(TaskState.Held(TaskGate.LOCKED), { it }))
        assertNull(ChatReduce.needStatus(TaskState.Idle, { it }))
    }

    @Test fun seatWaitDrawsNoCardAndShowsAWorkingLine() {
        val held = TaskState.Held(GateReason.waitingSeat("等「买菜」用完Phone", "c2"))
        assertNull(ChatReduce.needStatus(held, { it }))
        val ex = ChatReduce.state(Exchange("订票", emptyList(), ExchangeStatus.Working, live = true), held, { it })
        assertEquals(ExchangeStatus.Working, ex.status)
        assertEquals("等「买菜」用完Phone", ex.line)
    }

    @Test fun seatWaitLineKnowsHolderUntilTheSeatIsGranted() {
        val held = TaskState.Held(GateReason.waitingSeat("等「买菜」用完Phone", "c2"))
        val waiting = ChatReduce.state(Exchange("订票", emptyList(), ExchangeStatus.Working, live = true), held, { it })
        assertEquals("c2", waiting.seatHolder)
        assertNull(ChatReduce.state(waiting, TaskState.Running(step = 1, note = " "), { it }).seatHolder)
    }
}

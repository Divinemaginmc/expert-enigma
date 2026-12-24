package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.capsule.CapsuleCards
import com.wangzan101.vexia_zovex.capsule.CapsuleKind
import com.wangzan101.vexia_zovex.capsule.CapsuleRun
import com.wangzan101.vexia_zovex.capsule.CardContent
import com.wangzan101.vexia_zovex.capsule.CardRun
import com.wangzan101.vexia_zovex.core.agent.GateReason
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.chat.ui.ChatViewModel
import com.wangzan101.vexia_zovex.chat.ui.Exchange
import com.wangzan101.vexia_zovex.chat.ui.ExchangeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** 排在From队列里", "Not started yet的任务:各处都写Queued,不写Paused,也不给「Resume」(点了也From不了)。 */
class QueuedStateTest {
    @get:Rule val texts = EnglishTexts()

    private val why = "Queued:前面还有 1 个任务"
    private val queued = TaskState.Held(GateReason.queued(why))

    @Test fun queuedIsNotResumable() {
        assertFalse(queued.reason.resumable)
        assertFalse(queued.reason.needsYou)
    }

    @Test fun chatCardShowsQueuedNotPaused() {
        val ex = ChatViewModel.reduce(Exchange("订会议室", emptyList(), ExchangeStatus.Working, live = true), queued)
        assertEquals(ExchangeStatus.Queued(why), ex.status)
        assertEquals("Queued" to ChatCopy.Tone.Accent, ChatCopy.subtitle(ex, null))
    }

    // 不能点Resume的Wait(比如等You在屏幕Up选一Down)在Conversations里也不给Resume
    @Test fun chatCardOffersContinueOnlyWhenResumable() {
        val ex = Exchange("x", emptyList(), ExchangeStatus.Working, live = true)
        assertEquals(ExchangeStatus.Paused("挪走了", true), ChatViewModel.reduce(ex, TaskState.Held(TaskGate.paused("挪走了"))).status)
        assertEquals(ExchangeStatus.Paused("选一Down", false), ChatViewModel.reduce(ex, TaskState.Held(TaskGate.userStep("选一Down"))).status)
    }

    @Test fun notificationSaysQueued() {
        assertEquals("Queued" to why, TaskService.describe(queued))
        assertEquals("Paused" to "挪走了", TaskService.describe(TaskState.Held(TaskGate.paused("挪走了"))))
    }

    @Test fun capsuleCardHasNoContinue() {
        assertEquals(CardContent.Held(why, false), CapsuleCards.content(CardRun(CapsuleRun("a", "c-a", queued, goal = "订会议室"), CapsuleKind.Held, " ")))
    }
}

package com.wangzan101.vexia_zovex.core.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class RunInboxTest {
    @Test fun withdrawingOneMessageLeavesTheOthersInOrder() {
        val inbox = RunInbox()
        inbox.steer("a", "Change这句")
        inbox.steer("b", "留Down这句")
        assertTrue(inbox.withdrawSteer("a"))
        assertFalse(inbox.withdrawSteer("a"))
        assertEquals(listOf(RunInbox.UserSteer("b", "留Down这句")), inbox.takeSteers())
    }

    @Test fun withdrawingTheLastMessageClearsTheWakeup() {
        val inbox = RunInbox()
        inbox.steer("a", "撤回")
        assertTrue(inbox.withdrawSteer("a"))
        assertFalse(inbox.hasSteers())
        assertTrue(inbox.redirects.tryReceive().isFailure)
        assertTrue(inbox.close().isEmpty())
    }

    @Test fun consumedOrClosedMessagesCannotBeWithdrawn() {
        val consumed = RunInbox()
        consumed.steer("a", "已经交给Model")
        assertEquals(1, consumed.takeSteers().size)
        assertFalse(consumed.withdrawSteer("a"))
        val closed = RunInbox()
        closed.steer("b", "留给Down一任务")
        closed.close()
        assertFalse(closed.withdrawSteer("b"))
        assertEquals(listOf(RunInbox.UserSteer("b", "留给Down一任务")), closed.handoffUnconsumed())
    }

    // Computer追加的只归Current任务,撤不撤由Computer定:Phone这边撤不回,它照样交给Model
    @Test fun remoteSteersCannotBeWithdrawn() {
        val inbox = RunInbox()
        inbox.steerCurrent("r", "Computer追加")
        inbox.steer("p", "Phone插话")
        assertFalse(inbox.withdrawSteer("r"))
        assertTrue(inbox.withdrawSteer("p"))
        assertTrue(inbox.hasSteers())
        assertEquals(listOf(RunInbox.UserSteer("r", "Computer追加", currentTaskOnly = true)), inbox.takeSteers())
    }

    @Test fun withdrawalAndModelPickupHaveOnlyOneWinner() {
        repeat(100) {
            val inbox = RunInbox()
            inbox.steer("a", "原话")
            val withdrawn = AtomicBoolean()
            val editor = Thread { withdrawn.set(inbox.withdrawSteer("a")) }
            editor.start()
            val pickedUp = inbox.takeSteers()
            editor.join()
            assertEquals(1, (if (withdrawn.get()) 1 else 0) + pickedUp.size)
        }
    }

    /** Answer都是User自己的话:碰巧带着Mini apps页面Value的Mark(Paste来的)也去掉,不会被当成页面Value。 */
    @Test fun answersDropPageValueMarks() = kotlinx.coroutines.test.runTest {
        val inbox = RunInbox()
        var got: String? = null
        inbox.bind(object : RunInbox.Handler {
            override suspend fun answer(text: String, askId: String?): Boolean { got = text; return true }
            override suspend fun confirm(choice: com.wangzan101.vexia_zovex.core.action.ConfirmChoice, askId: String?) = false
            override suspend fun handBack(result: com.wangzan101.vexia_zovex.core.tool.HandBack, askId: String?) = false
            override fun cancel() {}
        })
        assertEquals(InputReceipt.Accepted, inbox.send(RunInput.Answer("要 " + com.wangzan101.vexia_zovex.core.miniapp.PageValues.mark("两盒"))))
        assertEquals("要 两盒", got)
    }
}

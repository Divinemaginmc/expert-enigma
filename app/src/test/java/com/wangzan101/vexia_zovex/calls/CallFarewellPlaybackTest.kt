package com.wangzan101.vexia_zovex.calls

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallFarewellPlaybackTest {
    @Test fun naturalClosingCanFinishWithoutACallerFarewellButOnlyAfterPlayback() {
        val turn = CallFarewellPlayback()
        turn.afterPairedFlush()
        turn.callerFinal("TimeAddress都清楚了，OK", complete = true)
        turn.assistantFinal("周三Down午两点，我Remember了。那就先这样。")
        assertNull(turn.takeFence())
        turn.audioStarted()
        turn.audio(4_800)
        turn.audioEnded()
        val fence = checkNotNull(turn.takeFence())
        assertFalse(fence.explicit)
        assertFalse(fence.reached(2, 4_800, 480, 2_879, fresh = true, routed = true))
        assertFalse(fence.reached(0, 4_800, 480, 2_880, fresh = true, routed = true))
        assertFalse(fence.reached(2, 4_800, 480, 2_880, fresh = false, routed = true))
        assertFalse(fence.reached(2, 4_800, 480, 2_880, fresh = true, routed = false))
        assertTrue(fence.reached(2, 4_800, 480, 2_880, fresh = true, routed = true))
        assertNull(turn.takeFence())
    }

    @Test fun agreedTimeGoodbyeAfterTheCallerConfirmsEndsTheCall() {
        val turn = CallFarewellPlayback()
        turn.afterPairedFlush()
        turn.callerFinal("没问题。", complete = true)
        turn.audioStarted()
        turn.audio(4_800)
        turn.assistantFinal("嗯嗯，OK。OK呀，谢谢您，那周五见。")
        turn.audioEnded()
        assertNotNull(turn.takeFence())
    }

    @Test fun dialogueContinuesOnCourtesyQuestionsIncompleteSpeechAndInterruption() {
        val turn = CallFarewellPlayback()
        for ((caller, complete, reply) in listOf(
            Triple("谢谢", true, "不客气，您还有别的问题吗？"),
            Triple("OK", true, "谢谢您。"),
            Triple("我考虑一Down", true, "这样吧。"),
            Triple("再见", false, "OK，再见"),
            Triple("我还有个问题", true, "You刚才是Speak‘那就先这样’吗？"),
            Triple("怎么Until推销Phone", true, "遇到推销Phone，您可以Speak：谢谢，我们就聊到这里。"),
            Triple("举个例子", true, "比如，谢谢您，那就先这样。"),
            Triple("刚才他怎么Speak", true, "Other partySpeak，谢谢，我们先这样吧。"),
        )) {
            turn.afterPairedFlush()
            turn.callerFinal(caller, complete)
            turn.audioStarted()
            turn.audio(480)
            turn.audioEnded()
            turn.assistantFinal(reply)
            assertNull(turn.takeFence())
        }
        turn.callerFinal("OK，再见", complete = true)
        turn.assistantFinal("OK，再见")
        turn.audioStarted()
        turn.audio(480)
        turn.cancelCandidate()
        turn.audioEnded()
        assertNull(turn.takeFence())
    }

    @Test fun explicitFarewellWorksWhenAudioEndsBeforeText() {
        val turn = CallFarewellPlayback()
        turn.callerFinal("OK，再见", complete = true)
        turn.audioStarted()
        turn.audio(480)
        turn.audioEnded()
        assertNull(turn.takeFence())
        turn.assistantFinal("OK，再见")
        val fence = turn.takeFence()
        assertNotNull(fence)
        assertTrue(checkNotNull(fence).explicit)
    }
}

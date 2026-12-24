package com.wangzan101.vexia_zovex.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallStopReasonTest {
    @Test fun closingMediaAfterTakeoverDoesNotReplaceHistoryOutcome() {
        val stop = CallStopReason()
        val takeover = CallText.legacy("Handed off to dialer")
        assertTrue(stop.record(takeover))
        assertFalse(stop.record(CallText.legacy("AI audio connection failed; the system is handling the call")))
        stop.refine(CallText.legacy("AI call time limit reached"), CallText.legacy("Time limit reached · ended by Android"))
        assertEquals(takeover, stop.value)
    }

    @Test fun aGenuineMediaFailureStaysRecordedWhenCallLaterEnds() {
        val stop = CallStopReason()
        val mediaFailure = CallText.legacy("AI audio connection failed; the system is handling the call")
        assertTrue(stop.record(mediaFailure))
        assertFalse(stop.record(CallText.legacy("Call ended")))
        assertEquals(mediaFailure, stop.value)
    }

    @Test fun timeoutMayBeRefinedWithItsOwnTelecomResult() {
        val stop = CallStopReason()
        val timeout = CallText.legacy("AI call time limit reached")
        assertTrue(stop.record(timeout))
        stop.refine(timeout, CallText.legacy("Time limit reached · ended by Android"))
        assertEquals(CallText.legacy("Time limit reached · ended by Android"), stop.value)
    }
}

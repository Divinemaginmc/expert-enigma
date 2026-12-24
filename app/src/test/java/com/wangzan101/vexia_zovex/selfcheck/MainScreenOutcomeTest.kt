package com.wangzan101.vexia_zovex.selfcheck

import com.wangzan101.vexia_zovex.core.selfcheck.Advice
import com.wangzan101.vexia_zovex.core.selfcheck.CheckStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/** 主屏不受打扰:Virtual displayNone自己的焦点时,主屏被动到是已知的系统限制,报部分Supported而不是Error(#393", "#80)。 */
class MainScreenOutcomeTest {
    @Test fun unchangedMainScreenPasses() {
        val outcome = MainScreenOutcome.of(emptyList(), focusShared = true, who = "Vexia Zovex")
        assertEquals(CheckStatus.Pass, outcome.status)
    }

    @Test fun changeWithSharedFocusIsKnownLimitNotFailure() {
        val outcome = MainScreenOutcome.of(listOf("actions", "end"), focusShared = true, who = "Vexia Zovex")
        assertEquals(CheckStatus.Partial, outcome.status)
        assertEquals(Advice.FocusShared, outcome.advice)
        assertEquals("top task changed during: actions, end (virtual display has no own focus)", outcome.detail)
    }

    @Test fun changeWithOwnFocusStillFails() {
        val outcome = MainScreenOutcome.of(listOf("end"), focusShared = false, who = "Vexia Zovex")
        assertEquals(CheckStatus.Fail, outcome.status)
        assertEquals(Advice.MainScreenChanged, outcome.advice)
    }
}

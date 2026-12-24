package com.wangzan101.vexia_zovex.task.ui

import com.wangzan101.vexia_zovex.core.trigger.TriggerWindow
import com.wangzan101.vexia_zovex.core.trigger.TriggerWindowState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlanFailureReasonTest {
    private fun window(state: TriggerWindowState, reason: String?) =
        TriggerWindow(triggerId = "p1", dueAtMs = 1L, claimedAtMs = 1L, state = state, reason = reason)

    /** 计划页ShowError原因（设计稿 §17 第 2 条）：Failed的那一次Remember了原因就带Up。 */
    @Test fun failedWindowShowsItsRecordedReason() {
        assertEquals("Model没配OK", failedReason(window(TriggerWindowState.Failed, "Model没配OK")))
    }

    /** 没记原因（or只有空白）的照旧只写「Failed」；原因里的Use行压成一行，列表里不撑High。 */
    @Test fun blankReasonsAndOtherStatesShowNoReason() {
        assertNull(failedReason(window(TriggerWindowState.Failed, null)))
        assertNull(failedReason(window(TriggerWindowState.Failed, "  \n ")))
        assertNull(failedReason(window(TriggerWindowState.Skipped, "condition_not_met")))
        assertEquals("Web打不开 Use个Time再试", failedReason(window(TriggerWindowState.Failed, " Web打不开\nUse个Time再试 ")))
    }
}

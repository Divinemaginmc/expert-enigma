package com.wangzan101.vexia_zovex.ui

import com.wangzan101.vexia_zovex.core.learn.teach.TeachPhase
import com.wangzan101.vexia_zovex.core.learn.teach.TeachSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.teach.ui.showDone

class TeachEntryTest {
    private fun saved(goal: String) = TeachSession(id = "s1", goal = goal, phase = TeachPhase.Saved)

    /** 收Down以后又带着另一个目标进来:先问New目标,不要停在Up一份的「已学会」页。 */
    @Test fun aNewGoalBringsBackTheIntroInsteadOfTheOldDonePage() {
        assertFalse(showDone(saved("在Small红书搜装修"), "在Maps里找充电桩"))
    }

    @Test fun enteringWithoutANewGoalStaysOnTheDonePage() {
        assertTrue(showDone(saved("在Small红书搜装修"), null))
        assertTrue(showDone(saved("在Small红书搜装修"), " "))
        assertTrue(showDone(saved("在Small红书搜装修"), "在Small红书搜装修"))
    }

    @Test fun onlyTheSavedPageIsDone() {
        assertFalse(showDone(saved("目标").copy(phase = TeachPhase.Recording), "别的目标"))
        assertFalse(showDone(null, "别的目标"))
    }
}

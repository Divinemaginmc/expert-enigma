package com.wangzan101.vexia_zovex.ui

import org.junit.Rule
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.core.agent.SpeedFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.settings.ui.DeveloperSwitches

class DeveloperSwitchesTest {
    @get:Rule val texts = EnglishTexts()

    /** 已转正的提速不再有开关,Experiments组只剩还没定Down来的直接Open页面。 */
    @Test
    fun onlyUnsettledSwitchesRemain() {
        assertEquals(listOf("deep-links"), DeveloperSwitches.experimental(SpeedFlags.OFF).map { it.id })
    }

    /** 拨动开关只Change它自己那一项,转正的几项保持原Value。 */
    @Test
    fun toggleChangesOnlyItsOwnFlag() {
        val base = SpeedFlags(inlineScreen = true, batchSteps = true, replay = true, lightSteps = true, adaptiveVision = true, tablesAtBirth = true)
        val sw = DeveloperSwitches.experimental(base).single()
        assertFalse(sw.checked)
        assertEquals(base.copy(deepLinks = true), sw.change(true))
        assertTrue(DeveloperSwitches.experimental(base.copy(deepLinks = true)).single().checked)
    }
}

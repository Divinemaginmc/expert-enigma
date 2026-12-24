package com.wangzan101.vexia_zovex.about.ui

import org.junit.Rule
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.about.CheckStatus
import com.wangzan101.vexia_zovex.about.ReleaseInfo
import com.wangzan101.vexia_zovex.about.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutCopyTest {
    @get:Rule val texts = EnglishTexts()

    private val r020 = ReleaseInfo("0.2.0", "Vexia Zovex 0.2.0", "- New", "2026-11-05", "https://github.com/wangzan101/Vexia Zovex/releases/tag/v0.2.0", null)
    private val r010 = r020.copy(version = "0.1.0")

    @Test
    fun checkRowStates() {
        assertEquals(AboutCopy.CheckValue(null), AboutCopy.checkValue(UpdateState()))
        assertTrue(AboutCopy.checkValue(UpdateState(status = CheckStatus.Checking)).spinner)
        // 连不Up但早先查到过New版:照样Notes有New版
        assertTrue(AboutCopy.checkValue(UpdateState(latest = r020, update = r020, status = CheckStatus.Failed)).dot)
    }
}

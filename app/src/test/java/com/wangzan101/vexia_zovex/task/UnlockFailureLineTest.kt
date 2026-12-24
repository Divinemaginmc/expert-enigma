package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.i18n.tr
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UnlockFailureLineTest {
    @get:Rule val texts = EnglishTexts()

    /** Paused:原句后补Up去哪里重NewSaveCredentials;所有Source都指向「Phone control」同一处。 */
    @Test
    fun pausedAppendsHowToResume() {
        val base = tr(R.string.device_local_unlock_failed)
        assertEquals(base + " " + tr(R.string.device_local_unlock_paused), unlockFailureLine(paused = true))
    }

    /** 没Pause(占位没落or已清掉)时保持原句,不误导User去重NewSaveCredentials。 */
    @Test
    fun notPausedKeepsTheOriginalLine() {
        assertEquals(tr(R.string.device_local_unlock_failed), unlockFailureLine(paused = false))
    }
}

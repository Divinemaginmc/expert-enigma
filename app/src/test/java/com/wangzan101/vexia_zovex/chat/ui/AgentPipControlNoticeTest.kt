package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** Small窗接管按钮的Notes:点画面在Small窗里不是接管 / 交回的入口(未接管时只拖窗,接管后点画面是ActionsVirtual display),别再用分屏那两句「Tap接管 / Tap交回」。 */
class AgentPipControlNoticeTest {
    @Test fun noticesNeverPointAtTappingThePicture() {
        assertEquals(R.string.pip_control_hint, pipControlNotice(operate = false, needsYou = false))
        assertEquals(R.string.pip_control_active, pipControlNotice(operate = true, needsYou = false))
        assertEquals(R.string.pip_control_active, pipControlNotice(operate = true, needsYou = true))
        // Needs you时按钮本来就是「Fix」,沿用那一句
        assertEquals(R.string.screen_control_start, pipControlNotice(operate = false, needsYou = true))
    }
}

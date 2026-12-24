package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.core.screen.uistate.Verification
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 安卓 13+ 走Input法通道一次Submit后的读回核对:和 SET_TEXT 那条路(typeAndVerify)用同一种归一——去空白", "全角半角统一。
 * #1551 只给后者加了 NFKC,这边没跟:Input框orInput法把 WLAN 转成 ＷＬＡＮ,同一段字在这条路Up照样判打错。
 */
class TextInputReadbackTest {
    @Test fun fullWidthReadbackCountsAsTyped() {
        assertEquals(Verification.MATCH, commitReadback("ＷＬＡＮ", "WLAN"))
        assertEquals(Verification.MATCH, commitReadback("Ｈｅｌｌｏ　１２３", "Hello 123"))
    }

    @Test fun whitespaceIsIgnoredAndOtherDifferencesStay() {
        assertEquals(Verification.MATCH, commitReadback("138 0013 8000", "13800138000"))
        assertEquals(Verification.MISMATCH, commitReadback("WLANX", "WLAN"))
        assertEquals(Verification.MISMATCH, commitReadback(" ", "WLAN"))
    }
}

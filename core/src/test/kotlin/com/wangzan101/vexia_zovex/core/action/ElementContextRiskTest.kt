package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.safety.gate.IrreversibleDetector
import com.wangzan101.vexia_zovex.core.safety.gate.classify
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 元素做的是什么只按它自己的Context判(Name", "同一行),不按整屏的字。 */
class ElementContextRiskTest {
    private fun screen(vararg e: UiElement) = ScreenSnapshot("s1", "com.any", e.toList(), 1080, 2400)

    @Test fun aSearchPlaceholderNextToASendButtonIsStillASendBox() {
        val field = UiElement("@e1", "EditText", "YouOK", 400, 0, listOf(0, 2200, 799, 2300), null, true, true, false, focused = true, placeholder = "Searchor提问")
        val send = UiElement("@e2", "Button", "Send", 900, 0, listOf(800, 2200, 999, 2300), null, true, false, false)
        val enter = Json.parseToJsonElement(" ""{"text":"YouOK","pressEnter":true}" "").jsonObject
        assertEquals(IrrevAction.send, IrreversibleDetector.classify("phone_type_text", enter, screen(field, send))?.action)
        assertNull(IrreversibleDetector.classify("phone_type_text", enter, screen(field)))
    }
}

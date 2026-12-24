package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.execute
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Press key被系统以缺注入PermissionsRefuse(#1107):不论是哪种Press key动作,Model拿到的结果都Speak清原因", "别Retry和给User的Change法。 */
class KeyInjectDeniedTest {
    private val fix = "FIX: turn on USB debugging (Security settings)"

    private fun run(tool: String, args: String, r: ActionResult): String = runBlocking {
        toolDispatcher(FakeScreen().apply { result = r }).execute(Part.ToolCall("c1", tool, args)).content.toString()
    }

    @Test
    fun failedKeyActionsBecomeKeyInjectDeniedWithTheFix() {
        // Back", "Press key", "Clear等各条Press key路径Error时的原因各不相同,Change写后都是同一个错误码
        for (reason in listOf("action_failed", "input_not_sent")) {
            val r = KeyInjectDenied.annotate(ActionResult.Failed(reason, "original hint"), fix) as ActionResult.Failed
            assertEquals(KeyInjectDenied.REASON, r.reason)
            assertEquals("$fix original hint", r.hint)
        }
        for ((tool, args) in listOf("phone_back" to "{}", "phone_press_key" to " ""{"key":"KEYCODE_ENTER"}" "")) {
            val text = run(tool, args, KeyInjectDenied.annotate(ActionResult.Failed("action_failed"), fix))
            assertTrue(text, text.contains(KeyInjectDenied.REASON))
            assertTrue(text, text.contains("INJECT_EVENTS"))
            assertTrue(text, text.contains("Do not retry key presses"))
            assertTrue(text, text.contains(fix))
        }
    }

    @Test
    fun succeededActionsKeepResultAndGetAHint() {
        val r = KeyInjectDenied.annotate(ActionResult.Ok(changed = true, hint = "tapped the back arrow"), fix) as ActionResult.Ok
        assertEquals(true, r.changed)
        assertTrue(r.hint!!, r.hint!!.startsWith("tapped the back arrow"))
        assertTrue(r.hint!!, r.hint!!.contains("refused a key press") && r.hint!!.endsWith(fix))
        val expired = ActionResult.Failed("ref_expired")
        assertSame(expired, KeyInjectDenied.annotate(expired, fix))
    }
}

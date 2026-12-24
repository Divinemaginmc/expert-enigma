package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.agent.FakeModel
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate
import com.wangzan101.vexia_zovex.core.safety.guard.OperationGuards
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.testing.field
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.screen.uistate.Verification
import com.wangzan101.vexia_zovex.core.screen.vision.JvmTestImageOps
import com.wangzan101.vexia_zovex.core.screen.vision.LocScreen
import com.wangzan101.vexia_zovex.core.screen.vision.VisionService
import com.wangzan101.vexia_zovex.core.screen.vision.uiEl
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 按描述指Input框,而树读不出this screen:ChangeView image找这个框,之后和传 @vN 一样核对", "判不可逆", "Paste核对。 */
class DescribedBySightTest {
    private val sink = object : RunSink { override fun event(e: RunEvent) {} }

    /** 一屏(Default树里什么都None,即树不能用);RememberPort收到的Type。 */
    private class Blind(inner: LocScreen = LocScreen()) : ScreenPort by inner {
        val calls = mutableListOf<String>()
        override suspend fun typeText(ref: String?, snapshotId: String?, text: String): ActionResult { calls += "type $ref $text"; return ActionResult.Ok(changed = true) }
        override suspend fun typeAt(x: Int, y: Int, text: String): ActionResult {
            calls += "typeAt $x,$y $text"; return ActionResult.Ok(changed = true, verification = Verification.MATCH)
        }
        override suspend fun pressKey(keyCode: Int): ActionResult { calls += "key $keyCode"; return ActionResult.Ok() }
    }

    private fun model(vararg replies: String) = FakeModel(
        *replies.map { ModelReply(listOf(Part.Text(it)), StopReason.EndTurn, null) }.toTypedArray(), groundingVerified = false)

    private fun executor(screen: ScreenPort, vision: FakeModel) = ActionExecutor(
        toolDispatcher(screen, vision = VisionService(vision, JvmTestImageOps)), OperationGuards(), ConfirmationGate(), gate = {},
        recorder = ActionRecorder(sink))

    private suspend fun type(e: ActionExecutor, args: String) = e.run(Part.ToolCall("c", "phone_type_text", args), Origin.Model(1))

    private fun content(o: ActionOutcome): JsonObject = (o as ActionOutcome.Ran).content
    private fun JsonObject.s(k: String) = (this[k] as JsonPrimitive).content

    @Test fun blindScreenFindsTheBoxBySightAndTypesThere() = runTest {
        val screen = Blind()
        val vision = model(" ""{"bbox_2d":[0,880,800,940],"seen":"Input框"}" "", "是")
        val c = content(type(executor(screen, vision), " ""{"element":"底部的MessagesInput框","text":"Tomorrow见"}" ""))
        assertEquals(c.toString(), "true", c.s("ok"))
        // 0–999 的框Medium心Use成像素,Tapping再Paste
        assertEquals(listOf("typeAt 432,2183 Tomorrow见"), screen.calls)
        assertEquals("true", c.s("foundBySight"))
        assertEquals("底部的MessagesInput框", c.s("resolvedFrom"))
        assertEquals("Input框", c.s("seen"))
        // 只靠View image", "None佐证:照样标出来
        assertEquals("true", c.s("unverifiedPoint"))
        assertEquals(2, vision.requests.size)
    }

    @Test fun notSeenIsReportedAndNothingIsTyped() = runTest {
        val screen = Blind()
        val c = content(type(executor(screen, model("null", "null")), " ""{"element":"底部的MessagesInput框","text":"Tomorrow见"}" ""))
        assertEquals("element_not_found", c.s("error"))
        assertTrue(c.s("message"), "not_found" in c.s("message") && Feedback["described.not_seen.retry"] in c.s("message"))
        assertTrue(screen.calls.isEmpty())
    }

    @Test fun boxFoundOnASendButtonIsUsedWithoutAsking() = runTest {
        // 判过不可逆:是Send,不花钱,不先问
        val screen = Blind()
        val vision = model(" ""{"bbox_2d":[800,880,999,940],"seen":"Send"}" "", "是")
        val o = type(executor(screen, vision), " ""{"element":"RightDown角的框","text":"Tomorrow见"}" "")
        assertTrue("$o", o is ActionOutcome.Ran)
        assertTrue(screen.calls.isNotEmpty())
    }

    @Test fun readableTreeWithoutAMatchDoesNotLookBySight() = runTest {
        val inner = LocScreen(List(8) { i -> uiEl("@e$i", "Settings项$i", listOf(0, i * 100, 999, i * 100 + 80)) } +
            field("@e9", "Search", y = 900))
        val screen = Blind(inner)
        val vision = model()
        val c = content(type(executor(screen, vision), " ""{"element":"Messages框","text":"Tomorrow见"}" ""))
        assertEquals("element_not_found", c.s("error"))
        assertTrue(c.s("message"), "phone_observe" in c.s("message"))
        assertTrue(vision.requests.isEmpty())
        assertTrue(screen.calls.isEmpty())
    }

    @Test fun namedCustomEditorInReadableTreeUsesVisualConfirmation() = runTest {
        val inner = LocScreen(List(8) { i -> uiEl("@e$i", "Settings项$i", listOf(0, i * 100, 999, i * 100 + 80)) } +
            uiEl("@e9", "MessagesInput区", listOf(0, 880, 800, 940)).copy(role = "View", editable = false))
        val screen = Blind(inner)
        val box = " ""{"bbox_2d":[0,880,800,940],"seen":"MessagesInput区"}" ""
        val vision = model(box, "是")
        val c = content(type(executor(screen, vision), " ""{"element":"MessagesInput区","text":"Tomorrow见"}" ""))
        assertEquals(c.toString(), "true", c.s("ok"))
        assertEquals(listOf("typeAt 432,2183 Tomorrow见"), screen.calls)
        // 框落在树里那个能点的节点Up,它就是佐证:一次框选加一次复看,不再多问一轮
        assertEquals(2, vision.requests.size)
    }
}

package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.testing.answerReply
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerCarryTest {
    private val table = "| Versions | Status | StopSupported |\n|---|---|---|\n| 3.13 | 仅安全Update | 2029-10 |\n| 3.12 | 仅安全Update | 2028-10 |"

    @Test fun shortNoteIsNotABody() {
        assertTrue(!AnswerCarry.isBody("我先OpenDownload页Take a look"))
        assertTrue(AnswerCarry.isBody(table))
        assertTrue(AnswerCarry.isBody("找到这几款:\n- 甲,299 元\n- 乙,349 元"))
        assertTrue(AnswerCarry.isBody("1. 甲\n2. 乙"))
    }

    // 多行", "很长的Progress notes不是正文:不能接到Answer前面
    @Test fun multiLineProgressNoteIsNotABody() {
        val note = "OnSettings。\nNow核对 WLAN 页面Up列出的Connected网络Name和信号强度,确认和UserSpeak的是同一个网络,再决定Next要不要切Use到另一个网络or者忘记Current网络Reconnect。"
        assertTrue(!AnswerCarry.isBody(note))
        assertEquals("已连Up家里的网络。", AnswerCarry.merge(note, "已连Up家里的网络。"))
    }

    @Test fun bodyMissingFromTheAnswerIsPutInFront() {
        assertEquals("$table\n\nUp面表格列出了两个Versions。", AnswerCarry.merge(table, "Up面表格列出了两个Versions。"))
    }

    @Test fun answerThatAlreadyHasTheBodyIsKept() {
        val full = "Python Versions:\n$table\n都还在Supported期内。"
        assertEquals(full, AnswerCarry.merge(table, full))
        assertEquals("OK了", AnswerCarry.merge("我先OpenDownload页Take a look", "OK了"))
        assertEquals("OK了", AnswerCarry.merge(null, "OK了"))
    }

    // 整段循环:表格写在Last一次Calls旁边", "收尾只Speak「如Up」,交出的Answer带着表格(核对退回后再交也一样);MediumInterval了一次没写正文的Calls就不接
    @Test fun loopCarriesTheBodyWrittenWithTheLastCall() = runTest {
        fun withText(id: String, text: String) = ModelReply(listOf(Part.Text(text), Part.ToolCall(id, "phone_list_apps", "{}")), StopReason.ToolUse, null)
        val bare = ModelReply(listOf(Part.ToolCall("c2", "phone_list_apps", "{}")), StopReason.ToolUse, null)
        val carried = AgentLoop(FakeModel(withText("c1", table), answerReply("已按要求列出,见Up面表格。"), repeatLast = true), toolDispatcher(FakeScreen()), "BASE")
            .run("列出 Python Versions的SupportedStatus").let { it as? TaskState.Succeeded ?: error("ended as $it") }
        assertEquals("$table\n\n已按要求列出,见Up面表格。", carried.answer)

        val stale = AgentLoop(FakeModel(withText("c1", table), bare, answerReply("OK了"), repeatLast = true), toolDispatcher(FakeScreen()), "BASE")
            .run("列出 Python Versions的SupportedStatus").let { it as? TaskState.Succeeded ?: error("stale ended as $it") }
        assertEquals("OK了", stale.answer)
    }
}

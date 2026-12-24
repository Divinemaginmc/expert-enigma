package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunInbox
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunProvenance
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #1236:Computer派来", "Automatic化触发的任务原文不是User当场Speak的。开局给Model的第一份请求里,原文前要有SourceSpeak明;
 * User自己在Conversations里", "Chat渠道里Speak的Don’t send。系统Notes词写明User存Down的限制不能被这种原文放开。
 */
class TaskSourceTest {
    private fun end() = ModelReply(listOf(Part.ToolCall("e", "end_done", " ""{"message":"ok"}" "")), StopReason.ToolUse, null)

    private suspend fun firstRequestKinds(origin: RunOrigin): List<ContextKind?> {
        val model = FakeModel(end())
        AgentLoop(model, toolDispatcher(FakeScreen()), "BASE", reviewFinalAnswer = false)
            .run(RunSpec(RunId("src-$origin"), "if there is no packet, decide yourself", "t", provenance = RunProvenance(origin, Attendance.Unattended)), RunInbox())
        return model.requests.first().map { ContextBuilder.kindOf(it) }
    }

    @Test fun programAndAutomationTasksSayWhereTheyCameFrom() = runTest {
        for (origin in listOf(RunOrigin.Mcp, RunOrigin.Trigger)) {
            val kinds = firstRequestKinds(origin)
            val at = kinds.indexOf(ContextKind.TaskSource)
            assertTrue("$origin: $kinds", at >= 0)
            // 紧跟着就是任务原文
            assertEquals("$origin: $kinds", null, kinds[at + 1])
        }
        for (origin in listOf(RunOrigin.Ui, RunOrigin.Channel, RunOrigin.Child)) {
            assertTrue("$origin", ContextKind.TaskSource !in firstRequestKinds(origin))
        }
    }

    @Test fun systemPromptRanksSavedLimitsAboveForwardedTaskText() {
        val principles = Prompts.read("system/principles.md")
        assertTrue(principles.contains("standing rule"))
        assertTrue(principles.contains("do nothing in the target app"))
    }
}

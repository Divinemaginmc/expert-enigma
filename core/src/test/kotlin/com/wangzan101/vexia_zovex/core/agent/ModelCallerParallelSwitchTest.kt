package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.SingleToolCall
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.search.WebSearch
import com.wangzan101.vexia_zovex.core.search.WebSearchResult
import com.wangzan101.vexia_zovex.core.testing.answerReply
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 并行Tool calling的开关按每次请求带的Tools定:带着作用在屏幕Up的Tools就保持每轮一个Calls(主循环对屏幕动作只执行第一个),
 * 只有Read only", "不碰屏幕的Tools时才放开。
 */
class ModelCallerParallelSwitchTest {
    private class Recording : ChatModel {
        override val name = "m"
        override val capabilities = Capabilities(toolCalls = true, vision = true, contextTokens = 32_000, reasoning = false)
        val single = mutableListOf<Boolean>()
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
            single += SingleToolCall.active()
            return answerReply("ok")
        }
    }

    private val history = listOf(Message(Role.User, listOf(Part.Text("YouOK")), Author.User))
    private val search = object : WebSearch {
        override suspend fun search(query: String, count: Int): WebSearchResult = WebSearchResult.Success(emptyList())
    }

    @Test fun screenToolsInTheRequestKeepOneCallPerTurn() = runTest {
        val tools = toolDispatcher(FakeScreen(), webSearch = search)
        val all = tools.definitions()
        val screen = all.filter { tools.surfaceOf(it.name) != null }
        val reads = all.filter { tools.parallelSafe(it.name) }
        assertTrue("fixture has screen tools", screen.isNotEmpty())
        assertTrue("fixture has parallel reads", reads.any { it.name == "web_search" })
        assertTrue("screen tools are never parallel reads", screen.none { it in reads })

        val model = Recording()
        val caller = ModelCaller(model, tools, null, SpeedFlags.OFF, RetryPolicy.NONE, {}, { 0 }).also { it.reset(" ") }
        caller.ask(history, reads, step = 1)          // 只有Read onlyTools:放开
        caller.ask(history, reads + screen, step = 2) // 屏幕ToolsExpand了:每轮一个
        caller.ask(history, all, step = 3)            // 整套Tools:每轮一个
        caller.ask(history, screen, step = 4)         // None可并行的:每轮一个
        assertEquals(listOf(false, true, true, true), model.single)
    }
}

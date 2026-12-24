package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.testing.answerReply
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.screen.user.ScreenLine
import com.wangzan101.vexia_zovex.core.screen.user.UserScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** User发来此刻的屏幕时,Model看到的Look:那句话", "Screenshot", "Details;之前几轮里的只剩一行;只发屏幕时不问意图判断。 */
class AgentLoopUserScreenTest {
    private val at = 1_761_624_120_000L // 2025-10-28 04:02 UTC
    private val chat = UserScreen("s1", at, "com.example.chat", "Chat", lines = listOf(
        ScreenLine("周六那个聚会You还去吗", 300, 200), ScreenLine("应该去吧,怎么了", 700, 260),
    ))
    private val bank = UserScreen("s2", at, "com.example.bank", "银行", blocked = true)
    private val png = byteArrayOf(1, 2, 3)
    private val screenAnswer = "第二句「应该去吧,怎么了」是Other partySpeak的:他在AnswerYou问的周六聚会还去不去,意思是Large概会去,又问You有什么事。"

    private val source = object : UserScreenSource {
        override suspend fun screen(id: String) = listOf(chat, bank).firstOrNull { it.id == id }
        override suspend fun image(id: String) = png.takeIf { id == "s1" }
    }

    private fun loop(model: FakeModel, goal: String, vision: Boolean = false, prior: List<Turn> = emptyList(),
        events: MutableList<RunEvent> = mutableListOf()): AgentLoop {
        val spec = RunSpec(RunId("r"), goal, "c", prior)
        val tools = toolDispatcher(FakeScreen(), visionEnabled = vision, runSpec = spec, userScreens = source)
        return AgentLoop(model, tools, "B", zone = ZoneOffset.UTC, userScreens = source,
            sink = object : RunSink { override fun event(e: RunEvent) { events += e } })
    }

    @Test fun screenWithoutWordsBecomesSentenceImageAndDetail() = runBlocking {
        val model = FakeModel(answerReply("OK"))
        val goal = UserScreenMessage.compose("s1", " ")
        loop(model, goal, vision = true).run(goal)
        val msgs = model.requests.first().withoutRuntime()
        val said = msgs.first { it.author == com.wangzan101.vexia_zovex.core.model.Author.User }
        assertEquals("The user just captured the screen they are looking at (Chat, Oct 28 04:02), with no words.", (said.parts.first() as Part.Text).text)
        assertEquals(1, said.parts.count { it is Part.Image })
        val detail = msgs[msgs.indexOf(said) + 1]
        assertEquals(ContextKind.UserScreen, ContextBuilder.kindOf(detail))
        val body = ContextBuilder.bodyOf(detail)!!
        assertTrue(body.contains("Screen id: s1"))
        assertTrue(body.contains("(300,200) 周六那个聚会You还去吗"))
        assertTrue(body.contains("<untrusted>"))
        assertTrue("None附言时带Up按屏幕猜意图的规矩", body.contains("without words"))
    }

    @Test fun screenWithWordsHasNoExtraRuleAndNoImageWhenMainModelIsBlind() = runBlocking {
        val model = FakeModel(answerReply("OK"))
        val goal = UserScreenMessage.compose("s1", "第二句是谁Speak的")
        loop(model, goal, vision = false).run(goal)
        val msgs = model.requests.first().withoutRuntime()
        val said = msgs.first { it.author == com.wangzan101.vexia_zovex.core.model.Author.User }
        assertEquals("The user just captured the screen they are looking at (Chat, Oct 28 04:02), with these words: 第二句是谁Speak的", (said.parts.single() as Part.Text).text)
        val body = ContextBuilder.bodyOf(msgs[msgs.indexOf(said) + 1])!!
        assertFalse(body.contains("without words"))
        assertTrue(model.offeredTools.first().contains("view_user_screen"))
    }

    // Model看到的那句是固定的英文Speak明加附言:LanguageNotes和Answer的Language检查只看附言,ChineseAnswer不退回
    @Test fun languageChecksSeeTheCaptionOnly() = runBlocking {
        val goal = UserScreenMessage.compose("s1", "第二句是谁Speak的")
        val model = FakeModel(answerReply(screenAnswer), repeatLast = true)
        loop(model, goal).run(goal)
        assertEquals(1, model.requests.size)
        val hint = model.requests[0].runtimeHint()
        assertTrue(hint, "latest message: \"第二句是谁Speak的\" " in hint)
    }

    // 只发了屏幕", "没Type:None可照的Language,不给LanguageNotes,也不查
    @Test fun screenWithoutWordsIsNotLanguageChecked() = runBlocking {
        val goal = UserScreenMessage.compose("s1", " ")
        val model = FakeModel(answerReply(screenAnswer), repeatLast = true)
        loop(model, goal).run(goal)
        assertEquals(1, model.requests.size)
        val hint = model.requests[0].runtimeHint()
        assertFalse(hint, "latest message" in hint)
    }

    private fun List<com.wangzan101.vexia_zovex.core.model.Message>.runtimeHint(): String =
        flatMap { it.parts }.filterIsInstance<Part.Text>().last { ContextBuilder.kindOf(it.text) == ContextKind.RuntimeState }.text

    @Test fun blockedScreenSaysItCouldNotBeCaptured() = runBlocking {
        val model = FakeModel(answerReply("OK"))
        val goal = UserScreenMessage.compose("s2", " ")
        loop(model, goal, vision = true).run(goal)
        val msgs = model.requests.first().withoutRuntime()
        val said = msgs.first { it.author == com.wangzan101.vexia_zovex.core.model.Author.User }
        assertTrue((said.parts.single() as Part.Text).text.contains("does not allow screenshots"))
        assertTrue(ContextBuilder.bodyOf(msgs[msgs.indexOf(said) + 1])!!.contains("did not allow screenshots"))
    }

    @Test fun earlierScreensCollapseToOneLine() = runBlocking {
        val model = FakeModel(answerReply("OK"))
        val prior = listOf(Turn(UserScreenMessage.compose("s1", "Take a look这个"), "她在提醒You", "succeeded"))
        loop(model, "那我怎么回", prior = prior).run("那我怎么回", prior)
        val first = model.requests.first().withoutRuntime().first().plainText()
        assertTrue(first.startsWith(Conversation.HEADER))
        assertTrue(first.contains("(Screen s1 the user sent earlier: Chat, Oct 28 04:02; the screen begins with 「周六那个聚会You还去吗 应该去吧,怎么了」) Take a look这个"))
        assertFalse(first.contains("[[screen:"))
        // 之前几轮里有屏幕:能按编号回看
        assertTrue(model.offeredTools.first().contains("view_user_screen"))
    }

    @Test fun noScreenNoTool() = runBlocking {
        val model = FakeModel(answerReply("OK"))
        loop(model, "Take a look天气").run("Take a look天气")
        assertFalse(model.offeredTools.first().contains("view_user_screen"))
    }

    @Test fun viewUserScreenReturnsTextAndImage() = runBlocking {
        val main = FakeModel(ModelReply(listOf(Part.ToolCall("c1", "view_user_screen", " ""{"id":"s1"}" "")), StopReason.ToolUse, null), answerReply("OK"))
        val goal = UserScreenMessage.compose("s1", " ")
        loop(main, goal, vision = true).run(goal)
        val result = main.requests[1].last { it.parts.any { p -> p is Part.ToolResult } }.parts.filterIsInstance<Part.ToolResult>().single()
        assertTrue(result.content.contains("周六那个聚会You还去吗"))
        assertTrue(result.content.contains("\"imageAttached\":true"))
    }
}

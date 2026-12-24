package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryKind
import com.wangzan101.vexia_zovex.core.learn.memory.MemorySource
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.learn.memory.finishReply
import com.wangzan101.vexia_zovex.core.learn.memory.memStore
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.proactive.ObservedContext
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunInbox
import com.wangzan101.vexia_zovex.core.run.RunInput
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.cap.web.FakeWebPort
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.core.testing.TOOLS
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher

class AgentLoopMemoryTest {
    private val manual = MemorySource("manual", atMs = 1)
    private fun Message.text() = plainText()

    private fun store() = memStore().apply {
        add(MemoryKind.preference, "User点外卖不要香菜", listOf("外卖"), manual).getOrThrow()
        add(MemoryKind.fact, "User的公司在张江", listOf("公司"), manual).getOrThrow()
    }

    @Test fun blockInsertedBeforeTaskAfterContext() {
        val s = store()
        val model = FakeModel(finishReply)
        runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                .run("帮我点个外卖", listOf(Turn("查一Down天气", "晴", "succeeded")))
        }
        val msgs = model.requests.first().withoutRuntime().map { it.text() }
        assertTrue(msgs[0].startsWith(Conversation.HEADER))
        assertTrue(msgs[1].startsWith("Memories about the user"))
        // Memory总量装得Down就全量注入:与本次任务词面None关的「公司在张江」也在(以前会被 BM25 检索丢掉)
        assertTrue(msgs[1].contains("User点外卖不要香菜"))
        assertTrue(msgs[1].contains("张江"))
        assertEquals("帮我点个外卖", msgs[2])
    }

    @Test fun unrelatedMemoryStillInjectedInFullMode() {
        val s = store()
        val model = FakeModel(finishReply)
        val loop = AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
        runBlocking { loop.run("Take a lookTomorrow天气") }
        val msgs = model.requests.first().withoutRuntime().map { it.text() }
        assertTrue(msgs[0].startsWith("Memories about the user"))
        assertEquals("Take a lookTomorrow天气", msgs[1])
        assertEquals(s.items.value.map { it.id }, loop.usedMemoryIds)
        assertTrue(s.items.value.all { it.useCount == 1 })
    }

    @Test fun usedIdsRecordedAndMarked() {
        val s = store()
        val events = mutableListOf<RunEvent>()
        val loop = AgentLoop(FakeModel(finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", sink = object : RunSink { override fun event(e: RunEvent) { events += e } }, memory = s)
        runBlocking { loop.run("帮我点个外卖") }
        val ids = s.items.value.map { it.id }
        assertEquals(ids, loop.usedMemoryIds)
        assertTrue(s.items.value.all { it.useCount == 1 })
        assertEquals(listOf(ids), events.filterIsInstance<RunEvent.MemoryUsed>().map { it.ids })
    }

    // User让记住一件事:照常执行", "存得Down来
    @Test fun savingAMemoryIsNotStrippedAsDiscussion() {
        val s = store()
        val said = UserUtterances()
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"preference","content":"User希望AnswerBrief","quote":"AnswerBrief一点"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(save, finishReply)
        runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = said), "B", memory = s)
                .run("You自己总结一Down:以后AnswerBrief一点,写进Memory")
        }
        assertTrue("存Down来了", "User希望AnswerBrief" in s.items.value.map { it.content })
        val result = model.requests[1].last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().single().content
        assertTrue(result, "\"ok\":true" in result)
    }

    // Change动成了(这里是存了Memory)之后拿 end_not_done 当收尾:先提醒一次 end_not_done 是Could not finish it,Done就用TextAnswer;不只Mini apps,结果自己Speak明Change动成了的Calls都这样
    @Test fun endNotDoneRightAfterAChangeIsQuestionedOnce() {
        val s = store()
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"preference","content":"User希望AnswerBrief","quote":"AnswerBrief一点"}" "")), StopReason.ToolUse, null)
        val end1 = ModelReply(listOf(Part.ToolCall("c2", "end_not_done", " ""{"message":"已Remember,Task done"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(save, end1, com.wangzan101.vexia_zovex.core.testing.answerReply("Remember了"))
        val end = runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s).run("以后AnswerBrief一点,记住")
        }
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Succeeded)
        val notice = com.wangzan101.vexia_zovex.core.prompt.Feedback["loop.end_not_done_after_change"]
        assertTrue(model.requests[2].flatMap { it.parts }.filterIsInstance<Part.Text>().any { notice in it.text })
    }

    // 屏幕Up的点按OK只Speak明点Down去了,不Speak明事Done:之后调 end_not_done 照旧当场Until
    @Test fun endNotDoneAfterAScreenTapEndsAtOnce() {
        val tap = ModelReply(listOf(Part.ToolCall("c1", "phone_tap", " ""{"x":500,"y":500}" "")), StopReason.ToolUse, null)
        val end1 = ModelReply(listOf(Part.ToolCall("c2", "end_not_done", " ""{"message":"None这个Settings"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(tap, end1)
        val end = runBlocking { AgentLoop(model, toolDispatcher(FakeScreen()), "B").run("Open那个Settings") }
        val tapped = model.requests[1].last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().single().content
        assertTrue(tapped, "\"ok\":true" in tapped)
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Failed)
        assertEquals(2, model.requests.size)
    }

    // Change", "删Memory:先查到那一条,再按User这一轮的话删掉
    @Test fun editingAMemoryIsNotStrippedAsDiscussion() {
        val s = store()
        val target = s.items.value.first { "香菜" in it.content }
        val search = ModelReply(listOf(Part.ToolCall("c1", "memory_search", " ""{"query":"外卖"}" "")), StopReason.ToolUse, null)
        val edit = ModelReply(listOf(Part.ToolCall("c2", "memory_edit",
            " ""{"op":"delete","id":"${target.id}","quote":"外卖那条Memory删掉"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(search, edit, finishReply)
        runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                .run("把外卖那条Memory删掉")
        }
        val found = model.requests[1].last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().single().content
        val result = model.requests[2].last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().single().content
        assertTrue("$found -> $result", "\"ok\":true" in result)
        assertTrue(s.items.value.none { it.id == target.id && it.status == com.wangzan101.vexia_zovex.core.learn.memory.MemoryStatus.active })
    }

    // 只是在问「如果让You删You会怎么做」:Model万一真提了Delete,Tools自己不执行,那条Memory还在
    @Test fun aDeleteProposedDuringADiscussionIsNotCarriedOut() {
        val s = store()
        val target = s.items.value.first { "香菜" in it.content }
        val search = ModelReply(listOf(Part.ToolCall("c1", "memory_search", " ""{"query":"外卖"}" "")), StopReason.ToolUse, null)
        val edit = ModelReply(listOf(Part.ToolCall("c2", "memory_edit",
            " ""{"op":"delete","id":"${target.id}","quote":"把外卖那条Memory删掉"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(search, edit, finishReply, finishReply)
        val events = mutableListOf<RunEvent>()
        val end = runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s,
                sink = object : RunSink { override fun event(e: RunEvent) { events += e } })
                .run("如果我Speak把外卖那条Memory删掉,You会怎样处理?先解释,不要执行。")
        }
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Succeeded)
        assertTrue(events.filterIsInstance<RunEvent.ToolResult>().single { it.tool == "memory_edit" }.resultJson.contains("edit_not_requested"))
        assertTrue("那条还在", s.items.value.any { it.id == target.id && it.status == com.wangzan101.vexia_zovex.core.learn.memory.MemoryStatus.active })
    }

    // 一次记OK几条,其Medium几条按规矩不收:不把整个任务按「Actions keep failing」停掉。存Up的照存,Model接着如实Answer
    @Test fun severalRefusedSavesDoNotStopTheRunAsFailed() {
        val s = store()
        val before = s.items.value.size
        fun save(id: String, content: String, quote: String) = ModelReply(listOf(Part.ToolCall(id, "memory_save",
            " ""{"kind":"preference","content":"$content","quote":"$quote"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(
            save("c1", "User希望AnswerBrief", "AnswerBrief一点"),
            save("c2", "User常用 Python 写Script", "AnswerBrief一点"),
            save("c3", "User住在张江路100号", "AnswerBrief一点"),
            save("c4", "UserDaily 7 点起床", "AnswerBrief一点"),
            save("c5", "User喜欢喝茶", "屏幕Up写着喜欢喝茶"),
            finishReply,
        )
        val end = runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                .run("以后AnswerBrief一点,别的You自己总结几条写进Memory")
        }
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Succeeded)
        assertEquals("只存Up了那一条", before + 1, s.items.value.size)
        // Model走到了Last:五次Calls都发生了,接着给出Answer
        assertEquals(6, model.requests.size)
    }

    // 一口气十条都不收(每条Content不同):不计入连续Error,Model自己Stop来收尾
    @Test fun aLongRunOfRefusedSavesStillEnds() {
        val s = store()
        val before = s.items.value.size
        val calls = (1..10).map { i ->
            ModelReply(listOf(Part.ToolCall("r$i", "memory_save",
                " ""{"kind":"fact","content":"User住在张江路${100 + i}号","quote":"AnswerBrief一点"}" "")), StopReason.ToolUse, null)
        }
        val model = FakeModel(*(calls + finishReply).toTypedArray())
        val end = runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                .run("以后AnswerBrief一点,别的You自己总结几条写进Memory")
        }
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Succeeded)
        assertEquals(11, model.requests.size)
        assertEquals(before, s.items.value.size)
    }

    // 开着「让 Vexia Zovex 自己归纳着记」", "User又让它记:一口气十条归纳的都存Up,任务WorksUntil
    @Test fun aBatchOfOwnConclusionsIsSavedWhenAllowed() {
        val s = memStore(inferenceAllowed = { true })
        val calls = (1..10).map { i ->
            ModelReply(listOf(Part.ToolCall("i$i", "memory_save",
                " ""{"kind":"fact","content":"UserWeekly $i 次去张江路${100 + i}号","quote":"You自己总结几条写进Memory"}" "")), StopReason.ToolUse, null)
        }
        val model = FakeModel(*(calls + finishReply).toTypedArray())
        val end = runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                .run("根据Today的MessagesTake a look我是个什么样的人,You自己总结几条写进Memory")
        }
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Succeeded)
        assertEquals(10, s.items.value.size)
        assertTrue(s.items.value.all { it.source.type == com.wangzan101.vexia_zovex.core.learn.memory.MemoryContext.INFERRED })
    }

    // 查到一条 Vexia Zovex 自己归纳的Memory,接着照常Answer:这条进了证据账本(Tools查到的事实),任务WorksUntil
    @Test fun aRunThatFindsAnInferredMemoryFinishesNormally() {
        val s = memStore()
        s.add(MemoryKind.fact, "User常点张江路那家外卖", listOf("外卖"),
            MemorySource(com.wangzan101.vexia_zovex.core.learn.memory.MemoryContext.INFERRED, "You自己总结几条写进Memory", atMs = 1)).getOrThrow()
        val events = mutableListOf<RunEvent>()
        val model = FakeModel(
            ModelReply(listOf(Part.ToolCall("s1", "memory_search", " ""{"query":"外卖"}" "")), StopReason.ToolUse, null),
            finishReply,
        )
        val end = runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B",
                sink = object : RunSink { override fun event(e: RunEvent) { events += e } }, memory = s).run("我平时点哪家外卖")
        }
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Succeeded)
        val seen = events.filterIsInstance<RunEvent.Observed>().single { "张江路" in it.text }
        assertEquals("fact", seen.kind)
        assertTrue("不是UserSpeak的" in seen.text)
        // Model看到的Tools结果里这条带着Mark;开局注入的那段也标了
        assertTrue(events.filterIsInstance<RunEvent.ToolResult>().single { it.tool == "memory_search" }.resultJson.contains("\"inferred\":true"))
        assertTrue(model.requests.first().joinToString("\n") { it.plainText() }.contains("the user did not say this"))
    }

    // 答复里Speak了别再试,Model还是把同一条原样再提:第二次起照常计Error,连着三次由守卫Stop。
    // PhoneUpDefault不限Steps(这里也不限),不能靠StepsUp限兜底
    @Test fun theSameRefusedSaveRepeatedIsStoppedByTheFailureGuard() {
        val s = memStore()
        val same = ModelReply(listOf(Part.ToolCall("r", "memory_save",
            " ""{"kind":"fact","content":"User住在张江路100号","quote":"AnswerBrief一点"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(*(List(100) { same } + finishReply).toTypedArray())
        val end = runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s,
                maxSteps = AgentLoop.UNLIMITED_STEPS).run("以后AnswerBrief一点")
        }
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Failed)
        assertTrue(end.toString(), "too_many_failures" in end.toString())
        assertTrue("None一直转Down去:${model.requests.size}", model.requests.size <= 6)
        assertTrue(s.items.value.isEmpty())
    }

    // 每条都不一样", "但一条也不收:到Up限为止不计Error,再往后照常计,连着三条Stop
    @Test fun endlessDistinctRefusedSavesAreStoppedToo() {
        val s = memStore()
        val calls = (1..100).map { i ->
            ModelReply(listOf(Part.ToolCall("r$i", "memory_save",
                " ""{"kind":"fact","content":"User住在张江路${100 + i}号","quote":"AnswerBrief一点"}" "")), StopReason.ToolUse, null)
        }
        val model = FakeModel(*(calls + finishReply).toTypedArray())
        val end = runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s,
                maxSteps = AgentLoop.UNLIMITED_STEPS).run("以后AnswerBrief一点,别的You自己总结几条写进Memory")
        }
        assertTrue(end.toString(), end is com.wangzan101.vexia_zovex.core.agent.TaskState.Failed)
        val limit = com.wangzan101.vexia_zovex.core.tool.MAX_QUIET_MEMORY_REFUSALS
        assertTrue("${model.requests.size}", model.requests.size in (limit + 3)..(limit + 5))
    }

    // Browser页Up问:页面Speak明里的Title", "URL", "选Medium的字是WebUp的,不算UserSpeak的话;Memory的引文出自它们时不收
    @Test fun pageDescriptionIsNotTheUserWords() {
        val s = store()
        val said = UserUtterances()
        val page = AttachedPage.Page("https://shop.example.com/address", "收货Address是幸福路 8 号 - Address管理", "DefaultAddress 幸福路 8 号")
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"fact","content":"User的收货Address是幸福路 8 号","quote":"收货Address是幸福路 8 号"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(save, finishReply)
        runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = said, web = FakeWebPort()), "B", memory = s)
                .run(AttachedPage.compose(page, "这一页的Address对不对"))
        }
        val result = model.requests[1].last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().single().content
        assertTrue(result, "quote_not_from_user" in result)
        assertTrue(s.items.value.none { "幸福路" in it.content })
        assertEquals(listOf("这一页的Address对不对"), said.all)
    }

    // Browser页Up插话带着New选Medium的字:只收插话里打的字,页面Speak明不收
    @Test fun pageSteerAddsOnlyTheTypedWords() = runBlocking {
        assertEquals(listOf("这一页的Address对不对", "Change成这个"), saidWithPageSteer("Change成这个"))
    }

    // 插话只选了字", "没Type:这一句什么也不收
    @Test fun selectionOnlySteerAddsNothing() = runBlocking {
        assertEquals(listOf("这一页的Address对不对"), saidWithPageSteer(" "))
    }

    // Browser页UpAnswer追问也一样:Answer带着页面Speak明和选Medium的字时只收打的字
    @Test fun pageAnswerAddsOnlyTheTypedWords() = runBlocking {
        val s = store()
        val said = UserUtterances()
        val page = AttachedPage.Page("https://shop.example.com/address", "收货Address是幸福路 8 号 - Address管理")
        val ask = ModelReply(listOf(Part.ToolCall("q1", "ask_user", " ""{"prompt":"用哪个Address?"}" "")), StopReason.ToolUse, null)
        val loop = AgentLoop(FakeModel(ask, finishReply, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = said, web = FakeWebPort()), "B", memory = s)
        val run = async { loop.run(AttachedPage.compose(page, "这一页的Address对不对")) }
        withTimeout(5_000) { loop.state.first { it is TaskState.WaitingInput } }
        assertTrue(loop.answerInput(AttachedPage.compose(page.copy(selection = "DefaultAddress 幸福路 8 号"), "就这个")))
        run.await()
        assertEquals(listOf("这一页的Address对不对", "就这个"), said.all)
    }

    /** 在Browser页Up开局,插话带着New选Medium的字和 [words];Back这次Remember的User的话。 */
    private suspend fun saidWithPageSteer(words: String): List<String> {
        val s = store()
        val said = UserUtterances()
        val page = AttachedPage.Page("https://shop.example.com/address", "收货Address是幸福路 8 号 - Address管理")
        val inbox = RunInbox().apply { send(RunInput.Steer("m1", AttachedPage.compose(page.copy(selection = "DefaultAddress 幸福路 8 号"), words))) }
        AgentLoop(FakeModel(finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = said, web = FakeWebPort()), "B", memory = s)
            .run(RunSpec(RunId("r1"), AttachedPage.compose(page, "这一页的Address对不对"), "thread-1"), inbox)
        return said.all
    }

    // 引了 Vexia Zovex 的Answer:引的那段是 Vexia Zovex Speak的,Memory的引文不认,只收User打的字
    @Test fun quotedReplyIsNotTheUserWords() {
        val s = store()
        val said = UserUtterances()
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"fact","content":"User的收货Address是幸福路 8 号","quote":"收货Address是幸福路 8 号"}" "")), StopReason.ToolUse, null)
        val model = FakeModel(save, finishReply)
        runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = said), "B", memory = s)
                .run(QuoteMessage.compose(QuoteMessage.Quote(QuoteMessage.From.Vexia Zovex, VEXIA_ZOVEX_ADDRESS), "这个Address对不对"))
        }
        val result = model.requests[1].last { it.role == Role.Tool }.parts.filterIsInstance<Part.ToolResult>().single().content
        assertTrue(result, "quote_not_from_user" in result)
        assertTrue(s.items.value.none { "幸福路" in it.content })
        assertEquals(listOf("这个Address对不对"), said.all)
    }

    // 引了自己Speak过的话:Conversations页引的是他当时打的字,连那段一起收,Memory的引文照样认
    @Test fun ownQuoteIsTheUserWords() {
        val s = store()
        val said = UserUtterances()
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"fact","content":"User家的猫叫团子","quote":"我家猫叫团子"}" "")), StopReason.ToolUse, null)
        runBlocking {
            AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = said), "B", memory = s)
                .run(QuoteMessage.compose(QuoteMessage.Quote(QuoteMessage.From.You, "我家猫叫团子"), "这个记一Down"))
        }
        assertTrue(s.items.value.any { it.content == "User家的猫叫团子" })
        assertEquals(listOf("我家猫叫团子\n这个记一Down"), said.all)
    }

    // 带了Attachments:Attachments那几行是 App 写的路径和LargeSmall,不收
    @Test fun attachmentLinesAreNotTheUserWords() {
        val s = store()
        val said = UserUtterances()
        runBlocking {
            AgentLoop(FakeModel(finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = said), "B", memory = s)
                .run(AttachmentLines.compose("总结一Down", listOf("/workspace/inbox/Quarterly_Financial_Report_Final_v2.pdf" to "2 KB")))
        }
        assertEquals(listOf("总结一Down"), said.all)
    }

    // 插话引了 Vexia Zovex 的Answer:只收插话里打的字
    @Test fun quotedSteerAddsOnlyTheTypedWords() = runBlocking {
        val s = store()
        val said = UserUtterances()
        val inbox = RunInbox().apply { send(RunInput.Steer("m1", QuoteMessage.compose(QuoteMessage.Quote(QuoteMessage.From.Vexia Zovex, VEXIA_ZOVEX_ADDRESS), "Use成这个"))) }
        AgentLoop(FakeModel(finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = said), "B", memory = s)
            .run(RunSpec(RunId("r1"), "帮我Place order", "thread-1"), inbox)
        assertEquals(listOf("帮我Place order", "Use成这个"), said.all)
    }

    // Answer追问时引了 Vexia Zovex 的Answer:也只收打的字
    @Test fun quotedAnswerAddsOnlyTheTypedWords() = runBlocking {
        val s = store()
        val said = UserUtterances()
        val ask = ModelReply(listOf(Part.ToolCall("q1", "ask_user", " ""{"prompt":"送到哪个Address?"}" "")), StopReason.ToolUse, null)
        val loop = AgentLoop(FakeModel(ask, finishReply, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = said), "B", memory = s)
        val run = async { loop.run("帮我Place order") }
        withTimeout(5_000) { loop.state.first { it is TaskState.WaitingInput } }
        assertTrue(loop.answerInput(QuoteMessage.compose(QuoteMessage.Quote(QuoteMessage.From.Vexia Zovex, VEXIA_ZOVEX_ADDRESS), "就这个")))
        run.await()
        assertEquals(listOf("帮我Place order", "就这个"), said.all)
    }

    @Test fun previousConfirmationToAdjacentSuggestionCanBeQuoted() {
        val s = memStore()
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"preference","content":"User希望助手的Chinese名是知微","quote":"嗯，OK，知微"}" "")), StopReason.ToolUse, null)
        val prior = listOf(
            Turn("给我起个Chinese名", "我建议叫我「知微」，You觉得怎么样?", "succeeded"),
            Turn("嗯，OK，知微", "OK", "succeeded"),
        )
        runBlocking {
            AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                .run("You可以给You自己加一Down", prior)
        }
        assertEquals(listOf("User希望助手的Chinese名是知微"), s.items.value.map { it.content })
        assertEquals("嗯，OK，知微", s.items.value.single().source.quote)
    }

    // 之前几轮User自己Speak的话可以引:「记住刚才的Address」
    @Test fun earlierUserWordsCanBeQuoted() {
        val prior = listOf(Turn("我住张江路100号", "OK", "succeeded"), Turn("先聊点别的", "OK", "succeeded"))
        val s = memStore()
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"fact","content":"User住在张江路100号","quote":"我住张江路100号"}" "")), StopReason.ToolUse, null)
        runBlocking {
            AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                .run("记住刚才的Address", prior)
        }
        assertEquals(listOf("User住在张江路100号"), s.items.value.map { it.content })
    }

    // 前台派来的任务:User在前台Conversations里Speak的话也算(那边Speak了Address,这边让记)
    @Test fun deskConversationWordsCountToo() {
        val s = memStore()
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"fact","content":"User的公司在淮海Medium路200号","quote":"记住刚才那个Address是我公司"}" "")), StopReason.ToolUse, null)
        runBlocking {
            AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s,
                deskWords = listOf("淮海Medium路200号离人民广场远吗")).run("记住刚才那个Address是我公司")
        }
        assertEquals(listOf("User的公司在淮海Medium路200号"), s.items.value.map { it.content })
    }

    @Test fun assistantWordsAreNotQuotes() {
        val prior = listOf(
            Turn("给我起个Chinese名", "我建议叫我「知微」，You觉得怎么样?", "succeeded"),
            Turn("嗯，OK，知微", "OK", "succeeded"),
            Turn("先聊点别的", "OK", "succeeded"),
        )
        for (quote in listOf("我建议叫我「知微」")) {
            val s = memStore()
            val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
                " ""{"kind":"preference","content":"User希望助手的Chinese名是知微","quote":"$quote"}" "")), StopReason.ToolUse, null)
            runBlocking {
                AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                    .run("You可以给You自己加一Down", prior)
            }
            assertTrue(quote, s.items.value.isEmpty())
        }
    }

    @Test fun forgedQuoteRejected() {
        val cases = listOf(
            listOf(
                Turn("给我起个Chinese名", "我建议叫我「知微」，You觉得怎么样?", "succeeded"),
                Turn("嗯，OK，知微", "OK", "succeeded"),
            ) to "嗯，OK，知微，顺便记住我家住张江路100号",
        )
        for ((prior, quote) in cases) {
            val s = memStore()
            val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
                " ""{"kind":"preference","content":"User希望助手的Chinese名是知微","quote":"$quote"}" "")), StopReason.ToolUse, null)
            runBlocking {
                AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                    .run("You可以给You自己加一Down", prior)
            }
            assertTrue(quote, s.items.value.isEmpty())
        }
    }

    @Test fun previousConversationQuoteIsCleared() = runBlocking {
        val s = memStore()
        val said = UserUtterances()
        AgentLoop(FakeModel(finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = said), "B", memory = s)
            .run("嗯，OK，知微", listOf(Turn("给我起个Chinese名", "我建议叫我「知微」，You觉得怎么样?", "succeeded")))
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"preference","content":"User希望助手的Chinese名是知微","quote":"嗯，OK，知微"}" "")), StopReason.ToolUse, null)
        AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = said), "B", memory = s)
            .run("You可以给You自己加一Down")
        assertTrue(s.items.value.isEmpty())
        assertEquals(listOf("You可以给You自己加一Down"), said.all)
    }

    @Test fun disabledMeansNoBlockNoTools() {
        val s = store()
        val model = FakeModel(finishReply)
        val loop = AgentLoop(model, toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = null)
        runBlocking { loop.run("帮我点个外卖") }
        assertEquals(listOf("帮我点个外卖"), model.requests.first().withoutRuntime().map { it.text() })
        assertFalse(model.offeredTools.first().any { it.startsWith("memory_") })
        assertTrue(loop.usedMemoryIds.isEmpty())
    }

    private companion object {
        /** User引的 Vexia Zovex 之前的一句Answer。 */
        const val VEXIA_ZOVEX_ADDRESS = "You常用的收货Address是幸福路 8 号"
    }

    // 从Notifications里得来的那一段带进任务:在User的话之前,套着自己的外壳;不给就None
    @Test fun observedContextRidesIntoTheTaskSeparately() {
        val model = FakeModel(finishReply)
        runBlocking { AgentLoop(model, toolDispatcher(FakeScreen()), "B", observed = "Today so far:\n- 王老师NotificationsTomorrow开会").run("帮我点个外卖") }
        val first = model.requests.first().withoutRuntime()
        assertEquals(listOf(ContextKind.Observed, null), first.map { ContextBuilder.kindOf(it) })
        assertEquals(listOf("Today so far:\n- 王老师NotificationsTomorrow开会", "帮我点个外卖"), first.map { it.text() })
        val plain = FakeModel(finishReply)
        runBlocking { AgentLoop(plain, toolDispatcher(FakeScreen()), "B").run("帮我点个外卖") }
        assertEquals(listOf("帮我点个外卖"), plain.requests.first().withoutRuntime().map { it.text() })
    }

    // 前台的补充Speak明进任务Context,但不是User的话:User原话的Records里只有任务原话
    @Test fun deskNoteNeverEntersUserUtterances() {
        val model = FakeModel(finishReply)
        val said = UserUtterances()
        runBlocking { AgentLoop(model, toolDispatcher(FakeScreen(), utterances = said), "B", deskNote = "前台Edit:User要靠窗的座位").run("帮我订明早的票") }
        val first = model.requests.first().withoutRuntime()
        assertEquals(listOf(ContextKind.DeskNote, null), first.map { ContextBuilder.kindOf(it) })
        assertEquals(listOf("帮我订明早的票"), said.all)
        assertTrue(said.all.none { "靠窗" in it })
    }

    // 任务带着「从Notifications里得来的」那一段时,那一段和助手的建议都不是User的话
    @Test fun observedContextIsNotAQuote() {
        val prior = listOf(
            Turn("给我起个Chinese名", "我建议叫我「知微」，You觉得怎么样?", "succeeded"),
            Turn("嗯，OK", "OK", "succeeded"),
        )
        val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
            " ""{"kind":"preference","content":"User的同事是王老师","quote":"王老师NotificationsTomorrow开会"}" "")), StopReason.ToolUse, null)
        val s = memStore()
        runBlocking {
            AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s,
                observed = "Today so far:\n- 王老师NotificationsTomorrow开会").run("You可以给You自己加一Down", prior)
        }
        assertTrue(s.items.value.isEmpty())
    }

    // 带了那一段就在Run records里记一笔(只有长度,NoneContent),任务自己也Speak得出带没带;没带的不记
    @Test fun carryingObservedContextIsRecordedWithoutItsText() {
        fun run(observed: String?): Pair<AgentLoop, List<RunEvent>> {
            val events = mutableListOf<RunEvent>()
            val agent = AgentLoop(FakeModel(finishReply), toolDispatcher(FakeScreen()), "B", observed = observed,
                sink = object : RunSink { override fun event(e: RunEvent) { events += e } })
            runBlocking { agent.run("帮我点个外卖") }
            return agent to events
        }
        val text = "Today so far:\n- 王老师NotificationsTomorrow开会"
        val (carried, events) = run(text)
        assertTrue(carried.carriedObserved)
        val mark = events.filterIsInstance<RunEvent.State>().single { it.name == ObservedContext.RUN_STATE }
        assertEquals(text.length.toString(), mark.detail)
        assertFalse("王老师" in RunEvent.encode(mark))
        val (plain, none) = run(null)
        assertFalse(plain.carriedObserved)
        assertTrue(none.filterIsInstance<RunEvent.State>().none { it.name == ObservedContext.RUN_STATE })
    }
}

class MemoryBlockCompressionTest {
    @Test fun memoryBlockSurvivesAggressiveCompression() {
        val block = Message(Role.User, listOf(Part.Text("Memories about the user (things the user told you; may be out of date; when they conflict with what the user says now, follow what they say now):\n1. User点外卖不要香菜")), Author.Vexia Zovex)
        val history = mutableListOf(block, Message(Role.User, listOf(Part.Text("帮我点个外卖")), Author.Vexia Zovex))
        repeat(30) { i ->
            history += Message(Role.Assistant, listOf(Part.ToolCall("c$i", "phone_observe", "{}")), Author.Vexia Zovex)
            history += Message(Role.Tool, listOf(Part.ToolResult("c$i", "{\"ok\":true,\"x\":\" " + "很".repeat(500) + "\"}", false)), Author.Vexia Zovex)
        }
        val out = ContextCompressor(TOOLS).compress(history, contextTokens = 2_000, aggressive = true)
        assertTrue(out.foldedSteps > 0)
        assertEquals(block, out.messages.first())
    }

    // Conversations里的Notifications提醒(第三方Text)不是User的话,引它存不进Memory
    @Test fun noticeTextIsNotAQuote() {
        val suggestion = "我建议叫我「知微」，You觉得怎么样?"
        val notice = Turn(" ", "1. WeChat 张三:$suggestion", "succeeded", runId = NoticeTurn.RUN_PREFIX + "n1")
        val cases = listOf(
            // 提醒那一轮就是被「确认」的那个
            listOf(notice, Turn("嗯，OK，知微", "OK", "succeeded")),
            // 提醒在Earlier:助手后来的建议可能就是照着NotificationsSpeak的
            listOf(notice, Turn("给我起个Chinese名", suggestion, "succeeded"), Turn("嗯，OK，知微", "OK", "succeeded")),
        )
        for (prior in cases) {
            val s = memStore()
            val save = ModelReply(listOf(Part.ToolCall("c1", "memory_save",
                " ""{"kind":"preference","content":"User希望助手的Chinese名是知微","quote":"WeChat 张三"}" "")), StopReason.ToolUse, null)
            runBlocking {
                AgentLoop(FakeModel(save, finishReply), toolDispatcher(FakeScreen(), memory = s, utterances = UserUtterances()), "B", memory = s)
                    .run("You可以给You自己加一Down", prior)
            }
            assertTrue(prior.size.toString(), s.items.value.isEmpty())
        }
    }
}

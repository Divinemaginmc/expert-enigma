package com.wangzan101.vexia_zovex.core.run

import com.wangzan101.vexia_zovex.core.action.ActionExecutor
import com.wangzan101.vexia_zovex.core.action.ActionOutcome
import com.wangzan101.vexia_zovex.core.action.ActionRecorder
import com.wangzan101.vexia_zovex.core.action.Origin
import com.wangzan101.vexia_zovex.core.action.OutwardPacing
import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.screen.uistate.DwellInterrupted
import com.wangzan101.vexia_zovex.core.cap.web.PageDwell
import com.wangzan101.vexia_zovex.core.cap.web.PagePacing
import com.wangzan101.vexia_zovex.core.safety.guard.OperationGuards
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.testing.answerReply
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.execute
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 插话是补充:撤掉等着的Model请求", "提前Until纯Wait", "收尾前到的话接着做;做过的一概保留,节奏保护不丢。 */
class SteerInterruptTest {
    private fun spec() = RunSpec(RunId("r1"), "Take a look", "thread-1")
    private fun call(id: String, name: String, args: String = "{}") = ModelReply(listOf(Part.ToolCall(id, name, args)), StopReason.ToolUse, null)

    /** 第 n 次请求(从 1 数)交给 [reply];收到的Messages另存一份。 */
    private class Scripted(private val reply: suspend (Int) -> ModelReply) : ChatModel {
        override val capabilities = Capabilities(toolCalls = true, vision = false, contextTokens = 128_000, reasoning = false)
        val requests = mutableListOf<List<Message>>()
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
            requests += messages.toList()
            return reply(requests.size)
        }
    }

    private fun List<Message>.steerIndex(text: String) =
        indexOfFirst { m -> m.author == Author.User && m.parts.filterIsInstance<Part.Text>().any { "${AgentLoop.STEER_MARKER}\n$text" == it.text } }

    private fun List<Message>.results() = flatMap { m -> m.parts.filterIsInstance<Part.ToolResult>() }

    @Test fun remoteInstructionReachesTheExistingLoopAndEmitsItsMessageId() = runTest {
        val inbox = RunInbox()
        val entered = CompletableDeferred<Unit>()
        val events = mutableListOf<RunEvent>()
        val model = Scripted { n ->
            if (n == 1) { entered.complete(Unit); awaitCancellation() }
            else answerReply("只EditToday的Messages")
        }
        val run = spec().copy(provenance = RunProvenance(RunOrigin.Mcp, Attendance.Reachable))
        val agent = AgentLoop(model, toolDispatcher(FakeScreen()), "BASE", sink = object : RunSink {
            override fun event(e: RunEvent) { events += e }
        })
        val running = async { agent.run(run, inbox) }
        entered.await()
        assertEquals(InputReceipt.Accepted, inbox.steerCurrent("remote-1", "只EditToday"))
        assertTrue(running.await() is TaskState.Succeeded)
        assertEquals(2, model.requests.size)
        assertTrue(model.requests.last().steerIndex("只EditToday") >= 0)
        assertTrue(events.filterIsInstance<RunEvent.State>().any { it.name == "steer_received" && it.detail == "remote-1" })
        assertTrue(inbox.handoffUnconsumed().isEmpty())
        assertEquals(InputReceipt.Closed, inbox.steerCurrent("late", "不要另起任务"))
    }

    @Test fun steerDuringModelCallCancelsItAndReasksAfterTheUntouchedHistory() = runTest {
        val inbox = RunInbox()
        val entered = CompletableDeferred<Unit>()
        var cancelled = false
        val model = Scripted { n ->
            when (n) {
                1 -> call("c1", "phone_observe")
                2 -> { entered.complete(Unit); try { awaitCancellation() } finally { cancelled = true } }
                else -> answerReply("Done")
            }
        }
        val running = async { AgentLoop(model, toolDispatcher(FakeScreen()), "BASE").run(spec(), inbox) }
        entered.await()
        // 普通插话(不是 Redirect)也撤掉等着的请求
        assertEquals(InputReceipt.Accepted, inbox.send(RunInput.Steer("m1", "顺便Take a look价格")))
        val end = running.await()
        assertTrue(cancelled)
        assertTrue("$end", end is TaskState.Succeeded)
        assertEquals(3, model.requests.size)
        val cut = model.requests[1]
        val again = model.requests[2]
        // 撤掉的那次请求发过的Messages原样留在前面(Package括第一步的Tools结果),插话接在后面
        assertEquals(cut, again.take(cut.size))
        assertTrue(cut.results().any { it.callId == "c1" })
        assertEquals(cut.size, again.steerIndex("顺便Take a look价格"))
    }

    /** 后退要等 [release] 才做完。 */
    private class SlowBack : ScreenPort by FakeScreen() {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var backs = 0
        override suspend fun back(): ActionResult { entered.complete(Unit); release.await(); backs++; return ActionResult.Ok(changed = true) }
    }

    @Test fun steerDuringToolExecutionLetsTheToolFinishThenFollowsItsResult() = runTest {
        val inbox = RunInbox()
        val screen = SlowBack()
        val model = Scripted { n -> if (n == 1) call("c1", "phone_back") else answerReply("Done") }
        val running = async { AgentLoop(model, toolDispatcher(screen), "BASE").run(spec(), inbox) }
        screen.entered.await()
        assertEquals(InputReceipt.Accepted, inbox.send(RunInput.Steer("m1", "回到首页")))
        screen.release.complete(Unit)
        running.await()
        assertEquals(1, screen.backs)
        assertEquals(2, model.requests.size)
        val next = model.requests[1]
        val resultAt = next.indexOfFirst { m -> m.parts.any { it is Part.ToolResult && it.callId == "c1" } }
        val result = next[resultAt].parts.filterIsInstance<Part.ToolResult>().single { it.callId == "c1" }
        assertFalse(result.content, result.isError)
        assertTrue(next.steerIndex("回到首页") > resultAt)
    }

    @Test fun steerEndsAPureWaitAtOnce() = runTest {
        val inbox = RunInbox()
        var askedAgainAt = -1L
        val model = Scripted { n ->
            when (n) {
                1 -> { launch { delay(1_000); inbox.send(RunInput.Steer("m1", "别等了")) }; call("c1", "wait", " ""{"seconds":10}" "") }
                else -> { if (askedAgainAt < 0) askedAgainAt = currentTime; answerReply("Done") }
            }
        }
        AgentLoop(model, toolDispatcher(FakeScreen()), "BASE").run(spec(), inbox)
        assertTrue("$askedAgainAt", askedAgainAt in 1_000 until 10_000)
        val result = model.requests[1].results().single { it.callId == "c1" }
        assertEquals(JsonPrimitive(SKIPPED_FOR_NEW_MESSAGE), Json.parseToJsonElement(result.content).jsonObject["error"])
        assertTrue(model.requests[1].steerIndex("别等了") >= 0)
    }

    @Test fun steerWhileTheModelGivesUpKeepsTheRunGoing() = runTest {
        val inbox = RunInbox()
        val sink = object : RunSink {
            override fun event(e: RunEvent) {
                if (e is RunEvent.ToolResult && e.callId == "c1") runBlocking { inbox.send(RunInput.Steer("m1", "Use个办法试试")) }
            }
        }
        val model = Scripted { n -> if (n == 1) call("c1", "end_not_done", " ""{"message":"找不到入口"}" "") else answerReply("Use了办法,Done") }
        val end = AgentLoop(model, toolDispatcher(FakeScreen()), "BASE", sink = sink).run(spec(), inbox)
        assertEquals("Use了办法,Done", (end as TaskState.Succeeded).answer)
        assertTrue(model.requests[1].results().any { it.callId == "c1" })
        assertTrue(model.requests[1].steerIndex("Use个办法试试") >= 0)
    }

    @Test fun steerBeforeTheAnswerIsHandedOverContinuesAndOnlyAClosedRunTakesNextTasks() = runTest {
        val inbox = RunInbox()
        var asked = 0
        // Answer已经写完", "正要交出时到的话:不收尾,带着它接着做
        val loop = AgentLoop(Scripted { n -> answerReply("第${n}次") }, toolDispatcher(FakeScreen()), "BASE", beforeAccept = {
            if (++asked == 1) inbox.send(RunInput.Steer("m1", "再加一条"))
            com.wangzan101.vexia_zovex.core.agent.BeforeAccept.Accept
        })
        val end = loop.run(spec(), inbox)
        assertEquals("第2次", (end as TaskState.Succeeded).answer)
        assertEquals(InputReceipt.NextTask, inbox.send(RunInput.Steer("m2", "Down一件")))
    }

    @Test fun closeUnlessSteeredLeavesTheInboxOpenWhileWordsWait() = runTest {
        val inbox = RunInbox()
        inbox.send(RunInput.Steer("m1", "一"))
        assertFalse(inbox.closeUnlessSteered())
        assertEquals(InputReceipt.Accepted, inbox.send(RunInput.Steer("m2", "二")))
        assertEquals(listOf("一", "二"), inbox.takeSteers().map { it.text })
        assertTrue(inbox.closeUnlessSteered())
        assertEquals(InputReceipt.NextTask, inbox.send(RunInput.Steer("m3", "三")))
    }

    /** 一屏只有一个「立即Communication」;Remember点了几次。 */
    private class GreetPage : ScreenPort by FakeScreen() {
        val taps = mutableListOf<String>()
        private val shown = listOf(UiElement("@e1", "button", "立即Communication", 900, 300, listOf(800, 100, 999, 160), null, true, false, false))
        override suspend fun snapshot() = ScreenSnapshot("s1", "com.jobs", shown, 1080, 2400)
        override suspend fun peek() = snapshot()
        override suspend fun tapRef(ref: String, snapshotId: String) = ActionResult.Ok(changed = true).also { taps += ref }
    }

    @Test fun steerDuringTheOutwardGapSkipsTheActionAndTheGapStillHoldsNextTime() = runTest {
        val inbox = RunInbox()
        val screen = GreetPage()
        val tools = toolDispatcher(screen)
        tools.execute(Part.ToolCall("o", "phone_observe", "{}"))
        val pacing = OutwardPacing.human(Random(9))
        val executor = ActionExecutor(tools, OperationGuards(), null, gate = {}, recorder = ActionRecorder(RunSink.NONE, { currentTime }), autonomous = true, pacing = pacing)
        suspend fun tap(id: String) = withContext(inbox.signal) {
            executor.run(Part.ToolCall(id, "phone_tap", " ""{"ref":"@e1","snapshotId":"s1"}" ""), Origin.Model(1))
        }
        tap("c1")
        val gap = pacing.waitBefore("com.jobs", currentTime)
        assertTrue("$gap", gap > 2_000)
        val t0 = currentTime
        val sent = launch { delay(1_000); inbox.send(RunInput.Steer("m1", "先别发")) }
        val cut = tap("c2") as ActionOutcome.Ran
        sent.join()
        assertEquals(JsonPrimitive(SKIPPED_FOR_NEW_MESSAGE), cut.exec.content["error"])
        assertEquals(1_000L, currentTime - t0)
        assertEquals(listOf("@e1"), screen.taps)
        // Model读到插话之后还要发:余Down的Interval照样补Up再做
        inbox.takeSteers()
        assertEquals(gap - 1_000, pacing.waitBefore("com.jobs", currentTime))
        tap("c3")
        assertTrue(currentTime - t0 >= gap)
        assertEquals(listOf("@e1", "@e1"), screen.taps)
    }

    @Test fun steerDuringPageDwellStopsItAndTheDwellIsKeptBeforeTheNextPageChange() = runTest {
        val inbox = RunInbox()
        val d = dwell()
        d.seen("https://shop.example.com/")
        d.seen("https://shop.example.com/list?page=2")
        val owed = PagePacing.human(Random(11)).let { p -> p.noteLoad("https://shop.example.com/", 0); p.noteLoad("https://shop.example.com/list?page=2", 0) }
        assertTrue("$owed", owed > 2_000)
        launch { delay(1_000); inbox.send(RunInput.Steer("m1", "Use一家")) }
        val stopped = runCatching { withContext(inbox.signal) { d.before() } }.exceptionOrNull()
        assertTrue("$stopped", stopped is DwellInterrupted)
        assertEquals(1_000L, currentTime)
        inbox.takeSteers()
        // 没停够的那部分不算停过:Down次Use页之前补足
        assertEquals(owed - 1_000, withContext(inbox.signal) { d.before() })
        assertEquals(owed, currentTime)
        assertEquals(0, d.before())
    }

    private fun TestScope.dwell() = PageDwell(PagePacing.human(Random(11)), clock = { currentTime }, sleep = { delay(it) })
}

package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunInbox
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.learn.replay.Events
import com.wangzan101.vexia_zovex.core.learn.replay.MemRoutes
import com.wangzan101.vexia_zovex.core.learn.replay.Notes
import com.wangzan101.vexia_zovex.core.learn.replay.PagedScreen
import com.wangzan101.vexia_zovex.core.learn.replay.ROUTE_DISABLED_STATE
import com.wangzan101.vexia_zovex.core.learn.replay.RouteMatcher
import com.wangzan101.vexia_zovex.core.learn.replay.ui
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.safety.verify.Verifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher

class AgentLoopReplayTest {
    private var seq = 0
    private fun call(name: String, args: String = "{}") = ModelReply(listOf(Part.ToolCall("m${++seq}", name, args)), StopReason.ToolUse, null)
    private fun text(s: String) = ModelReply(listOf(Part.Text(s)), StopReason.EndTurn, null)
    private val finish = text("写OK了,屏Up有New笔记")
    private val pick = " ""{"route": 1, "slots": ["Today天气不错"]}" ""
    private val pass = " ""{"checks": [{"criterion": "t", "status": "met", "quote": "New笔记"}], "verdict": "pass", "reason": "屏Up有"}" ""
    private val goal = "在备忘录里写Today天气不错"

    private class Run(val sink: Events, val main: FakeModel, val store: MemRoutes, val screen: ScreenPort)

    private fun run(
        screen: ScreenPort = Notes.screen(), store: MemRoutes = MemRoutes(Notes.route()), main: FakeModel = FakeModel(finish),
        matcher: ChatModel = FakeModel(text(pick)), flags: SpeedFlags = SpeedFlags(replay = true), verifier: Verifier? = null,
        task: String = goal, replay: Boolean = true,
        /** 交出Answer后判的结局(产品里在结果交给User之后才判);路线只On it成时记OK。 */
        outcome: RunOutcome = RunOutcome.Done,
    ): Run {
        val sink = Events()
        runBlocking {
            val agent = AgentLoop(main, toolDispatcher(screen), "BASE", sink = sink, flags = flags, verifier = verifier,
                routes = RouteMatcher(matcher, store, null))
            if (replay) agent.run(task) else agent.run(RunSpec(RunId("r${++seq}"), task, "t", replay = false), RunInbox())
            agent.noteOutcome(outcome)
        }
        return Run(sink, main, store, screen)
    }

    /** Hand back时补进Conversations的AllText:Speak明", "以及Reading the screen那对Calls的结果。 */
    private fun firstPrompt(r: Run) = r.main.requests.first().drop(1).flatMap { it.parts }.joinToString(" ") {
        when (it) {
            is Part.Text -> it.text
            is Part.ToolResult -> it.content
            else -> " "
        }
    }

    /** 运行Speak了不回放(评测强制Web渠道)就一From交给Model,连路线都不去匹配;怎么Speak的目标都一样。 */
    @Test fun runsThatTurnReplayOffAreNotReplayed() {
        for (task in listOf(goal, "用Web$goal", "use the browser: $goal")) {
            val matcher = FakeModel(text(pick))
            val r = run(matcher = matcher, task = task, replay = false)
            assertTrue(task, r.sink.all.filterIsInstance<RunEvent.Replay>().isEmpty())
            assertTrue(task, matcher.requests.isEmpty())
        }
    }

    /** 目标里的Speak法不决定回不回放:产品里UserSpeak「用Web」照样先看有None学过的路线。 */
    @Test fun goalWordingDoesNotTurnReplayOff() {
        val matcher = FakeModel(text(pick))
        run(matcher = matcher, task = "用Web$goal")
        assertTrue(matcher.requests.isNotEmpty())
    }

    @Test fun divergedHandsBackWithSummaryAndFullScreen() {
        val s = Notes.screen()
        s.pages["home"] = listOf(ui("@e4", "text", "请先Sign in", listOf(0, 0, 999, 60), clickable = false))
        val r = run(screen = s)
        val msg = firstPrompt(r)
        assertTrue(msg, msg.contains("1 of 3 steps were run automatically, following a way that worked before"))
        assertTrue(msg, msg.contains("1. phone_launch_app com.notes"))
        assertTrue(msg, msg.contains("Step 2 expected"))
        assertTrue(msg, msg.contains("请先Sign in"))
        // 带着一份全量Reading the screen(编号与 snapshotId),Model可直接接着做
        assertTrue(msg, msg.contains("\"snapshotId\" ") && msg.contains("\"ref\":\"@e4\" "))
        // Reading the screen是一对Calls与结果(助手的Calls在前,结果紧跟),各家API type的Pairing要求都满足
        val h = r.main.requests.first().withoutRuntime()
        val callAt = h.indexOfFirst { m -> m.role == Role.Assistant && m.parts.any { it is Part.ToolCall && it.id == "replay_handback" && it.name == "phone_list_elements" } }
        assertTrue(callAt > 0)
        assertEquals("replay_handback", (h[callAt + 1].parts.single() as Part.ToolResult).callId)
        assertEquals(callAt + 2, h.size)
        assertEquals(listOf(true, false), r.sink.all.filterIsInstance<RunEvent.Replay>().map { it.matched })
        assertEquals(1, r.store.m["r1"]!!.consecutiveMisses)
        assertFalse(r.store.m["r1"]!!.disabled)
    }

    @Test fun executedButUnchangedStepToldToModel() {
        val s = Notes.screen().apply { links.clear() }
        val msg = firstPrompt(run(screen = s))
        assertTrue(msg, msg.contains("Step 2 was run, but the expected change did not show"))
    }

    @Test fun unreadableHandbackScreenStillContinues() {
        val s = Notes.screen().apply { failReads = true }
        val r = run(screen = s)
        val msg = firstPrompt(r)
        assertTrue(msg, msg.contains("The current screen could not be read"))
        assertEquals("succeeded", r.sink.all.filterIsInstance<RunEvent.TaskEnded>().single().outcome)
    }

    @Test fun completedStillRequiresAnAnswer() {
        // 走完了也要Model自己Answer;Answer核实过才算路线的一次OK:这个AnswerQuoted的「New笔记」读到过(字面核对对Up了,None另请Check)
        val ok = run(main = FakeModel(text("写OK了,在「New笔记」里")), verifier = Verifier(FakeModel(text(pass)), null))
        assertTrue(firstPrompt(ok).contains("All steps of the earlier way of doing this were run"))
        assertEquals(1, ok.main.requests.size)
        assertTrue(ok.sink.all.none { it is RunEvent.Verifier })
        assertEquals(1, ok.store.m["r1"]!!.successes)

        val gaveUp = run(main = FakeModel(call("end_not_done", " ""{"message":"没写Up"}" "")), verifier = Verifier(FakeModel(text(pass)), null))
        assertTrue(gaveUp.sink.all.none { it is RunEvent.Verifier })
        assertEquals(0, gaveUp.store.m["r1"]!!.successes)

        // Answer里None可核对的Value", "也没请Check:判Down来办成就记OK(学习看结局,不看Check)
        assertEquals(1, run().store.m["r1"]!!.successes)
        // 核对过却没对Up(退回一次后仍标成未确认):不记OK
        val doubtful = run(main = FakeModel(text("写OK了,在「旧草稿 42 号」里"), text("写OK了,在「旧草稿 42 号」里")))
        assertEquals(0, doubtful.store.m["r1"]!!.successes)
    }

    @Test fun routeSuccessOnlyWhenJudgedDone() {
        // Answer核实过,但判Down来只办了一部分", "Could not finish itor没判成:都不记OK
        for (o in listOf(RunOutcome.Partial, RunOutcome.NotPossible, RunOutcome.Unknown)) {
            val r = run(main = FakeModel(text("写OK了,在「New笔记」里")), verifier = Verifier(FakeModel(text(pass)), null), outcome = o)
            assertEquals(o.wire, 0, r.store.m["r1"]!!.successes)
        }
    }

    @Test fun twoMissesAtSameStepDisableRoute() {
        val store = MemRoutes(Notes.route())
        fun broken() = Notes.screen().apply { pages["home"] = listOf(ui("@e4", "text", "请先Sign in", listOf(0, 0, 999, 60), clickable = false)) }
        run(screen = broken(), store = store)
        assertFalse(store.m["r1"]!!.disabled)
        run(screen = broken(), store = store)
        assertTrue(store.m["r1"]!!.disabled)
        // 停用之后不再是候选:匹配Model不会被Calls
        val m = FakeModel()
        run(store = store, matcher = m)
        assertTrue(m.requests.isEmpty())
    }

    // User正In use路线里的 App 时没能照着做:环境原因不算对不Up,偶尔几次路线不停用;
    // 同一步一直卡住到Up限也停用(长期卡住的路线不再每次白跑),并Remember这一笔
    @Test fun blockedStepsDisableOnlyAfterTheirOwnLimit() {
        val store = MemRoutes(Notes.route())
        fun busy() = Notes.screen().let { s -> object : ScreenPort by s {
            override suspend fun openApp(packageName: String, cold: Boolean) = ActionResult.Failed("app_in_use_by_user")
        } }
        val limit = RouteReplay.ROUTE_BLOCKED_TO_DISABLE
        assertTrue(limit > RouteReplay.ROUTE_MISSES_TO_DISABLE)
        val runs = List(limit - 1) { run(screen = busy(), store = store) }
        val r1 = store.m["r1"]!!
        assertFalse(r1.disabled)
        assertEquals(0, r1.consecutiveMisses)
        assertEquals(limit - 1, r1.consecutiveBlocked)
        assertTrue(runs.all { r -> r.sink.all.none { it is RunEvent.State && it.name == ROUTE_DISABLED_STATE } })
        val last = run(screen = busy(), store = store)
        assertTrue(store.m["r1"]!!.disabled)
        assertEquals(listOf("r1"), last.sink.all.filterIsInstance<RunEvent.State>().filter { it.name == ROUTE_DISABLED_STATE }.map { it.detail })
    }

    // 卡住之间有一次走过去了(没卡在这里):卡住的次数重New算
    @Test fun blockedCountResetsWhenReplayGetsPast() {
        val store = MemRoutes(Notes.route())
        fun busy() = Notes.screen().let { s -> object : ScreenPort by s {
            override suspend fun openApp(packageName: String, cold: Boolean) = ActionResult.Failed("app_in_use_by_user")
        } }
        repeat(RouteReplay.ROUTE_BLOCKED_TO_DISABLE - 1) { run(screen = busy(), store = store) }
        run(store = store)
        repeat(RouteReplay.ROUTE_BLOCKED_TO_DISABLE - 1) { run(screen = busy(), store = store) }
        assertFalse(store.m["r1"]!!.disabled)
    }

    // 页面两次和Records对不Up:路线停用,任务里Remember这一笔(结果卡片据此告诉User)
    @Test fun disablingRouteIsRecorded() {
        val store = MemRoutes(Notes.route())
        fun broken() = Notes.screen().apply { pages["home"] = listOf(ui("@e4", "text", "请先Sign in", listOf(0, 0, 999, 60), clickable = false)) }
        val first = run(screen = broken(), store = store)
        assertTrue(first.sink.all.none { it is RunEvent.State && it.name == ROUTE_DISABLED_STATE })
        val second = run(screen = broken(), store = store)
        val noted = second.sink.all.filterIsInstance<RunEvent.State>().filter { it.name == ROUTE_DISABLED_STATE }
        assertEquals(listOf("r1"), noted.map { it.detail })
    }

    @Test fun replayOffNoMatcherCall() {
        val m = FakeModel()
        val s = Notes.screen()
        val r = run(screen = s, matcher = m, flags = SpeedFlags.OFF)
        assertTrue(m.requests.isEmpty())
        assertTrue(r.sink.all.none { it is RunEvent.Replay })
        assertTrue(s.typed.isEmpty())
    }

    @Test fun noModelCallsDuringReplay() {
        val s = Notes.screen()
        var typedWhenFirstAsked: List<String>? = null
        // Main model一被Calls就Remember当时Port收到的Input:回放全程不碰Main model
        val main = object : ChatModel by FakeModel() {
            override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
                if (typedWhenFirstAsked == null) typedWhenFirstAsked = s.typed.toList()
                return finish
            }
        }
        val sink = Events()
        val matcher = FakeModel(text(pick))
        runBlocking {
            AgentLoop(main, toolDispatcher(s), "BASE", sink = sink, flags = SpeedFlags(replay = true),
                routes = RouteMatcher(matcher, MemRoutes(Notes.route()), null)).run(goal)
        }
        assertEquals(listOf("Today天气不错"), typedWhenFirstAsked)
        assertEquals(1, matcher.requests.size)
        val firstReply = sink.all.indexOfFirst { it is RunEvent.ModelReply }
        assertTrue(sink.all.withIndex().filter { it.value is RunEvent.Replay }.all { it.index < firstReply })
    }
}

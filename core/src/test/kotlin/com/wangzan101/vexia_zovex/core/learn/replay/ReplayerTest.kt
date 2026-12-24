package com.wangzan101.vexia_zovex.core.learn.replay

import com.wangzan101.vexia_zovex.core.tool.execute
import com.wangzan101.vexia_zovex.core.safety.guard.OperationGuards
import com.wangzan101.vexia_zovex.core.action.ActionExecutor
import com.wangzan101.vexia_zovex.core.action.ActionRecorder
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate
import com.wangzan101.vexia_zovex.core.safety.gate.TargetAppRestoreFailed
import com.wangzan101.vexia_zovex.core.learn.knowledge.Link
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import com.wangzan101.vexia_zovex.core.screen.uistate.Verification
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher

internal fun ui(ref: String, role: String, name: String, b: List<Int>, rid: String? = null, clickable: Boolean = true, editable: Boolean = false) =
    UiElement(ref, role, name, (b[0] + b[2]) / 2, (b[1] + b[3]) / 2, b, rid, clickable, editable, false)

/** 按页面走的假Phone:每页一组元素,动作按「Current页 + 点了谁」Use页;Remember所有Input的字。 */
internal class PagedScreen(pages: Map<String, List<UiElement>>, start: String = "launcher") : ScreenPort by FakeScreen() {
    val pages = pages.toMutableMap()
    var page = start
    var pkg: String? = null
    val typed = mutableListOf<String>()
    val taps = mutableListOf<String>()
    /** (页, 被点元素名) → New页 */
    val links = mutableMapOf<Pair<String, String>, String>()
    val log = mutableListOf<String>()
    var failReads = false
    var protectedPage: String? = null
    private var n = 0
    private fun snap() = ScreenSnapshot("s${++n}", pkg, pages[page].orEmpty(), 1000, 1000, protected = page == protectedPage)
    override suspend fun snapshot(): ScreenSnapshot { log += "read"; if (failReads) error("unreadable"); return snap() }
    override suspend fun peek() = ScreenSnapshot("peek", pkg, pages[page].orEmpty(), 1000, 1000)
    override suspend fun openApp(packageName: String, cold: Boolean): ActionResult { pkg = packageName; page = "home"; return ActionResult.Ok() }
    override suspend fun tapRef(ref: String, snapshotId: String): ActionResult {
        val e = pages[page].orEmpty().first { it.ref == ref }
        taps += e.name
        val to = links[page to e.name] ?: return ActionResult.Ok(changed = false)
        page = to
        return ActionResult.Ok(changed = true)
    }
    override suspend fun typeText(ref: String?, snapshotId: String?, text: String): ActionResult {
        typed += text
        return ActionResult.Ok(verification = Verification.MATCH)
    }
}

internal class Events : RunSink {
    val all = mutableListOf<RunEvent>()
    override fun event(e: RunEvent) { all += e }
    override fun media(mediaId: Int, png: ByteArray) {}
}

internal object Notes {
    val home = listOf(
        ui("@e1", "text", "备忘录", listOf(0, 0, 999, 60), clickable = false),
        ui("@e2", "button", "New", listOf(800, 900, 999, 999), rid = "n:id/new"),
        ui("@e3", "text", "All笔记", listOf(0, 60, 999, 120), clickable = false),
    )
    val editor = listOf(
        ui("@e1", "text", "New笔记", listOf(0, 0, 700, 60), clickable = false),
        ui("@e2", "button", "Done", listOf(800, 0, 999, 60)),
        ui("@e3", "edit", " ", listOf(0, 100, 999, 900), rid = "n:id/body", editable = true),
    )
    val homeA = Anchors("com.notes", listOf("备忘录", "All笔记"))
    val editorA = Anchors("com.notes", listOf("New笔记", "Done"))
    val steps = listOf(
        RouteStep("phone_launch_app", " ""{"package":"com.notes"}" "", null, Anchors(null, emptyList()), homeA),
        RouteStep("phone_tap", "{}", Selector("button", "New", "n:id/new", listOf(800, 900, 999, 999), 0, true), homeA, editorA),
        RouteStep("phone_type_text", " ""{"text":"{1}"}" "", Selector("edit", " ", "n:id/body", listOf(0, 100, 999, 900), 0, true), editorA, Anchors("com.notes", emptyList())),
    )
    fun route(steps: List<RouteStep> = this.steps) = Route("r1", "在备忘录里写{1}", 1, listOf("com.notes"), emptyMap(), steps, lastUsedMs = 0)
    fun screen() = PagedScreen(mapOf("home" to home, "editor" to editor)).apply { links["home" to "New"] = "editor" }
}

/** 回放和循环里一样:动作经执行入口,同一份守卫", "确认关卡与Records。 */
internal fun replayerOn(d: ToolDispatcher, sink: RunSink, gate: suspend () -> Unit = {}) =
    Replayer(d, ActionExecutor(d, OperationGuards(), ConfirmationGate(), gate, ActionRecorder(sink)), gate = gate, sink = sink)

class ReplayerTest {
    private fun replayer(s: ScreenPort, sink: RunSink = Events(), gate: suspend () -> Unit = {}) = toolDispatcher(s).also { it.captureTargets = true }.let { d ->
        replayerOn(d, sink, gate)
    }

    @Test fun completesWhenAllAnchorsMatch() = runTest {
        val s = Notes.screen(); val sink = Events()
        val out = replayer(s, sink).run(RouteChoice(Notes.route(), listOf("Today天气不错")))
        assertEquals(ReplayOutcome.Completed(3), out)
        assertEquals(listOf("Today天气不错"), s.typed)
        assertEquals(listOf("New"), s.taps)
        val replays = sink.all.filterIsInstance<RunEvent.Replay>()
        assertEquals(3, replays.size); assertTrue(replays.all { it.matched })
        // 回放的动作也留Down路线所需的Records,和Tools结果按Calls id Pairing
        val targets = sink.all.filterIsInstance<RunEvent.ActionTarget>()
        assertEquals(3, targets.size)
        assertTrue(targets.all { t -> sink.all.filterIsInstance<RunEvent.ToolResult>().any { it.callId == t.callId && it.source == "replay" } })
    }

    @Test fun divergesOnMissingAnchor() = runTest {
        val s = Notes.screen()
        s.pages["home"] = listOf(Notes.home[1], ui("@e4", "text", "Sign in", listOf(0, 0, 999, 60), clickable = false))
        val out = replayer(s).run(RouteChoice(Notes.route(), listOf("x天气"))) as ReplayOutcome.Diverged
        assertEquals(1, out.done)
        assertFalse(out.executed)
        // 页面和Records对不Up:路线本身的问题,算一次对不Up
        assertFalse(out.blocked)
        assertTrue(s.taps.isEmpty()); assertTrue(s.typed.isEmpty())
    }

    @Test fun stopsWhenTargetNotUnique() = runTest {
        // 锚点都在,但同名同 ID 的「New」有两个(像列表里另一个联系人的同名按钮):不能照点
        val s = Notes.screen()
        s.pages["home"] = Notes.home + ui("@e9", "button", "New", listOf(820, 880, 999, 980), rid = "n:id/new")
        val out = replayer(s).run(RouteChoice(Notes.route(), listOf("Today天气不错")))
        assertTrue(out is ReplayOutcome.Diverged); assertEquals(1, out.done)
        assertTrue(s.taps.isEmpty())
    }

    @Test fun stopsBeforeIrreversible() = runTest {
        val s = Notes.screen()
        s.pages["home"] = Notes.home + ui("@e5", "button", "Submit订单", listOf(0, 900, 300, 999), rid = "n:id/send")
        val steps = Notes.steps.take(1) + RouteStep("phone_tap", "{}", Selector("button", "Submit订单", "n:id/send", listOf(0, 900, 300, 999), 0, true), Notes.homeA, Notes.editorA)
        val out = replayer(s).run(RouteChoice(Notes.route(steps), listOf("x")))
        assertEquals(ReplayOutcome.StoppedForConfirmation(1), out)
        assertTrue(s.taps.isEmpty())
    }

    @Test fun typedTextOnlyFromRouteOrGoal() = runTest {
        val s = Notes.screen()
        val steps = Notes.steps + RouteStep("phone_type_text", " ""{"text":"固定词"}" "", Notes.steps[2].target, Anchors("com.notes", listOf("New笔记")), Anchors("com.notes", emptyList()))
        val out = replayer(s).run(RouteChoice(Notes.route(steps), listOf("Weekends去爬山")))
        assertEquals(ReplayOutcome.Completed(4), out)
        // Port收到的字只有两种Source:槽Value(From本次原话)与路线里的固定Text
        assertEquals(listOf("Weekends去爬山", "固定词"), s.typed)
    }

    @Test fun slotNamedTargetResolvedFromNewGoal() = runTest {
        val s = Notes.screen()
        s.pages["home"] = Notes.home + ui("@e6", "button", "购物", listOf(0, 200, 999, 260), rid = "n:id/folder") +
            ui("@e7", "button", "工作", listOf(0, 260, 999, 320), rid = "n:id/folder")
        s.links["home" to "工作"] = "editor"
        val steps = Notes.steps.take(1) + RouteStep("phone_tap", "{}", Selector("button", "{1}", "n:id/folder", listOf(0, 200, 999, 260), 0, true), Notes.homeA, Notes.editorA)
        val route = Route("r2", "Open{1}Device folders", 1, listOf("com.notes"), emptyMap(), steps, lastUsedMs = 0)
        assertEquals(ReplayOutcome.Completed(2), replayer(s).run(RouteChoice(route, listOf("工作"))))
        assertEquals(listOf("工作"), s.taps)
    }

    @Test fun divergesWhenActionHasNoEffect() = runTest {
        val s = Notes.screen()
        s.links.clear() // 点了「New」没反应,动作后锚点也没出现
        val out = replayer(s).run(RouteChoice(Notes.route(), listOf("x")))
        assertTrue(out is ReplayOutcome.Diverged); assertEquals(1, out.done)
        // 点Down去了,只是没看到预期变化:Hand back时要让Model知道这一步已经执行过
        assertTrue((out as ReplayOutcome.Diverged).executed)
        // 页面是停着的,就是没出现预期变化:路线对不Up
        assertFalse(out.blocked)
        assertEquals(listOf("New"), s.taps)
    }

    @Test fun placeholderInAnyStringArgIsFilledOrRefused() = runTest {
        val s = Notes.screen()
        val bad = listOf(RouteStep("phone_launch_app", " ""{"package":"{2}"}" "", null, Anchors(null, emptyList()), Notes.homeA))
        val out = replayer(s).run(RouteChoice(Notes.route(bad), listOf("x")))
        assertTrue(out is ReplayOutcome.Diverged); assertEquals(null, s.pkg)
        val ok = listOf(RouteStep("phone_launch_app", " ""{"package":"{1}"}" "", null, Anchors(null, emptyList()), Notes.homeA))
        assertEquals(ReplayOutcome.Completed(1), replayer(s).run(RouteChoice(Notes.route(ok), listOf("com.notes"))))
        assertEquals("com.notes", s.pkg)
        val nested = listOf(RouteStep("phone_swipe", " ""{"startX":{"v":"{1}"}}" "", null, Anchors(null, emptyList()), Notes.homeA))
        assertTrue(replayer(s).run(RouteChoice(Notes.route(nested), listOf("1"))) is ReplayOutcome.Diverged)
    }

    @Test fun gateBeforeReadAndProtectedPageSeenHidden() = runTest {
        val s = Notes.screen()
        val out = replayer(s, gate = { s.log += "gate" }).run(RouteChoice(Notes.route(), listOf("Today天气不错")))
        assertEquals(ReplayOutcome.Completed(3), out)
        assertEquals("gate", s.log.first())
        // 每步都先过关卡再Reading the screen
        assertEquals(3, s.log.windowed(2).count { it == listOf("gate", "read") })

        val p = Notes.screen().apply { protectedPage = "home" }
        val hidden = replayer(p).run(RouteChoice(Notes.route(), listOf("x"))) as ReplayOutcome.Diverged
        assertEquals("a protected page", hidden.seen)
    }

    @Test fun stableRefsTranslatedToPortRefs() = runTest {
        // 稳定编号开着:回放读到的是Model编号(桌面先占了几个),Tap要经分发器翻译回this screen的Port编号
        val s = Notes.screen().apply {
            pages["launcher"] = listOf(ui("@e1", "text", "桌面", listOf(0, 0, 999, 60), clickable = false), ui("@e2", "button", "Camera", listOf(0, 100, 200, 200)))
        }
        val sink = Events()
        val d = toolDispatcher(s, stableRefs = true).also { it.captureTargets = true }
        d.execute(com.wangzan101.vexia_zovex.core.model.Part.ToolCall("o", "phone_observe", "{}"))
        val out = replayerOn(d, sink)
            .run(RouteChoice(Notes.route(), listOf("Today天气不错")))
        assertEquals(ReplayOutcome.Completed(3), out)
        assertEquals(listOf("New"), s.taps)
        assertEquals(listOf("Today天气不错"), s.typed)
        // Run records里两套编号都有:Model编号不是Port编号
        val tap = sink.all.filterIsInstance<RunEvent.ToolResult>().single { it.tool == "phone_tap" && it.source == "replay" }
        assertTrue(tap.resultJson, "\"portRef\":\"@e2\" " in tap.resultJson)
    }

    private fun linkRoute() = Notes.route(listOf(
        RouteStep("phone_open_link", " ""{"uri":"notes://new","package":"com.notes"}" "", null, Anchors(null, emptyList()), Notes.editorA),
    ))

    private class LinkScreen(val result: ActionResult) : ScreenPort by Notes.screen() {
        var opened = 0
        override suspend fun openLink(action: String?, uri: String?, packageName: String?): ActionResult { opened++; return result }
    }

    // 路线里记着的链接此刻不在参考资料里:不去开,Hand back时Speak明没执行
    @Test fun linkNoLongerAllowedStopsBeforeOpening() = runTest {
        val s = LinkScreen(ActionResult.Ok(changed = true))
        val d = toolDispatcher(s, deepLinks = true).also { it.captureTargets = true }
        val out = replayerOn(d, Events()).run(RouteChoice(linkRoute(), emptyList()))
        assertTrue(out is ReplayOutcome.Diverged)
        assertFalse((out as ReplayOutcome.Diverged).executed)
        assertEquals(0, s.opened)
    }

    // Wait期间发生过锁屏周期:路线不再可信,一步也不执行就Hand backModel重读
    @Test fun lockCycleDuringWaitDivergesBeforeAnyStep() = runTest {
        val s = Notes.screen()
        val out = replayer(s, gate = { throw com.wangzan101.vexia_zovex.core.safety.gate.ScreenRecoveryRequired() })
            .run(RouteChoice(Notes.route(), listOf("x")))
        assertTrue(out is ReplayOutcome.Diverged)
        assertEquals(0, (out as ReplayOutcome.Diverged).done)
        assertFalse(out.executed)
        assertTrue(s.taps.isEmpty()); assertTrue(s.typed.isEmpty())
    }

    @Test fun targetRestoreFailureReturnsToModelBeforeAnyStep() = runTest {
        val s = Notes.screen()
        val message = "Could not reopen com.notes."
        val out = replayer(s, gate = { throw TargetAppRestoreFailed("com.notes", message) })
            .run(RouteChoice(Notes.route(), listOf("x"))) as ReplayOutcome.Diverged
        assertEquals(0, out.done)
        assertFalse(out.executed)
        assertEquals("target_app_restore_failed", out.error)
        assertEquals(message, out.seen)
        assertTrue(s.taps.isEmpty())
    }

    // 执行前就被拒(另一个任务占着 App):executed 为假,错误码交给Model
    @Test fun preExecutionRejectionIsNotExecuted() = runTest {
        val s = LinkScreen(ActionResult.Failed("app_in_use_by_other_task"))
        val d = toolDispatcher(s, deepLinks = true).also { it.captureTargets = true; it.allowLinks(listOf(Link("New笔记", "notes://new", "com.notes"))) }
        val out = replayerOn(d, Events()).run(RouteChoice(linkRoute(), emptyList()))
        out as ReplayOutcome.Diverged
        assertFalse(out.executed)
        assertEquals("app_in_use_by_other_task", out.error)
        assertEquals(1, s.opened)
    }

    // 执行前因环境原因被拒(User正用着这个 App", "别的任务占着等超时", "动作前User插了话):这一步没做,不Speak明路线对不Up;
    // App 没装这类不会自己OK,照旧算对不Up
    @Test fun environmentalRejectionsAreBlockedNotMisses() = runTest {
        for ((code, blocked) in listOf("app_in_use_by_user" to true, "app_wait_timed_out" to true, "skipped_for_new_message" to true, "app_not_found" to false)) {
            val s = Notes.screen()
            val busy = object : ScreenPort by s {
                override suspend fun openApp(packageName: String, cold: Boolean): ActionResult = ActionResult.Failed(code)
            }
            val out = replayer(busy).run(RouteChoice(Notes.route(), listOf("Today天气不错"))) as ReplayOutcome.Diverged
            assertEquals(code, 0, out.done)
            assertFalse(code, out.executed)
            assertEquals(code, blocked, out.blocked)
            assertTrue(s.taps.isEmpty())
        }
    }

    // UserMedium途接管动过屏幕:执行入口以RefuseBack,回放Hand backModel(环境原因),不抛异常
    @Test fun manualTakeoverIsBlockedNotACrash() = kotlinx.coroutines.runBlocking {
        val s = Notes.screen().apply { page = "home"; pkg = "com.notes" }
        val control = com.wangzan101.vexia_zovex.core.run.ManualControl()
        var reads = 0
        val taken = object : ScreenPort by s {
            // 回放核对这一步的那次Reading the screen时,User申请接管(读完就接管,再交回)
            override suspend fun snapshot(): ScreenSnapshot = s.snapshot().also {
                if (++reads == 1) {
                    kotlin.concurrent.thread { kotlinx.coroutines.runBlocking { control.begin(); control.end() } }
                    while (control.state.value == com.wangzan101.vexia_zovex.core.run.ManualControl.State.Automatic) Thread.sleep(5)
                }
            }
        }
        val d = toolDispatcher(taken).also { it.captureTargets = true; it.manualControl = control }
        val out = replayerOn(d, Events()).run(RouteChoice(Notes.route(listOf(Notes.steps[1])), emptyList())) as ReplayOutcome.Diverged
        assertEquals(0, out.done)
        assertEquals(com.wangzan101.vexia_zovex.core.run.ManualControl.CHANGED, out.error)
        assertTrue(out.blocked)
        assertTrue(s.taps.isEmpty())
    }

    // Reading the screen时页面还在变", "核对没对Up:等它稳定Down来重读一次,对Up了就照常往Down做
    @Test fun changingPageIsReadAgainAfterSettling() = runTest {
        val s = Notes.screen()
        var stable = false
        val loading = object : ScreenPort by s {
            override suspend fun snapshot(): ScreenSnapshot = s.snapshot().let {
                if (!stable && s.page == "home") it.copy(elements = it.elements.take(1), changedDuringRead = true) else it
            }
            override suspend fun waitStable(timeoutMs: Long): Boolean { stable = true; return true }
        }
        val out = replayer(loading).run(RouteChoice(Notes.route(), listOf("Today天气不错")))
        assertEquals(ReplayOutcome.Completed(3), out)
        assertTrue(stable)
        assertEquals(listOf("New"), s.taps)
    }

    // 等过之后页面仍在变(动画", "跑马灯一类)又对不Up:判断不了,按环境原因算(连续太多次由 RouteReplay 停用)
    @Test fun pageStillLoadingBeforeActionIsBlocked() = runTest {
        val s = Notes.screen()
        s.pages["home"] = listOf(Notes.home[1], ui("@e4", "text", "Sign in", listOf(0, 0, 999, 60), clickable = false))
        val loading = object : ScreenPort by s {
            override suspend fun snapshot() = s.snapshot().copy(changedDuringRead = true)
        }
        val out = replayer(loading).run(RouteChoice(Notes.route(), listOf("x天气"))) as ReplayOutcome.Diverged
        assertEquals(1, out.done)
        assertFalse(out.executed)
        assertTrue(out.blocked)
        assertTrue(s.taps.isEmpty()); assertTrue(s.typed.isEmpty())
    }
}

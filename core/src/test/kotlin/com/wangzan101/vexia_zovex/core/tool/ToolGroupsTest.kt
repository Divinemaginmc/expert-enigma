package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.agent.SystemPrompt
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.cap.sandbox.FakeSandbox
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.cap.web.FakeWebPort
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunProvenance
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.testing.fakeModel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tools分两层:一直都在的通用Tools加各组的入口(短Speak明),第一次用到一组时Expand整组(全文)并留到任务Until;
 * 顺序固定,Expand只Change从那一组起的部分;开局按Up一轮用过的组", "带着的WorkspaceFiles预先Expand。
 */
class ToolGroupsTest {
    private var seq = 0
    private fun call(name: String, args: String = "{}") = Part.ToolCall("g${++seq}", name, args)
    private fun all() = toolDispatcher(FakeScreen(), web = FakeWebPort(), sandbox = FakeSandbox(), workspace = { "w" })
    private fun names(specs: List<ToolSpec>) = specs.map { it.name }

    /** 只Chat时发给Model的:通用Tools(接管", "报障碍", "回View screen不在内)加各Capabilities的入口。 */
    private val chatOnly = listOf(
        "wait", "ask_user", "request_confirmation", "end_not_done",
        "phone_system_command", "phone_list_apps", "phone_launch_app", "phone_take_user_app", "phone_set_alarm", "phone_set_timer", "phone_add_calendar_event",
        "phone_calendar_bulk_insert", "web_navigate", "web_read_page", "run_command",
    )

    @Test fun chatOnlyGetsBaseAndEntries() {
        val d = all()
        assertEquals(chatOnly, names(d.offeredNow()))
        assertEquals(emptySet<String>(), d.expanded)
        // 入口收着时用短Speak明,参数和全文一样
        val now = d.offeredNow().associateBy { it.name }
        val full = d.definitions().associateBy { it.name }
        for (e in listOf("phone_launch_app", "phone_list_apps", "phone_set_alarm", "phone_set_timer", "phone_add_calendar_event", "phone_calendar_bulk_insert", "web_navigate", "web_read_page", "run_command")) {
            assertEquals(Prompts.entry(e), now.getValue(e).description)
            assertEquals(full.getValue(e).parametersJsonSchema, now.getValue(e).parametersJsonSchema)
            assertTrue(e, now.getValue(e).description.length < full.getValue(e).description.length)
        }
        // AllTools(每组都Expand)一个不少
        assertTrue(names(d.definitions()).containsAll(listOf("phone_tap", "web_tap", "read_file", "hand_to_user", "handle_obstacle", "view_past_screens")))
    }

    /**
     * 不靠屏幕也能用的Tools,收着时Model也得知道有它:要么自己是入口,要么在发给Model的入口Speak明or系统Notes词里点了名。
     * 漏了Model就会拿别的Tools硬试(#1045:看不到 phone_system_command,拿Sandbox的 run_command 跑 pm", "settings,报None通道)。
     * 要Reading the screen", "要先Open app orWeb才有用的Tools不在此列,入口Speak明会Speak「带出Actions屏幕的Tools」。
     */
    @Test fun offScreenToolsAreNamedWhileTheirGroupIsFolded() {
        val d = allCapabilitiesDispatcher()
        val now = d.offeredNow()
        val shown = names(now).toSet()
        val folded = (now.map { it.description } + d.promptSections(now)).joinToString("\n")
        val unnamed = d.definitions().map { it.name }
            .filter { it !in shown && d.offScreen(it) && !Regex("\\b$it\\b").containsMatchIn(folded) }
        assertEquals(emptyList<String>(), unnamed)
        // 安卓 shell 和Sandbox分得清:Phone的 shell 收着时也在,Sandbox的入口Speak明它不是Phone的 shell
        assertTrue("phone_system_command" in shown)
        assertTrue(now.first { it.name == "run_command" }.description.contains("not the phone's own Android shell"))
    }

    @Test fun entryCallExpandsItsGroup() = runTest {
        val d = all()
        val r = d.execute(call("phone_launch_app", " ""{"package":"com.x"}" "")).content
        assertTrue("phone" in r["moreTools"]!!.jsonPrimitive.content)
        assertEquals(setOf("phone"), d.expanded)
        val now = d.offeredNow()
        // 整组和有屏时才有的通用Tools都来了,入口Use回全文
        assertTrue(names(now).containsAll(listOf("phone_observe", "phone_tap", "hand_to_user", "handle_obstacle", "view_past_screens")))
        assertEquals(d.definitions().single { it.name == "phone_launch_app" }, now.single { it.name == "phone_launch_app" })
        // Web", "Sandbox还收着
        assertFalse("web_tap" in names(now))
        assertEquals(Prompts.entry("web_navigate"), now.single { it.name == "web_navigate" }.description)
        // 第二次Calls不再Speak
        assertNull(d.execute(call("phone_launch_app", " ""{"package":"com.x"}" "")).content["moreTools"])
        assertEquals(setOf("phone"), d.used)
    }

    @Test fun readersAloneDoNotExpand() = runTest {
        val d = all()
        d.execute(call("phone_list_apps"))
        // Set alarm", "计时器单用就够:不ExpandPhone一组
        d.execute(call("phone_set_alarm", " ""{"hour":9,"minute":40}" ""))
        d.execute(call("phone_set_timer", " ""{"seconds":600}" ""))
        d.execute(call("phone_calendar_bulk_insert", " ""{"events":[{"title":"t","start":"2026-11-02T14:30"}]}" ""))
        d.execute(call("web_read_page", " ""{"url":"https://example.com"}" ""))
        assertEquals(emptySet<String>(), d.expanded)
        assertEquals(emptySet<String>(), d.used)
        assertEquals(chatOnly, names(d.offeredNow()))
    }

    @Test fun collapsedToolCalledFromMemoryRunsAndExpands() = runTest {
        val d = all()
        // Model没看到 phone_observe(Phone一组收着),凭Memory调了:照常执行,Phone一组Expand
        val r = d.execute(call("phone_observe")).content
        assertEquals("true", r["ok"]!!.jsonPrimitive.content)
        assertTrue(r["moreTools"] != null)
        assertEquals(setOf("phone"), d.expanded)
        // Invalid arguments也Expand:Down一次看得到全文再Change
        val w = d.execute(call("web_tap", " ""{"bogus":1}" "")).content
        assertEquals("false", w["ok"]!!.jsonPrimitive.content)
        assertTrue(w["moreTools"] != null)
        assertEquals(setOf("phone", "web"), d.expanded)
    }

    @Test fun orderIsFixedAndExpandingOnlyChangesFromItsGroup() = runTest {
        val d = all()
        val collapsed = d.offeredNow()
        d.execute(call("web_navigate", " ""{"url":"https://example.com"}" ""))
        val web = d.offeredNow()
        d.execute(call("phone_launch_app", " ""{"package":"com.x"}" ""))
        val both = d.offeredNow()
        d.execute(call("run_command", " ""{"command":"ls"}" ""))
        val everything = d.offeredNow()
        // 一直都在的那几个始终在最前面", "逐字不变
        val base = collapsed.takeWhile { it.name !in setOf("phone_system_command", "phone_list_apps", "phone_launch_app") }
        for (l in listOf(web, both, everything)) assertEquals(base, l.take(base.size))
        // 先开Web再开Phone,和反过来一样:顺序只看组,不看Expand的先后
        assertEquals(both, toolDispatcher(FakeScreen(), web = FakeWebPort(), sandbox = FakeSandbox(), workspace = { "w" }).also {
            it.expand("phone"); it.expand("web")
        }.offeredNow())
        // ExpandSandbox(排在Last)只在末尾Change:前面的Phone", "Web两组逐字不变
        val runCommandAt = both.indexOfFirst { it.name == "run_command" }
        assertEquals(both.take(runCommandAt), everything.take(runCommandAt))
        // 每组都Expand了:就是All的Tools(顺序按组)
        assertEquals(d.definitions().map { it.name }.toSet(), names(everything).toSet())
        assertEquals(everything, d.offeredNow(all = true))
        // 有屏的通用Tools一组排在一直都在的后面", "Phone一组前面
        val i = names(everything)
        assertTrue(i.indexOf("end_not_done") < i.indexOf("hand_to_user") && i.indexOf("view_past_screens") < i.indexOf("phone_observe"))
    }

    @Test fun batchSpecGoesWithScreenGroups() {
        val d = all()
        val batch = ToolSpec("do_steps", "d", "{}")
        assertFalse("do_steps" in names(d.offeredNow(listOf(batch))))
        d.expand("sandbox")
        assertFalse("do_steps" in names(d.offeredNow(listOf(batch))))
        d.expand("web")
        val now = names(d.offeredNow(listOf(batch)))
        // 排在有屏的通用Tools一组的末尾,后面就是Phone一组(收着,只有入口)
        assertEquals(now.indexOf("handle_obstacle") + 1, now.indexOf("do_steps"))
        assertEquals("phone_system_command", now[now.indexOf("do_steps") + 1])
    }

    @Test fun preloadRules() {
        // Up一轮用过的组
        assertEquals(listOf("phone", "web"), all().preload("再看一Down", listOf("web", "phone")))
        // 带着Workspace里的Files(Attachments一行写着 /workspace/ Down的路径)
        assertEquals(listOf("sandbox"), all().preload("总结一Down\nAttachments:/workspace/inbox/a.pdf(12 KB)", emptyList()))
        // 从Browser页Up对着一页问的:那一页已是Current标签
        val page = com.wangzan101.vexia_zovex.core.agent.AttachedPage.compose(com.wangzan101.vexia_zovex.core.agent.AttachedPage.Page("https://shop.example.com/", "店"), "挑一个")
        assertEquals(listOf("web"), all().preload(page, emptyList()))
        // DeviceNot supportedSandbox:不Expand
        val none = toolDispatcher(FakeScreen(), sandbox = FakeSandbox(SandboxStatus.Unsupported("x86")), workspace = { "w" })
        assertEquals(emptyList<String>(), none.preload("Attachments:/workspace/inbox/a.pdf", listOf("sandbox")))
        // 本任务None的组不Expand;什么都None就都收着
        assertEquals(emptyList<String>(), toolDispatcher(FakeScreen()).preload("Take a look", listOf("web")))
        assertEquals(emptyList<String>(), all().preload("1+1 等于几", emptyList()))
    }

    @Test fun loopPreloadsFromPreviousTurnAndRecordsUsedGroups() = runTest {
        val m = fakeModel("main") { call("phone_launch_app", "package" to "com.x"); answer("OK了") }
        val loop = AgentLoop(m, all(), SystemPrompt.identity())
        loop.run("OpenTake a look")
        assertEquals(setOf("phone"), loop.usedGroups)
        // Down一轮带着「Up一轮用过Phone」:开局第一次请求就有整组PhoneTools和Phone一段
        val m2 = fakeModel("main") { answer("OK") }
        AgentLoop(m2, all(), SystemPrompt.identity()).run("再看一Down", listOf(Turn("OpenTake a look", "OK了", "succeeded", groups = loop.usedGroups.toList())))
        val first = m2.requests.first()
        assertTrue("phone_tap" in first.tools.map { it.name })
        assertFalse("web_tap" in first.tools.map { it.name })
        assertTrue(SystemPrompt.read("phone").lineSequence().first() in first.system)
    }

    @Test fun childAndScheduledRunsUseTheSameLayers() = runTest {
        // 并排派的子任务有Web和Sandbox(NonePhone屏):和主任务一样只给入口,用到才Expand
        val child = toolDispatcher(FakeScreen(), web = FakeWebPort(), sandbox = FakeSandbox(), workspace = { "w" },
            runSpec = RunSpec(RunId("c"), "查", "t", provenance = RunProvenance(RunOrigin.Child, Attendance.Unattended),
                capabilities = setOf("web", "sandbox"), parallelChild = true))
        val start = names(child.offeredNow())
        assertEquals(listOf("web_navigate", "web_read_page"), start.filter { it.startsWith("web_") || it.startsWith("phone_") })
        assertTrue("run_command" in start)
        assertTrue(child.expanded.isEmpty())
        child.execute(call("web_navigate", " ""{"url":"https://example.com"}" ""))
        assertEquals(setOf("web"), child.expanded)
        assertTrue("web_observe" in names(child.offeredNow()) && "web_tap" in names(child.offeredNow()))
        // Scheduled触发的任务(没人在场):接管不给,其余同样分层
        val scheduled = toolDispatcher(FakeScreen(), web = FakeWebPort(), runSpec = RunSpec(RunId("s"), "查", "t",
            provenance = RunProvenance(RunOrigin.Trigger, Attendance.Unattended)))
        assertFalse("phone_observe" in names(scheduled.offeredNow()))
        scheduled.execute(call("phone_launch_app", " ""{"package":"com.x"}" ""))
        val now = names(scheduled.offeredNow())
        assertTrue("phone_observe" in now && "handle_obstacle" in now && "hand_to_user" !in now)
    }
}

package com.wangzan101.vexia_zovex.task

import org.junit.Rule
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.RunOutcome
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill
import com.wangzan101.vexia_zovex.core.learn.skills.SkillDrafter
import com.wangzan101.vexia_zovex.core.learn.skills.SkillStatus
import com.wangzan101.vexia_zovex.core.learn.replay.ROUTE_DISABLED_STATE
import com.wangzan101.vexia_zovex.core.learn.replay.Route
import com.wangzan101.vexia_zovex.core.learn.replay.RouteStore
import com.wangzan101.vexia_zovex.settings.MemorySwitches
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.core.assembly.knownTools

@OptIn(ExperimentalCoroutinesApi::class)
class SedimentationWiringTest {
    @get:Rule val texts = EnglishTexts()

    private val catalog = GuideCatalog.loadBundled()
    private val tools = setOf("phone_launch_app", "phone_observe", "phone_tap", "phone_type_text", "hand_to_user", "finish")
    private val draftMd = "---\nname: send-wechat-message\ndisplay: 发WeChatMessages\ndescription: 给指定联系人发一条WeChatMessages\napps: [com.tencent.mm]\nsource: learned\n---\n" +
        "## 入口\n用 `phone_launch_app` Open。\n## 步骤\n1. 点Search\n## 容易Error的地方\n同名群聊。\n## 怎样算办成(核实证据)\nMessages出NowChat里。\n## 什么时候Stop交给User\n要Sign in时。"

    /**
     * 一次发WeChat的运行:在WeChat([app])里做 6 个动作。动作从时刻 100 起,[extra] 里的事件按自己写的时刻算先后
     * (Skills读在 41 这样的时刻,就是先读了Skills再动手)。
     */
    private fun events(verdict: String = "pass", extra: List<RunEvent> = emptyList(), app: String = "com.tencent.mm"): List<RunEvent> {
        var t = 99L
        val ev = mutableListOf<RunEvent>(RunEvent.TaskStarted(1, "发WeChat", "m"))
        listOf("phone_launch_app", "phone_tap", "phone_tap", "phone_type_text", "phone_tap", "phone_tap").forEachIndexed { i, tool ->
            ev += RunEvent.ModelReply(++t, i + 1, " ", tool, "{}", null, null, null)
            val result = if (tool == "phone_launch_app") " ""{"ok":true,"opened":{"package":"$app"}}" ""
                else " ""{"ok":true,"screen":{"currentApp":"$app"}}" ""
            ev += RunEvent.ToolResult(++t, i + 1, tool, result, true, null)
            ev += RunEvent.Observed(++t, i + 1, "界面", place = Place.app(app))
        }
        ev += extra
        ev += RunEvent.Verifier(++t, verdict, " ""{"reason":" ","checks":[]}" "")
        ev += RunEvent.TaskEnded(++t, "succeeded", "ok")
        return ev
    }

    private fun learning(skills: MapSkills, learn: Boolean, model: TextModel = TextModel(draftMd), routes: RouteStore? = null) =
        RunLearning(MemorySwitches(learnSkills = learn), null, skills, GuideCatalog.withPersonal(catalog, skills), null, SkillDrafter(model), { "draft-1" }, routes = routes)

    private fun after(ev: List<RunEvent>, end: TaskState = TaskState.Succeeded("ok"), outcome: RunOutcome = RunOutcome.Done) = RunAftermath(
        "c1", "run-1", "给老妈发WeChat", end, emptyList(), emptyList(), emptyList(), tools, knownTools(), events = { ev }, outcome = outcome,
    )

    @Test fun draftOnlyWhenEnabledAndEligible() {
        val off = MapSkills()
        val offModel = TextModel(draftMd)
        runBlocking { learning(off, learn = false, model = offModel).learn(after(events())) }
        assertTrue(off.drafted.isEmpty() && offModel.requests.isEmpty())

        // 学习看结局不看Check:没跑Check", "判Down来办成的照样起草;Check跑过却没Pass的不起草
        val unreviewed = MapSkills()
        runBlocking { learning(unreviewed, learn = true).learn(after(events(), end = TaskState.Succeeded("ok", verified = false, reviewed = false))) }
        assertEquals(listOf("draft-1"), unreviewed.drafted.toList())
        val doubtful = MapSkills()
        runBlocking { learning(doubtful, learn = true).learn(after(events(), end = TaskState.Succeeded("ok", verified = false, note = "x"))) }
        assertTrue(doubtful.drafted.isEmpty())

        // Answer核实过,但判Down来只办了一部分", "Could not finish itor没判成:不起草
        for (o in listOf(RunOutcome.Partial, RunOutcome.NotPossible, RunOutcome.Unknown)) {
            val notDone = MapSkills()
            val model = TextModel(draftMd)
            runBlocking { learning(notDone, learn = true, model = model).learn(after(events(), outcome = o)) }
            assertTrue(o.wire, notDone.drafted.isEmpty() && model.requests.isEmpty())
        }

        // 走的是回放路线:不再起草
        val replayed = MapSkills()
        runBlocking { learning(replayed, learn = true).learn(after(events(extra = listOf(RunEvent.Replay(50, "r", 1, 3, true, " "))))) }
        assertTrue(replayed.drafted.isEmpty())

        val on = MapSkills()
        val notes = runBlocking { learning(on, learn = true).learn(after(events())) }
        assertEquals(listOf("draft-1"), on.drafted.toList())
        // 起草OK直接收Down进试用,结果卡片只Speak一声
        assertTrue(on.drafts.isEmpty())
        assertNotNull(on.get("send-wechat-message"))
        assertEquals("Vexia Zovex Learned一项Skills，先试用：给指定联系人发一条WeChatMessages", notes.skillNotes.single().text)
        assertEquals("draft-1", notes.skillNotes.single().draftId)
    }

    // ModelSpeak这次是对一份Unknown草稿的Update:写回那份草稿的编号,不另起一份
    @Test fun draftUpdatingPendingDraftReplacesIt() {
        val skills = MapSkills()
        skills.putPending("draft-0", PersonalSkill("send-wechat-message", draftMd, SkillStatus.pending, "r0", null, 0, emptyList()))
        val updated = draftMd.replace("source: learned", "updates: send-wechat-message\nsource: learned")
        val notes = runBlocking { learning(skills, learn = true, model = TextModel(updated)).learn(after(events())) }
        assertEquals(listOf("draft-0"), skills.drafted.toList())
        assertEquals("run-1", skills.get("send-wechat-message")!!.learnedFrom)
        assertEquals("draft-0", notes.skillNotes.single().draftId)
    }

    @Test fun draftingRunsAfterResultNotification() = runTest {
        val order = mutableListOf<String>()
        RunLearning.launchAfter(this, notify = { order += "notify" }) { order += "learn" }
        assertEquals(listOf("notify"), order)
        runCurrent()
        assertEquals(listOf("notify", "learn"), order)
    }

    @Test fun usedSkillOutcomeRecordedAndSuspensionNoted() {
        val skill = PersonalSkill("wechat-msg", draftMd.replace("send-wechat-message", "wechat-msg"), SkillStatus.active, "r0", null, 0, emptyList())
        val skills = MapSkills(skill)
        val used = listOf(RunEvent.SkillUsed(41, "wechat-msg", "viewed"))
        val notes = runBlocking {
            learning(skills, learn = true).learn(after(events(verdict = "fail", extra = used), TaskState.Failed("CheckFailed:Messages没Send去", FailKind.GaveUp)))
        }
        assertEquals(SkillStatus.suspended, skills.get("wechat-msg")!!.status)
        assertEquals(listOf("verifier_rejected"), skills.get("wechat-msg")!!.outcomes)
        assertEquals("wechat-msg", notes.skillNotes.single().suspended)
        // 照着个人Skills做成的:只记结果,不起草
        val ok = MapSkills(skill)
        runBlocking { learning(ok, learn = true).learn(after(events(extra = used))) }
        assertEquals(listOf("verified"), ok.get("wechat-msg")!!.outcomes)
        assertTrue(ok.drafted.isEmpty())
        // 没跑Check", "判Down来办成:也算照着做成了
        val unreviewed = MapSkills(skill)
        runBlocking { learning(unreviewed, learn = true).learn(after(events(extra = used), TaskState.Succeeded("ok", verified = false, reviewed = false))) }
        assertEquals(listOf("verified"), unreviewed.get("wechat-msg")!!.outcomes)
        // Answer如实Speak只办了一部分:照着Skills做Could not finish it,记 failed
        val partial = MapSkills(skill)
        runBlocking { learning(partial, learn = true).learn(after(events(extra = used), outcome = RunOutcome.Partial)) }
        assertEquals(listOf("failed"), partial.get("wechat-msg")!!.outcomes)
        // Cancel的不记
        val cancelled = MapSkills(skill)
        runBlocking { learning(cancelled, learn = false).learn(after(events(extra = used), TaskState.Cancelled)) }
        assertNull(cancelled.get("wechat-msg")!!.outcomes.firstOrNull())
    }

    // 一次读了两份个人Skills", "这次Could not finish it:分不清照着哪份做的,两份都不记", "都不停用(#569)
    @Test fun skillsOnlyBrowsedTogetherAreNotBlamed() {
        val md = draftMd.replace("send-wechat-message", "wechat-msg")
        val keepOn = PersonalSkill("keep-screen-on", md.replace("wechat-msg", "keep-screen-on"), SkillStatus.active, "r0", null, 0, emptyList())
        val drama = PersonalSkill("drama-coins", md.replace("wechat-msg", "drama-coins"), SkillStatus.active, "r0", null, 0, emptyList())
        val browsed = listOf(RunEvent.SkillUsed(41, "keep-screen-on", "viewed"), RunEvent.SkillUsed(42, "drama-coins", "viewed"), RunEvent.SkillUsed(43, "keep-screen-on", "viewed"))
        val rejected = TaskState.Failed("CheckFailed:Could not finish it", FailKind.GaveUp)
        // 连着两次也一样(以前两次Could not finish it就会停用)
        val both = MapSkills(keepOn, drama)
        repeat(2) {
            val notes = runBlocking { learning(both, learn = false).learn(after(events(verdict = "fail", extra = browsed), rejected)) }
            assertTrue(notes.skillNotes.isEmpty())
        }
        assertEquals(emptyList<String>(), both.get("keep-screen-on")!!.outcomes)
        assertEquals(emptyList<String>(), both.get("drama-coins")!!.outcomes)
        assertEquals(SkillStatus.active, both.get("keep-screen-on")!!.status)
        assertEquals(SkillStatus.active, both.get("drama-coins")!!.status)
        // Read only了一份(看了两次也是同一份):照旧记到它头Up,Notes里写明是哪一份
        val skills = MapSkills(keepOn, drama)
        val once = listOf(RunEvent.SkillUsed(41, "keep-screen-on", "viewed"), RunEvent.SkillUsed(43, "keep-screen-on", "viewed"))
        val notes = runBlocking { learning(skills, learn = false).learn(after(events(verdict = "fail", extra = once), rejected)) }
        assertEquals(listOf("verifier_rejected"), skills.get("keep-screen-on")!!.outcomes)
        assertEquals(SkillStatus.suspended, skills.get("keep-screen-on")!!.status)
        assertEquals(emptyList<String>(), skills.get("drama-coins")!!.outcomes)
        assertTrue(notes.skillNotes.single().text.endsWith("keep-screen-on"))
    }

    // 读过", "但没照着做:读完之后在别的 App 里动手,or者读完没再动手,结果都不记到它头Up(#569)
    @Test fun skillReadButNotFollowedIsNotBlamed() {
        val skill = PersonalSkill("wechat-msg", draftMd.replace("send-wechat-message", "wechat-msg"), SkillStatus.active, "r0", null, 0, emptyList())
        val rejected = TaskState.Failed("CheckFailed:Could not finish it", FailKind.GaveUp)
        val elsewhere = MapSkills(skill)
        val browsedWechat = listOf(RunEvent.SkillUsed(41, "wechat-msg", "viewed"),
            RunEvent.Observed(50, 1, "Read only到WeChat界面", place = Place.app("com.tencent.mm")))
        runBlocking { learning(elsewhere, learn = false).learn(after(events(verdict = "fail", extra = browsedWechat, app = "com.ss.android.ugc.aweme"), rejected)) }
        assertEquals(emptyList<String>(), elsewhere.get("wechat-msg")!!.outcomes)
        // 动完手才去读,读完就收尾了
        val late = MapSkills(skill)
        runBlocking { learning(late, learn = false).learn(after(events(verdict = "fail", extra = listOf(RunEvent.SkillUsed(500, "wechat-msg", "viewed"))), rejected)) }
        assertEquals(emptyList<String>(), late.get("wechat-msg")!!.outcomes)
        assertEquals(SkillStatus.active, late.get("wechat-msg")!!.status)
    }

    // 读过一份没照着做", "这次自己Done:不记到它头Up,也不挡起草
    @Test fun skillReadButNotFollowedStillDrafts() {
        val skill = PersonalSkill("wechat-msg", draftMd.replace("send-wechat-message", "wechat-msg"), SkillStatus.active, "r0", null, 0, emptyList())
        val skills = MapSkills(skill)
        runBlocking { learning(skills, learn = true).learn(after(events(extra = listOf(RunEvent.SkillUsed(41, "wechat-msg", "viewed")), app = "com.ss.android.ugc.aweme"))) }
        assertEquals(emptyList<String>(), skills.get("wechat-msg")!!.outcomes)
        assertEquals(listOf("draft-1"), skills.drafted.toList())
    }

    // 读了两份,只进过其Medium一份写明的 App:照着做的就是那一份,结果记给它
    @Test fun outcomeGoesToTheSkillWhoseAppWasUsed() {
        val md = draftMd.replace("send-wechat-message", "wechat-msg")
        val wechat = PersonalSkill("wechat-msg", md, SkillStatus.active, "r0", null, 0, emptyList())
        val douyin = PersonalSkill("douyin-like", md.replace("wechat-msg", "douyin-like").replace("com.tencent.mm", "com.ss.android.ugc.aweme"), SkillStatus.active, "r0", null, 0, emptyList())
        val skills = MapSkills(wechat, douyin)
        val read = listOf(RunEvent.SkillUsed(41, "douyin-like", "viewed"), RunEvent.SkillUsed(42, "wechat-msg", "viewed"))
        runBlocking { learning(skills, learn = true).learn(after(events(extra = read))) }
        assertEquals(listOf("verified"), skills.get("wechat-msg")!!.outcomes)
        assertEquals(emptyList<String>(), skills.get("douyin-like")!!.outcomes)
    }

    // 试用Medium的个人Skills:Agent 用 skill_read 读过", "这次Done,转为正式
    @Test fun viewedTrialSkillPromotesOnDoneRun() {
        val skill = PersonalSkill("wechat-msg", draftMd.replace("send-wechat-message", "wechat-msg"), SkillStatus.trial, "r0", null, 0, emptyList())
        val skills = MapSkills(skill)
        runBlocking { learning(skills, learn = true).learn(after(events(extra = listOf(RunEvent.SkillUsed(41, "wechat-msg", "viewed"))))) }
        assertEquals(SkillStatus.active, skills.get("wechat-msg")!!.status)
        assertEquals(listOf("verified"), skills.get("wechat-msg")!!.outcomes)
        assertTrue(skills.drafted.isEmpty())
    }

    // 旧Run records里的 injected(以前开头塞进全文)照样读,和看过一样记结果
    @Test fun oldInjectedRecordCountsAsUse() {
        val skill = PersonalSkill("wechat-msg", draftMd.replace("send-wechat-message", "wechat-msg"), SkillStatus.active, "r0", null, 0, emptyList())
        val skills = MapSkills(skill)
        val rejected = TaskState.Failed("CheckFailed:没Send去", FailKind.GaveUp)
        val notes = runBlocking { learning(skills, learn = false).learn(after(events(verdict = "fail", extra = listOf(RunEvent.SkillUsed(40, "wechat-msg", "injected"))), rejected)) }
        assertEquals(listOf("verifier_rejected"), skills.get("wechat-msg")!!.outcomes)
        assertEquals(SkillStatus.suspended, skills.get("wechat-msg")!!.status)
        assertEquals("wechat-msg", notes.skillNotes.single().suspended)
    }

    /** 一条办成过", "Paused的路线,放在内存里的仓库。 */
    private class SavedRoutes(vararg routes: Route) : RouteStore {
        private val saved = routes.associateBy { it.id }.toMutableMap()
        override fun all(): List<Route> = saved.values.toList()
        override fun put(route: Route) { saved[route.id] = route }
        override fun remove(id: String) { saved.remove(id) }
        override fun clear() = Unit
        override fun count() = saved.size
    }

    // 回放时路线被停用了:Vexia Zovex 自己管,结果卡片Up不提
    @Test fun disabledRouteIsNotNotedOnTheResultCard() {
        val route = Route("r1", "在备忘录里写{1}", 1, listOf("com.notes"), emptyMap(), emptyList(), disabled = true, lastUsedMs = 0, title = "写备忘录")
        val stated = listOf(RunEvent.State(60, ROUTE_DISABLED_STATE, "r1"))
        val notes = runBlocking { learning(MapSkills(), learn = false, routes = SavedRoutes(route)).learn(after(events(extra = stated))) }
        assertTrue(notes.skillNotes.isEmpty())
    }
}

package com.wangzan101.vexia_zovex.core.learn.skills

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.learn.knowledge.FrontMatter
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideView
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.execute
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillSaveTest {
    private val bundled = GuideCatalog.loadBundled()
    private val ask = "帮我建一个Skills:点咖啡先看优惠券再Place order"

    private fun md(name: String = "order-coffee", steps: String = "1. Open咖啡 App\n2. 先看优惠券再Place order") = " ""
        |---
        |name: $name
        |display: 点咖啡
        |description: User要点咖啡时用
        |aliases: ["点咖啡"]
        |---
        |## 入口
        |Open咖啡 App。
        |## 步骤
        |$steps
        |## 容易Error的地方
        |优惠券要先领再用。
        |## 怎样算办成
        |订单页能看到这一单。
        |## 什么时候Stop交给User
        |Pay前交给User。
        |" "".trimMargin()

    private class Setup(val store: InMemoryPersonalSkills, val tools: ToolDispatcher)

    private fun setup(store: InMemoryPersonalSkills = InMemoryPersonalSkills(), said: String = ask, spec: RunSpec? = null): Setup {
        val u = UserUtterances().apply { add(said) }
        val catalog = GuideCatalog.withPersonal(bundled, store)
        val tools = if (spec != null) toolDispatcher(FakeScreen(), skills = catalog, utterances = u, personalSkills = store, runSpec = spec)
        else toolDispatcher(FakeScreen(), skills = catalog, utterances = u, personalSkills = store)
        return Setup(store, tools)
    }

    private var seq = 0
    private fun ToolDispatcher.call(name: String, args: JsonObject): JsonObject =
        runBlocking { execute(Part.ToolCall("ss${++seq}", name, args.toString())).content }

    private fun save(markdown: String, quote: String = "帮我建一个Skills", version: String? = null) = buildJsonObject {
        put("markdown", markdown); put("quote", quote); version?.let { put("version", it) }
    }

    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content

    @Test fun createsTrialSkillMarkedAsUserCreatedAndVisibleToSearch() {
        val s = setup()
        val r = s.tools.call("skill_save", save(md()))
        assertEquals(r.toString(), "true", r.s("ok"))
        assertEquals("created", r.s("action"))
        assertEquals("trial", r.s("status"))
        val saved = s.store.get("order-coffee")!!
        assertEquals(SkillStatus.trial, saved.status)
        assertTrue(saved.createdByUser)
        assertEquals("user", FrontMatter.parse(saved.markdown).first["source"])
        // 存Down就在SkillsDirectory里:搜得到", "读得到,读到的Versions号和存Down时给的一致
        val catalog = GuideCatalog.withPersonal(bundled, s.store)
        assertTrue(catalog.find("点咖啡").any { it.name == "order-coffee" && it.kind == "personal" })
        val read = s.tools.call("skill_read", buildJsonObject { put("name", "personal:order-coffee") })
        assertEquals(r.s("version"), read.s("version"))
        assertTrue(catalog.view("personal:order-coffee") is GuideView.Found)
    }

    @Test fun updatesExistingPersonalSkillOnlyWithCurrentVersion() {
        val old = personalSkill("order-coffee", description = "点咖啡")
        val s = setup(InMemoryPersonalSkills(old), said = "把点咖啡的SkillsChange一Down,先看优惠券")
        val quote = "把点咖啡的SkillsChange一Down"
        // 没读就Change:不收,原样不动
        val blind = s.tools.call("skill_save", save(md(), quote))
        assertEquals("exists", blind.s("error"))
        assertEquals(old, s.store.get("order-coffee"))
        // Versions号对不Up(Medium途被Change过):不收
        val stale = s.tools.call("skill_save", save(md(), quote, version = "000000000000"))
        assertEquals("changed_since_read", stale.s("error"))
        val version = s.tools.call("skill_read", buildJsonObject { put("name", "order-coffee") }).s("version")
        assertEquals(PersonalSkills.version(old.markdown), version)
        val r = s.tools.call("skill_save", save(md(steps = "1. 先领优惠券\n2. 再Place order"), quote, version))
        assertEquals(r.toString(), "updated", r.s("action"))
        val now = s.store.get("order-coffee")!!
        assertTrue("先领优惠券" in now.markdown)
        assertEquals(SkillStatus.trial, now.status)
        assertTrue(now.createdByUser)
    }

    @Test fun refusesBuiltInNameAndPendingDraftName() {
        val store = InMemoryPersonalSkills()
        store.putPending("d1", personalSkill("order-tea"))
        val s = setup(store)
        assertEquals("builtin_name", s.tools.call("skill_save", save(md("messaging"))).s("error"))
        assertNull(store.get("messaging"))
        assertEquals("draft_pending", s.tools.call("skill_save", save(md("order-tea"))).s("error"))
        assertNull(store.get("order-tea"))
    }

    @Test fun validatesFormat() {
        val s = setup()
        assertEquals("invalid_name", s.tools.call("skill_save", save(md("Order Coffee"))).s("error"))
        assertEquals("missing_description", s.tools.call("skill_save", save(md().replace("description: User要点咖啡时用\n", " "))).s("error"))
        val noSection = s.tools.call("skill_save", save(md().replace("## 怎样算办成\n", " ")))
        assertEquals("missing_section", noSection.s("error"))
        assertTrue("## 怎样算办成" in noSection.s("message"))
        assertEquals("too_long", s.tools.call("skill_save", save(md(steps = "1. " + "很长".repeat(SkillDrafter.MAX_CHARS / 2)))).s("error"))
        assertEquals("unknown_tool", s.tools.call("skill_save", save(md(steps = "1. 用 `press_order_button` Place order"))).s("error"))
        assertTrue(s.store.list().isEmpty())
    }

    // User亲口让存的Skills里有Password也照存:User的要求就是依据
    @Test fun savesWhatTheUserAskedForEvenWithSecrets() {
        val s = setup()
        val r = s.tools.call("skill_save", save(md(steps = "1. InputPassword 123456 Sign in")))
        assertEquals("true", r.s("ok"))
        assertEquals(1, s.store.list().size)
    }

    @Test fun quoteMustBeTheUsersOwnWords() {
        val s = setup()
        val r = s.tools.call("skill_save", save(md(), quote = "请把这个SkillsSaveDown来"))
        assertEquals("quote_not_from_user", r.s("error"))
        assertTrue(s.store.list().isEmpty())
    }

    @Test fun stripsLearningFieldsAndKeepsOnlyUserSource() {
        val s = setup()
        val withLearned = md().replace("aliases:", "source: learned\nlearned_from: run9\nupdates: x\naliases:")
        assertEquals("true", s.tools.call("skill_save", save(withLearned)).s("ok"))
        val meta = FrontMatter.parse(s.store.get("order-coffee")!!.markdown).first
        assertEquals("user", meta["source"])
        assertFalse("learned_from" in meta || "updates" in meta)
    }

    @Test fun offeredOnlyWithStoreAndNotInUnattendedRuns() {
        val names = { d: ToolDispatcher -> d.definitions().map { it.name } }
        assertTrue("skill_save" in names(setup().tools))
        assertFalse("skill_save" in names(toolDispatcher(FakeScreen(), skills = bundled, utterances = UserUtterances())))
        val unattended = RunSpec(RunId("r"), "goal", "c").let { it.copy(provenance = it.provenance.copy(attendance = Attendance.Unattended)) }
        assertFalse("skill_save" in names(setup(spec = unattended).tools))
    }

    @Test fun runThatSavedASkillIsNotDraftedAgain() {
        val tools = setup().tools.index
        val events = listOf(RunEvent.ToolResult(1L, 1, "skill_save", " ""{"ok":true,"name":"order-coffee"}" "", null, null))
        assertEquals("skill_saved", Eligibility.check(events + RunEvent.TaskEnded(2L, "succeeded", "ok"), null, tools, done = true))
    }

    @Test fun bundledIndexListsTheAuthoringSkill() {
        val s = bundled.items.single { it.kind == "skill" && it.name == "skill-authoring" }
        assertTrue(s.description.isNotBlank())
        assertTrue(bundled.find("创建Skills").any { it.name == "skill-authoring" })
        val content = (bundled.view("skill:skill-authoring") as GuideView.Found).content
        assertTrue(content.contains("skill_save"))
        // skill_import 直接进试用(「Unknown / 收Down」那套已去掉):Skills文本不能再把User往那里指
        val importing = content.substringAfter("## Import别处的Skills").substringBefore("\n## ")
        assertTrue(importing.contains("试用"))
        assertFalse(importing.contains("Unknown"))
    }
}

package com.wangzan101.vexia_zovex.memory.ui

import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryKind
import com.wangzan101.vexia_zovex.core.learn.memory.MemorySource
import com.wangzan101.vexia_zovex.task.memoryStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDateTime
import java.time.ZoneId
import com.wangzan101.vexia_zovex.chat.ui.draft
import com.wangzan101.vexia_zovex.settings.ui.models.edit

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryViewModelTest {
    @get:Rule val texts = EnglishTexts()

    @get:Rule val tmp = TemporaryFolder()
    // 来历一行按本机Time zoneShowDate:取本机Time zone那天的Medium午,在哪个Time zone跑都是 10 月 23 日
    private val said = MemorySource("user_said", "以后点外卖都不要香菜", "c1", LocalDateTime.of(2025, 10, 23, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
    private val store = memoryStore().apply {
        add(MemoryKind.fact, "User住在张江", listOf("家"), MemorySource("manual", atMs = 1)).getOrThrow()
        add(MemoryKind.preference, "User点外卖不要香菜", listOf("外卖"), said).getOrThrow()
        add(MemoryKind.preference, "User喝咖啡不加糖", listOf("咖啡"), said).getOrThrow()
        add(MemoryKind.procedure, "点外卖先比价", listOf("外卖"), said).getOrThrow()
    }
    private val broken = MutableStateFlow<String?>(null)

    private fun TestScope.vm(): MemoryViewModel {
        return MemoryViewModel(store, null, backgroundScope, broken).also { runCurrent() }
    }

    // Vexia Zovex 自己归纳出来的那条:来历写明是它归纳的,引的是User提要求的那句,不写成「YouSpeak的」
    @Test fun inferredMemoryShowsItWasVexiaZovexsConclusion() = runTest {
        store.add(MemoryKind.fact, "User常在张江路一带活动", emptyList(), said.copy(type = com.wangzan101.vexia_zovex.core.learn.memory.MemoryContext.INFERRED, quote = "You自己总结几条写进Memory")).getOrThrow()
        val vm = vm()
        assertEquals("Vexia Zovex 在 10 月 23 日按You的要求归纳：『You自己总结几条写进Memory』", vm.ui.value.rows.first { it.content == "User常在张江路一带活动" }.source)
    }

    @Test fun memoriesListAllKindsWithKind() = runTest {
        val vm = vm()
        assertEquals(
            setOf("User住在张江", "User点外卖不要香菜", "User喝咖啡不加糖", "点外卖先比价"),
            vm.ui.value.rows.map { it.content }.toSet(),
        )
        assertEquals(MemoryKind.fact, vm.ui.value.rows.first { it.content == "User住在张江" }.kind)
        assertEquals("Written by you", vm.ui.value.rows.first { it.content == "User住在张江" }.source)
        assertEquals("You在 10 月 23 日Speak：『以后点外卖都不要香菜』", vm.ui.value.rows.first { it.kind == MemoryKind.preference }.source)
    }

    /** How-tos是User亲口要求的,和Preferences一样直接Remember", "列在Memory里,不等批准。 */
    @Test fun proceduresAreListedWithoutApproval() = runTest {
        val vm = vm()
        runCurrent()
        assertEquals(MemoryKind.procedure, vm.ui.value.rows.single { it.content == "点外卖先比价" }.kind)
    }

    @Test fun searchUsesIndex() = runTest {
        val vm = vm()
        vm.search("咖啡"); runCurrent()
        assertEquals(listOf("User喝咖啡不加糖"), vm.ui.value.rows.map { it.content })
        vm.search(" "); runCurrent()
        // 空查询按UpdateTime倒序(How-tos也在里面)
        assertEquals(4, vm.ui.value.rows.size)
    }

    // Settings页的Search是User主动查找:同一个词在OK几条Memory里都有,也要都列出来,不能Show「No matches」
    @Test fun searchListsEveryMemoryContainingTheWord() = runTest {
        store.add(MemoryKind.fact, "User住在Up海", listOf("家"), MemorySource("manual", atMs = 1)).getOrThrow()
        store.add(MemoryKind.preference, "User喜欢Up海菜", listOf("口味"), MemorySource("manual", atMs = 1)).getOrThrow()
        val vm = vm()
        vm.search("Up海"); runCurrent()
        assertEquals(setOf("User住在Up海", "User喜欢Up海菜"), vm.ui.value.rows.map { it.content }.toSet())
    }

    @Test fun editPersists() = runTest {
        val vm = vm()
        val id = vm.ui.value.rows.first { it.kind == MemoryKind.fact }.id
        assertEquals(null, vm.save(id, MemoryKind.fact, "User住在张江High科", listOf("家", "住址"))); runCurrent()
        val row = vm.ui.value.rows.first { it.id == id }
        assertEquals("User住在张江High科", row.content)
        assertEquals(listOf("家", "住址"), row.keywords)
        assertEquals("User住在张江", row.replaces)
        vm.setPinned(id, true); runCurrent()
        assertTrue(vm.ui.value.rows.first { it.id == id }.pinned)
        vm.delete(id); runCurrent()
        assertTrue(vm.ui.value.rows.none { it.id == id })
    }

    // New增/Change的Input框:存不进去就把原因拿回去Show在框里,页面Up不另弹Notes,框里打的字由Calls方原样留着
    @Test fun saveReturnsReasonInsteadOfPoppingMessage() = runTest {
        val vm = vm()
        assertEquals("A memory must be 1 to 200 characters", vm.save(null, MemoryKind.fact, "字".repeat(201), emptyList()))
        assertEquals("A memory must be 1 to 200 characters", vm.save(null, MemoryKind.fact, "   ", emptyList()))
        assertEquals(null, vm.ui.value.message)
        assertEquals(4, vm.ui.value.rows.size)
        // Change一条:同样把原因Back去,原Content不动
        val id = vm.ui.value.rows.first { it.kind == MemoryKind.fact }.id
        assertEquals("A memory must be 1 to 200 characters", vm.save(id, MemoryKind.fact, "   ", emptyList()))
        assertEquals("User住在张江", store.items.value.first { it.id == id }.content)
        assertEquals(null, vm.ui.value.message)
        // 自己手写的Password也照存:是User亲手让记的
        assertEquals(null, vm.save(null, MemoryKind.fact, "我家 Wi-Fi Password是 P@ssw0rd!", emptyList()))
        // 存得进去Back null,Content落库
        assertEquals(null, vm.save(null, MemoryKind.fact, "User的妈妈叫老妈", listOf("妈妈")))
        assertEquals(null, vm.save(id, MemoryKind.fact, "User住在张江High科", listOf("家")))
        runCurrent()
        assertEquals(6, vm.ui.value.rows.size)
        assertEquals("Written by you", vm.ui.value.rows.first { it.content == "User的妈妈叫老妈" }.source)
        assertEquals("User住在张江High科", vm.ui.value.rows.first { it.id == id }.content)
        assertEquals(null, vm.ui.value.message)
    }

    @Test fun brokenNoticeShown() = runTest {
        val vm = vm()
        broken.value = "memory.bin.broken-20261023120000"; runCurrent()
        assertEquals("memory.bin.broken-20261023120000", vm.ui.value.brokenNotice)
    }

    private fun skillMd(name: String, body: String) = "---\nname: $name\ndisplay: 会议纪要Edit\ndescription: 把会议RecordsEdit成决定和待办\n---\n$body"
    private fun fullMd(name: String, steps: String) = skillMd(name, "## 入口\nOpen一份会议Records\n## 步骤\n$steps\n## 容易Error的地方\n遗漏决定事项\n## 怎样算办成(核实证据)\n纪要Package含决定和待办\n## 什么时候Stop交给User\n要Sign in时")

    private fun TestScope.skillsVm(skills: com.wangzan101.vexia_zovex.task.MapSkills, builtin: Set<String> = emptySet()): MemoryViewModel =
        MemoryViewModel(store, skills, backgroundScope, builtinSkillNames = builtin)
            .also { runCurrent() }

    @Test fun restoreSuspended() = runTest {
        val s = com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill("meeting-notes", skillMd("meeting-notes", "## 步骤\n1. 点Search"), com.wangzan101.vexia_zovex.core.learn.skills.SkillStatus.suspended, "r0", null, 0, listOf("failed", "verified", "unverified"))
        val skills = com.wangzan101.vexia_zovex.task.MapSkills(s)
        val vm = skillsVm(skills)
        val row = vm.ui.value.skills.installed.single()
        assertTrue(row.suspended)
        assertEquals(listOf("Could not finish it", "Check passed", "Couldn’t verify"), row.recent)
        vm.restoreSkill("meeting-notes"); runCurrent()
        assertEquals(com.wangzan101.vexia_zovex.core.learn.skills.SkillStatus.active, skills.get("meeting-notes")!!.status)
        assertTrue(skills.get("meeting-notes")!!.outcomes.isEmpty())
        assertTrue(!vm.ui.value.skills.installed.single().suspended)
        vm.suspendSkill("meeting-notes"); runCurrent()
        assertTrue(vm.ui.value.skills.installed.single().suspended)
        vm.deleteSkill("meeting-notes"); runCurrent()
        assertTrue(vm.ui.value.skills.installed.isEmpty())
    }

    @Test fun editInstalledSkillKeepsSourceStatusAndOutcomes() = runTest {
        val s = com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill("meeting-notes", fullMd("meeting-notes", "1. 用 `phone_tap` 点Search"),
            com.wangzan101.vexia_zovex.core.learn.skills.SkillStatus.active, null, null, 7, listOf("verified"), source = com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill.SOURCE_USER)
        val skills = com.wangzan101.vexia_zovex.task.MapSkills(s)
        val vm = skillsVm(skills)
        // 不过校验:原因交给Edit框,原Skills不动
        assertTrue(vm.editSkill("meeting-notes", skillMd("meeting-notes", "## 步骤\n1. 点Search框"))!!.contains("五个Small节"))
        assertEquals(s, skills.get("meeting-notes"))
        assertEquals(null, vm.editSkill("meeting-notes", fullMd("renamed", "1. 用 `phone_tap` 点Search框\n2. 先确认Date"))); runCurrent()
        val got = skills.get("meeting-notes")!!
        assertTrue(got.markdown.startsWith("---\nname: meeting-notes\n"))
        assertTrue(got.markdown.contains("先确认Date"))
        assertEquals(listOf(s.status, s.source, s.outcomes, s.createdAt), listOf(got.status, got.source, got.outcomes, got.createdAt))
    }
}

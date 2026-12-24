package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.learn.skills.InMemoryPersonalSkills
import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill
import com.wangzan101.vexia_zovex.core.learn.skills.SkillStatus
import com.wangzan101.vexia_zovex.core.learn.skills.personalSkill
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher

class AgentLoopSkillTest {
    private class ListSink : RunSink {
        val events = mutableListOf<RunEvent>()
        override fun event(e: RunEvent) { events += e }
    }

    private fun call(name: String, args: String = "{}") = Part.ToolCall("k$name${args.hashCode()}", name, args)
    private fun reply(vararg c: Part.ToolCall) = ModelReply(c.toList(), StopReason.ToolUse, null)
    private val finish = com.wangzan101.vexia_zovex.core.testing.answerReply("ok")
    private val bundled = GuideCatalog.loadBundled()

    private class Run(val requests: List<List<Message>>, val events: List<RunEvent>)

    private fun run(task: String, vararg personal: PersonalSkill, recommend: Boolean = true, script: List<Any> = listOf(finish)): Run {
        val catalog = GuideCatalog.withPersonal(bundled, InMemoryPersonalSkills(*personal))
        val model = FakeModel(*script.toTypedArray())
        val sink = ListSink()
        runBlocking {
            AgentLoop(model, toolDispatcher(FakeScreen(), skills = catalog), "B", sink = sink,
                skills = catalog, recommendSkills = recommend).run(task)
        }
        return Run(model.requests, sink.events)
    }

    private fun List<Message>.userTexts() = filter { it.role == Role.User }.map { it.plainText() }
    private fun List<Message>.index() = userTexts().filter { it.startsWith(SKILL_INDEX_HEADER) || it.startsWith(KNOWLEDGE_INDEX_HEADER) }
    private fun List<Message>.skillLines() = index().flatMap { it.substringAfter(SKILL_INDEX_HEADER + "\n", " ").lines() }.filter { it.startsWith("- ") }
    private val zhihu = personalSkill("zhihu-collections", display = "View知乎收藏夹列表", description = "Open知乎我的收藏,数收藏夹和条数",
        extraMeta = "aliases: [知乎收藏夹, 我的收藏, 收藏夹条数]\n")

    @Test fun knowledgeIndexStillByTaskWords() {
        val r = run("用闲鱼查Phone,再发WeChat给Small王,再在知乎搜一Down")
        val idx = r.requests.first().index().single()
        // 知识和Skills各在自己的TitleDown(Title里写着用哪个Tools读全文)
        assertTrue(idx.lines().first() == KNOWLEDGE_INDEX_HEADER && idx.lines().any { it.startsWith("- app:xianyu(闲鱼):") })
        assertTrue(SKILL_INDEX_HEADER in idx.lines())
        // 索引行在任务原文之后
        val texts = r.requests.first().userTexts()
        assertTrue(texts.indexOf(idx) > texts.indexOfFirst { it.startsWith("用闲鱼") })
    }

    // 目标和Skills名一个字面也对不Up:Skills照样All列出,由Model按描述判断
    @Test fun allSkillsListedEvenWithoutSharedWords() {
        val r = run("知乎Up我一共建了几个收藏夹？哪个收藏夹里的Content最多？", zhihu, personalSkill("a-trip", display = "我的出行"))
        val lines = r.requests.first().skillLines()
        val builtIn = bundled.items.filter { it.kind == "skill" }.map { it.name }.sorted()
        assertEquals(builtIn.map { "skill:$it" } + listOf("personal:a-trip", "personal:zhihu-collections"), lines.map { it.removePrefix("- ").substringBefore('(') })
        assertTrue(lines.contains("- personal:zhihu-collections(View知乎收藏夹列表):Open知乎我的收藏,数收藏夹和条数"))
        // 和任务毫不相干的也列出:不按字面挑
        assertTrue(run("把屏幕亮度调High一点", zhihu).requests.first().skillLines().any { it.startsWith("- personal:zhihu-collections(") })
    }

    @Test fun suspendedAndPendingNotListedTrialMarked() {
        val store = InMemoryPersonalSkills(zhihu.copy(status = SkillStatus.trial), personalSkill("old-one", status = SkillStatus.suspended))
        store.putPending("d1", personalSkill("draft-one"))
        val catalog = GuideCatalog.withPersonal(bundled, store)
        val lines = GuideRecommender.index(catalog, "随便")!!.lines()
        assertTrue(lines.any { it.startsWith("- personal:zhihu-collections(View知乎收藏夹列表):[unverified") })
        assertTrue(lines.none { "old-one" in it || "draft-one" in it })
    }

    // 开头只给索引,个人Skills的全文要Model自己用 skill_read 读
    @Test fun noPersonalFullTextAtStart() {
        val mine = personalSkill("lao-ma-msg", body = "## 入口\nOpenWeChat找老妈", display = "给老妈发Messages")
        val r = run("给老妈发MessagesSpeak晚点到", mine)
        val first = r.requests.first()
        assertTrue(first.userTexts().none { "OpenWeChat找老妈" in it })
        assertTrue(first.userTexts().any { "- personal:lao-ma-msg(给老妈发Messages):" in it })
        assertTrue(r.events.none { it is RunEvent.SkillUsed })
    }

    @Test fun skillReadOfPersonalRecordsSkillUsed() {
        val r = run("知乎Up我一共建了几个收藏夹？", zhihu, personalSkill("my-trip", display = "我的出行"), script = listOf(
            reply(call("skill_read", " ""{"name":"zhihu-collections"}" "")),
            reply(call("knowledge_read", " ""{"name":"app:wechat"}" "")), // Built in的不记
            finish,
        ))
        // 全文由 skill_read 的结果给出
        assertTrue(r.requests.last().any { m -> m.parts.any { it is Part.ToolResult && "Open app" in it.content } })
        val used = r.events.filterIsInstance<RunEvent.SkillUsed>().map { it.name to it.how }
        assertEquals(listOf("zhihu-collections" to "viewed"), used)
    }

    @Test fun indexOffWhenRecommendDisabled() {
        val off = run("给老妈发Messages", personalSkill("lao-ma-msg", display = "给老妈发Messages"), recommend = false)
        assertTrue(off.requests.first().index().isEmpty())
    }
}

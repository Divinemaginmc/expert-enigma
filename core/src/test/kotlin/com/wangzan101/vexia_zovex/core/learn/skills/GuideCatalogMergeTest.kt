package com.wangzan101.vexia_zovex.core.learn.skills

import com.wangzan101.vexia_zovex.core.learn.knowledge.PERSONAL_KIND
import com.wangzan101.vexia_zovex.core.learn.knowledge.RECOMMEND_MIN_SCORE
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideCatalogMergeTest {
    private val bundled = GuideCatalog.loadBundled()
    private fun merged(vararg s: PersonalSkill) = GuideCatalog.withPersonal(bundled, InMemoryPersonalSkills(*s))

    @Test fun personalOverridesBundled() {
        val c = merged(personalSkill("xianyu", body = "## 入口\n我的闲鱼How-tos", display = "我的闲鱼"))
        val xianyus = c.items.filter { it.name == "xianyu" }
        assertEquals(listOf(PERSONAL_KIND), xianyus.map { it.kind })
        val v = c.view("xianyu") as GuideView.Found
        assertEquals(PERSONAL_KIND, v.info.kind)
        assertEquals("## 入口\n我的闲鱼How-tos", v.content)
        assertTrue(c.view("personal:xianyu") is GuideView.Found)
        assertEquals("skill_not_found", (c.view("app:xianyu") as GuideView.Failed).error)
        // 不影响别的Built inSkills
        assertTrue(c.view("app:wechat") is GuideView.Found)
        assertEquals(bundled.items.size, c.items.size)
    }

    @Test fun invalidPersonalFailsLoudly() {
        val broken = PersonalSkill("xianyu", "None头部的乱码", SkillStatus.active, null, null, 0L, emptyList())
        val c = merged(broken)
        assertEquals("personal_skill_invalid", (c.view("xianyu") as GuideView.Failed).error)
        assertNull(c.fullText(c.items.first { it.name == "xianyu" }))
        // Name对不Up", "正文为空也算坏
        assertEquals("personal_skill_invalid", (merged(personalSkill("xianyu").copy(name = "xianyu2")).view("xianyu2") as GuideView.Failed).error)
        assertEquals("personal_skill_invalid", (merged(personalSkill("my-x", body = "  ")).view("my-x") as GuideView.Failed).error)
    }

    @Test fun pendingAndSuspendedHidden() {
        val store = InMemoryPersonalSkills(personalSkill("xianyu", status = SkillStatus.suspended), personalSkill("my-trip"))
        store.putPending("d1", personalSkill("my-draft"))
        val c = GuideCatalog.withPersonal(bundled, store)
        assertTrue(c.find("my-draft").isEmpty())
        assertEquals("skill_not_found", (c.view("my-draft") as GuideView.Failed).error)
        // 停用的个人Skills不顶替Built in
        assertEquals(listOf("app"), c.items.filter { it.name == "xianyu" }.map { it.kind })
        assertEquals(listOf("my-trip"), c.find("my-trip").map { it.name })
        // 收Down后立即可见
        store.approve("d1")
        assertEquals(listOf("my-draft"), c.find("my-draft").map { it.name })
    }

    @Test fun minScoreFilters() {
        val c = merged(personalSkill("family-msg", description = "给家人发Messages"))
        assertEquals(listOf("family-msg"), c.find("家人", kind = PERSONAL_KIND).map { it.name })
        assertTrue(c.find("家人", kind = PERSONAL_KIND, minScore = RECOMMEND_MIN_SCORE).isEmpty())
        // 整句目标里出现Show名/别名:算部分对Up
        assertTrue("xianyu" in c.find("帮我用闲鱼查去公司的路线", minScore = RECOMMEND_MIN_SCORE).map { it.name })
        assertFalse(bundled.find("帮我查一DownTomorrow的天气怎么样啊", minScore = RECOMMEND_MIN_SCORE).any { it.name == "xianyu" })
    }
}

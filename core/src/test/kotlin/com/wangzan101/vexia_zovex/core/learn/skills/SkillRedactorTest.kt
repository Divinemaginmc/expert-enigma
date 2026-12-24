package com.wangzan101.vexia_zovex.core.learn.skills

import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wangzan101.vexia_zovex.core.testing.TOOLS
import com.wangzan101.vexia_zovex.core.tool.Verb

class SkillRedactorTest {
    @Test fun literalsFromQuotesDigitsAmountsAndCriteria() {
        val lits = SkillRedactor.literals(
            "给『老妈』发「Tomorrow回家吃饭」,顺便转 5元,订单 2024 号",
            listOf("Chat里出现“Tomorrow回家吃饭”", "备注为《家人群》"),
        )
        assertEquals(setOf("老妈", "Tomorrow回家吃饭", "5元", "2024", "家人群"), lits)
        assertTrue(SkillRedactor.literals("OpenWeChatTake a look", emptyList()).isEmpty())
        assertFalse("5" in SkillRedactor.literals("买 5 个", emptyList())) // 单个数字不算
        assertEquals(setOf("老妈"), SkillRedactor.literals("给「妈」和「老妈」各发一条", emptyList())) // 一个字的不Use
        assertEquals("给<参数>发", SkillRedactor.redact("给老妈发", setOf("老妈", "妈")))
    }

    @Test fun nfkcAndNumberScrub() {
        assertEquals("单号<参数>,价格<参数>,Open铁路12306", SkillRedactor.scrubNumbers("单号２０２４１０２３，价格35元，Open铁路12306", setOf("12306")))
        val front = "---\napps: [com.a1b2]\nlearned_from: run-2024\n---\nlearned_from: 2024"
        assertEquals("---\napps: [com.a1b2]\nlearned_from: run-2024\n---\nlearned_from: <参数>", SkillRedactor.scrubNumbers(front, emptySet()))
        assertEquals("共<参数>,Phone <参数>,编号<参数>", SkillRedactor.scrubNumbers("共1,234元,Phone 138 0013 8000,编号一三八零零一三八零零零", emptySet()))
        assertEquals(setOf("王Small明:Tomorrow见", "王Small明", "Tomorrow见", "2024"), SkillRedactor.textLiterals(listOf(" 王Small明:Tomorrow见 ", "2024")))
    }

    @Test fun redactLongestFirstAndWholeDigitRuns() {
        val md = "Open 12306,给老妈发 Tomorrow回家吃饭,第 12 个"
        val out = SkillRedactor.redact(md, setOf("12", "老妈", "Tomorrow回家", "Tomorrow回家吃饭"))
        assertEquals("Open 12306,给<参数>发 <参数>,第 <参数> 个", out)
    }
}

class SkillValidateTest {
    private val ok = "---\nname: a-b\ndescription: d\n---\n## 入口\nx\n## 步骤\n用 `phone_tap`\n## 容易Error的地方\nx\n## 怎样算办成\nx\n## 什么时候Stop交给User\nx"

    @Test fun sharedValidation() {
        assertEquals(null, SkillDrafter.validate(ok, setOf("phone_tap"), TOOLS.nameOf(Verb.RunBundledScript)))
        assertEquals("unknown_tool", SkillDrafter.validate(ok, emptySet(), TOOLS.nameOf(Verb.RunBundledScript)))
        assertEquals("invalid_name", SkillDrafter.validate(ok.replace("a-b", "A B"), setOf("phone_tap"), TOOLS.nameOf(Verb.RunBundledScript)))
        assertEquals("missing_description", SkillDrafter.validate(ok.replace("description: d", "description:"), setOf("phone_tap"), TOOLS.nameOf(Verb.RunBundledScript)))
        assertEquals("missing_section", SkillDrafter.validate(ok.replace("## 入口", "## 开头"), setOf("phone_tap"), TOOLS.nameOf(Verb.RunBundledScript)))
        assertEquals("sensitive", SkillDrafter.validate(ok.replace("用 `phone_tap`", "支付Password是123456"), setOf("phone_tap"), TOOLS.nameOf(Verb.RunBundledScript)))
        assertEquals("too_long", SkillDrafter.validate(ok + "很".repeat(4000), setOf("phone_tap"), TOOLS.nameOf(Verb.RunBundledScript)))
    }

    /** 引号里是Mini apps页面填进来的Value(带着一对看不见的Mark):按原字认,Model抄进草稿的那份照样Use掉。 */
    @Test fun quotedPageValueIsRedactedInTheModelsCopy() {
        val lits = SkillRedactor.literals("给「" + PageValues.mark("王Small明") + "」发Messages", emptyList())
        assertEquals(setOf("王Small明"), lits)
        assertEquals("发给 ${SkillRedactor.PLACEHOLDER}", SkillRedactor.redact("发给 王Small明", lits))
    }
}

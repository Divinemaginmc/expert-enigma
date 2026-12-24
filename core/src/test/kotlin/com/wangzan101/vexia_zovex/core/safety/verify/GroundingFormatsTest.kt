package com.wangzan101.vexia_zovex.core.safety.verify

import com.wangzan101.vexia_zovex.core.agent.FakeModel
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 不同Model写Answer", "引原文的Format各不相同:比对前两边统一写法,对的Answer不因Format判成「找不到」。 */
class GroundingFormatsTest {
    private val screen = listOf("Current App:com.example.notes\nJetpack Compose 入门\n阅读 5.3万\n价格 ¥128")

    @Test fun citationStylesAreNotPartOfTheAnswer() {
        val styles = listOf(
            "最New一篇是「Jetpack Compose 入门」（@e16）\n依据: 屏UpTitle「Jetpack Compose 入门」(@e16)",
            "最New一篇是「Jetpack Compose 入门」[@e16, @e17]\n依据: 「Jetpack Compose 入门」",
            "最New一篇是“Jetpack Compose 入门”[1]\n依据：“Jetpack Compose 入门”[^1]",
            "最New一篇是 Jetpack Compose 入门 @e16。\n依据: Jetpack Compose 入门【2】",
            // 全角字母数字", "全角冒号
            "最New一篇是「Ｊｅｔｐａｃｋ Ｃｏｍｐｏｓｅ 入门」\n依据：「Ｊｅｔｐａｃｋ Ｃｏｍｐｏｓｅ 入门」",
        )
        for (a in styles) assertEquals(a, true, Grounding.found("最New一篇是什么", a, screen))
    }

    @Test fun numbersWithUnitsCompareByValue() {
        assertEquals(true, Grounding.found("阅读量多少", "阅读 53000\n依据: 阅读 5.3万", screen))
        assertEquals(true, Grounding.found("阅读量多少", "5.3万次阅读\n依据: 「阅读 5.3万」", screen))
        assertEquals(true, Grounding.found("多少钱", "价格 128 元\n依据：价格 ¥128", screen))
        // 数不对照样对不Up
        assertEquals(false, Grounding.found("阅读量多少", "阅读 6.3万\n依据: 阅读 6.3万", screen))
        assertEquals(false, Grounding.found("多少钱", "128.5 元(@e3)\n依据: 价格 128.5", screen))
    }

    /** Answer里有空引号(JSON 的 " "", "空的「」):以前在取引文时抛 NoSuchElementException,整个任务「异常Interrupt」。 */
    @Test fun emptyQuotesAreSkipped() {
        // 多一个空字段不Change变判断结果(键名本身算不算引文是另一回事,这里只比有None空引号)
        val withEmpty = "```json\n{\"title\": \"Jetpack Compose 入门\", \"recent\": \"\", \"price\": \"¥128\"}\n```"
        val without = "```json\n{\"title\": \"Jetpack Compose 入门\", \"price\": \"¥128\"}\n```"
        assertEquals(Grounding.found("Title和价格", without, screen), Grounding.found("Title和价格", withEmpty, screen))
        assertEquals(true, Grounding.found("Title", "Title是「Jetpack Compose 入门」,标签「」", screen))
        assertEquals(false, Grounding.found("价格", "{\"price\": \"¥256\", \"recent\": \"\"}", screen))
    }

    @Test fun refsInQuotesStillMatch() {
        assertTrue(Grounding.quoteInReads("Jetpack Compose 入门 (@e16)", screen))
        assertFalse(Grounding.quoteInReads("Kotlin 协程 (@e16)", screen))
    }

    /** WebTitle在Tools结果里", "不在页面正文里:也是证据,Check器看得到,兜底也认。 */
    @Test fun toolFactsAreEvidence() = runTest {
        val criteria = Criteria(listOf("Answer给出页面的LargeTitle"), "read", fallback = false)
        val pass = " ""{"checks": [{"criterion": "Answer给出页面的LargeTitle", "status": "met", "quote": "Example Domain"}], "verdict": "pass", "reason": "Title对得Up"}" ""
        val m = FakeModel(ModelReply(listOf(Part.Text(pass)), StopReason.EndTurn, null))
        val e = Evidence(freshOf("CurrentWeb:https://example.com/\n这个域名Ready于文档示例"), null,
            ledgerOf(facts = listOf("web_navigate:URL https://example.com/,WebTitle「Example Domain」,HTTP Status 200")), listOf("第1步 web_navigate(https://example.com) Worked"),
            protected = false, appOpened = false)
        val v = Verifier(m, null).verify("Open example.com 告诉我LargeTitle", criteria, "页面Title是「Example Domain」\n依据: WebTitle「Example Domain」", e)
        assertEquals(Verdict.Pass, v.verdict)
        val body = (m.requests.single().single().parts.single() as Part.Text).text
        assertTrue(body, "\"kind\":\"fact\" " in body && "Example Domain" in body)
    }

    // 屏Up被截断的Text(以 … 结尾)只是Value的一部分:建立在它Up面的Answer不算完整核实
    @Test fun truncatedTextIsPartialEvidence() = runTest {
        val shown = listOf("Current App:com.example.jobs\nAndroid 工程师 · Kotlin + Jetpack…\n薪资 25-40K")
        assertTrue(Grounding.builtOnTruncated("岗位要求「…Kotlin + Jetpack ...」\n依据: 列表第一条", shown))
        assertTrue(Grounding.builtOnTruncated("要求 Kotlin + Jetpack...\n依据: 列表第一条", shown))
        assertTrue(Grounding.builtOnTruncated("要求「Kotlin + Jetpack」\n依据: 列表第一条", shown))
        // 没截断的Value", "or另有完整原文:照常
        assertFalse(Grounding.builtOnTruncated("薪资「25-40K」\n依据: 列表第一条", shown))
        assertFalse(Grounding.builtOnTruncated("要求「Kotlin + Jetpack」\n依据: Details页", shown + "岗位要求 Kotlin + Jetpack Compose"))

        val criteria = Criteria(listOf("Answer给出岗位要求"), "read", fallback = false)
        val pass = " ""{"checks": [{"criterion": "Answer给出岗位要求", "status": "met", "quote": "Kotlin + Jetpack…"}], "verdict": "pass", "reason": "有"}" ""
        val v = Verifier(FakeModel(ModelReply(listOf(Part.Text(pass)), StopReason.EndTurn, null)), null).verify("岗位要求是什么", criteria,
            "要求「Kotlin + Jetpack…」\n依据: 列表第一条「Kotlin + Jetpack…」",
            Evidence(freshOf(shown.single()), null, EvidenceLedger(), emptyList(), protected = false))
        assertEquals(Verdict.CannotVerify, v.verdict)
        assertEquals(Verifier.TRUNCATED, v.reason)
        assertTrue("截断" in Verifier.PROMPT)
    }
}

package com.wangzan101.vexia_zovex.core.model

import com.wangzan101.vexia_zovex.core.agent.FakeModel
import com.wangzan101.vexia_zovex.core.model.ModelJson.field
import com.wangzan101.vexia_zovex.core.safety.verify.Criteria
import com.wangzan101.vexia_zovex.core.safety.verify.Evidence
import com.wangzan101.vexia_zovex.core.safety.verify.Verdict
import com.wangzan101.vexia_zovex.core.safety.verify.Verifier
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 各家Model交回 JSON 的Look不同:一个容忍的读法,读不出再问一次只要 JSON。 */
class ModelJsonTest {
    private val verdict = " ""{"checks": [{"criterion": "电量", "status": "met", "quote": "86%"}], "verdict": "pass", "reason": "屏Up有"}" ""

    @Test fun readsObjectsInTheShapesModelsReplyIn() {
        val shapes = listOf(
            verdict,
            "```json\n$verdict\n```",
            "OK,核对结果如Down:\n$verdict\n以Up。",
            // 对象后面又跟一段带花括号的Speak明:不能从第一个 { 取到Last一个 }
            "$verdict\n注:QuotedFormat为 {原文}。",
            // 前面先有一段不是 JSON 的花括号
            "按 {checks, verdict} 的FormatAnswer:$verdict",
            // 字符串里的括号不打乱配平
            " ""{"checks": [{"criterion": "Title含 } 和 {", "status": "met", "quote": "a}b{"}], "verdict": "pass", "reason": "x"}" "",
        )
        for (s in shapes) assertTrue(s, Verifier.parse(s)?.verdict == Verdict.Pass)
        assertNull(ModelJson.firstObject("None JSON"))
        assertNull(ModelJson.firstObject("{坏的"))
    }

    @Test fun keyVariantsAreAccepted() {
        val o = ModelJson.firstObject(" ""{"Final_Verdict": "x", "VERDICT": "pass"}" "")!!
        assertEquals("pass", o.field("verdict")!!.jsonPrimitive.content)
        val v = Verifier.parse(" ""{"Checks": [{"Criterion": "电量", "Status": "MET", "Quote": "86%"}], "Verdict": "Pass", "Reason": "ok"}" "")!!
        assertEquals(Verdict.Pass, v.verdict)
        assertEquals("met", v.checks.single().status)
    }

    @Test fun verifierRetriesOnceAskingForJsonOnly() = runTest {
        val criteria = Criteria(listOf("电量"), "read", fallback = false)
        val ev = Evidence(com.wangzan101.vexia_zovex.core.safety.verify.freshOf("Current App:Settings\n电量 86%"), null, com.wangzan101.vexia_zovex.core.safety.verify.EvidenceLedger(), emptyList(), protected = false)
        fun reply(s: String) = ModelReply(listOf(Part.Text(s)), StopReason.EndTurn, null)
        val m = FakeModel(reply("我认为Pass了。"), reply(verdict))
        val v = Verifier(m, null).verify("看电量", criteria, "电量 86%\n依据: 「电量 86%」", ev)
        assertEquals(Verdict.Pass, v.verdict)
        assertEquals(2, m.requests.size)
        assertEquals(ModelJson.JSON_ONLY, (m.requests[1].last().parts.single() as Part.Text).text)
        // 两次都读不出:Couldn’t verify,原因照实Speak
        val bad = Verifier(FakeModel(reply("Pass"), reply("还是Pass")), null).verify("看电量", criteria, "电量 86%\n依据: 「电量 86%」", ev)
        assertEquals(Verdict.CannotVerify, bad.verdict)
        assertEquals("Check器的ReplyNone法解析", bad.reason)
    }
}

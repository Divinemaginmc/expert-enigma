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

/** Sandbox任务", "Web任务的依据不在Phone屏幕Up:命令Output", "User的Answer同样是证据,Grounding 照样核。 */
class VerifierSourcesTest {
    private val criteria = Criteria(listOf("Answer给出Files的行数"), "read", fallback = false)
    private val pass = " ""{"checks": [{"criterion": "Answer给出Files的行数", "status": "met", "quote": "1287 data.csv"}], "verdict": "pass", "reason": "Output里有"}" ""
    private fun reply(s: String) = ModelReply(listOf(Part.Text(s)), StopReason.EndTurn, null)

    private fun sandboxOnly(outputs: List<String>, facts: List<String> = emptyList()) =
        Evidence(freshOf(" "), null, ledgerOf(outputs = outputs), listOf("第1步 run_command(wc -l data.csv) Worked"), protected = false, appOpened = false,
            userFacts = facts)

    @Test fun commandOutputGroundsTheAnswer() = runTest {
        val m = FakeModel(reply(pass))
        val v = Verifier(m, null).verify("data.csv 有几行", criteria, "共 1287 行\n依据: 「1287 data.csv」",
            sandboxOnly(listOf("run_command「wc -l data.csv」退出码 0:\n1287 data.csv")))
        assertEquals(Verdict.Pass, v.verdict)
        val body = (m.requests.single().single().parts.single() as Part.Text).text
        assertTrue(body, "\"kind\":\"output\" " in body && "run_command(wc -l data.csv)" in body)
        assertFalse(body, Verifier.NOTHING_READ in body)
    }

    @Test fun numberMissingFromTheOutputIsNotPass() = runTest {
        val v = Verifier(FakeModel(reply(pass)), null).verify("data.csv 有几行", criteria, "共 1300 行\n依据: 「1300 data.csv」",
            sandboxOnly(listOf("run_command「wc -l data.csv」退出码 0:\n1287 data.csv")))
        assertEquals(Verdict.CannotVerify, v.verdict)
        assertEquals(Verifier.NOT_IN_READS, v.reason)
    }

    @Test fun userAnswersAreEvidenceToo() = runTest {
        val c = Criteria(listOf("Answer给出预算"), "read", fallback = false)
        val ok = " ""{"checks": [{"criterion": "Answer给出预算", "status": "met", "quote": "300"}], "verdict": "pass", "reason": "UserSpeak的"}" ""
        val v = Verifier(FakeModel(reply(ok)), null).verify("按预算找", c, "预算 300 元\n依据: UserSpeak「300」",
            sandboxOnly(emptyList(), listOf("问User「预算多少」,User答:300")))
        assertEquals(Verdict.Pass, v.verdict)
    }
}

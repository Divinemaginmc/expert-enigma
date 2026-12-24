package com.wangzan101.vexia_zovex.core.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvalReportTest {
    private val secret = "这是Answer全文里独有的一句话"

    private fun pair(id: String, outcome: String, passed: Boolean, steps: Int, wallMs: Long, falseSuccess: Boolean = false, cls: FailureClass? = null, marker: String? = null) =
        TaskScore(id, passed, falseSuccess, outcome == "unverified", if (passed) emptyList() else listOf("0:answer_contains"), cls, marker) to
            Observed(outcome, secret, listOf("屏幕Text"), null, emptyMap(), emptyMap(), steps, wallMs, 1_000_000, 200_000, 400_000, null)

    private val scores = listOf(
        pair("a-ok", "succeeded", true, 4, 10_000),
        pair("b-false", "succeeded", false, 6, 20_000, falseSuccess = true, cls = FailureClass.false_success),
        pair("c-unv", "unverified", false, 8, 30_000, cls = FailureClass.unknown),
        pair("d-write", "succeeded", true, 10, 40_000, marker = "Vexia Zovex评测-r1"),
    )

    @Test fun containsMetricsAndNoAnswers() {
        val md = EvalReport.markdown("r1", "deepseek-flash", scores, listOf("e-xhs" to "Not installed com.xingin.xhs"), null)
        assertFalse(secret in md)
        assertFalse("屏幕Text" in md)
        listOf("r1", "deepseek-flash", "Success rate", "2/4", "假OK率", "1/3", "1/4", "未核实OK", "Steps", "耗时", "token",
            "false_success", "a-ok", "b-false", "e-xhs", "Not installed com.xingin.xhs", "Vexia Zovex评测-r1").forEach {
            assertTrue(it, it in md)
        }
        assertTrue(md, "| Input token | 4000000 |" in md)
    }

    /** 跑完没清掉的TestData(例如没删掉的Mini apps)和Mark列在同一节;都None才写「None」。 */
    @Test fun leftoversListedWithMarkers() {
        val md = EvalReport.markdown("r1", "m", scores, emptyList(), null, leftovers = listOf("ledger-create" to "Mini apps「记账 r1」(app-1)没删掉:boom"))
        val section = md.substringAfter("## 留Down的TestDataMark(需人工Clear)")
        assertTrue(section, "- d-write:Vexia Zovex评测-r1" in section)
        assertTrue(section, "- ledger-create:Mini apps「记账 r1」(app-1)没删掉:boom" in section)
        val clean = EvalReport.markdown("r1", "m", scores.take(1), emptyList(), null, leftovers = listOf("x" to "y"))
        assertFalse(clean.substringAfter("## 留Down的TestDataMark(需人工Clear)").contains("None。"))
    }

    @Test fun perTaskVerdictShown() {
        val (s, o) = pair("v-ok", "succeeded", true, 4, 10_000)
        val (s2, o2) = pair("v-unv", "unverified", false, 4, 10_000)
        val md = EvalReport.markdown("r1", "m", listOf(s to o.copy(verdict = "pass"), s2 to o2.copy(verdict = "cannot_verify")), emptyList(), null)
        assertTrue(md, "Check" in md)
        assertTrue(md, md.lines().any { it.startsWith("| v-ok |") && "pass" in it })
        assertTrue(md, md.lines().any { it.startsWith("| v-unv |") && "cannot_verify" in it })
    }

    @Test fun perTaskTokensAndCacheRatio() {
        val (s, o) = pair("t-a", "succeeded", true, 4, 10_000)
        val (s2, o2) = pair("t-b", "succeeded", true, 4, 10_000)
        val md = EvalReport.markdown("r1", "m", listOf(s to o, s2 to o2.copy(inputTokens = 1000, cachedTokens = 900, outputTokens = 7)), emptyList(), null)
        assertTrue(md, md.lines().any { it.startsWith("| t-a |") && it.endsWith("| 1000000 | 40.0% | 200000 |") })
        assertTrue(md, md.lines().any { it.startsWith("| t-b |") && it.endsWith("| 1000 | 90.0% | 7 |") })
        // 汇总:按 token 加权的命Medium率,以及每题命Medium率的Medium位数
        assertTrue(md, "| Cache hits率(cached/input) | 40.0% |" in md)
        assertTrue(md, "| 每题Cache hits率Medium位数 | 65% |" in md)
    }

    @Test fun costOnlyWithPrices() {
        val none = EvalReport.markdown("r1", "m", scores, emptyList(), null)
        assertFalse("花费" in none)
        val priced = EvalReport.markdown("r1", "m", scores, emptyList(), Prices(inputPerM = 1.0, outputPerM = 2.0, cachedPerM = 0.5))
        // 每题: 未缓存Input 0.6M×1 + 缓存 0.4M×0.5 + Output 0.2M×2 = 1.2;四题 4.8
        assertTrue("花费" in priced)
        assertTrue(priced, "4.8" in priced)
    }

    @Test fun medianAndP90() {
        assertEquals(5.0, EvalReport.median(listOf(9.0, 1.0, 5.0)), 0.0)
        assertEquals(2.5, EvalReport.median(listOf(4.0, 1.0, 2.0, 3.0)), 0.0)
        assertEquals(9.0, EvalReport.p90((1..10).map { it.toDouble() }), 0.0)
        assertEquals(7.0, EvalReport.p90(listOf(7.0)), 0.0)
        assertEquals(10.0, EvalReport.p90((1..11).map { it.toDouble() }.reversed()), 0.0)
        val md = EvalReport.markdown("r1", "m", scores, emptyList(), null)
        assertTrue(md, "| StepsMedium位数 | 7 |" in md && "| Steps P90 | 10 |" in md && "| 耗时Medium位数(秒) | 25 |" in md)
    }

    @Test fun totalWallClockShownWhenGiven() {
        val s = Scoring.score(
            EvalTask(id = "t", goal = "g", apps = emptyList(), category = EvalCategory.Read, expect = Expect.Succeeded, checks = emptyList()),
            Observed("succeeded", " ", emptyList(), null, emptyMap(), emptyMap(), 1, 60_000, 0, 0, 0, null),
        )
        val o = Observed("succeeded", " ", emptyList(), null, emptyMap(), emptyMap(), 1, 60_000, 0, 0, 0, null)
        assertFalse("总墙钟Time" in EvalReport.markdown("r", "m", listOf(s to o), emptyList(), null))
        val md = EvalReport.markdown("r", "m", listOf(s to o), emptyList(), null, totalWallMs = 90_500, parallel = 2)
        assertTrue(md, "| 总墙钟Time(秒) | 90.5 |" in md)
        assertTrue(md, "并行 2" in md)
    }
}

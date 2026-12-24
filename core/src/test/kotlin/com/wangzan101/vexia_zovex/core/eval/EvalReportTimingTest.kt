package com.wangzan101.vexia_zovex.core.eval

import org.junit.Assert.assertTrue
import org.junit.Test

class EvalReportTimingTest {
    private fun pair(id: String, calls: Int, input: Long, cached: Long, modelMs: Long, toolMs: Long) =
        TaskScore(id, true, false, false, emptyList(), null) to
            Observed("succeeded", " ", emptyList(), null, emptyMap(), emptyMap(), calls, 10_000, input, 10, cached, null,
                modelCalls = calls, modelMs = modelMs, toolMs = toolMs)

    @Test fun reportsCallMedianAndCacheRatio() {
        val scores = listOf(
            pair("a", 4, 400, 100, 5_000, 2_000),
            pair("b", 6, 300, 50, 5_000, 2_000),
            pair("c", 10, 300, 100, 5_000, 1_000),
        )
        val md = EvalReport.markdown("r1", "m", scores, emptyList(), null, flags = "inlineScreen,replay")
        assertTrue(md, "| Model calls次数Medium位数 | 6 |" in md)
        assertTrue(md, "| Model calls次数 P90 | 10 |" in md)
        assertTrue(md, "| Cache hits率(cached/input) | 25.0% |" in md)
        // 总耗时 30 秒:Model 15 秒", "Tools 5 秒
        assertTrue(md, "| ModelWait占比 | 50.0% |" in md)
        assertTrue(md, "| Tools执行占比 | 16.7% |" in md)
        assertTrue(md, "| 回放命Medium | 0 |" in md)
        assertTrue(md, "| 回放Hand back | 0 |" in md)
        assertTrue(md, "inlineScreen,replay" in md)
    }

    // 占比加起来是 100%:Model", "Tools之外的是「Other/等User」;没量到节奏停留时写「(暂NoneData)」
    @Test fun sharesSumToHundredWithOtherRow() {
        val scores = listOf(pair("a", 4, 400, 100, 5_000, 2_000), pair("b", 6, 300, 50, 5_000, 2_000), pair("c", 10, 300, 100, 5_000, 1_000))
        val md = EvalReport.markdown("r1", "m", scores, emptyList(), null)
        assertTrue(md, "| Other/等User占比 | 33.3% |" in md)
        assertTrue(md, "| 其Medium节奏停留占比 | (暂NoneData) |" in md)
    }

    // 回放评测:变体的回放命Medium", "Hand back与Hand back后办成;原题单列,不进指标
    @Test fun replayRatesAndOriginalsSection() {
        fun v(id: String, passed: Boolean, hits: Int, backs: Int) = TaskScore(id, passed, false, false, emptyList(), null) to
            Observed("succeeded", " ", emptyList(), null, emptyMap(), emptyMap(), 2, 10_000, 0, 0, 0, null, replayHits = hits, replayHandBacks = backs)
        val scores = listOf(v("a~v1", true, 1, 0), v("a~v2", true, 0, 1), v("b~v1", false, 0, 1), v("b~v2", true, 0, 0))
        val md = EvalReport.markdown("r", "m", scores, emptyList(), null, originals = listOf(pair("a", 4, 1, 0, 1, 1)))
        assertTrue(md, "| 回放命Medium率(走完路线的题) | 1/4(25.0%) |" in md)
        assertTrue(md, "| 回放Hand back率(Medium途Hand backModel的题) | 2/4(50.0%) |" in md)
        assertTrue(md, "| Hand back后Success rate | 1/2(50.0%) |" in md)
        assertTrue(md, "## 原题(Remember路线用,不计入Up面的指标)" in md)
        assertTrue(md, "实跑 4 题" in md)
    }
}

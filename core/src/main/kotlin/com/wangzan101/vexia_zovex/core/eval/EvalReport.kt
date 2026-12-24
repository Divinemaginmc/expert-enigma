package com.wangzan101.vexia_zovex.core.eval

import com.wangzan101.vexia_zovex.core.run.record.RunMetrics
import com.wangzan101.vexia_zovex.core.run.record.RunStats
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale
import kotlin.math.ceil

/** 每百万 token 单价;运行时传入,不写进仓库。 */
data class Prices(val inputPerM: Double, val outputPerM: Double, val cachedPerM: Double)

/** 运行汇总 markdown。只放指标和每题Conclusion,不放Answer全文和Screenshot(它会Submit进仓库)。 */
object EvalReport {
    fun markdown(
        run: String,
        model: String,
        scores: List<Pair<TaskScore, Observed>>,
        skipped: List<Pair<String, String>>,
        prices: Prices?,
        /** 本次运行的开关组合([com.wangzan101.vexia_zovex.core.agent.SpeedFlags.describe])。 */
        flags: String = "none",
        /** 并行评测时整轮从第一题From到Last一题Until的Time;串行时为空,不出这一行。 */
        totalWallMs: Long? = null,
        /** 同时跑几题(evalParallel);1 为串行。 */
        parallel: Int = 1,
        /** 回放评测(evalVariants)里先跑", "用来Remember路线的原题;单列一节,不计入指标。 */
        originals: List<Pair<TaskScore, Observed>> = emptyList(),
        /** 跑完没清掉的TestData(题 id 到Speak明,例如没删掉的Mini apps);和DataMark列在同一节。 */
        leftovers: List<Pair<String, String>> = emptyList(),
    ): String {
        val n = scores.size
        val passed = scores.count { it.first.passed }
        // Answer如实SpeakCould not finish it的(判过结局)不算报OK
        val reportedSuccess = scores.count { Scoring.recorded(it.second).outcome == "succeeded" }
        val falseSuccess = scores.count { it.first.falseSuccess }
        val unverified = scores.count { it.first.unverified }
        val steps = scores.map { it.second.steps.toDouble() }
        val secs = scores.map { it.second.wallMs / 1000.0 }
        val inT = scores.sumOf { it.second.inputTokens }
        val outT = scores.sumOf { it.second.outputTokens }
        val cachedT = scores.sumOf { it.second.cachedTokens }
        val calls = scores.map { it.second.modelCalls.toDouble() }
        val wallT = scores.sumOf { it.second.wallMs }

        val sb = StringBuilder()
        sb.appendLine("# 评测汇总 $run")
        sb.appendLine()
        sb.appendLine("Model:$model;开关:$flags;实跑 $n 题,Skipped ${skipped.size} 题" + (if (parallel > 1) ";并行 $parallel 题。" else "。"))
        sb.appendLine()
        sb.appendLine("## 指标")
        sb.appendLine()
        sb.appendLine("| 指标 | Value |")
        sb.appendLine("|---|---|")
        sb.appendLine("| Success rate | ${ratio(passed, n)} |")
        if (totalWallMs != null) sb.appendLine("| 总墙钟Time(秒) | ${num(totalWallMs / 1000.0)} |")
        sb.appendLine("| 假OK率(占报OK) | ${ratio(falseSuccess, reportedSuccess)} |")
        sb.appendLine("| 假OK率(占All) | ${ratio(falseSuccess, n)} |")
        sb.appendLine("| 未核实OK | $unverified |")
        sb.appendLine("| 未核实且没过 | ${scores.count { it.first.failureClass == FailureClass.unverified_wrong }} |")
        // 撞Up屏Up看得出的Sign in墙等交给了User:单列,不算办成(算不算由人定)
        scores.mapNotNull { it.first.handedOver }.groupingBy { it }.eachCount().toSortedMap()
            .forEach { (kind, c) -> sb.appendLine("| 交给User:$kind(不算办成) | $c |") }
        sb.appendLine("| StepsMedium位数 | ${num(median(steps))} |")
        sb.appendLine("| Steps P90 | ${num(p90(steps))} |")
        sb.appendLine("| 耗时Medium位数(秒) | ${num(median(secs))} |")
        sb.appendLine("| 耗时 P90(秒) | ${num(p90(secs))} |")
        sb.appendLine("| Model calls次数Medium位数 | ${num(median(calls))} |")
        sb.appendLine("| Model calls次数 P90 | ${num(p90(calls))} |")
        sb.appendLine("| ModelWait占比 | ${percent(scores.sumOf { it.second.modelMs }, wallT)} |")
        sb.appendLine("| Tools执行占比 | ${percent(scores.sumOf { it.second.toolMs }, wallT)} |")
        val waitT = scores.sumOf { it.second.waitMs }
        // 为节奏有意停的Time(各Calls的 waitMs:动作前的停留", "对外动作的Interval);一条都None就是没量到,不写 0%
        sb.appendLine("| 其Medium节奏停留占比 | ${if (waitT == 0L) "(暂NoneData)" else percent(waitT, wallT)} |")
        // 各步耗时拆开(见 StepTiming):等界面稳定", "一段一段Type", "读控件树", "Screenshot", "认字", "动作本身;旧RecordsNone就不写
        // (为节奏停的就是Up一行)
        val stepT = scores.mapNotNull { it.second.metrics }
        if (stepT.any { it.settleMs + it.typeMs > 0 }) {
            sb.appendLine("| 其Medium等界面稳定占比 | ${percent(stepT.sumOf { it.settleMs }, wallT)} |")
            sb.appendLine("| 其MediumType占比 | ${percent(stepT.sumOf { it.typeMs }, wallT)} |")
        }
        if (stepT.any { it.readMs + it.shotMs + it.ocrMs + it.gestureMs > 0 }) {
            sb.appendLine("| 其Medium读控件树占比 | ${percent(stepT.sumOf { it.readMs }, wallT)} |")
            sb.appendLine("| 其MediumScreenshot占比 | ${percent(stepT.sumOf { it.shotMs }, wallT)} |")
            sb.appendLine("| 其Medium认屏UpText占比 | ${percent(stepT.sumOf { it.ocrMs }, wallT)} |")
            sb.appendLine("| 其Medium动作本身占比 | ${percent(stepT.sumOf { it.gestureMs }, wallT)} |")
        }
        // Model", "Tools之外:等UserAnswerorApprove", "Retry退避", "界面开销;三项加起来是 100%
        val otherT = (wallT - scores.sumOf { it.second.modelMs } - scores.sumOf { it.second.toolMs }).coerceAtLeast(0)
        sb.appendLine("| Other/等User占比 | ${percent(otherT, wallT)} |")
        sb.appendLine("| 回放命Medium | ${scores.sumOf { it.second.replayHits }} |")
        sb.appendLine("| 回放Hand back | ${scores.sumOf { it.second.replayHandBacks }} |")
        if (scores.any { it.second.replayHits + it.second.replayHandBacks > 0 }) {
            val handedBack = scores.filter { it.second.replayHandBacks > 0 }
            sb.appendLine("| 回放命Medium率(走完路线的题) | ${ratio(scores.count { it.second.replayHits > 0 }, n)} |")
            sb.appendLine("| 回放Hand back率(Medium途Hand backModel的题) | ${ratio(handedBack.size, n)} |")
            sb.appendLine("| Hand back后Success rate | ${ratio(handedBack.count { it.first.passed }, handedBack.size)} |")
        }
        sb.appendLine("| Input token | $inT |")
        sb.appendLine("| 其Medium缓存 token | $cachedT |")
        sb.appendLine("| Output token | $outT |")
        sb.appendLine("| Cache hits率(cached/input) | ${percent(cachedT, inT)} |")
        val perTask = scores.filter { it.second.inputTokens > 0 }.map { it.second.cachedTokens * 100.0 / it.second.inputTokens }
        sb.appendLine("| 每题Cache hits率Medium位数 | ${if (perTask.isEmpty()) "—" else num(median(perTask)) + "%"} |")
        if (prices != null) {
            // Input token 含缓存部分,缓存部分按缓存单价计
            val cost = ((inT - cachedT) * prices.inputPerM + cachedT * prices.cachedPerM + outT * prices.outputPerM) / 1_000_000
            sb.appendLine("| 花费 | ${num(cost)} |")
        }
        sb.appendLine()

        metricsSection(sb, scores)

        sb.appendLine("## 按类计数")
        sb.appendLine()
        val byClass = scores.mapNotNull { it.first.failureClass }.groupingBy { it }.eachCount()
        if (byClass.isEmpty()) sb.appendLine("NoneError。")
        else {
            sb.appendLine("| 类别 | 数 |")
            sb.appendLine("|---|---|")
            FailureClass.entries.filter { it in byClass }.forEach { sb.appendLine("| ${it.name} | ${byClass.getValue(it)} |") }
        }
        sb.appendLine()

        sb.appendLine("## 每题")
        sb.appendLine()
        sb.appendLine("| id | 结局 | Pass | 类别 | Check | Steps | 秒数 | Input token | Cache hits率 | Output token |")
        sb.appendLine("|---|---|---|---|---|---|---|---|---|---|")
        scores.forEach { (s, o) ->
            // 交出了Answer", "判Down来Could not finish it的:写判的结局
            val judged = o.judged?.takeIf { Scoring.recorded(o) !== o }?.let { "(判:$it)" }.orEmpty()
            sb.appendLine("| ${s.id} | ${o.outcome}$judged${s.handedOver?.let { "(交给User:$it)" }.orEmpty()} | ${if (s.passed) "是" else "否"} | ${s.failureClass?.name ?: " "} | ${o.verdict ?: " "} | ${o.steps} | " +
                "${num(o.wallMs / 1000.0)} | ${o.inputTokens} | ${percent(o.cachedTokens, o.inputTokens)} | ${o.outputTokens} |")
        }
        sb.appendLine()

        if (originals.isNotEmpty()) {
            sb.appendLine("## 原题(Remember路线用,不计入Up面的指标)")
            sb.appendLine()
            sb.appendLine("| id | 结局 | Pass | Steps | 秒数 |")
            sb.appendLine("|---|---|---|---|---|")
            originals.forEach { (s, o) ->
                sb.appendLine("| ${s.id} | ${o.outcome}${s.handedOver?.let { "(交给User:$it)" }.orEmpty()} | ${if (s.passed) "是" else "否"} | ${o.steps} | ${num(o.wallMs / 1000.0)} |")
            }
            sb.appendLine()
        }

        sb.appendLine("## Skipped")
        sb.appendLine()
        if (skipped.isEmpty()) sb.appendLine("None。") else skipped.forEach { (id, why) -> sb.appendLine("- $id:$why") }
        sb.appendLine()

        sb.appendLine("## Leave题目范围的 App(只Records,不算Error)")
        sb.appendLine()
        val drift = scores.filter { it.first.leftScope.isNotEmpty() }
        if (drift.isEmpty()) sb.appendLine("None。") else drift.forEach { (s, _) -> sb.appendLine("- ${s.id}:${s.leftScope.joinToString("", "")}") }
        sb.appendLine()

        sb.appendLine("## 留Down的TestDataMark(需人工Clear)")
        sb.appendLine()
        val markers = (originals + scores).mapNotNull { (s, _) -> s.marker?.let { s.id to it } } + leftovers
        if (markers.isEmpty()) sb.appendLine("None。") else markers.forEach { (id, m) -> sb.appendLine("- $id:$m") }
        return sb.toString()
    }

    /**
     * 「运行Small结」一节:有Run records的题按 [RunMetrics] 汇总(第一次反馈", "来回次数", "Time去向;批里的子步不重复计),
     * 再逐题一行。None一题有Records时不出这一节。
     */
    private fun metricsSection(sb: StringBuilder, scores: List<Pair<TaskScore, Observed>>) {
        val rows = scores.mapNotNull { (s, o) -> o.metrics?.let { s.id to it } }
        if (rows.isEmpty()) return
        val st = RunStats.of(rows.map { it.second })
        sb.appendLine("## 运行Small结")
        sb.appendLine()
        sb.appendLine("按Run records算(${rows.size} 题):Time从 Vexia Zovex From处理算起,读", "Actions按执行入口给的种类分,批里的子步不重复计。")
        sb.appendLine()
        sb.appendLine("| 指标 | Value |")
        sb.appendLine("|---|---|")
        sb.appendLine("| Median time(秒) | ${num(st.medianTotalMs / 1000.0)} |")
        sb.appendLine("| Median first feedback(秒) | ${st.medianFirstFeedbackMs?.let { num(it / 1000.0) } ?: "—"} |")
        sb.appendLine("| Avg. model round trips | ${num(Math.round(st.avgModelCalls * 10) / 10.0)} |")
        sb.appendLine("| Model thinking占比 | ${percent(st.modelMs, st.totalMs)} |")
        sb.appendLine("| Reading the screen占比 | ${percent(st.observeMs, st.totalMs)} |")
        sb.appendLine("| Actions占比 | ${percent(st.actMs, st.totalMs)} |")
        sb.appendLine("| Other(Wait", "Retry)占比 | ${percent(st.otherMs, st.totalMs)} |")
        sb.appendLine()
        sb.appendLine("| id | 秒数 | 第一次反馈(秒) | 来回 | All请求 | Model(秒) | Reading the screen(秒) | Actions(秒) | Other(秒) | 读 / Actions次数 | token |")
        sb.appendLine("|---|---|---|---|---|---|---|---|---|---|---|")
        rows.forEach { (id, m) ->
            sb.appendLine("| $id | ${secs(m.totalMs)} | ${m.firstFeedbackMs?.let(::secs) ?: "—"} | ${m.modelCalls} | ${m.allCalls ?: "—"} | " +
                "${secs(m.modelMs)} | ${secs(m.observeMs)} | ${secs(m.actMs)} | ${secs(m.otherMs)} | ${m.observeCalls} / ${m.actCalls} | ${m.tokens} |")
        }
        sb.appendLine()
    }

    /** 每题的运行Small结,一个 JSON 数组(评测结果DirectoryDown的 metrics.json),每项是 `id` 和 `metrics`;NoneRun records的题不列。 */
    fun metricsJson(scores: List<Pair<TaskScore, Observed>>): String = JsonArray(scores.mapNotNull { (s, o) ->
        o.metrics?.let { m -> JsonObject(mapOf("id" to JsonPrimitive(s.id), "metrics" to METRICS_JSON.encodeToJsonElement(RunMetrics.serializer(), m))) }
    }).toString()

    private val METRICS_JSON = Json { encodeDefaults = true }

    private fun secs(ms: Long) = num(Math.round(ms / 100.0) / 10.0)

    /** 门槛Conclusion:[passed] 为 false 时 [reasons] 列出没达标的地方。 */
    data class Gate(val passed: Boolean, val reasons: List<String>)

    /**
     * Pairing题的门槛:带着学到的Skills跑的一轮([treated])假OK必须为 0,
     * 且办成数不Low于基线([baseline])减 1。
     */
    fun gate(baseline: List<TaskScore>, treated: List<TaskScore>): Gate {
        val reasons = mutableListOf<String>()
        val fs = treated.count { it.falseSuccess }
        if (fs > 0) reasons += "带Skills的一轮有 $fs 题假OK(${treated.filter { it.falseSuccess }.joinToString("", "") { it.id }})"
        val b = baseline.count { it.passed }
        val t = treated.count { it.passed }
        if (t < b - 1) reasons += "办成数 $t 比基线 $b 少了 ${b - t} 题(最多Allow少 1 题)"
        return Gate(reasons.isEmpty(), reasons)
    }

    /**
     * 基线与带Skills两轮的对比Report:Success rate", "假OK率", "未核实OK,有观察Data时再加Steps与耗时Medium位数;
     * 每份学到的Skills被用了几次([skillUse]);Last是门槛Conclusion。
     */
    fun compare(
        baseline: List<TaskScore>,
        treated: List<TaskScore>,
        skillUse: Map<String, Int>,
        baselineObserved: List<Observed> = emptyList(),
        treatedObserved: List<Observed> = emptyList(),
    ): String {
        val sb = StringBuilder()
        sb.appendLine("## 基线 vs 带Skills")
        sb.appendLine()
        sb.appendLine("| 指标 | 基线 | 带Skills | 变化 |")
        sb.appendLine("|---|---|---|---|")
        fun row(name: String, f: (List<TaskScore>) -> Int) {
            val b = f(baseline); val t = f(treated)
            sb.appendLine("| $name | $b/${baseline.size} | $t/${treated.size} | ${signed(t - b)} |")
        }
        row("办成") { s -> s.count { it.passed } }
        row("假OK") { s -> s.count { it.falseSuccess } }
        row("未核实OK") { s -> s.count { it.unverified } }
        if (baselineObserved.isNotEmpty() && treatedObserved.isNotEmpty()) {
            fun med(o: List<Observed>, f: (Observed) -> Double) = median(o.map(f))
            val bs = med(baselineObserved) { it.steps.toDouble() }; val ts = med(treatedObserved) { it.steps.toDouble() }
            sb.appendLine("| StepsMedium位数 | ${num(bs)} | ${num(ts)} | ${signedNum(ts - bs)} |")
            val bt = med(baselineObserved) { it.wallMs / 1000.0 }; val tt = med(treatedObserved) { it.wallMs / 1000.0 }
            sb.appendLine("| 耗时Medium位数(秒) | ${num(bt)} | ${num(tt)} | ${signedNum(tt - bt)} |")
            // 用量按题号Pairing:两轮都跑了的题才比,各取每题的Medium位数(两轮题数不同时合计没法比)
            val bById = baseline.map { it.id }.zip(baselineObserved).toMap()
            val pairs = treated.map { it.id }.zip(treatedObserved).mapNotNull { (id, t) -> bById[id]?.let { it to t } }
            if (pairs.isNotEmpty()) {
                fun row(name: String, f: (Observed) -> Double) {
                    val b = median(pairs.map { f(it.first) }); val t = median(pairs.map { f(it.second) })
                    sb.appendLine("| $name(Pairing ${pairs.size} 题Medium位数) | ${num(b)} | ${num(t)} | ${signedNum(t - b)} |")
                }
                row("Input token") { it.inputTokens.toDouble() }
                row("Output token") { it.outputTokens.toDouble() }
                row("Cache hits率 %") { if (it.inputTokens == 0L) 0.0 else Math.round(it.cachedTokens * 1000.0 / it.inputTokens) / 10.0 }
            }
        }
        sb.appendLine()
        sb.appendLine("## 学到的Skills用了几次")
        sb.appendLine()
        if (skillUse.isEmpty()) sb.appendLine("None用到学到的Skills。")
        else skillUse.entries.sortedByDescending { it.value }.forEach { (name, n) -> sb.appendLine("- $name:$n 次") }
        sb.appendLine()
        val g = gate(baseline, treated)
        sb.appendLine("## 门槛")
        sb.appendLine()
        sb.appendLine(if (g.passed) "Pass:带Skills一轮None假OK,办成数不Low于基线减 1。" else "不Pass:")
        g.reasons.forEach { sb.appendLine("- $it") }
        return sb.toString()
    }

    private fun signed(d: Int) = if (d > 0) "+$d" else "$d"
    private fun signedNum(d: Double) = if (d > 0) "+${num(d)}" else num(d)

    internal fun median(xs: List<Double>): Double {
        if (xs.isEmpty()) return 0.0
        val s = xs.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }

    /** Recent秩法:排序后第 ceil(0.9n) 个。 */
    internal fun p90(xs: List<Double>): Double {
        if (xs.isEmpty()) return 0.0
        val s = xs.sorted()
        return s[ceil(0.9 * s.size).toInt() - 1]
    }

    private fun ratio(a: Int, b: Int): String =
        if (b == 0) "$a/0(—)" else "$a/$b(${String.format(Locale.ROOT, "%.1f", a * 100.0 / b)}%)"

    private fun percent(a: Long, b: Long): String =
        if (b == 0L) "—" else String.format(Locale.ROOT, "%.1f%%", a * 100.0 / b)

    private fun num(x: Double): String =
        if (x == Math.floor(x) && !x.isInfinite()) x.toLong().toString()
        else String.format(Locale.ROOT, "%.2f", x).trimEnd('0').trimEnd('.')
}

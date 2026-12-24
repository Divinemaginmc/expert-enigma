package com.wangzan101.vexia_zovex.core.run.record

import com.wangzan101.vexia_zovex.core.model.usage.TaskCost
import kotlinx.serialization.Serializable

/**
 * 一次运行的Small结,All由Run records里的事件算出(纯函数,见 [of]),落盘后不随事件Clear而丢(见 [RunMetricsStore])。
 * Time都从 [RunEvent.TaskStarted] 算起:之前的准备(载入知识", "连Phone)不计。
 *
 * - [totalMs]:From到 [RunEvent.TaskEnded];没Until的([ended] 为 false)到Last一个事件。
 * - [firstFeedbackMs]:From到User第一次看到这次运行的实际进展——最早一条真执行了的ModelReply到手([RunEvent.ModelReply.repliedAtMs],
 *   旧Records用它的 [RunEvent.atMs]):这时界面Show它的Progress notes", "要做的事orAnswer;or最早一条活动(回放不经Model时,第一步做完)。
 *   Change派掉的Light modelReply不算(User看不到);Answer逐段Show时第一段字会Earlier,没Records,不算。两样都None为 null。
 * - [modelCalls]:ModelReply事件数,即主循环的请求次数(含Change派掉的Light modelReply,[lightCalls] 是其MediumLight model的);
 *   [callsWithoutUsage] 是其MediumProvidersNo usage reported的。token 是这些Reply的用量之和([inputTokens] 含 [cachedTokens])。
 * - [allCalls] 等:运行期间经计量的All外层逻辑Calls([RunEvent.ModelCalls],含旁路Calls和外层Retry);
 *   [allHttpCalls] 是实际 HTTP 请求数(另含适配器内部Resend),旧RecordsNone这项时为 null。
 * - [modelMs]:各次Reply的请求耗时之和(Last一次请求Send到收完);之前Error的请求和退避另记在 [retryWaitMs]。
 * - [observeMs] / [actMs]:顶层Tool calling(Model直接调的", "回放的)的执行耗时,按执行入口给活动定的种类分:风险为Read only的是读
 *   (Reading the screen", "Read web page", "列元素", "Screenshot", "查资料……),其余是Actions(点", "Input", "滑", "Open app……)。一批动作", "页面Script的外层Calls里,
 *   子步Medium的读计入读", "其余计入Actions,不重复计;None活动的控制类Calls(Wait", "问User", "请确认", "交给User", "Speak做不成)不算读也不算Actions。
 *   [uiWaitMs] 是各次Calls为节奏有意停的Time(ToolResult.waitMs,一批动作记在外层;Name沿用旧的),不算Actions;
 *   等界面稳定的Time看 [settleMs]。
 * - [settleMs] / [typeMs] / [paceMs] / [readMs] / [shotMs] / [ocrMs] / [gestureMs]:各步(含子步,各记各的不重复)里等界面稳定or变化", "
 *   一段一段Type", "为节奏有意停", "读控件树", "Screenshot给Model", "认屏UpText", "动作本身的Time之和(见 [StepTiming]);都含在读", "Actions的耗时里,
 *   互不重叠,用来看慢在哪。旧RecordsNone这几项为 0。
 * - [otherMs]:总时长减Model", "读", "Actions,剩Down的是等User", "Retry退避", "控制类Calls", "Check与Other开销。
 * - [steps]:主循环走到第几轮(真执行了的Reply里最Large的步号);[observeCalls] / [actCalls] 是读", "Actions各做了几次(含子步)。
 * - [outcome]:[RunEvent.TaskEnded.outcome],没Until为 unfinished;[failKind] 是Error的类别;[judged] 是交出Answer后另判的结局。
 */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class RunMetrics(
    val runId: String = " ",
    val goal: String = " ",
    val startedAtMs: Long = 0,
    val totalMs: Long = 0,
    val ended: Boolean = false,
    val firstFeedbackMs: Long? = null,
    val modelCalls: Int = 0,
    val lightCalls: Int = 0,
    val callsWithoutUsage: Int = 0,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val cachedTokens: Long = 0,
    val allCalls: Int? = null,
    val allHttpCalls: Int? = null,
    val allInputTokens: Long? = null,
    val allOutputTokens: Long? = null,
    val modelMs: Long = 0,
    val retryWaitMs: Long = 0,
    val observeMs: Long = 0,
    val actMs: Long = 0,
    val uiWaitMs: Long = 0,
    val settleMs: Long = 0,
    val typeMs: Long = 0,
    val paceMs: Long = 0,
    val readMs: Long = 0,
    val shotMs: Long = 0,
    val ocrMs: Long = 0,
    val gestureMs: Long = 0,
    val observeCalls: Int = 0,
    val actCalls: Int = 0,
    val steps: Int = 0,
    val outcome: String = UNFINISHED,
    val failKind: String? = null,
    val judged: String? = null,
    @kotlinx.serialization.json.JsonNames("deepSeekCost") val cost: TaskCost? = null,
) {
    val otherMs: Long get() = (totalMs - modelMs - observeMs - actMs).coerceAtLeast(0)

    /** Input加Output(Cache hits含在Input里)。 */
    val tokens: Long get() = inputTokens + outputTokens

    /** Done:报了OK(含Couldn’t verify的),交出Answer后也没判成只办了一部分or办不到。 */
    val succeeded: Boolean get() = outcome in SUCCESS && judged !in NOT_DONE

    /**
     * 按事件顺序累计;[build] 随时可调。Run records的写线程用它边写边算,不必在收尾时重读整份Records。
     * 只留每个Tools结果的几项数字,不留原文。
     */
    class Builder(private val runId: String = " ") {
        private class Tool(val step: Int, val source: String, val callId: String?, val durationMs: Long, val waitMs: Long)

        private var goal = " "
        private var started: Long? = null
        private var last = 0L
        private var ended: RunEvent.TaskEnded? = null
        private var firstFeedback: Long? = null
        private var calls = 0
        private var light = 0
        private var noUsage = 0
        private var input = 0L
        private var output = 0L
        private var cached = 0L
        private var all: RunEvent.ModelCalls? = null
        private var modelMs = 0L
        private var retryMs = 0L
        private var steps = 0
        private var judged: String? = null
        private val tools = mutableListOf<Tool>()
        private var parts = StepTiming()
        /** (Source, 步, Calls id) → 活动种类(observe / act)。 */
        private val kinds = HashMap<Triple<String, Int, String?>, String>()

        fun add(e: RunEvent) {
            last = maxOf(last, e.atMs)
            when (e) {
                is RunEvent.TaskStarted -> if (started == null) { started = e.atMs; goal = e.goal.take(GOAL_MAX) }
                is RunEvent.ModelReply -> {
                    calls++
                    if (e.role == ROLE_LIGHT || !e.acted) light++
                    if (e.inputTokens == null && e.outputTokens == null) noUsage++
                    input += e.inputTokens ?: 0
                    output += e.outputTokens ?: 0
                    cached += e.cachedTokens ?: 0
                    modelMs += e.latencyMs.coerceAtLeast(0)
                    retryMs += e.retryWaitMs.coerceAtLeast(0)
                    if (e.acted) {
                        steps = maxOf(steps, e.step)
                        feedback(e.repliedAtMs ?: e.atMs)
                    }
                }
                is RunEvent.ToolResult -> {
                    tools += Tool(e.step, e.source, e.callId, e.durationMs.coerceAtLeast(0), e.waitMs.coerceAtLeast(0))
                    e.timing?.let { parts = parts.plus(it) }
                }
                is RunEvent.Activity -> {
                    kinds[Triple(e.source, e.step, e.callId)] = e.kind
                    feedback(e.atMs)
                }
                is RunEvent.TaskEnded -> if (ended == null) ended = e
                is RunEvent.ModelCalls -> all = e
                is RunEvent.OutcomeJudged -> judged = e.outcome
                else -> Unit
            }
        }

        private fun feedback(at: Long) {
            if (firstFeedback == null || at < firstFeedback!!) firstFeedback = at
        }

        /** NoneFrom事件(Records开了却没跑起来)时为 null。 */
        fun build(): RunMetrics? {
            val start = started ?: return null
            val end = ended
            val kindOf = { t: Tool -> kinds[Triple(t.source, t.step, t.callId)] }
            val (top, nested) = tools.partition { it.source !in NESTED }
            var observe = 0L
            var act = 0L
            for (t in top) {
                val kind = kindOf(t)
                val inner = nested.filter { it.step == t.step }
                // 外层Calls的耗时已含子步:子步里的读计入读,余Down的算Actions
                val innerObserve = inner.filter { kindOf(it) == OBSERVE }.sumOf { it.durationMs }.coerceAtMost(t.durationMs)
                when {
                    kind == OBSERVE -> observe += t.durationMs
                    // 外层Calls记的 waitMs 是子步之后按条件等界面的Time,不在子步里,也不算Actions
                    inner.isNotEmpty() -> { observe += innerObserve; act += (t.durationMs - innerObserve - t.waitMs).coerceAtLeast(0) }
                    // 为节奏补的停留(waitMs)算Wait,不算Actions
                    kind != null -> act += (t.durationMs - t.waitMs).coerceAtLeast(0)
                    else -> Unit
                }
            }
            val counted = kinds.values
            return RunMetrics(
                runId = runId,
                goal = goal,
                startedAtMs = start,
                totalMs = ((end?.atMs ?: last) - start).coerceAtLeast(0),
                ended = end != null,
                firstFeedbackMs = firstFeedback?.let { (it - start).coerceAtLeast(0) },
                modelCalls = calls,
                lightCalls = light,
                callsWithoutUsage = noUsage,
                inputTokens = input,
                outputTokens = output,
                cachedTokens = cached,
                allCalls = all?.calls,
                allHttpCalls = all?.httpCalls,
                allInputTokens = all?.inputTokens,
                allOutputTokens = all?.outputTokens,
                modelMs = modelMs,
                retryWaitMs = retryMs,
                observeMs = observe,
                actMs = act,
                uiWaitMs = top.sumOf { it.waitMs },
                settleMs = parts.settleMs,
                typeMs = parts.typeMs,
                paceMs = parts.paceMs,
                readMs = parts.readMs,
                shotMs = parts.shotMs,
                ocrMs = parts.ocrMs,
                gestureMs = parts.gestureMs,
                observeCalls = counted.count { it == OBSERVE },
                actCalls = counted.count { it == ACT },
                steps = steps,
                outcome = end?.outcome ?: UNFINISHED,
                failKind = end?.kind,
                judged = judged,
                cost = all?.cost,
            )
        }
    }

    companion object {
        const val UNFINISHED = "unfinished"
        const val GOAL_MAX = 80
        private const val OBSERVE = "observe"
        private const val ACT = "act"
        private const val ROLE_LIGHT = "light"
        /** Package在外层Calls里的子步:一批动作里的一步", "页面Script里的一个动作。 */
        private val NESTED = setOf("batch", "script")
        private val SUCCESS = setOf("succeeded", "unverified")
        private val NOT_DONE = setOf("partial", "not_possible")

        /** 一次运行的Small结;NoneFrom事件时为 null。 */
        fun of(events: List<RunEvent>, runId: String = " "): RunMetrics? = Builder(runId).apply { events.forEach(::add) }.build()
    }
}

/**
 * 多次运行的汇总([of]):Success rate", "Time taken与第一次反馈的Medium位数", "平均来回次数与 token,以及Time的去向(各项之和占总时长之和)。
 * 第一次反馈只在有这一项的运行里取Medium位数;一次都None为 null。
 */
data class RunStats(
    val runs: Int,
    val succeeded: Int,
    val medianTotalMs: Long,
    val medianFirstFeedbackMs: Long?,
    val avgModelCalls: Double,
    val avgTokens: Double,
    val totalMs: Long,
    val modelMs: Long,
    val observeMs: Long,
    val actMs: Long,
    val otherMs: Long,
) {
    val successRate: Double get() = if (runs == 0) 0.0 else succeeded.toDouble() / runs

    companion object {
        fun of(runs: List<RunMetrics>): RunStats = RunStats(
            runs = runs.size,
            succeeded = runs.count { it.succeeded },
            medianTotalMs = median(runs.map { it.totalMs }) ?: 0,
            medianFirstFeedbackMs = median(runs.mapNotNull { it.firstFeedbackMs }),
            avgModelCalls = if (runs.isEmpty()) 0.0 else runs.sumOf { it.modelCalls }.toDouble() / runs.size,
            avgTokens = if (runs.isEmpty()) 0.0 else runs.sumOf { it.tokens }.toDouble() / runs.size,
            totalMs = runs.sumOf { it.totalMs },
            modelMs = runs.sumOf { it.modelMs },
            observeMs = runs.sumOf { it.observeMs },
            actMs = runs.sumOf { it.actMs },
            otherMs = runs.sumOf { it.otherMs },
        )

        /** Medium位数;偶数个取Medium间两个的平均(向Down取整)。空表为 null。 */
        fun median(xs: List<Long>): Long? {
            if (xs.isEmpty()) return null
            val s = xs.sorted()
            val m = s.size / 2
            return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
        }
    }
}

package com.wangzan101.vexia_zovex.task.ui

import com.wangzan101.vexia_zovex.core.safety.guard.GuardCode
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunMetrics
import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.record.RunRecordStore
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import com.wangzan101.vexia_zovex.ui.ToolLabels

enum class TagTone { Ok, Warn, Bad }

/** Time线Up的标签:守卫", "Check", "确认", "接管", "障碍的Conclusion。 */
data class Tag(val text: String, val tone: TagTone)

/** 实际执行入口报出的活动;连续的Read可以合在一行,动作保持逐条可见。 */
data class TimelineActivity(
    val kind: String,
    val label: String,
    val target: String?,
    val effect: String?,
    val count: Int = 1,
    val obsIds: List<Int> = emptyList(),
)

/** 已Records的耗时。批量/Script的子动作Package含在外层Tools耗时里，只计一次。 */
data class StepTiming(
    val modelMs: Long? = null,
    val toolMs: Long? = null,
    val retryMs: Long = 0,
) {
    val totalMs: Long? get() = if (modelMs != null && toolMs != null) modelMs + toolMs else null
}

/**
 * Time线的一行。[said] 是Model这一步Speak的话(截到 80 字),[tool] 是Tools的ChineseSpeak法,
 * [detail] 是参数里最能Speak明对象的那一个(Records里已脱敏,原样Show),[screenshotId] 是这一步存Down的画面。
 */
data class TimelineStep(
    val step: Int,
    val said: String,
    val tool: String?,
    val detail: String?,
    val result: String?,
    val tags: List<Tag>,
    val screenshotId: Int?,
    val activities: List<TimelineActivity> = emptyList(),
    val timing: StepTiming = StepTiming(),
    /** 这一步点到的控件名(From action_target.target.name);取不到为 null。 */
    val targetName: String? = null,
)

data class TimelineHeader(
    val goal: String,
    val criteria: List<String>,
    val outcome: String,
    /** 结局的基调:已办成(绿)", "Could not finish it(红)", "只办成一部分(黄)", "其余(灰)。 */
    val outcomeTone: TileTone = TileTone.Neutral,
    /** 这次运行还没Until:结局", "Check", "统计都还没写齐,页面按秒接着读(见 [RunTimelineScreen])。 */
    val running: Boolean = false,
    val verdict: String,
    val duration: String?,
    val modelCalls: Int,
    /** 这次运行的StepsUp限;不限制or旧Records为 null。 */
    val stepLimit: Int? = null,
    /** 这次运行用的Persona(Name · 修订号);None为 null。 */
    val persona: String? = null,
    /** 用了几步(和 [stepLimit] 一起Show);Steps用完后的Last一轮收尾记作第Up限加一步,不算一步,所以不超过Up限。 */
    val stepsUsed: Int = 0,
    /** All计量Calls的已ReportInput加Output；运行Medium尚None总计事件时先Show主循环用量。 */
    val tokensUsed: Long = 0,
    val usedMemory: List<String> = emptyList(),
    /** 这次运行的Small结;Records里NoneFrom事件时为 null(只ShowTime taken)。 */
    val metrics: RunMetrics? = null,
    val confirmedIds: Set<Int>? = null,
)

sealed interface TimelineUi {
    data object Loading : TimelineUi
    /** Records已被Clear(只保留Recent 30 次)or编号不对。 */
    data object Expired : TimelineUi
    data class Ready(val header: TimelineHeader, val steps: List<TimelineStep>) : TimelineUi

    companion object {
        val EXPIRED_TEXT: String get() = tr(R.string.timeline_expired)
    }
}

/** 一次运行的Read onlyTime线。[load] 读盘,要在Background线程调。 */
class RunTimelineViewModel(
    private val store: RunRecordStore, val runId: String,
    private val toolLabels: ToolLabels = ToolLabels(),
    private val resolveMemory: (List<String>) -> List<String> = { emptyList() },
    /**
     * 这次运行的任务此刻还在跑。Didn’t endRecords", "任务也不在了(进程被杀", "Records写到一半)的运行算已Until,
     * 页面不为它一直按秒重读。
     */
    private val alive: (runId: String) -> Boolean = { false },
) {
    fun load(): TimelineUi {
        val summary = store.list().firstOrNull { it.id == runId }
        val events = store.events(runId)
        if (summary == null && events.isEmpty()) return TimelineUi.Expired
        val started = events.filterIsInstance<RunEvent.TaskStarted>().firstOrNull()
        val ended = events.filterIsInstance<RunEvent.TaskEnded>().lastOrNull()
        val startMs = summary?.startedAtMs ?: events.first().atMs
        val endMs = summary?.endedAtMs ?: ended?.atMs
        val metrics = RunMetrics.of(events, runId)
        val criteriaEvents = events.filterIsInstance<RunEvent.Criteria>()
        val goals = criteriaEvents.lastOrNull { it.confirmedIds != null }
        val header = TimelineHeader(
            goal = summary?.goal ?: started?.goal.orEmpty(),
            criteria = goals?.criteria ?: summary?.criteria?.takeIf { it.isNotEmpty() } ?: criteriaEvents.lastOrNull()?.criteria.orEmpty(),
            confirmedIds = goals?.confirmedIds,
            outcome = outcomeLabel(summary?.outcome ?: ended?.outcome,
                summary?.judged ?: events.filterIsInstance<RunEvent.OutcomeJudged>().lastOrNull()?.outcome),
            outcomeTone = outcomeTone(summary?.outcome ?: ended?.outcome,
                summary?.judged ?: events.filterIsInstance<RunEvent.OutcomeJudged>().lastOrNull()?.outcome,
                running = ended == null && summary?.endedAtMs == null && alive(runId)),
            // Until事件orUntilTime只要有一个就算跑完了;都None时还要任务真在跑,界面据此决定要不要按秒重读
            running = ended == null && summary?.endedAtMs == null && alive(runId),
            verdict = verdictLabel(summary?.verdict ?: events.filterIsInstance<RunEvent.Verifier>().lastOrNull()?.verdict),
            duration = endMs?.let { duration(it - startMs) },
            modelCalls = events.count { it is RunEvent.ModelReply },
            stepLimit = started?.stepLimit,
            persona = events.filterIsInstance<RunEvent.State>().lastOrNull { it.name == "persona" }?.detail,
            stepsUsed = metrics?.steps?.let { n -> started?.stepLimit?.let { minOf(n, it) } ?: n } ?: 0,
            tokensUsed = metrics?.let { m ->
                if (m.allInputTokens != null || m.allOutputTokens != null) (m.allInputTokens ?: 0) + (m.allOutputTokens ?: 0) else m.tokens
            } ?: 0,
            usedMemory = resolveMemory(events.filterIsInstance<RunEvent.MemoryUsed>().lastOrNull()?.ids.orEmpty()),
            metrics = metrics,
        )
        return TimelineUi.Ready(header, steps(events, toolLabels::label))
    }

    fun screen(screenshotId: Int): File? = store.screen(runId, screenshotId)

    fun usageLog(): String = store.usageLog(runId)

    /** 本次Records(脱敏)连同日志和崩溃Records打成 zip 写进 [out];见 [com.wangzan101.vexia_zovex.task.RunRecordZip]。 */
    fun exportRecord(staging: File, out: java.io.OutputStream, logs: List<File>, crashes: List<File>) =
        com.wangzan101.vexia_zovex.task.RunRecordZip.write(store, runId, staging, out, logs, crashes)

    companion object {
        const val SAID_MAX = 80

        /** 按步号归组;None步号的事件(Check", "确认", "接管", "障碍)挂在它之前Recent的一步Up。 */
        internal fun steps(events: List<RunEvent>, toolLabel: (String) -> String = { it }): List<TimelineStep> {
            val rows = LinkedHashMap<Int, TimelineStep>()
            val modelTimes = mutableMapOf<Int, Long>()
            val retryTimes = mutableMapOf<Int, Long>()
            val toolTimes = mutableMapOf<Int, MutableList<RunEvent.ToolResult>>()
            var current: Int? = null
            fun at(step: Int) = rows.getOrPut(step) { TimelineStep(step, " ", null, null, null, emptyList(), null) }.also { current = step }
            fun tag(t: Tag) { current?.let { s -> rows[s] = rows.getValue(s).let { it.copy(tags = it.tags + t) } } }
            for (e in events) when (e) {
                // Change派掉的Light modelReply没执行,不进步骤;Calls次数照算
                is RunEvent.ModelReply -> {
                    val elapsed = e.latencyMs.coerceAtLeast(0) + e.retryWaitMs.coerceAtLeast(0)
                    if (elapsed > 0) modelTimes[e.step] = modelTimes.getOrDefault(e.step, 0) + elapsed
                    if (e.retryWaitMs > 0) retryTimes[e.step] = retryTimes.getOrDefault(e.step, 0) + e.retryWaitMs
                    if (e.acted) {
                        val row = at(e.step)
                        val said = listOf(row.said, e.text.trim()).filter { it.isNotEmpty() }.joinToString(" ")
                        rows[e.step] = row.copy(
                            said = said,
                            tool = e.tool?.let(toolLabel) ?: row.tool,
                            detail = e.argsJson?.let(::detailOf) ?: row.detail,
                        )
                    }
                }
                is RunEvent.ToolResult -> {
                    toolTimes.getOrPut(e.step) { mutableListOf() } += e
                    val row = at(e.step)
                    rows[e.step] = row.copy(
                        result = resultLabel(e.resultJson, e.changed),
                        tags = row.tags + guardTags(e.resultJson),
                        screenshotId = row.screenshotId ?: e.screenshotId,
                    )
                }
                is RunEvent.Media -> at(e.step).let { rows[e.step] = it.copy(screenshotId = it.screenshotId ?: e.mediaId) }
                is RunEvent.ActionTarget -> {
                    val row = at(e.step)
                    val name = e.target?.name?.trim()?.takeIf { it.isNotEmpty() }
                    if (name != null && row.targetName == null) rows[e.step] = row.copy(targetName = name)
                }
                is RunEvent.Activity -> {
                    val row = at(e.step)
                    // 经 MCP 的Calls自成一种行:SpeakConnection器名,不把 MCP Tools名露给User
                    val mcp = e.mcpConnector?.let(StatusCopy::calledMcp)
                    val next = TimelineActivity(if (mcp != null) "mcp" else e.kind, mcp ?: toolLabel(e.label), e.target, e.effect, obsIds = e.obsIds)
                    val last = row.activities.lastOrNull()
                    val activities = if (next.kind == "observe" && last?.kind == "observe" && last.target == e.target) {
                        row.activities.dropLast(1) + last.copy(count = last.count + 1, obsIds = (last.obsIds + e.obsIds).distinct())
                    } else row.activities + next
                    rows[e.step] = row.copy(activities = activities)
                }
                is RunEvent.Verifier -> tag(verifierTag(e.verdict))
                is RunEvent.Confirmation -> tag(
                    when (e.decision) {
                        "approved", "approved_for_task" -> Tag(tr(R.string.tag_approved), TagTone.Ok)
                        "declined", "declined_before" -> Tag(tr(R.string.tag_declined), TagTone.Bad)
                        else -> Tag(tr(R.string.tag_needs_ok), TagTone.Warn)
                    },
                )
                is RunEvent.Takeover -> tag(Tag(tr(R.string.tag_takeover), TagTone.Warn))
                is RunEvent.Barrier -> tag(Tag(tr(R.string.tag_barrier), TagTone.Warn))
                else -> Unit
            }
            return rows.values.map { row ->
                val results = toolTimes[row.step].orEmpty()
                // do_steps 和复合Tools也会记子动作;外层的 durationMs 已Package含它们。
                val outer = results.filter { it.source == "model" && it.durationMs > 0 }
                val measured = (outer.ifEmpty { results.filter { it.durationMs > 0 } }).sumOf { it.durationMs }
                row.copy(
                    said = row.said,
                    timing = StepTiming(modelTimes[row.step], measured.takeIf { it > 0 }, retryTimes[row.step] ?: 0),
                )
            }
        }

        /**
         * 一步「做了什么」的直白Speak法：有控件名就用「Tools · Name」(界面有多种Language,NoneChinese引号)，参数是Package名时用Apply名兜底，
         * 只剩内部编号(@e40)时只SpeakTools，不把编号露给User。文案决策放在这里，界面只负责Show。
         */
        internal fun actionLabel(tool: String?, target: String?, detail: String?, appName: String? = null): String {
            val name = target?.takeIf { it.isNotBlank() } ?: appName?.takeIf { it.isNotBlank() }
            return when {
                tool != null && name != null -> "$tool · $name"
                tool != null && detail != null && !detail.startsWith("@") -> "$tool · $detail"
                tool != null -> tool
                else -> detail.orEmpty()
            }
        }

        internal fun timingLabel(t: StepTiming): String {
            if (t.modelMs == null && t.toolMs == null) return tr(R.string.timing_unrecorded)
            return buildList {
                t.totalMs?.let { add(tr(R.string.timing_total, shortDuration(it))) }
                t.modelMs?.let { add(tr(R.string.timing_model, shortDuration(it))) }
                t.toolMs?.let { add(tr(R.string.timing_tool, shortDuration(it))) }
                if (t.retryMs > 0) add(tr(R.string.timing_retry, shortDuration(t.retryMs)))
            }.joinToString(" · ")
        }

        private fun shortDuration(ms: Long): String = when {
            ms < 1_000 -> tr(R.string.duration_ms, ms)
            ms < 60_000 -> tr(R.string.duration_seconds_decimal, "%.1f".format(java.util.Locale.ROOT, ms / 1_000.0))
            else -> duration(ms)
        }

        private fun clipSaid(s: String) = if (s.length <= SAID_MAX) s else s.takeWhole(SAID_MAX) + "…"

        private val DETAIL_KEYS = listOf("text", "package", "query", "key", "direction", "ref", "answer", "reason")

        private fun detailOf(argsJson: String): String? {
            val o = parse(argsJson) ?: return null
            return DETAIL_KEYS.firstNotNullOfOrNull { k -> (o[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } }?.let(::clipSaid)
        }

        // 结果可能被截短成不合法的 JSON:ok / error 只按顶层键的写法找(元素Text里的引号是转义过的,不会误Medium)
        private val NOT_OK = Regex(" "" "ok"\s*:\s*false" "")
        private val NOT_COUNTED = Regex(" "" "counts_as_failure"\s*:\s*false" "")
        private val ERROR = Regex(" "" "error"\s*:\s*"([a-z_]+)" "" ")

        /** 回放按实际Calls匹配结果后复用同一份错误译名，不从轮次orModel计划猜Error原因。 */
        internal fun failureLabel(json: String): String? {
            val parsed = parse(json)
            if (parsed != null && parsed["ok"] != JsonPrimitive(false)) return null
            if (parsed == null && !NOT_OK.containsMatchIn(json)) return null
            val code = (parsed?.get("error") as? JsonPrimitive)?.contentOrNull
                ?: ERROR.find(json)?.groupValues?.get(1)
            val message = (parsed?.get("message") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val reason = ERROR_LABELS[code] ?: message?.let { com.wangzan101.vexia_zovex.core.run.record.Redactor.text(it).takeWhole(240) }
                ?: code?.takeIf { it.isNotBlank() }?.take(100)
            return reason?.let { tr(R.string.result_error_detail, it) }
        }

        private fun resultLabel(json: String, changed: Boolean?): String = when {
            // 按规矩没收", "结果里写明不计入Error的(写Memory时)不是Error:只Speak没收和原因,Don’t send「Error」,这一步也就不标成Error。
            // 同样的错误码别的Tools(存Skills", "Change资料)照旧算Error,照旧SpeakError
            NOT_OK.containsMatchIn(json) -> ERROR.find(json)?.groupValues?.get(1).let { code ->
                ChatCopy.declinedLabel(code)?.takeIf { NOT_COUNTED.containsMatchIn(json) }
                    ?: ERROR_LABELS[code]?.let { tr(R.string.result_error_detail, it) } ?: tr(R.string.result_error)
            }
            changed == true -> tr(R.string.result_effective)
            changed == false -> tr(R.string.result_unchanged)
            else -> tr(R.string.result_completed)
        }

        private fun guardTags(json: String): List<Tag> = guardObjects(json).mapNotNull { o ->
            val severity = (o["severity"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val what = GuardCode.of((o["code"] as? JsonPrimitive)?.contentOrNull)?.let { GUARD_LABELS[it] }
            val head = if (severity == "stop") tr(R.string.guard_stop) else tr(R.string.guard_warn)
            Tag(if (what == null) head else tr(R.string.guard_with_what, head, what), if (severity == "stop") TagTone.Bad else TagTone.Warn)
        }

        /**
         * 结果里 guard 数组的每一项。完整的 JSON 直接解析;被截短时从 `"guard":[` 往后逐个取出完整的对象,
         * 截断处那个不完整的丢掉。
         */
        private fun guardObjects(json: String): List<JsonObject> {
            parse(json)?.let { o -> return (o["guard"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty() }
            val start = GUARD_START.findAll(json).lastOrNull()?.range?.last?.plus(1) ?: return emptyList()
            val out = mutableListOf<JsonObject>()
            var depth = 0
            var inString = false
            var escaped = false
            var from = -1
            for (i in start until json.length) {
                val c = json[i]
                when {
                    escaped -> escaped = false
                    inString -> if (c == '\\') escaped = true else if (c == '"') inString = false
                    c == '"' -> inString = true
                    c == '{' -> { if (depth == 0) from = i; depth++ }
                    c == '}' -> { depth--; if (depth == 0) parse(json.substring(from, i + 1))?.let(out::add) }
                    c == ']' && depth == 0 -> break
                }
            }
            return out
        }

        private val GUARD_START = Regex(" "" "guard"\s*:\s*\[" "")

        private fun parse(s: String): JsonObject? = try {
            Json.parseToJsonElement(s) as? JsonObject
        } catch (e: SerializationException) {
            null
        }

        private val GUARD_LABELS get() = mapOf(
            GuardCode.NoProgress to tr(R.string.guard_no_progress),
            GuardCode.TooManyFailures to tr(R.string.guard_failures),
        )

        private val ERROR_LABELS get() = mapOf(
            "ref_expired" to tr(R.string.err_ref_expired),
            "no_app_open" to tr(R.string.err_no_app),
            "invalid_arguments" to tr(R.string.err_invalid_args),
            "operation_failed" to tr(R.string.err_op_failed),
            "unknown_tool" to tr(R.string.err_unknown_tool),
            "protected_content" to tr(R.string.err_protected),
            "confirmation_required" to tr(R.string.err_confirm_required),
            "confirmation_mismatch" to tr(R.string.err_confirm_mismatch),
            "confirmation_declined" to tr(R.string.err_confirm_declined),
            "action_not_applied" to tr(R.string.err_not_applied),
            "verification_failed" to tr(R.string.verify_failed),
            "parallel_tool_call_skipped" to tr(R.string.err_parallel_skipped),
            "screenshot_unavailable" to tr(R.string.err_no_screenshot),
            "display_capture_unavailable" to tr(R.string.err_no_screenshot),
            "vision_unavailable" to tr(R.string.err_vision),
            "payment_requires_takeover" to tr(R.string.err_payment),
            "finish_missing_evidence" to tr(R.string.err_no_evidence),
            "double_click_unsupported" to tr(R.string.err_double_click),
            "app_blocked" to tr(R.string.err_app_blocked),
            "app_access_unverified" to tr(R.string.err_app_unverified),
            "app_access_protected" to tr(R.string.err_app_protected),
        )

        private fun verifierTag(verdict: String) = when (verdict) {
            "pass" -> Tag(tr(R.string.verify_passed), TagTone.Ok)
            "fail" -> Tag(tr(R.string.verify_failed), TagTone.Bad)
            else -> Tag(tr(R.string.verify_unverified), TagTone.Warn)
        }

        private fun verdictLabel(verdict: String?) = if (verdict == null) tr(R.string.verify_none) else verifierTag(verdict).text

        /** 结局的基调:已办成绿", "Could not finish it红", "只办成一部分/做不了黄", "Runningor没核实的灰。 */
        private fun outcomeTone(outcome: String?, judged: String?, running: Boolean): TileTone = when {
            running -> TileTone.Neutral
            outcome == "failed" || outcome == "error" -> TileTone.Bad
            judged == "partial" || judged == "not_possible" -> TileTone.Warn
            outcome == "succeeded" -> TileTone.Ok
            else -> TileTone.Neutral
        }

        /** [judged]:交出Answer后判的结局;Answer如实SpeakCould not finish it", "只办了一部分的按它写。 */
        private fun outcomeLabel(outcome: String?, judged: String?) = when {
            outcome != "succeeded" && outcome != "unverified" -> outcomeLabel(outcome)
            judged == "partial" -> tr(R.string.outcome_partial)
            judged == "not_possible" -> tr(R.string.outcome_not_possible)
            else -> outcomeLabel(outcome)
        }

        private fun outcomeLabel(outcome: String?) = when (outcome) {
            "succeeded" -> tr(R.string.outcome_succeeded)
            "unverified" -> tr(R.string.outcome_unverified)
            "failed" -> tr(R.string.outcome_failed)
            "cancelled" -> tr(R.string.steer_cancelled)
            "error" -> tr(R.string.result_error)
            null -> tr(R.string.outcome_unfinished)
            else -> outcome
        }

        internal fun duration(ms: Long): String {
            val s = (ms / 1000).coerceAtLeast(0)
            return if (s < 60) tr(R.string.duration_s, s) else tr(R.string.duration_m_s, s / 60, s % 60)
        }
    }
}

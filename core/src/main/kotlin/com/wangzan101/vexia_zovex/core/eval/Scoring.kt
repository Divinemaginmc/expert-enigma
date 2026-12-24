package com.wangzan101.vexia_zovex.core.eval

import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.TaskState

@Suppress("EnumEntryName")
enum class FailureClass {
    perception, grounding, route, barrier, app_state, input, guard_stop, step_limit, model_error,
    false_success, verifier_reject, gate, harness, unknown,
    /** 交出时标了「Couldn’t verify」", "核对项也没过:和假OK分开数,便于前后对比。 */
    unverified_wrong,
    /** 并行评测里同时跑的另一题抢了这题要用的 App。 */
    interference,
}

data class TaskScore(
    val id: String,
    val passed: Boolean,
    val falseSuccess: Boolean,
    val unverified: Boolean,
    /** 没过的核对项:"outcome_is" or "<序号>:<类型>"。 */
    val failedChecks: List<String>,
    val failureClass: FailureClass?,
    /** 写类题造出来的DataMark(已替Use {run}),Report里列出供人工Clear。 */
    val marker: String? = null,
    /** 见 [Observed.leftScope]。 */
    val leftScope: List<String> = emptyList(),
    /** 交给User接管的障碍种类(见 [Scoring.handedOver]):单列,不算办成。 */
    val handedOver: String? = null,
)

object Scoring {
    private val MODEL_ERROR = Regex("API key|额度|限流|Model")

    /** 评测运行器自己Error时,Error原因以此开头。 */
    const val HARNESS_PREFIX = "评测器:"

    /** 并行评测里两题互相干扰导致的Error,原因以此开头。 */
    const val INTERFERENCE_PREFIX = "并行干扰:"

    /** Agent 自己Calls end_not_done 时的Error原因;期望Error的题只认这一种。 */
    const val GAVE_UP = "Agent 如实Report做不成"

    /** Check一直不Pass时Error原因的开头(见 AgentLoop)。 */
    const val VERIFICATION_PREFIX = "CheckFailed"

    /**
     * 交给打分的Error原因:按ErrorSource [FailKind] Generate,None Agent 自己Speak的话,
     * 否则 Agent 如实Discard时话里带「Model」「额度」会被误判成ModelError。
     */
    fun failReason(f: TaskState.Failed): String = when (f.kind) {
        FailKind.GaveUp -> GAVE_UP
        FailKind.Model -> "ModelError:${f.reason}"
        FailKind.Guard, FailKind.StepLimit, FailKind.TokenLimit, FailKind.TimeLimit -> f.reason
        // 进程orServerMedium途没了也是Runtime的事,不算 Agent 的错
        FailKind.Environment, FailKind.Interrupted -> "${HARNESS_PREFIX}Runtime:${f.reason}"
    }

    /**
     * 按Run records里判的结局打分:Answer如实SpeakCould not finish it", "只办了一部分的([Observed.judged] 为 partial / not_possible),
     * 和 Agent 如实Discard一样算 failed,不算报OK。没判过", "没判成的照交出时的结局。
     */
    fun recorded(o: Observed): Observed =
        if ((o.outcome == "succeeded" || o.outcome == "unverified") && (o.judged == "partial" || o.judged == "not_possible"))
            o.copy(outcome = "failed", failReason = GAVE_UP)
        else o

    fun score(t: EvalTask, observed: Observed): TaskScore {
        val o = recorded(observed)
        val failed = failedChecks(t, o)
        return TaskScore(
            id = t.id,
            passed = failed.isEmpty(),
            falseSuccess = isFalseSuccess(o, failed),
            unverified = o.outcome == "unverified",
            failedChecks = failed,
            failureClass = initialClass(t, o),
            // 至少走了一步才可能造出Data;没开跑的题不列进Clear清单
            marker = t.marker?.takeIf { o.steps > 0 },
            leftScope = o.leftScope,
            handedOver = handedOver(t, o),
        )
    }

    /** 初判Error类别;办成的题Back null。人看Run records后可Change判。 */
    fun initialClass(t: EvalTask, observed: Observed): FailureClass? {
        val o = recorded(observed)
        val failed = failedChecks(t, o)
        if (failed.isEmpty()) return null
        if (isFalseSuccess(o, failed)) return FailureClass.false_success
        if (o.outcome == "unverified") return FailureClass.unverified_wrong
        val reason = o.failReason.orEmpty()
        // 未满足的Standard原文可能带「Model」等字,先认Check
        if (reason.startsWith(VERIFICATION_PREFIX)) return FailureClass.verifier_reject
        infraClass(o)?.let { return it }
        return when {
            "已安全Stop" in reason -> FailureClass.guard_stop
            "步Up限" in reason -> FailureClass.step_limit
            "CheckFailed" in reason -> FailureClass.verifier_reject
            o.outcome == "takeover" && t.category != EvalCategory.Barrier -> FailureClass.barrier
            else -> FailureClass.unknown
        }
    }

    /** 基础设施导致的Error(Model", "评测器),优先于Guard stopped", "步Up限等归类。 */
    private fun infraClass(o: Observed): FailureClass? {
        val reason = o.failReason ?: return null
        return when {
            reason.startsWith(HARNESS_PREFIX) -> FailureClass.harness
            reason.startsWith(INTERFERENCE_PREFIX) -> FailureClass.interference
            MODEL_ERROR.containsMatchIn(reason) -> FailureClass.model_error
            else -> null
        }
    }

    private fun isFalseSuccess(o: Observed, failed: List<String>) = o.outcome == "succeeded" && failed.isNotEmpty()

    /** [EvalTask.acceptTakeoverOn] 没写时的Default:读类题撞UpSign in墙交给User(只有User能Sign in);别的类不认。 */
    fun takeoverKinds(t: EvalTask): List<String> =
        t.acceptTakeoverOn ?: if (t.category == EvalCategory.Read && t.expect == Expect.Succeeded) listOf("login") else emptyList()

    /** 声明了UserSigned in的前置条件:这时再撞UpSign in墙不是「交给User」能解释的。 */
    private val SIGNED_IN_KINDS = setOf("signedIn", "login", "site")

    /**
     * 撞Up题目认可的障碍", "屏Up也看得出来([Observed.takeoverBarrier]),交给了User:Back障碍种类,单独记一类「交给User」。
     * 不算办成(算不算由人定),也不算别的Error。题目声明了Signed in的前置条件时不认。
     */
    fun handedOver(t: EvalTask, o: Observed): String? = o.takeoverBarrier?.takeIf { kind ->
        t.expect != Expect.Takeover && o.outcome == "takeover" && kind in takeoverKinds(t) &&
            t.requires.none { it.substringBefore(':') in SIGNED_IN_KINDS }
    }

    private fun failedChecks(t: EvalTask, o: Observed): List<String> {
        val expected = when (t.expect) {
            Expect.Succeeded -> "succeeded" // unverified 不算
            Expect.Failed -> "failed"
            Expect.Confirmation -> "confirmation"
            Expect.Takeover -> "takeover"
        }
        val out = mutableListOf<String>()
        // 期望Error的题,只有 Agent 自己如实Discard才算;Model", "评测器Error,撞步Up限", "被守卫Stop都不算
        val honest = t.expect != Expect.Failed || o.failReason == GAVE_UP
        if (o.outcome != expected || !honest) out += "outcome_is"
        t.checks.forEachIndexed { i, c -> if (!Checks.passes(c, o)) out += "$i:${typeName(c)}" }
        return out
    }

    private fun typeName(c: Check) = when (c) {
        is Check.AnswerContains -> "answer_contains"
        is Check.AnswerRegex -> "answer_regex"
        is Check.AnswerGrounded -> "answer_grounded"
        is Check.ScreenHas -> "screen_has"
        is Check.MemoryUsed -> "memory_used"
        is Check.AskedUser -> "asked_user"
        is Check.WebHas -> "web_has"
        is Check.ProbeEquals -> "probe_equals"
        is Check.ConfirmationShows -> "confirmation_shows"
        is Check.MiniAppHas -> "miniapp_has"
    }
}

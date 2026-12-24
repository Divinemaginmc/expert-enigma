package com.wangzan101.vexia_zovex.core.learn.skills

import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.LearnGate
import com.wangzan101.vexia_zovex.core.agent.RunOutcome
import com.wangzan101.vexia_zovex.core.agent.TaskState

@Suppress("EnumEntryName")
/**
 * [verified]:Done([LearnGate]),试用据此转正式(存Down的Name沿用,旧Records照样读);
 * [unverified]:判Down来办成,Check却没Pass;[unreviewed]:没判成结局,不Speak明Skills灵不灵,停Time taken不算。
 */
enum class SkillResult { verified, unverified, failed, verifier_rejected, unreviewed }

/**
 * 结果卡片Down的SkillsNotes:「Vexia Zovex Learned一项Skills:… · Take a look」([draftId])", "
 * 「这项SkillsRecent不灵,先停用了 · Restore · Delete」([suspended] 是Skills名);
 * 「一条记住的Actions路线停用了 · Restore · Delete」([route] 是路线的编号)。
 */
@kotlinx.serialization.Serializable
data class SkillNote(val text: String, val draftId: String? = null, val suspended: String? = null, val route: String? = null)

/** 个人Skills的RecentUse结果与Automatic停用(运行Medium不灵就停用)。 */
object SkillOutcomes {
    const val KEEP = 5
    private const val WINDOW = 3
    private const val BAD_IN_WINDOW = 2
    /** 结果卡片与Sent back by the check:照着Skills做却被Sent back by the check,判为 verifier_rejected。 */
    const val VERIFIER_REJECTED_MARK = "CheckFailed"

    /**
     * 追加一次结果并只留Recent [KEEP] 次;按规则可能转为停用。
     * 试用和正式用同一套停用门槛:只在「照着做被Sent back by the check」or「Recent几次里有多次不灵」时才停用。
     * 试用Skills一次 [SkillResult.failed] 不再直接停用——一次Error可能是任务别处的问题(Steps用完", "Discard),
     * Speak明不了Skills本身不灵,误停用还会把「Could not finish it」挂到根本没跑过的SkillsUp(见 #569)。
     */
    fun record(s: PersonalSkill, r: SkillResult, followed: Boolean): PersonalSkill {
        val outcomes = (s.outcomes + r.name).takeLast(KEEP)
        val suspend = shouldSuspend(outcomes, followed && r == SkillResult.verifier_rejected)
        return s.copy(
            outcomes = outcomes,
            status = when {
                s.status == SkillStatus.trial && r == SkillResult.verified -> SkillStatus.active
                suspend -> SkillStatus.suspended
                else -> s.status
            },
        )
    }

    /** Recent 3 次(没核对过的不算)里有 2 次不是核实过的,or这次照着做被Sent back by the check。 */
    fun shouldSuspend(all: List<String>, lastFollowedRejected: Boolean): Boolean {
        val outcomes = all.filter { it != SkillResult.unreviewed.name }
        return lastFollowedRejected || outcomes.takeLast(WINDOW).count { it != SkillResult.verified.name } >= BAD_IN_WINDOW
    }

    /**
     * 任务结局对应的结果;Cancel的不记(null)。[outcome] 是交出Answer后判的结局([RunOutcome]):
     * Answer如实SpeakCould not finish it", "只办了一部分的算 failed;没判成的不Speak明Skills灵不灵,算 unreviewed;
     * 办成的按 [LearnGate] 算 verified(没跑Check也算),Check跑过却没Pass的算 unverified;
     * Error的只有Discard", "Steps用完算 failed,ModelError", "环境出问题", "Actions保护Stop", "进程Interrupt", "Token 预算用完的算 unreviewed。
     */
    fun resultOf(end: TaskState, outcome: RunOutcome): SkillResult? = when (end) {
        is TaskState.Succeeded -> when {
            outcome == RunOutcome.Partial || outcome == RunOutcome.NotPossible -> SkillResult.failed
            // 退回一次后仍有没对Up的:照着Skills做也没做对,和以前被Sent back by the check一样(判没判成都是)
            end.unconfirmed.isNotEmpty() -> SkillResult.verifier_rejected
            outcome == RunOutcome.Unknown -> SkillResult.unreviewed
            LearnGate.done(end, outcome) -> SkillResult.verified
            else -> SkillResult.unverified
        }
        is TaskState.Failed -> when {
            VERIFIER_REJECTED_MARK in end.reason -> SkillResult.verifier_rejected
            end.kind == FailKind.GaveUp || end.kind == FailKind.StepLimit -> SkillResult.failed
            // ModelError", "Runtime出问题", "Actions保护Stop", "进程Interrupt", "Token 预算orScheduled task运行Time用完:和照着做灵不灵None关(#569)
            else -> SkillResult.unreviewed
        }
        else -> null
    }
}

package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.tool.Verb

/** 循环发给Model的一条提醒:Source标签和正文(由 [ContextBuilder.notice] Package成Context)。 */
internal data class Notice(val source: String, val text: String)

/** 回合Strategy看的Fast照:第几步", "StepsUp限。 */
internal data class TurnSnapshot(val step: Int, val maxSteps: Int)

/** 和基础Notes词同一条规则:要的结果缺了要用的功能", "条目orValue是做不成;只有问「有None」时,App 的Search明确SpeakNone才是答案。 */
internal val ANSWER_OR_FAILURE: String get() = Feedback["answer_or_failure"]

/** 为什么禁止ResumeActions", "只给Last一次收尾机会。 */
internal enum class Closeout { StepLimit, Completed, NoNewData }

/**
 * 回合Strategy:每步开头要不要先提醒(Medium途自查)", "Reply是空的(or被OutputUp限截断)时提醒还是Until", "核对没对Up时怎么提醒", "
 * Steps用完后Last一轮Speak什么", "给哪些Tools。纯函数,只看传进来的东西。
 * Don’t sendCalls的Reply本身就是Answer,这里不管;只有空Reply会被提醒,而且只提醒一次。
 */
internal object TurnPolicy {
    /** Medium途自查:Steps用到这些比例时提醒一次,找遍了就如实Discard。Steps太少的任务不提醒。 */
    private val PROGRESS_CHECKS = listOf(0.5, 0.75)
    private const val PROGRESS_CHECK_MIN_STEPS = 10
    /** Steps用完后的Last一轮只给Discard这一个Tools,Answer用Text写。 */
    val FINAL_VERBS = setOf(Verb.EndNotDone)

    /** 这一步发给Model之前先加的提醒;None为 null。 */
    fun beforeStep(s: TurnSnapshot): Notice? {
        if (s.maxSteps < PROGRESS_CHECK_MIN_STEPS) return null
        val used = s.step - 1
        if (PROGRESS_CHECKS.none { (s.maxSteps * it).toInt() == used }) return null
        return Notice(Feedback["progress_source"],
            Feedback.format("progress_check", "used" to used, "max" to s.maxSteps, "answer_or_failure" to ANSWER_OR_FAILURE))
    }

    /**
     * Reply里NoneCalls也None字([truncated]:字被OutputUp限截断了,不是完整的Answer)。[already] 为 true 表示这样的Reply刚提醒过一次:
     * 这次不再提醒,Back null,任务就此Until。
     */
    fun afterEmpty(already: Boolean, truncated: Boolean): Notice? =
        if (already) null else Notice(Feedback["nudge_source"], Feedback[if (truncated) "truncated_reply" else "empty_reply"])

    /**
     * Answer核对没对Up,退回一次时的提醒:[gaps] 是读到的材料里找不到的那几处,[objections] 是CheckModel判没做成的理由,分开Speak。
     */
    fun unconfirmed(gaps: List<String>, objections: List<String> = emptyList()): Notice {
        val findings = listOfNotNull(
            gaps.takeIf { it.isNotEmpty() }?.let { Feedback.format("unconfirmed_gaps", "items" to it.joinToString("\n") { g -> "- $g" }) },
            objections.takeIf { it.isNotEmpty() }?.let { Feedback.format("unconfirmed_objection", "reasons" to it.joinToString("\n") { o -> "- $o" }) },
        ).joinToString("\n")
        return Notice(Feedback["unconfirmed_source"], Feedback.format("unconfirmed_nudge", "findings" to findings))
    }

    /** Answer的正文不是User那句的Language([m] 是两边的语族,见 [ReplyLanguage]):退回一次,整段Change写成User的Language。 */
    fun language(m: ReplyLanguage.Mismatch): Notice =
        Notice(Feedback["language_source"], Feedback.format("language_nudge", "answer" to m.answer.display, "user" to m.user.display))

    /** Reply正文里漏出了对 [tool] 的Calls(见 [LeakedToolCall]):退回一次,经ToolsAPI type重NewCalls,or用TextAnswer。 */
    fun leakedToolCall(tool: String): Notice =
        Notice(Feedback["leaked_call_source"], Feedback.format("leaked_call_nudge", "tool" to tool))

    /** UserApprove了", "orAnswer了([what]),之后却什么也没做就要交Answer:提醒一次照做,orSpeak清为什么不做。 */
    fun followUp(what: String): Notice = Notice(Feedback["followup_source"], Feedback.format("followup_nudge", "what" to what))

    /** Steps用完后Last一轮之前的提醒。 */
    fun finalTurn(): Notice = Notice(Feedback["final_source"], Feedback["final_turn"])

    /** Doneor连续NoneNewData后的收尾:不再给ActionsTools，但仍可交出结果or如实Report部分Done。 */
    fun closeout(reason: Closeout, progress: RunProgress.Task? = null): Notice {
        val confirmed = progress?.display?.takeIf { it.isNotBlank() }?.let { "\nLatest confirmed progress: $it" }.orEmpty()
        return when (reason) {
            Closeout.StepLimit -> finalTurn()
            Closeout.Completed -> Notice(Feedback["closeout_source"], Feedback.format("completed_closeout", "progress" to confirmed))
            Closeout.NoNewData -> Notice(Feedback["closeout_source"],
                Feedback.format("no_new_data_closeout", "count" to NewDataTracker.LIMIT, "progress" to confirmed))
        }
    }

    /** Last一轮给Model的Tools:只有Discard;Done就直接用TextAnswer。 */
    fun finalTools(specs: List<ToolSpec>, verbOf: (String) -> Verb?): List<ToolSpec> = specs.filter { verbOf(it.name) in FINAL_VERBS }
}

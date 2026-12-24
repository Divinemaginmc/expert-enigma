package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.safety.verify.AnswerSource
import com.wangzan101.vexia_zovex.core.safety.verify.AnswerSources
import com.wangzan101.vexia_zovex.core.safety.verify.Criteria
import com.wangzan101.vexia_zovex.core.safety.verify.Grounding
import com.wangzan101.vexia_zovex.core.safety.verify.Verdict
import com.wangzan101.vexia_zovex.core.safety.verify.Verification
import com.wangzan101.vexia_zovex.core.safety.verify.Verifier
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Answer交出前核对要看的任务情况。 */
internal data class ReviewFacts(
    /** 本任务调过Tools(没调过的是Chat", "常识,None可核对的材料)。 */
    val acted: Boolean,
    /** 做过对外or不可逆的事(放行过这样的动作,or把Pay交给了User)。 */
    val outward: Boolean,
    /** Recent一次Change了Status的动作之后None重New读过:AnswerSpeak的结果没人看过。 */
    val unreadChange: Boolean,
)

/**
 * 最终Answer交出前的核对。按风险来,不来回退回:
 * - 本任务一个Tools也没调过(Chat", "常识", "Conversations里就能答的):不核,算没核对过。
 * - 字面核对([Grounding.check]):Answer里的数", "编号", "Date", "引文和写明的算式(a 运算符 b = c)要在本任务读到的材料里有原文。
 *   Answer里有这类事实", "全都对Up了,算核实过;Answer里None这类事实,字面Up没什么可核的,算没核对过。
 * - 做过对外or不可逆的事", "Recent一次ChangeStatus的动作之后None重New读过", "or字面核对有对不Up的,另请CheckModel([Verifier]);它判 pass 才算核实过。
 * Conclusion里有没对Up的([Review.gaps]", "[Review.objections])时,由循环退回给Model一次;再不行就把这几处标成未确认交出(见 AgentLoop)。
 * Source([Review.sources])也在这里由代码找([AnswerSources])。
 */
internal class AnswerReview(
    private val tools: ToolDispatcher,
    private val verifier: Verifier?,
    private val emit: (RunEvent) -> Unit,
    private val now: () -> Long,
) {
    /** 产品路径只Edit出处，不再为收尾答复发起另一轮Check。 */
    suspend fun sourcesOnly(goal: String, answer: String, media: Map<Int, List<Int>>): List<AnswerSource> =
        AnswerSources.of(tools.evidence(fresh = false).ledger, goal, answer, media)

    /**
     * [gaps] 是Answer里在读到的材料里找不到的那几处,[objections] 是CheckModel判没做成的理由;两者合起来是 [unconfirmed]。
     * [reviewed] 为 false 表示什么也没核对(None可核对的", "也没请CheckModel);[verified] 只在核对过而且都对Up时为 true。
     * [note] 是Check器Couldn’t verify的原因;[verdict] 是CheckModel的Conclusion(没请它为 null)。
     */
    class Review(
        val gaps: List<String> = emptyList(), val objections: List<String> = emptyList(), val sources: List<AnswerSource> = emptyList(),
        val reviewed: Boolean = true, val verified: Boolean = true, val note: String? = null, val verdict: Verdict? = null,
    ) {
        val unconfirmed: List<String> get() = (gaps + objections).distinct()
    }

    /** 核第 [step] 步给出的Answer [answer]。[media]:每一步存Down的画面编号;[verifying]:要请CheckModel时先调它(界面UpShow「正在核实」)。 */
    suspend fun review(
        goal: String, answer: String, step: Int, facts: ReviewFacts, earlierGoals: List<String>, media: Map<Int, List<Int>>, verifying: () -> Unit,
    ): Review {
        if (!facts.acted) return Review(reviewed = false, verified = false)
        val v = verifier
        // 字面核对只看账本(Recent一次Read已在里面),不重New读;要请CheckModel时才重New读此刻的界面
        val read = tools.evidence(fresh = false)
        val sources = AnswerSources.of(read.ledger, goal, answer, media)
        val g = Grounding.check(goal, answer, read.sources(read.ledger.forAnswer(goal, answer)), read.today)
        val gaps = g.unmatched.map { it.text }.distinct()
        val risky = facts.outward || facts.unreadChange
        emit(RunEvent.AnswerCheck(now(), step, g.claims.size, gaps.map(::detail), risky))
        val literalOk = gaps.isEmpty() && g.claims.isNotEmpty()
        if (!risky && gaps.isEmpty()) return Review(sources = sources, reviewed = literalOk, verified = literalOk)
        if (v == null) return Review(gaps = gaps, sources = sources, reviewed = literalOk || gaps.isNotEmpty(), verified = literalOk)
        verifying()
        val ev = tools.evidence(withImage = v.wantsImage)
        val r = v.verify(goal, Criteria.of(goal, facts.outward), answer, ev, earlierGoals)
        emit(RunEvent.Verifier(now(), r.verdict.wire, RunEvent.clip(Redactor.text(detailOf(r).toString())), step))
        return when (r.verdict) {
            Verdict.Pass -> Review(sources = sources, verdict = r.verdict)
            // Standard只是User原话,没满足的「Standard」就是原话本身:Speak清楚的是Check器给的理由
            Verdict.Fail -> Review(gaps = gaps, objections = listOf(r.reason).filter(String::isNotBlank), sources = sources, verified = false, verdict = r.verdict)
            Verdict.CannotVerify -> (gaps + r.notFound).distinct().let { missing ->
                Review(gaps = missing, sources = sources, verified = false, note = r.reason, verdict = r.verdict)
            }
        }
    }

    private fun detail(s: String) = RunEvent.clip(Redactor.text(s))

    private fun detailOf(v: Verification) = buildJsonObject {
        put("reason", v.reason)
        v.groundedBy?.let { put("groundedBy", it) }
        if (v.notFound.isNotEmpty()) put("notFound", JsonArray(v.notFound.map(::JsonPrimitive)))
        put("checks", JsonArray(v.checks.map { c ->
            buildJsonObject { put("criterion", c.criterion); put("status", c.status); c.quote?.let { put("quote", it) } }
        }))
    }
}

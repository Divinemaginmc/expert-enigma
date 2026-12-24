package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage

/**
 * 一次运行能不能当成「Done」来学:个人Skills和 App 知识的起草", "经验路线的Records与OK计数", "
 * 试用的Skills和 App 知识转正式,都只问这一处。
 *
 * 看交出Answer后判的结局([OutcomeJudge]),不看最终Check:交出了Answer([TaskState.Succeeded])", "结局是 [RunOutcome.Done]", "
 * None退回一次后仍没对Up的Value;Check跑过的([TaskState.Succeeded.reviewed])还要核实Pass——跑过却没Pass照样挡住,没跑不挡。
 */
object LearnGate {
    fun done(end: TaskState, outcome: RunOutcome): Boolean =
        end is TaskState.Succeeded && outcome == RunOutcome.Done && end.unconfirmed.isEmpty() && !end.doubtful

    /**
     * 这次运行记不记成经验路线:开着路线", "Done([done])", "有运行编号(路线从落盘的事件里取)。
     * 目标带着User屏幕的不记:意思在屏幕Up,按字记的路线Down次对不Up。
     */
    fun shouldSaveRoute(routesOn: Boolean, end: TaskState, outcome: RunOutcome, runId: String?, goal: String): Boolean =
        routesOn && done(end, outcome) && runId != null && !UserScreenMessage.has(goal)
}

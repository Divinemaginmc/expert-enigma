package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.safety.guard.GuardCode
import com.wangzan101.vexia_zovex.core.safety.guard.GuardVerdict
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.tool.Outcome
import kotlinx.serialization.json.JsonPrimitive

/**
 * Stop规则:任务什么时候", "以什么结局Until(Discard", "守卫叫停", "ModelError", "没给出Answer", "Steps用完)。办完不在这里:
 * Don’t sendTool calling的Reply就是Answer,由循环核对后交出。纯函数;结局里给User看的Speak明不发给Model。
 */
internal object StopRules {
    /** 一个动作执行完之后:Discard了就按它Until;否则守卫([stop],屏幕守卫or不动屏幕的Tools的守卫)叫停了就停。都None为 null,接着做。 */
    fun afterAction(outcome: Outcome?, stop: GuardVerdict?): TaskState? = when (outcome) {
        is Outcome.Failure -> TaskState.Failed(outcome.message, FailKind.GaveUp)
        else -> stop?.let(::guard)
    }

    /** Steps用完后的Last一轮调了Tools(只给了 end_not_done):Discard按它Until,否则算Steps用完。 */
    fun afterFinalTurn(outcome: Outcome?, maxSteps: Int): TaskState = when (outcome) {
        is Outcome.Failure -> TaskState.Failed(outcome.message, FailKind.GaveUp)
        else -> stepLimit(maxSteps)
    }

    fun stepLimit(maxSteps: Int) = FailureTexts.failed(FailureCode.StepLimit(maxSteps), FailKind.StepLimit)

    /** 收尾请求本身Erroror仍没交出结果时，按触发收尾的原因落结局，不谎报Steps用完。 */
    fun closeoutFailed(reason: Closeout, maxSteps: Int): TaskState.Failed = when (reason) {
        Closeout.StepLimit -> stepLimit(maxSteps)
        Closeout.Completed -> FailureTexts.failed(FailureCode.CloseoutNoResult, FailKind.Model)
        Closeout.NoNewData -> FailureTexts.failed(FailureCode.NoNewData(NewDataTracker.LIMIT), FailKind.Guard)
    }

    /** 提醒过一次,Model仍然回了空话(or又被OutputUp限截断)。 */
    fun noAnswer() = FailureTexts.failed(FailureCode.NoAnswer, FailKind.Model)

    /** 退回过一次,Model的Tool calling又以Text形式回来了(见 [LeakedToolCall]):不把原样的Mark当Answer交出。 */
    fun toolCallAsText() = FailureTexts.failed(FailureCode.ToolCallAsText, FailKind.Model)

    /** Model callsError(Retry过仍不行,orRetry也没用)。 */
    fun modelFailed(e: Throwable): TaskState.Failed = when (e) {
        is ModelError.ProactiveBudgetExceeded ->
            FailureTexts.failed(FailureCode.of(e), FailKind.TokenLimit)
        is ModelError -> FailureTexts.failed(FailureCode.of(e), FailKind.Model)
        else -> FailureTexts.failed(FailureCode.ModelException(e.message ?: e::class.simpleName.orEmpty()), FailKind.Model)
    }

    fun guard(v: GuardVerdict): TaskState.Failed {
        val why = when (v.code) {
            GuardCode.NoProgress -> if (v.evidence["treeBlind"] == JsonPrimitive(true)) GuardWhy.NoProgressUnresponsive else GuardWhy.NoProgress
            GuardCode.SameState, GuardCode.StateCycle, GuardCode.NoNewState -> GuardWhy.Circling
            GuardCode.ReadLoop -> GuardWhy.ReadLoop
            GuardCode.TooManyFailures -> GuardWhy.TooManyFailures
            GuardCode.SandboxLoop -> GuardWhy.SandboxLoop
        }
        return FailureTexts.failed(FailureCode.GuardStop(v.code, why), FailKind.Guard)
    }
}

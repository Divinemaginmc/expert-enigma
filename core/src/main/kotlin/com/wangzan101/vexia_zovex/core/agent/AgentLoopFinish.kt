package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.action.ActionRecorder
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.RunInbox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import com.wangzan101.vexia_zovex.core.agent.AgentLoop.Companion.VERIFYING_NOTE
import com.wangzan101.vexia_zovex.core.agent.AgentLoop.Companion.UNCONFIRMED_NOTE

// Agent 循环:Until", "Interrupt", "Change道与收尾轮
/**
 * Don’t sendCalls的Reply已经记进历史", "也Show出来了,这时有插话:接Up插话接着做(Back true)。
 * 屏幕Up那段Reply要留着:Next一From界面Up的Live transcript就清掉了,所以发 `reply_finished_before_steer` 把它挂到插话Up方。
 * None插话Back false,什么也不动。
 */
internal suspend fun AgentLoop.keepFinished(history: MutableList<Message>, inbox: RunInbox?): Boolean {
    val steers = inbox?.takeSteers().orEmpty()
    if (steers.isEmpty()) return false
    val current = _state.value as? TaskState.Running
    val shown = current?.preview?.trim()
    if (current?.preview != null) _state.value = current.copy(preview = null)
    // 不截短:这是一段完整的Answer,界面要和没插话时一样Show全文(长度本来就受ModelOutputUp限约束)
    if (!shown.isNullOrEmpty()) emit(RunEvent.State(now(), RunEvent.State.REPLY_FINISHED_BEFORE_STEER, Redactor.text(shown)))
    appendSteers(history, steers)
    return true
}

/** 插话只Cancel正在Wait的Model请求(本步不写进历史,Next带着插话重问);Tool calling进入执行入口后由它自己做完。 */
internal suspend fun AgentLoop.routedOrRedirect(
    inbox: RunInbox?, history: List<Message>, specs: List<ToolSpec>, track: StepTrack, step: Int, restarted: (Long) -> Unit,
    onText: ((String) -> Unit)?,
): Pair<ModelReply, ChatModel>? {
    if (inbox == null) return caller.routed(history, specs, track, step, restarted, onText)
    return coroutineScope {
        val pending = async { caller.routed(history, specs, track, step, restarted, onText) }
        select<Pair<ModelReply, ChatModel>?> {
            pending.onAwait { it }
            inbox.redirects.onReceive {
                pending.cancelAndJoin()
                null
            }
        }
    }
}

/**
 * 插话撤掉了第 [step] 步的请求:User已经看到的那段字(界面Up的 preview)作为一条只有Text的Reply记进历史,
 * 接着才是插话,ModelDown一次看到的和User看到的一样。没看到字", "orNone插话时什么也不记。
 * 思考Content和半截Tool calling本来就不在 preview 里。界面Up的那段字在这里清掉,Change由 `reply_interrupted` 事件挂到插话Up方。
 */
internal suspend fun AgentLoop.keepInterrupted(history: MutableList<Message>, inbox: RunInbox?, step: Int) {
    val steers = inbox?.takeSteers().orEmpty()
    interruptedStep = step
    val current = _state.value as? TaskState.Running
    val partial = current?.takeIf { it.step == step }?.preview?.trim()
    if (current?.preview != null) _state.value = current.copy(preview = null)
    if (!partial.isNullOrEmpty() && steers.isNotEmpty()) {
        history += Message(Role.Assistant, listOf(Part.Text(partial)), Author.Vexia Zovex)
        emit(RunEvent.State(now(), RunEvent.State.REPLY_INTERRUPTED, RunEvent.clip(Redactor.text(partial))))
    }
    appendSteers(history, steers)
}

/**
 * UserApprove了", "还没用掉的那次Actions,orAnswer了的追问([answered] 是那个问题,之后又做了别的就是 null):Answer交出前还欠着的Down文;
 * 都None为 null。
 */
internal fun AgentLoop.owedFollowUp(answered: String?): String? {
    confirmations?.granted?.let { r ->
        val what = listOfNotNull(r.action.name, r.target.takeIf(String::isNotBlank), r.content.takeIf(String::isNotBlank)?.let { "「$it」" }).joinToString(" ")
        return Feedback.format("followup_approved", "action" to what)
    }
    return answered?.let { Feedback.format("followup_answered", "prompt" to it.take(200)) }
}

/**
 * 第 [step] 步的Reply没调Tools,Text [reply] 就是最终Answer:按风险核对([AnswerReview]),Source由代码找。
 * 核对没对Up:能退回([history] 不为 null,而且本任务还没退回过)就提醒Model一次", "Back null 接着做;
 * 否则照样交出,没对Up的几处标成未确认。[facts] 是核对要看的任务情况(见 [ReviewFacts])。
 */
internal suspend fun AgentLoop.conclude(task: String, reply: String, step: Int, facts: ReviewFacts, history: MutableList<Message>?): TaskState? {
    // 正文写在了Up一次Calls旁边", "Answer里只剩一句「如Up」:接回来一起交出(见 [AnswerCarry])
    val answer = AnswerCarry.merge(carriedBody, reply)
    if (!reviewFinalAnswer) {
        val sources = review.sourcesOnly(task, answer, media)
        if (sources.isNotEmpty()) emit(RunEvent.Sources(now(), sources))
        return TaskState.Succeeded(answer, verified = false, sources = sources, reviewed = false)
    }
    val r = review.review(task, answer, step, facts, earlierGoals, media) {
        _state.value = TaskState.Running(step, VERIFYING_NOTE, reason = VERIFYING_NOTE,
            preview = (_state.value as? TaskState.Running)?.preview)
    }
    val missing = r.unconfirmed
    if (missing.isNotEmpty() && history != null && !gapsNudged) {
        gapsNudged = true
        TurnPolicy.unconfirmed(r.gaps, r.objections).let { history += ctx.notice(it.source, it.text) }
        return null
    }
    if (missing.isNotEmpty()) emit(RunEvent.Unconfirmed(now(), step, missing.map(::detail)))
    if (r.sources.isNotEmpty()) emit(RunEvent.Sources(now(), r.sources))
    return if (missing.isEmpty()) TaskState.Succeeded(answer, r.verified, r.note, r.sources, reviewed = r.reviewed)
    else TaskState.Succeeded(answer, verified = false, note = UNCONFIRMED_NOTE + missing.joinToString("", ""), sources = r.sources, unconfirmed = missing)
}

/**
 * Steps用完后Last给一轮,Tools只剩 end_not_done:Done就用TextAnswer(照样核对,但不再退回,没对Up的标成未确认),
 * 做不成就如实Speak查过什么。这一轮什么也没给(or被截断)仍算Steps用完。
 */
internal suspend fun AgentLoop.finalTurn(
    task: String, history: MutableList<Message>, specs: List<ToolSpec>, step: Int, labels: Map<String, String>, place: Place?, recorder: ActionRecorder,
    facts: ReviewFacts, inbox: RunInbox?, progress: TaskProgressTracker, closeout: Closeout = Closeout.StepLimit,
): TaskState {
    fun acceptProgress(parsed: CompletionPlanBlock.Extracted) = progress.acceptParsed(parsed, step)
    TurnPolicy.closeout(closeout, progress.state(step)).let { history += ctx.notice(it.source, it.text) }
    repeat(3) { attempt ->
        appendSteers(history, inbox)
        appendRuntimeState(history, place, labels, step, progress.pending(step))
        _state.value = TaskState.Running(step, " ", progress = progress.state(step))
        val asked = now()
        val (reply, used) = try {
            caller.askRouted(history, TurnPolicy.finalTools(specs, tools::verb), step, onText = previewFor(step))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return StopRules.closeoutFailed(closeout, maxSteps)
        }
        val rawText = reply.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }.trim()
        val parsed = CompletionPlanBlock.extract(rawText)
        parsed.stage?.let { stages?.reported(it) }
        acceptProgress(parsed)
        val text = parsed.text
        history += Message(Role.Assistant, cleanReplyParts(reply.parts, text), Author.Vexia Zovex)
            .also { caller.noteReply(it, used, reply.usage) }
        val calls = ReplyCalls(reply.parts, ::acceptProgress)
        val call = calls.actions.firstOrNull { tools.verb(it.name) in TurnPolicy.FINAL_VERBS }
        val retryWaitMs = caller.lastRetryWaitMs
        val repliedAtMs = now()
        val latencyMs = repliedAtMs - asked - retryWaitMs
        emit(RunEvent.ModelReply(
            now(), step, RunEvent.clip(Redactor.text(text)), call?.name, call?.let { Redactor.args(tools.verb(it.name), it.argsJson, secretField = false) },
            reply.usage?.inputTokens, reply.usage?.outputTokens, reply.usage?.cachedInputTokens, latencyMs, retryWaitMs = retryWaitMs,
            model = used.name, role = if (caller.recordRoles) caller.roleOf(used) else null,
            group = caller.groupOf(used), repliedAtMs = repliedAtMs,
        ))
        // 收尾Model也可能正在Generate时收到插话。最多重答两次，其余交给Down一任务。
        if (attempt < 2 && inbox?.hasSteers() == true) {
            if (!calls.isEmpty) history += calls.results()
            if (keepFinished(history, inbox)) return@repeat
        }
        if (call == null) {
            if (calls.action == null && !calls.isEmpty && text.isEmpty()) {
                history += calls.results()
                return@repeat
            }
            if (calls.action != null || text.isEmpty() || reply.stopReason == StopReason.MaxTokens) return StopRules.closeoutFailed(closeout, maxSteps)
            return conclude(task, text, step, facts, history = null)!!
        }
        val started = now()
        // 只剩Discard,不Change变Phone
        val exec = tools.executeRead(call)
        recorder.result(step, call.name, tools.verb(call.name), exec.content, exec.record, null, null, now() - started, "model", call.id)
        return StopRules.afterFinalTurn(exec.outcome, maxSteps)
    }
    return StopRules.closeoutFailed(closeout, maxSteps)
}

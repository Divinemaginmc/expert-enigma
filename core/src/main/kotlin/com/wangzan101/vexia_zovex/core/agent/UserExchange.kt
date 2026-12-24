package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.action.ConfirmChoice
import com.wangzan101.vexia_zovex.core.action.Refusals
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate
import com.wangzan101.vexia_zovex.core.safety.gate.DeclareResult
import com.wangzan101.vexia_zovex.core.safety.gate.TargetAppRestoreFailed
import com.wangzan101.vexia_zovex.core.general.RequestConfirmation
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.tool.HandBack
import com.wangzan101.vexia_zovex.core.tool.HandBackOutcome
import com.wangzan101.vexia_zovex.core.tool.Outcome
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.DeliveryState
import com.wangzan101.vexia_zovex.core.run.Interaction
import com.wangzan101.vexia_zovex.core.run.LocalInteraction
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunProvenance
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * 等User:Answer追问", "交回接管", "Answer确认。Wait期间对外ShowWait的Status,等完Use回 [running](由Calls方给);
 * User的决定(or超时", "Skipped)做成这次Calls的Tools结果。界面经 [answerInput] 一类方法把User的Answer交进来。
 */
internal class UserExchange(
    private val tools: ToolDispatcher,
    private val confirmations: ConfirmationGate?,
    /** 等UserAnswer确认的时限,到时按Decline;为 null 时一直等。 */
    private val confirmTimeoutMs: Long?,
    private val inputTimeoutMs: Long,
    /** User本次Speak的话(memory_save 的引文校验用);不收集时为 null。 */
    private val utterances: () -> UserUtterances?,
    private val setState: (TaskState) -> Unit,
    private val emit: (RunEvent) -> Unit,
    private val now: () -> Long,
) {
    private var threadId = "local"
    private var provenance = RunProvenance()
    private var interaction: Interaction = LocalInteraction
    @Volatile var activeAsk: Delivery.Ask? = null
        private set
    @Volatile private var takeoverReply: CompletableDeferred<HandBack>? = null
    @Volatile private var inputReply: CompletableDeferred<String>? = null
    @Volatile private var confirmationReply: CompletableDeferred<ConfirmChoice>? = null
    /** AnswerUse成给Model的Look(带着User屏幕时Use成Speak明,见 [UserScreenTurns.asText]);Default原样。 */
    var answerText: suspend (String) -> String = { it }

    fun begin(thread: String, run: RunProvenance, channel: Interaction = LocalInteraction) {
        threadId = thread
        provenance = run
        interaction = channel
        activeAsk = null
    }

    private fun ask(kind: Delivery.Ask.Kind, text: String): Delivery.Ask =
        Delivery.Ask(UUID.randomUUID().toString(), threadId, UUID.randomUUID().toString(), kind, text)

    private suspend fun announce(ask: Delivery.Ask): DeliveryState {
        activeAsk = ask
        return interaction.publish(ask)
    }

    private fun resolve(ask: Delivery.Ask) {
        if (activeAsk?.askId == ask.askId) activeAsk = null
        interaction.resolved(ask.askId)
    }

    private fun matches(id: String?): Boolean = id == null || activeAsk?.askId == id

    fun resumeAfterTakeover(result: HandBack, askId: String? = null): Boolean =
        if (matches(askId)) takeoverReply?.complete(result) ?: false else false

    /** None在等的问题(已超时", "已答过)时Back false。 */
    fun answerInput(text: String, askId: String? = null): Boolean =
        if (matches(askId)) inputReply?.complete(text) ?: false else false

    /** 渠道的NewInstructions取代旧提问：Until这次Wait，不让旧任务None限占着会话。 */
    fun cancelInput(askId: String): Boolean {
        val ask = activeAsk
        if (ask?.askId != askId || ask.kind != Delivery.Ask.Kind.Input) return false
        val pending = inputReply ?: return false
        pending.cancel()
        return true
    }

    fun answerConfirmation(choice: ConfirmChoice, askId: String? = null): Boolean =
        if (matches(askId)) confirmationReply?.complete(choice) ?: false else false

    /** 任务Until:不再等任何Answer。 */
    fun clear() {
        takeoverReply = null
        inputReply = null
        confirmationReply = null
        activeAsk = null
    }

    /** 等UserAnswer追问,最多 [inputTimeoutMs];超时Back null。User的Answer可能是CAPTCHA一类,不记。 */
    suspend fun awaitAnswer(prompt: String, options: List<String>?): String? {
        if (provenance.attendance == Attendance.Unattended) return null
        val pending = CompletableDeferred<String>().also { inputReply = it }
        val ask = ask(Delivery.Ask.Kind.Input, prompt)
        activeAsk = ask
        setState(TaskState.WaitingInput(prompt, options))
        emit(RunEvent.State(now(), "waiting_input", detail(prompt)))
        return try {
            if (announce(ask) == DeliveryState.Failed) null
            else withTimeoutOrNull(inputTimeoutMs) { pending.await() }
        } finally {
            inputReply = null
            resolve(ask)
        }.also { if (it == null) emit(RunEvent.State(now(), "no_answer", detail(prompt))) else utterances()?.add(UserWords.said(com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage.parse(it).words, tools)) }?.let { answerText(it) }
    }

    suspend fun input(o: Outcome.Input, running: TaskState): ToolExecution {
        val answer = awaitAnswer(o.prompt, o.options)
        // User在任务里给的事实也是Check的依据
        answer?.let { tools.noteUserAnswer(o.prompt, it) }
        setState(running)
        return ToolExecution(buildJsonObject {
            if (answer != null) { put("ok", true); put("answer", answer) }
            else { put("ok", false); put("error", "no_answer"); put("message", INPUT_TIMEOUT_MESSAGE); put("recoverable", true); put("counts_as_failure", false) }
        })
    }

    /** 等User交回;只有User主动Cancel task(aborted)时Back null。None人在场", "子任务or送达Error时Back结构化结果,让Model调整StrategyorSpeak明阻塞。 */
    suspend fun takeover(o: Outcome.Takeover, running: TaskState): ToolExecution? {
        if (provenance.attendance == Attendance.Unattended || provenance.origin == RunOrigin.Child) {
            return unavailableTakeover(o, running, UNATTENDED_TAKEOVER_MESSAGE, durationMs = 0L)
        }
        val pending = CompletableDeferred<HandBack>().also { takeoverReply = it }
        val ask = ask(Delivery.Ask.Kind.Takeover, o.message)
        activeAsk = ask
        setState(TaskState.WaitingTakeover(o.reason, o.message, o.item, o.amount, o.address))
        val since = now()
        val back = try {
            if (announce(ask) == DeliveryState.Failed) null
            else {
                emit(RunEvent.State(now(), "waiting_takeover", detail(o.message)))
                pending.await()
            }
        } finally { takeoverReply = null; resolve(ask) } ?: return unavailableTakeover(
            o, running, TAKEOVER_DELIVERY_FAILED_MESSAGE, durationMs = now() - since,
        )
        back.note?.let { utterances()?.add(it) }
        tools.noteTakeover(o.reason, back)
        val outcome = if (back.userFinished && back.outcome == HandBackOutcome.complete) "user_finished" else back.outcome.name
        emit(RunEvent.Takeover(now(), o.reason, outcome, back.durationMs ?: (now() - since), back.inputCount))
        if (back.outcome == HandBackOutcome.aborted) return null
        setState(running)
        return ToolExecution(buildJsonObject {
            put("outcome", back.outcome.name)
            if (back.outcome == HandBackOutcome.complete) {
                put("ok", back.appReturnFailure == null)
                put("durationMs", back.durationMs ?: (now() - since))
                back.inputCount?.let { put("inputCount", it) }
                back.stoppedAt?.let { put("stoppedAt", it) }
                back.url?.let { put("url", it) }
                put("note", HANDBACK_NOTE)
                if (back.userFinished) { put("userFinished", true); put("instruction", USER_FINISHED_PROMPT) }
                back.note?.takeIf { it.isNotBlank() }?.let { put("userNote", it) }
            } else {
                put("ok", false)
                put("reason", if (back.outcome == HandBackOutcome.skipped) "takeover_skipped" else "takeover_timeout")
                put("counts_as_failure", false)
                put("note", NO_HANDBACK_NOTE)
            }
            back.appReturnFailure?.let {
                put("error", TargetAppRestoreFailed.CODE)
                put("message", it)
                put("recoverable", true)
                put("counts_as_failure", false)
            }
        })
    }

    private fun unavailableTakeover(o: Outcome.Takeover, running: TaskState, message: String, durationMs: Long): ToolExecution {
        tools.noteTakeoverUnavailable(o.reason)
        emit(RunEvent.Takeover(now(), o.reason, "unavailable", durationMs, null))
        setState(running)
        return ToolExecution(buildJsonObject {
            put("ok", false)
            put("outcome", "unavailable")
            put("error", TAKEOVER_UNAVAILABLE)
            put("reason", TAKEOVER_UNAVAILABLE)
            put("message", message)
            put("recoverable", false)
            put("counts_as_failure", false)
            put("note", NO_HANDBACK_NOTE)
        })
    }

    /** 申报和前台对得Up就等UserAnswer(到时限按Decline,可Cancel);Tools结果就是User的决定。 */
    suspend fun confirm(o: Outcome.Confirm, step: Int, running: TaskState): ToolExecution {
        val g = confirmations ?: return ToolExecution(buildJsonObject {
            put("ok", false); put("error", "unknown_tool"); put("tool", RequestConfirmation.name)
            put("message", Feedback["confirmation_unavailable"]); put("recoverable", true)
        })
        val r = o.request
        fun event(decision: String?) = RunEvent.Confirmation(now(), r.action.name, detail(r.target), detail(r.content), r.amount?.let(::detail), decision)
        fun error(code: String, message: String, recoverable: Boolean) = ToolExecution(buildJsonObject {
            put("ok", false); put("error", code); put("message", message)
            put("recoverable", recoverable); put("counts_as_failure", false)
        })
        when (g.declare(r, o.foregroundApp, o.taskWide)) {
            DeclareResult.Mismatch -> {
                emit(event("mismatch"))
                return ToolExecution(buildJsonObject {
                    put("ok", false); put("error", "confirmation_mismatch")
                    put("message", Feedback.format("confirm_app_mismatch", "app" to r.app, "foreground" to (o.foregroundApp ?: "unknown")))
                    put("recoverable", true)
                })
            }
            DeclareResult.Declined -> {
                emit(event("declined_before"))
                return error("confirmation_declined", CONFIRMATION_DECLINED, recoverable = false)
            }
            DeclareResult.Unsupported -> return error("payment_requires_takeover", Refusals.PAYMENT_TAKEOVER, recoverable = true)
            DeclareResult.Pending -> Unit
        }
        // Pay只在PhoneUp", "有人在时Approve:渠道", "Scheduled", "MCP 发起的任务不问
        if (o.payment && (provenance.origin != RunOrigin.Ui || provenance.attendance == Attendance.Unattended)) {
            g.decide(ConfirmChoice.Deny, step)
            emit(event("declined_remote"))
            return error("confirmation_declined", CONFIRMATION_DECLINED, recoverable = false)
        }
        // Tools声明要问的(拨号", "ResetClear):PhoneUp问;机主私聊里的任务在那段私聊里问;Scheduled task问机主绑定的渠道。
        // 问不到人(None绑定渠道的Scheduled task", "群聊", "Computer", "子任务)就不做,告诉Model这一步在等机主Approve
        val reachable = provenance.ownerTask &&
            if (provenance.origin == RunOrigin.Ui) provenance.attendance != Attendance.Unattended else interaction.remote
        if (!reachable) {
            g.decide(ConfirmChoice.Deny, step)
            emit(event("unreachable"))
            return ToolExecution(Refusals.unavailable())
        }
        val pending = CompletableDeferred<ConfirmChoice>().also { confirmationReply = it }
        val ask = ask(Delivery.Ask.Kind.Confirm, listOfNotNull(r.target.takeIf { it.isNotBlank() && it !in r.content }, r.content, r.amount)
            .joinToString(" "))
        activeAsk = ask
        setState(TaskState.WaitingConfirmation(r, o.taskWide))
        emit(event(null))
        // 没人Answer(不在Phone旁)就按Decline,绝不AutomaticApprove
        val timeout = if (provenance.attendance == Attendance.Reachable || interaction.remote) confirmTimeoutMs ?: 15 * 60_000L else confirmTimeoutMs
        val answer = try {
            if (announce(ask) == DeliveryState.Failed) null
            else if (timeout == null) pending.await() else withTimeoutOrNull(timeout) { pending.await() }
        } finally { confirmationReply = null; resolve(ask) }
        val choice = answer ?: ConfirmChoice.Deny
        g.decide(choice, step)
        setState(running)
        emit(event(when {
            answer == null -> "timed_out"
            choice == ConfirmChoice.Task && o.taskWide -> "approved_for_task"
            choice.approved -> "approved"
            else -> "declined"
        }))
        return if (choice.approved) ToolExecution(buildJsonObject { put("ok", true); put("approved", true); put("message", CONFIRMATION_APPROVED) })
        else error("confirmation_declined", CONFIRMATION_DECLINED, recoverable = false)
    }

    private fun detail(s: String) = RunEvent.clip(Redactor.text(s))

    companion object {
        val INPUT_TIMEOUT_MESSAGE: String get() = Feedback["no_answer_message"]
        val HANDBACK_NOTE: String get() = Feedback["handback_note"]
        val NO_HANDBACK_NOTE: String get() = Feedback["no_handback_note"]
        val USER_FINISHED_PROMPT: String get() = Feedback["user_finished_prompt"]
        val CONFIRMATION_DECLINED: String get() = Feedback["confirmation_declined"]
        val CONFIRMATION_APPROVED: String get() = Feedback["confirmation_approved"]
        internal const val TAKEOVER_UNAVAILABLE = "takeover_unavailable"
        internal const val UNATTENDED_TAKEOVER_MESSAGE =
            "This run cannot hand control to the user because no user is present. Try another way, or call end_not_done explaining what blocked the task."
        internal const val TAKEOVER_DELIVERY_FAILED_MESSAGE =
            "Could not deliver the takeover request to the user. Try another way, or call end_not_done explaining what blocked the task."
    }
}

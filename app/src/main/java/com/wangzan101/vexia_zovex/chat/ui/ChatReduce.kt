package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.uiLocale
import com.wangzan101.vexia_zovex.task.ConfirmationCopy
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.core.agent.AttachmentLines
import com.wangzan101.vexia_zovex.core.agent.Conversation
import com.wangzan101.vexia_zovex.core.agent.RunProgress
import com.wangzan101.vexia_zovex.core.agent.StopSummary
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.task.TaskGate
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.task.REMINDER_RUN_PREFIX
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.task.SteerState
import kotlinx.coroutines.flow.map
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy

/** 把任务Status和运行事件折成Chat卡片Up的一问一答(纯函数)。 */
internal object ChatReduce {
    internal fun TaskState.active() = when (this) {
        TaskState.Idle, is TaskState.Succeeded, is TaskState.Failed, TaskState.Cancelled -> false
        else -> true
    }

    internal fun ExchangeStatus.active() = when (this) {
        is ExchangeStatus.Done, is ExchangeStatus.Failed, is ExchangeStatus.Cancelled -> false
        else -> true
    }

    internal fun ExchangeStatus.needsUser() =
        this is ExchangeStatus.NeedsTakeover || this is ExchangeStatus.NeedsInput || this is ExchangeStatus.Paused ||
            this is ExchangeStatus.NeedsConfirmation

    internal fun reduce(ex: Exchange, s: TaskState, appLabel: (String) -> String = { it }, toolLabel: (String) -> String = { it }): Exchange =
        state(ex, s, appLabel).let {
            it.copy(steps = rows(it, toolLabel, appLabel))
        }

    /**
     * 正On it的一件事此刻要You动手的那张卡片(接管", "Approve一次", "要You先办OK一件事),和Chat页一问一答里的同一种;
     * 不是这几种(Package括Queue", "锁屏AutomaticResume)为 null。主Chat的问题卡用它,按钮直接作用于那一件。
     */
    internal fun needStatus(s: TaskState, appLabel: (String) -> String): ExchangeStatus? = when (s) {
        is TaskState.WaitingTakeover -> ExchangeStatus.NeedsTakeover(s.reason, s.message, s.item, s.amount, s.address)
        is TaskState.WaitingConfirmation -> ExchangeStatus.NeedsConfirmation(
            ConfirmationCopy.title(s.request), ConfirmationCopy.detail(s.request, appLabel(s.request.app)),
            ConfirmationNotifier.requestKey(s), s.taskWide,
        )
        is TaskState.Held -> if (s.reason == TaskGate.LOCKED || s.reason.queued || s.reason.waitingSeat) null else ExchangeStatus.Paused(s.reason.why, s.reason.resumable)
        else -> null
    }

    internal fun state(ex: Exchange, s: TaskState, appLabel: (String) -> String): Exchange =
        stateOf(ex, s, appLabel).let { if (s is TaskState.Held && s.reason.waitingSeat) it else it.copy(seatHolder = null) }

    private fun stateOf(ex: Exchange, s: TaskState, appLabel: (String) -> String): Exchange = when (s) {
        TaskState.Idle -> ex
        is TaskState.Running -> {
            val goals = (s.progress as? RunProgress.Task)?.goals
            // 正在调 MCP 先Speak哪个Connection器,盖过Model写的话
            val progress = s.mcpConnector?.let(StatusCopy::callingMcp) ?: s.progress?.takeIf { goals == null }?.let(StatusCopy::progress)
            // 「在做什么」先用Model随Calls写的话,None再用Calls里的用意
            val said = (s.narration ?: s.reason)?.takeIf(String::isNotBlank)
            val waiting = progress == null && s.tool == null && said == null
            ex.copy(
                status = ExchangeStatus.Working, waitingForModel = waiting, draft = s.preview,
                line = if (waiting) " " else progress ?: said.orEmpty(),
                notes = if (s.step > 0 && said != null) ex.notes + (s.step to said) else ex.notes,
            )
        }
        // 等Phone座位:仍Working,那一行写在等谁
        is TaskState.Held -> if (s.reason.waitingSeat) {
            ex.copy(status = ExchangeStatus.Working, waitingForModel = false, draft = null, line = s.reason.why, seatHolder = s.reason.ref)
        } else ex.copy(
            // 等Capabilities的前置条件:锁屏时AutomaticResume;Queue等From;其余能点Resume的才给Resume
            status = when {
                s.reason == TaskGate.LOCKED -> ExchangeStatus.WaitingUnlock
                s.reason.queued -> ExchangeStatus.Queued(s.reason.why)
                else -> ExchangeStatus.Paused(s.reason.why, s.reason.resumable)
            },
            waitingForModel = false, draft = null,
        )
        is TaskState.WaitingTakeover ->
            ex.copy(status = ExchangeStatus.NeedsTakeover(s.reason, s.message, s.item, s.amount, s.address), waitingForModel = false, draft = null)
        is TaskState.WaitingInput -> ex.copy(status = ExchangeStatus.NeedsInput(s.prompt, s.options), waitingForModel = false, draft = null)
        is TaskState.WaitingConfirmation -> ex.copy(
            waitingForModel = false,
            draft = null,
            status = ExchangeStatus.NeedsConfirmation(
                ConfirmationCopy.title(s.request), ConfirmationCopy.detail(s.request, appLabel(s.request.app)),
                ConfirmationNotifier.requestKey(s), s.taskWide,
            ),
        )
        // Answer原样Show(不再有Model写的依据段);Source由Run records里代码Remember的那份给出
        is TaskState.Succeeded -> ex.copy(status = ExchangeStatus.Done(s.answer.trim(), null, s.verified, s.note, s.unconfirmed, s.reviewed),
            waitingForModel = false, draft = null, line = " ")
        is TaskState.Failed -> ex.copy(status = ExchangeStatus.Failed(s.reason), waitingForModel = false, draft = null, line = " ")
        TaskState.Cancelled -> ex.copy(status = ExchangeStatus.Cancelled(), waitingForModel = false, draft = null, line = " ")
    }

    /**
     * 步骤列表:每件实际做过的事一行。Read类只在知道读的是哪里时出现,连着读同一处合成一行(「看了WeChat的Chat列表」);
     * 动作写「Tap · WeChat」,那一步Model写了话就用它的话;Failed只SpeakFailed,不Show错误码。
     * Last一行的Status跟着这一问一答:在跑", "等You", "Until。
     */
    /** Could not finish it的一步Down面那行Small字:按规矩没收的Speak原因,其余Speak「Failed」。 */
    internal fun failedLabel(a: RunEvent.Activity) = ChatCopy.declinedLabel(a.effect) ?: tr(R.string.step_failed)

    internal fun rows(ex: Exchange, toolLabel: (String) -> String, appLabel: (String) -> String): List<StepRow> {
        val out = mutableListOf<StepRow>()
        val said = mutableSetOf<Int>()
        for (a in ex.activities) {
            val where = a.target?.let { where(it, appLabel) }
            val mcp = a.mcpConnector?.let(StatusCopy::calledMcp)
            if (mcp != null) {
                // 经 MCP 的Calls单列一行SpeakConnection器;Error也看得出是哪个Connection器
                out += StepRow(a.step, mcp, if (a.failed) failedLabel(a) else " ", StepState.Ok)
            } else if (a.kind == "observe") {
                // 读OK了却不知道读的是哪里:不列;没读成的照样列出来
                if (where == null && !a.failed) continue
                val text = if (where == null) toolLabel(a.label)
                    else a.title?.takeIf(String::isNotBlank)?.let { tr(R.string.step_viewed_part, where, it) } ?: tr(R.string.step_viewed, where)
                val subtitle = if (a.failed) failedLabel(a) else " "
                val last = out.lastOrNull()
                if (last?.title != text || last.subtitle != subtitle) out += StepRow(a.step, text, subtitle, StepState.Ok)
            } else {
                val reason = if (said.add(a.step)) ex.notes[a.step].orEmpty() else " "
                val title = listOfNotNull(toolLabel(a.label), where).joinToString(" · ")
                out += StepRow(a.step, title, if (a.failed) failedLabel(a) else " ", StepState.Ok, reason)
            }
        }
        if (out.isEmpty()) return out
        val last = when (ex.status) {
            ExchangeStatus.Working -> StepState.Run
            is ExchangeStatus.Done -> StepState.Ok
            is ExchangeStatus.Failed, is ExchangeStatus.Cancelled -> StepState.Dim
            else -> StepState.Wait
        }
        out[out.lastIndex] = out.last().copy(state = last)
        return out
    }

    /** 活动对象给人看的Speak法:Package名Use成 App 名,Web只留域名(Open web pageError时对象可能是带查询参数的整条URL)。 */
    internal fun where(target: String, appLabel: (String) -> String): String? = when {
        target.isBlank() -> null
        target.startsWith(SITE_PREFIX) -> target.removePrefix(SITE_PREFIX)
        target.startsWith("https://") || target.startsWith("http://") -> runCatching { java.net.URI(target).host }.getOrNull()
        com.wangzan101.vexia_zovex.core.tool.PACKAGE_NAME_RE.matches(target) -> appLabel(target)
        else -> target
    }

    internal fun fromTurn(t: Turn): Exchange {
        // 前台写的一轮(Chat", "通话里前台回的话,和它的汇报):画成前台的一行,派出的任务各画一张卡片
        if (DeskTurn.isDesk(t)) {
            val status = DeskTurn.failure(t)?.let { ExchangeStatus.Failed(it) } ?: ExchangeStatus.Done(t.outcome, null)
            return Exchange(t.userText, emptyList(), status, live = false, runId = t.runId, deskReply = t.outcome, deskTasks = t.deskTasks,
                callId = t.callId, atMs = t.atMs, miniapps = t.miniapps, photos = t.photos, videos = t.videos, audios = t.audios,
                edited = t.edited, editHistory = t.editHistory, via = t.via)
        }
        val status = when (t.status) {
            "succeeded" -> answerParts(t.outcome).let { (a, e) -> ExchangeStatus.Done(a, e) }
            // 固定提醒的回执还未确认,正文已有UnknownNotes。它None经过AnswerCheck,不加「办完了」。
            "unverified" -> if (t.runId?.startsWith(REMINDER_RUN_PREFIX) == true) {
                ExchangeStatus.Done(t.outcome, null, verified = false, reviewed = false)
            } else answerParts(t.outcome).let { (a, e) ->
                ExchangeStatus.Done(a, e, verified = false, note = t.note, unconfirmed = t.unconfirmed)
            }
            "cancelled" -> {
                val rawSummary = Conversation.stopSummary(t)
                val summary = rawSummary?.let {
                    StopSummary.localizeCancelledHeader(it, uiLocale().toLanguageTag())
                }
                ExchangeStatus.Cancelled(summary)
            }
            else -> ExchangeStatus.Failed(t.outcome)
        }
        return Exchange(t.userText, emptyList(), status, live = false, runId = t.runId,
            memoryNotes = t.memoryNotes, usedMemory = t.usedMemory, skillNotes = t.skillNotes,
            audios = t.audios,
            photos = t.photos,
            videos = t.videos,
            miniapps = t.miniapps,
            keptPage = t.keptPage, keptPageClosed = t.keptPageClosed, atMs = t.atMs, edited = t.edited, editHistory = t.editHistory,
            steers = t.steers.mapIndexed { i, text ->
                SteerNote("turn-$i", text, SteerState.Joined, t.interruptedReplies.getOrNull(i)?.takeIf(String::isNotEmpty),
                    t.finishedReplies.getOrNull(i)?.takeIf(String::isNotEmpty))
            })
    }

    /** Messages末尾每个Attachments一行:「Attachments:/workspace/inbox/<Name>(<LargeSmall>)」;[files] 是Copy进Workspace后的 (路径, 字节数)。 */
    internal fun withAttachments(text: String, files: List<Pair<String, Long>>): String =
        AttachmentLines.composeBytes(text, files)

    fun sizeLabel(bytes: Long): String = AttachmentLines.sizeLabel(bytes)
}

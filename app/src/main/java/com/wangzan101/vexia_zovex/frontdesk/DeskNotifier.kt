package com.wangzan101.vexia_zovex.frontdesk

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.GeneratedAudio
import com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto
import com.wangzan101.vexia_zovex.core.agent.GeneratedVideo
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.frontdesk.ActionKind
import com.wangzan101.vexia_zovex.core.frontdesk.DeskEvent
import com.wangzan101.vexia_zovex.core.frontdesk.DeskReport
import com.wangzan101.vexia_zovex.core.frontdesk.DeskSink
import com.wangzan101.vexia_zovex.core.frontdesk.ReportPolicy
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppMark
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.ui.MarkdownModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/** Background任务Recent一轮留给汇报那一行的东西,见 [DeskNotifier.taskOutput]。 */
data class TaskOutput(
    val files: List<SharedFile> = emptyList(),
    val miniapps: List<MiniAppMark> = emptyList(),
    val photos: List<GeneratedPhoto> = emptyList(),
    val videos: List<GeneratedVideo> = emptyList(),
    val audios: List<GeneratedAudio> = emptyList(),
)

/** 一条要Send去的前台Notifications:点开进 [conversationId];[needsYou] 为 true 时走「Needs you」频道。 */
data class DeskNotice(val conversationId: String, val title: String, val text: String, val needsYou: Boolean)

/**
 * None入口在线时前台的兜底:收尾了的汇报作为一行前台回话(`status = desk_report`)写回会话;哪些再发一条Notifications由
 * [ReportPolicy.notifies] 定(收尾了的", "前置条件不满足的发;From", "Queue", "进度不发;要Answer", "确认", "接管的由任务自己那条
 * 带按钮的Notifications提醒,这里不再发)。
 * 写哪些行:只写收尾的——Done写Background给的完整结果原文,Could not finish it写「这件:Could not finish it…」一句。From", "Queue", "进度", "Needs you不写
 * (Chat页的进度条和问题卡看的是任务的RealtimeStatus,不靠会话里的行)。写Down的行带Up那件任务Recent一轮Export的Files", "存和写过的Mini apps", "Generate的图和音Video([taskOutput]),
 * Open会话时Down面出Files卡片", "Mini apps卡片", "Photo和音Video,和页面开着时写的一样。前台正跟着的那次运行收尾时任务不再自己发「Task done」
 * ([DeskRegistry.reportsEnding]),所以一件任务办完只有这一条。
 * 只有这条会话None入口接着时才会走到这里(User没在看它),所以不管 Vexia Zovex 在不在前台都发。
 */
class DeskNotifier(
    private val conversations: ConversationStore,
    private val notify: (DeskNotice) -> Unit,
) : DeskSink {
    override suspend fun record(conversationId: String, report: DeskReport) {
        val event = report.event
        if (event is DeskEvent.Queued) return
        val line = line(event)
        val outcome = rowText(report)
        if (outcome != null) withContext(Dispatchers.IO) {
            val output = taskOutput(conversations, event.taskId)
            conversations.append(conversationId, Turn(userText = " ", outcome = outcome, status = STATUS,
                runId = DeskTurn.RUN_PREFIX + UUID.randomUUID(), deskTasks = listOf(event.taskId), miniapps = output.miniapps,
                photos = output.photos, videos = output.videos, audios = output.audios), output.files)
        }
        // 哪些发Notifications由 ReportPolicy 定
        if (!ReportPolicy.notifies(event)) return
        val needsYou = event is DeskEvent.NeedsAnswer || event is DeskEvent.NeedsAction
        // Notifications不渲染 Markdown:正文去掉记号;写回会话的那一行保留原文,Chat页照常渲染
        val text = MarkdownModel.toPlainText(line).ifBlank { line }
        notify(DeskNotice(conversationId, report.title, text, needsYou))
    }

    companion object {
        /** 前台兜底写回会话的那一行的Status。 */
        const val STATUS = DeskTurn.REPORT_STATUS
        private const val TAG = "VexiaZovexDesk"

        /**
         * 收尾的汇报写回会话的那一行:Done是完整结果原文(结果为空时退回「这件:Done」),Stop的是补写的交代原文,Could not finish it是「这件:…」一句再接Up已做完的进度;
         * From", "Queue", "进度", "Needs you不写行,为 null。
         */
        fun rowText(report: DeskReport): String? = when (val event = report.event) {
            is DeskEvent.Succeeded -> event.answer.trim().ifBlank { tr(R.string.desk_report_line, report.title, line(event)) }
            // Stop的:有交代就写交代原文(Stop前做到了哪)
            is DeskEvent.Cancelled -> event.note ?: tr(R.string.desk_report_line, report.title, line(event))
            // Could not finish it:那一句后面接UpError前已确认做完的进度
            is DeskEvent.Failed -> listOfNotNull(tr(R.string.desk_report_line, report.title, line(event)), event.progress).joinToString("\n")
            else -> null
        }

        /**
         * Background任务 [taskId](它的子会话)Recent一轮留Down的", "汇报那一行跟着画出来的东西:Export的Files(Files卡片),
         * 存的Mini apps和写进Mini apps的几批(Mini apps卡片", "「已记进…」那一行),Generate的图和音Video(Photo格子", "音Video卡片)。
         * 汇报时就记进汇报那一轮,任务之后被续聊也不会变成New一轮的东西。None", "读不到时为空。要读盘,别在主线程调。
         */
        fun taskOutput(conversations: ConversationStore, taskId: String): TaskOutput =
            runCatching { conversations.records(taskId).lastOrNull() }.getOrNull()
                ?.let { (turn, files) -> TaskOutput(files, turn.miniapps, turn.photos, turn.videos, turn.audios) } ?: TaskOutput()

        /** 一件任务这次变化的一句话(Don’t send任务名),按界面Language。 */
        fun line(event: DeskEvent): String = when (event) {
            is DeskEvent.Started -> tr(R.string.desk_report_started)
            is DeskEvent.Queued -> trPlural(R.plurals.queue_ahead, event.position)
            is DeskEvent.Progress -> event.line
            is DeskEvent.NeedsAnswer -> tr(R.string.desk_report_needs_answer, event.prompt)
            is DeskEvent.NeedsAction -> tr(when (event.kind) {
                ActionKind.Confirm -> R.string.desk_report_needs_confirm
                ActionKind.Takeover -> R.string.desk_report_needs_takeover
                ActionKind.Prerequisite -> R.string.desk_report_needs_prerequisite
            })
            is DeskEvent.Succeeded -> tr(R.string.desk_report_succeeded, event.answer)
            is DeskEvent.Failed -> tr(R.string.desk_report_failed, event.reason)
            is DeskEvent.Cancelled -> tr(R.string.desk_report_cancelled)
        }

        /** 用任务Notifications的频道Send去:Needs you的走「Needs you」,其余走结果频道;点开进那条会话。 */
        fun post(context: Context, notice: DeskNotice) {
            try {
                TaskService.ensureChannels(context)
                val channel = if (notice.needsYou) TaskService.CHANNEL_ATTENTION else TaskService.CHANNEL_RESULT
                context.getSystemService(NotificationManager::class.java).notify(TaskService.nextResultId(),
                    Notification.Builder(context, channel)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setContentTitle(notice.title)
                        .setContentText(notice.text)
                        .setStyle(Notification.BigTextStyle().bigText(notice.text))
                        .setContentIntent(TaskService.openApp(context, notice.conversationId))
                        .setAutoCancel(true)
                        .build())
            } catch (e: Exception) {
                // 发不出Notifications(NoneNotificationsPermissions等)时汇报已经写回会话,Open会话照样看得到。
                VexiaZovexLog.w(TAG, "could not post desk notice", e)
            }
        }
    }
}

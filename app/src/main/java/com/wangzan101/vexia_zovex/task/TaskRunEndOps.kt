package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.Service.STOP_FOREGROUND_REMOVE

import com.wangzan101.vexia_zovex.i18n.tr
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.memory.MemoryRuntime
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.Conversation
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import com.wangzan101.vexia_zovex.core.cap.web.KeptPageClose
import com.wangzan101.vexia_zovex.task.TaskService.Companion.openApp
import com.wangzan101.vexia_zovex.task.TaskService.Companion.ACTION_CLOSE_KEPT_PAGE
import com.wangzan101.vexia_zovex.task.TaskService.Companion.CHANNEL_PROGRESS
import com.wangzan101.vexia_zovex.task.TaskService.Companion.ID_PROGRESS
import com.wangzan101.vexia_zovex.task.TaskService.Companion.ID_KEPT
import com.wangzan101.vexia_zovex.task.TaskService.Companion.REQUEST_CLOSE_KEPT
import com.wangzan101.vexia_zovex.task.TaskService.Companion.TAG
import com.wangzan101.vexia_zovex.task.TaskService.Companion.cancel
import com.wangzan101.vexia_zovex.task.TaskService.Companion.answer

// 任务Server:运行Until收尾", "留着的页面与ConversationsRecords
/**
 * Stop之后写交代,记成这一轮的Answer(结局照旧是Cancel)。用进程级作用域在Background写:不挡着收尾", "Down一件事和再点Stop,Server退出也写完。
 * 写OKor写不成都从「正在Edit」里拿掉。
 */
internal fun TaskService.summarizeStop(run: TaskRun, runId: String, draft: String?, store: ConversationStore) {
    MemoryRuntime.of(this).scope.launch(store.meter(run.conversationId)) {
        try {
            val text = runCatching { run.stopSummary(draft) }.onFailure { VexiaZovexLog.w(TAG, "stop summary failed", it) }.getOrNull()
            if (text != null) withContext(Dispatchers.IO) {
                runCatching { store.updateTurn(run.conversationId, runId) { it.copy(outcome = text, outcomeSystemType = null) } }
                    .onFailure { VexiaZovexLog.w(TAG, "could not save stop summary", it) }
            }
        } finally {
            taskState._summarizing.update { it - runId }
            taskState._closing.update { it - run.conversationId }
        }
    }
}

/** ErrorNotifications仍只给短原因;Conversations里补Up已确认的进度,Down一次「Resume」不会把它当成没做过。 */
internal fun TaskService.summarizeFailure(run: TaskRun, runId: String, reason: String, store: ConversationStore) {
    MemoryRuntime.of(this).scope.launch {
        try {
            val text = runCatching { run.checkpointSummary() }
                .onFailure { if (it is CancellationException) throw it; VexiaZovexLog.w(TAG, "failure summary failed", it) }.getOrNull()
            if (text != null) withContext(Dispatchers.IO) {
                runCatching { store.updateTurn(run.conversationId, runId) { it.copy(outcome = reason + "\n" + text) } }
                    .onFailure { VexiaZovexLog.w(TAG, "could not save failure summary", it) }
            }
        } finally {
            taskState._closing.update { it - run.conversationId }
        }
    }
}

/** 任务收尾之后:都Until了就退出前台;还有别的任务就把前台交给它们,并放出Queue的任务。 */
internal fun TaskService.onRunEnded(run: TaskRun, store: ConversationStore) {
    val wasShown = taskState.shownRun === run
    val started = center.onEnded(run)
    // 收尾时替接班的拿着的屏幕锁交给第一个放出来的;None放出来的(排着的被Cancel", "同一Conversations还有任务在跑)就放开
    run.wakeHandoff?.let { lease ->
        run.wakeHandoff = null
        started.firstOrNull()?.let { it.wakeHandoff = lease } ?: lease.release()
    }
    publishRuns()
    if (wasShown) started.firstOrNull { it.conversationId == run.conversationId }?.show()
    // Conversations空出来就From留给它的Down一件,不等别的Conversations的任务
    val ready = center.takeReady(run.conversationId)
    if (center.runs().isEmpty()) {
        if (ready.isNotEmpty()) {
            ready.forEach(::startFollowUp)
            return
        }
        // 还留着一页在Background运行:前台NotificationsUse成它的,Server不退(进程靠它撑着);关掉时由 [onKeptPage] 退出
        val kept = keeper.page.value
        if (kept != null) {
            synchronized(notifyLock) {
                startForeground(ID_KEPT, keptNotification(kept))
                getSystemService(NotificationManager::class.java).cancel(id(ID_PROGRESS, run))
            }
            foreground = null
            taskState._busy.value = false
            return
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        // 先取编号再放开:放开之后才到的New任务会带来Update的编号,这里的 stopSelf 就不会把它停掉
        val id = lastStartId
        taskState._busy.value = false
        stopSelf(id)
        return
    }
    // 先Use成「Preparing」:放出来的任务可能正OK接过前台,Notifications不能还写着Queue
    started.forEach { it.dequeue() }
    if (foreground === run) center.running().firstOrNull()?.let { next ->
        foreground = next
        startInForeground(next, progressNotification(next, next.state.value))
    }
    synchronized(notifyLock) { getSystemService(NotificationManager::class.java).cancel(id(ID_PROGRESS, run)) }
    started.forEach {
        launch(it, store)
        refreshNotifications(it)
    }
    center.queued().forEachIndexed { i, q -> q.queue(i + 1) }
    center.running().forEach(::refreshNotifications)
    ready.forEach(::startFollowUp)
}

/**
 * 留着的那一页变了:还留着就发(orUse)它的常驻Notifications——None任务在跑时它就是前台Notifications;关掉了就撤掉Notifications,
 * 这时None任务就退出前台", "停掉Server。
 */
internal fun TaskService.onKeptPage(page: com.wangzan101.vexia_zovex.cap.web.KeptPage?) {
    val nm = getSystemService(NotificationManager::class.java)
    synchronized(notifyLock) {
        val idle = center.runs().isEmpty()
        if (page != null) {
            if (idle && foreground == null) startForeground(ID_KEPT, keptNotification(page)) else nm.notify(ID_KEPT, keptNotification(page))
            return
        }
        nm.cancel(ID_KEPT)
        if (!idle || taskState._busy.value) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(lastStartId)
    }
}

/** 留在Background的那一页的常驻Notifications:站点", "离Automatic关还剩多久(倒计时),按钮「Close page」「Open chat」。 */
internal fun TaskService.keptNotification(page: com.wangzan101.vexia_zovex.cap.web.KeptPage): Notification {
    val close = PendingIntent.getService(
        this, REQUEST_CLOSE_KEPT, Intent(this, TaskService::class.java).setAction(ACTION_CLOSE_KEPT_PAGE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return Notification.Builder(this, CHANNEL_PROGRESS)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(tr(R.string.kept_notif_title))
        .setContentText(page.host)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        // Time那里倒计时到Automatic关的那一刻(NotificationsText不会过时)
        .setWhen(page.closesAt).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        .setContentIntent(openApp(page.conversationId))
        .addAction(Notification.Action.Builder(null, tr(R.string.kept_close), close).build())
        .addAction(Notification.Action.Builder(null, tr(R.string.kept_open_chat), openApp(page.conversationId)).build())
        .build()
}

/**
 * 给Model的Up文里,留页那一轮的页面此刻是不是还开着:记着「留着」却已经不在了(Vexia Zovex Medium途退出过)的,按已关算。
 */
internal fun TaskService.withKeptState(t: Turn): Turn =
    if (t.keptPage != null && t.keptPageClosed == null && keeper.page.value?.runId != t.runId) t.copy(keptPageClosed = KeptPageClose.AppExit.wire) else t

/** 任务Until时记一轮,LaterMessages可带Up它作参考。写盘Error不影响Task results。 */
internal fun TaskService.recordTurn(store: ConversationStore, run: TaskRun, end: TaskState, runId: String?, files: List<SharedFile> = emptyList(),
    audios: List<com.wangzan101.vexia_zovex.core.agent.GeneratedAudio> = emptyList(),
    photos: List<com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto> = emptyList(),
    videos: List<com.wangzan101.vexia_zovex.core.agent.GeneratedVideo> = emptyList(),
    steers: List<String> = emptyList(), groups: List<String> = emptyList(), interrupted: List<String> = emptyList(),
    finished: List<String> = emptyList()) {
    val goal = run.shownGoal
    val turn = when (end) {
        // 没核对过的(Chat", "Answer里None可核对的Value)和核实过的一样记成 succeeded;核对过却Couldn’t verify的才记 unverified
        is TaskState.Succeeded -> if (end.doubtful) Turn(goal, end.answer, "unverified", end.note, unconfirmed = end.unconfirmed, verified = false)
            else Turn(goal, end.answer, "succeeded", verified = end.verified.takeIf { end.reviewed })
        is TaskState.Failed -> Turn(goal, end.reason, "failed")
        TaskState.Cancelled -> Turn(goal, Conversation.CANCELLED_OUTCOME, "cancelled", outcomeSystemType = "task_cancelled")
        else -> return
    }.copy(runId = runId, remoteTaskId = run.mcpExternalId, steers = steers, groups = groups, interruptedReplies = interrupted, finishedReplies = finished,
        audios = audios, photos = photos, videos = videos, miniapps = run.miniapps.value)
        // 这一轮留Down了一页:Remember站点(已经关了的连同原因),Conversations页那一轮Down面据此Show
        .let { t -> keeper.recordFor(runId)?.let { (host, closed) -> t.copy(keptPage = host, keptPageClosed = closed) } ?: t }
    // 带Up创建时的Conversations代次:Conversations在收尾前被删了的话,这一轮写不回去(不会把已删的Conversations写回来)
    runCatching { store.append(run.conversationId, turn, files, runEpoch = run.conversationEpoch) }
        .onFailure { VexiaZovexLog.w(TAG, "could not save conversation turn", it) }
}

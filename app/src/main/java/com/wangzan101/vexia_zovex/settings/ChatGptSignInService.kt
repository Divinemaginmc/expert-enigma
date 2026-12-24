package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.enterForeground
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.task.TaskService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Sign in with ChatGPT期间的前台Server:Vexia Zovex 退到Background", "User在Browser里Sign in时撑住进程,系统不冻结它,
 * 本机回调才有人接", "Use令牌不被耽误。只挂一条安静的Notifications,Up面能「Cancel」这次Sign in。
 * 不自己做事:Sign in跑在 [ChatGptSignIns] 里,这里看着它的 running,Sign in一Until(OK", "Error", "Cancel", "超时)就停。
 */
class ChatGptSignInService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val signIns get() = (application as VexiaZovexApp).chatGptSignIn
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TaskService.ensureChannels(this)
        // startForegroundService 之后必须尽Fast进前台,哪怕马Up就要停;进不了前台就此Stop,Sign in照常(只是少了这层保护)
        val foreground = enterForeground(
            NOTIFICATION_ID,
            onFailure = { VexiaZovexLog.w(TAG, "sign-in service could not enter the foreground", it) },
        ) { notification() }
        if (intent?.action == ACTION_CANCEL) signIns.cancel()
        if (!foreground) {
            stopSelf()
            return START_NOT_STICKY
        }
        watch?.cancel()
        watch = scope.launch {
            signIns.running.first { !it }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        // 进程没了Sign in也就没了,None重建
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val cancel = PendingIntent.getService(this, 1, Intent(this, ChatGptSignInService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, TaskService.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(signIns.noticeTitle ?: tr(R.string.chatgpt_signin_notif_title))
            .setContentText(signIns.noticeBody ?: tr(R.string.chatgpt_signin_notif_body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(TaskService.openApp(this))
            .addAction(Notification.Action.Builder(null, tr(R.string.cancel), cancel).build())
            .build()
    }

    companion object {
        private const val TAG = "VexiaZovexChatGpt"
        private const val ACTION_CANCEL = "com.wangzan101.vexia_zovex.chatgpt.CANCEL_SIGN_IN"
        /** 和任务", "Computer connection的Notifications错开。 */
        internal const val NOTIFICATION_ID = 30_002

        /** Sign inFrom时调(User刚点了Sign in,Vexia Zovex 在前台,可以开前台Server);开不了抛出,由Calls方Remember。 */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, ChatGptSignInService::class.java))
        }
    }
}

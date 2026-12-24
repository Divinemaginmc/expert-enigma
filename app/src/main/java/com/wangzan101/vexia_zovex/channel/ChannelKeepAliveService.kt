package com.wangzan101.vexia_zovex.channel

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.enterForeground
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.task.TaskService

/**
 * Remote渠道的保活前台Server:只把渠道的长Connection留在前台,任务照旧在 [TaskService] 里跑。
 * 每个渠道只给出登记 id", "Notifications编号", "Turn off动作和三句NotificationsText;启停规则全在这里:
 * - 进不了前台", "渠道没绑定or没Open([ChannelRuntime.sync] 为 false)时Stop,Back START_NOT_STICKY;
 * - Notifications用Apply统一的Small图标和Task progressNotifications频道,点Notifications回到Apply。
 */
abstract class ChannelKeepAliveService : Service() {
    /** [RemoteChannels] 里的渠道 id。 */
    protected abstract val channelId: String
    /** 和其它可能同时开着的前台Server错开的Notifications编号。 */
    protected abstract val notificationId: Int
    protected abstract val turnOffAction: String
    protected abstract val titleRes: Int
    protected abstract val bodyRes: Int
    protected abstract val turnOffRes: Int

    private val runtime: ChannelRuntime
        get() = checkNotNull((application as VexiaZovexApp).channels.runtimeFor(channelId)) { "Unregistered channel $channelId" }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TaskService.ensureChannels(this)
        if (intent?.action == turnOffAction) runtime.setEnabled(false)
        val foreground = enterForeground(
            notificationId,
            onFailure = { VexiaZovexLog.w(TAG, "$channelId service could not enter the foreground", it) },
        ) { notification() }
        if (!foreground || !runtime.sync()) {
            runtime.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runtime.stop()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val off = PendingIntent.getService(
            this,
            1,
            Intent(this, javaClass).setAction(turnOffAction),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, TaskService.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(tr(titleRes))
            .setContentText(tr(bodyRes))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(TaskService.openApp(this))
            .addAction(Notification.Action.Builder(null, tr(turnOffRes), off).build())
            .build()
    }

    private companion object {
        const val TAG = "VexiaZovexChannelService"
    }
}

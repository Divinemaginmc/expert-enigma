package com.wangzan101.vexia_zovex.mcp

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.enterForeground
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.task.TaskService

/**
 * Computer connectionOpen期间的前台Server:只为让进程在Background活着", "Port一直开着;收到的任务照旧交给 [TaskService] 去跑。
 * 任务Server没任务时会自己退出,所以监Listen不放在它里面。常驻Notifications只Show「Vexia Zovex Works运行」,不塞技术细节。
 * 被系统回收后会重建(START_STICKY);开关都关了就当场退出。清单里 stopWithTask=false:从Recent任务滑掉
 * Vexia Zovex 只Until界面,不跟着停掉监Listen(Computer connection要在Background一直可连,滑掉窗口不能等于关掉Computer connection)。
 *
 * ComputerVia USB debuggingOpen", "关掉 USB 方式也是起这个Server:清单里它对外开放,但要求Calls方持有
 * INTERACT_ACROSS_USERS_FULL。这个Permissions shell 有,普通 App 拿不到(只给系统签名和安装器,adb 也授不了),
 * 所以只有 `adb shell am start-foreground-service` 这样以 shell 身份发起的才起得了;Vexia Zovex 自己起不Restricted。
 * 以前台Server的方式起:安卓 12 起Background的 App 一般不能自己开前台Server,但由 shell 发起的启动不在此限。
 */
class McpService : Service() {
    private val runtime get() = (application as VexiaZovexApp).mcp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TaskService.ensureChannels(this)
        val applied = runCatching { McpModes.apply(intent?.action, runtime.settings, runtime.usb, runtime.relaySettings, runtime.tailscaleSettings) }
            .onFailure { VexiaZovexLog.w("VexiaZovexMcp", "could not update computer access settings", it) }.isSuccess
        // startForegroundService 之后必须尽Fast进前台,哪怕马Up就要退出;系统不让进前台时就此退出,不让进程崩
        val foreground = enterForeground(
            NOTIFICATION_ID,
            onFailure = { VexiaZovexLog.w("VexiaZovexMcp", "computer access service could not enter the foreground", it) },
        ) { notification() }
        val ready = foreground && applied && runCatching { runtime.sync() }
            .onFailure { VexiaZovexLog.w("VexiaZovexMcp", "could not start computer access", it) }.getOrDefault(false)
        if (!ready) {
            runtime.stopServer()
            runtime.usb.unpublish()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runtime.stopServer()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = TaskService.openApp(this)
        return Notification.Builder(this, TaskService.CHANNEL_COMPUTER)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(tr(R.string.mcp_notif_title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        /** 和任务Notifications(槽位编号", "结果编号段)错开。 */
        private const val NOTIFICATION_ID = 30_001
    }
}

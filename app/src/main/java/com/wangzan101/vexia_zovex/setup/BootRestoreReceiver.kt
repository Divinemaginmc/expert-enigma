package com.wangzan101.vexia_zovex.setup

import com.wangzan101.vexia_zovex.cap.phone.setup.BootRestoreHandler
import com.wangzan101.vexia_zovex.task.TriggerRuntime
import android.content.Context
import android.content.Intent
import android.app.AlarmManager

/**
 * 开机广播的入口:清单里登记的是这个全名;实NowPhoneCapabilities里。
 * App Update后([Intent.ACTION_MY_PACKAGE_REPLACED])和开机一样Restore附属Server,见 [BootRestoreHandler.isRestart]。
 */
class BootRestoreReceiver : BootRestoreHandler() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val restart = isRestart(intent.action)
        if (restart || intent.action == Intent.ACTION_TIME_CHANGED ||
            intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ||
            intent.action == Intent.ACTION_TIMEZONE_CHANGED) TriggerRuntime.rearm(context)
        // Use了Time zone:跟随DeviceTime zone的当地Time计划立刻按NewTime zone重算(内部会重New布置闹钟),显式钉了OtherTime zone的不动
        if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) TriggerRuntime.syncTimeZone(context)
        // 开机orUpdate后局域网那种Computer connection开着就重New监Listen(USB 那种不跨重启:Use了开机编号,这里已按关着算,Up次的Connection信息也清掉)
        // 连着崩时不Automatic拉起(UserOpen Vexia Zovex 时界面会补Up)
        if (restart && !com.wangzan101.vexia_zovex.diag.CrashGuard.crashLoop) (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).mcp.ensureRunning()
        // AI calls之前Settings过:把通话运行时拉起来,Built-in helperRestoreConnection后它会Automatic重做开机后丢掉的那一步。
        // Update不Use开机编号:本次开机OnOK也要拉起来
        if (restart) {
            val access = com.wangzan101.vexia_zovex.calls.CallTelecomAccess(context.applicationContext)
            if (access.preparedOnEarlierBoot() || access.ready()) (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).calls
        }
    }
}

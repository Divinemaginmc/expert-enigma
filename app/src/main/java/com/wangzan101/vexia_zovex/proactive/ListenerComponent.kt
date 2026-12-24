package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Notifications监Listen组件 [NoticeListenerService] 的启用。主动Capabilities和Mini apps的NotificationsData source共用这一个监Listen（同一个Notification access），
 * 两边都只经这里启用", "谁都不停用：清单里它Default是停用的（没用过这两样的人，系统「Notification access」列表里None Vexia Zovex），
 * 第一次要Time taken启用；之后不再停用——真机Up（Android 16）组件一停用，系统就把Notification access收回，
 * 一边关掉就会把另一边的Use权一起带走，再Open还得让User重NewGrant。
 */
object ListenerComponent {
    private const val TAG = "VexiaZovexProactive"

    fun of(context: Context): ComponentName = ComponentName(context.applicationContext, NoticeListenerService::class.java)

    /** 还没启用就启用；Error只记日志。 */
    fun enable(context: Context) {
        val component = of(context)
        val pm = context.applicationContext.packageManager
        runCatching {
            if (pm.getComponentEnabledSetting(component) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            }
        }.onFailure { VexiaZovexLog.w(TAG, "cannot enable the notification listener", it) }
    }
}

package com.wangzan101.vexia_zovex

import android.app.Notification
import android.app.Service
import android.os.Build
import android.content.pm.ServiceInfo

/**
 * Server进前台,OKBack true。安卓 [typeSince] 起带Up前台Server类型 [type](特殊Roles类从安卓 14 起要声明,Microphone类从安卓 11 起);
 * Earlier的系统Don’t send类型。系统不让进前台(Background启动被拒", "缺Permissions)时Back false 并交给 [onFailure],不让进程崩。
 * Notifications在里面建:建NotificationsError也算进不了前台。
 */
internal inline fun Service.enterForeground(
    id: Int,
    type: Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
    typeSince: Int = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
    onFailure: (Throwable) -> Unit = {},
    notification: () -> Notification,
): Boolean = runCatching {
    val shown = notification()
    if (Build.VERSION.SDK_INT >= typeSince) startForeground(id, shown, type) else startForeground(id, shown)
}.onFailure(onFailure).isSuccess

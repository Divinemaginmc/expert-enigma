package com.wangzan101.vexia_zovex.settings

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.PermissionCommands
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.SystemStatus
import com.wangzan101.vexia_zovex.settings.ui.SettingsFocusKey
import com.wangzan101.vexia_zovex.task.TriggerRuntime

/**
 * Settings › Permissions 一页列的系统Permissions:Vexia Zovex 一直要开着的那一类(用到时才问的Microphone", "Camera", "Photos", "Location", "Install update不在这里)。
 * 功能页不再各放一行Permissions,缺了只出一句Notes,点了跳到这一页对应那一行([focusKey])。
 */
enum class SystemPermission(val focusKey: String) {
    Accessibility(SettingsFocusKey.ACCESSIBILITY),
    Notifications(SettingsFocusKey.PERM_NOTIFICATIONS),
    Battery(SettingsFocusKey.SCREEN_OFF_BATTERY),
    ExactAlarm(SettingsFocusKey.SCREEN_OFF_ALARM),
    NotificationAccess(SettingsFocusKey.PERM_NOTIFICATION_ACCESS),
    Phone(SettingsFocusKey.PERM_PHONE),
    Contacts(SettingsFocusKey.PERM_CONTACTS);

    /** Vexia Zovex 干活一直要用的;其余是某个功能Open时才要。 */
    val always: Boolean get() = this in listOf(Accessibility, Notifications, Battery, ExactAlarm)
}

/** 开着", "部分开着(电池「Optimized」:能干活,只是可能被系统延后)", "没开。 */
enum class PermissionLevel { On, Partly, Off }

/**
 * 一行的Status:[used] 为 false 时是功能没开", "用不到,不算缺。
 * [lowered] 只用于Notifications:开着,但「Needs you」「Task results」有几类被调成不弹出,也算要处理。
 */
data class PermissionRow(val permission: SystemPermission, val level: PermissionLevel, val used: Boolean, val lowered: Int = 0) {
    val missing: Boolean get() = used && (level == PermissionLevel.Off || lowered > 0)
}

object SystemPermissions {
    val PHONE = listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE)
    val CONTACTS = listOf(Manifest.permission.READ_CONTACTS)

    fun read(context: Context, status: SystemStatus): List<PermissionRow> {
        val app = context.applicationContext as VexiaZovexApp
        val callsOn = app.calls.settings.state.value.enabled
        val modern = status.sdkInt >= Prerequisites.MIN_SDK
        return SystemPermission.entries.map { p ->
            val level = when (p) {
                SystemPermission.Accessibility -> on(status.accessibility == AccessibilityState.On)
                SystemPermission.Notifications -> on(notificationsOn(context))
                SystemPermission.Battery -> battery(context)
                SystemPermission.ExactAlarm -> on(TriggerRuntime.canScheduleExactly(context))
                SystemPermission.NotificationAccess -> on(app.proactive.authorized())
                SystemPermission.Phone -> on(granted(context, PHONE))
                SystemPermission.Contacts -> on(granted(context, CONTACTS))
            }
            val used = when (p) {
                SystemPermission.Accessibility -> modern
                SystemPermission.NotificationAccess -> app.proactive.enabled.value
                SystemPermission.Phone, SystemPermission.Contacts -> callsOn
                else -> true
            }
            val lowered = if (p == SystemPermission.Notifications && level == PermissionLevel.On) {
                listOf(status.attentionLowered, status.resultLowered).count { it }
            } else 0
            PermissionRow(p, level, used, lowered)
        }
    }

    fun missing(context: Context, status: SystemStatus): List<SystemPermission> =
        read(context, status).filter { it.missing }.map { it.permission }

    fun notificationsOn(context: Context): Boolean = runCatching {
        val granted = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        granted && context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() != false
    }.getOrDefault(true)

    /** Restricted(Background被拦)算没开;优化着能干活,算部分开着;读不到当开着,不误报。 */
    fun battery(context: Context): PermissionLevel = runCatching {
        val activity = context.getSystemService(ActivityManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        when {
            activity?.isBackgroundRestricted == true -> PermissionLevel.Off
            power?.isIgnoringBatteryOptimizations(context.packageName) == false -> PermissionLevel.Partly
            else -> PermissionLevel.On
        }
    }.getOrDefault(PermissionLevel.On)

    fun granted(context: Context, permissions: List<String>): Boolean =
        permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun on(b: Boolean) = if (b) PermissionLevel.On else PermissionLevel.Off

    /**
     * Built-in helper连着时,由它以 shell 身份替 Vexia Zovex 开:Notifications(pm grant)", "电池(Background不Restricted", "白名单)", "Exact alarms(appops)", "Phone", "Contacts。
     * None障碍", "Notification access各有自己的路子(Settings首页的修复", "Read notifications的Grant),不在这里。
     * 助手不在or命令没成Back false,Calls方退回系统的Settings页or请求框。
     */
    suspend fun grantViaHelper(context: Context, p: SystemPermission): Boolean {
        val services = PhoneServices.of(context)
        if (services.shellControl.status.value != BuiltinShellStatus.Running) return false
        val pkg = context.packageName
        val user = Process.myUid() / 100_000
        val commands = when (p) {
            SystemPermission.Notifications ->
                if (Build.VERSION.SDK_INT >= 33) listOf("pm grant --user $user $pkg ${Manifest.permission.POST_NOTIFICATIONS}") else return false
            SystemPermission.Battery -> listOf("appops set --user $user $pkg RUN_ANY_IN_BACKGROUND allow", PermissionCommands.whitelistAdd(pkg))
            SystemPermission.ExactAlarm ->
                if (Build.VERSION.SDK_INT >= 31) listOf("appops set --user $user $pkg SCHEDULE_EXACT_ALARM allow") else return false
            SystemPermission.Phone -> PHONE.map { "pm grant --user $user $pkg $it" }
            SystemPermission.Contacts -> CONTACTS.map { "pm grant --user $user $pkg $it" }
            SystemPermission.Accessibility, SystemPermission.NotificationAccess -> return false
        }
        return runCatching {
            commands.all { cmd ->
                PermissionCommands.exitCode(services.shellManager.commandRunner.exec(PermissionCommands.checked(cmd))) == 0
            }
        }.getOrDefault(false)
    }
}

package com.wangzan101.vexia_zovex.task.ui

import com.wangzan101.vexia_zovex.ui.components.LocalFocusTarget
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.device.CredentialUnlock
import com.wangzan101.vexia_zovex.device.ui.DeviceAccessSection
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural
import com.wangzan101.vexia_zovex.settings.DeviceAccessSettings
import com.wangzan101.vexia_zovex.settings.ui.SettingsFocusKey
import com.wangzan101.vexia_zovex.task.TriggerRuntime
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.ValueTone
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.components.focusHighlightTarget
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme

/**
 * Settings › Phone control里的「Screen off and locked」一组:Wake and unlock(所有Source共用一个开关,开关和Credential合一行,见 [DeviceAccessSection])。
 * 管的是熄屏", "锁屏时 Vexia Zovex 还能不能干活,所有任务共用,不只Scheduled task。电池", "Exact alarms是系统Permissions,在Settings › Permissions里开;
 * 这里只在Restricted", "没开时出一行Notes,点了 [onOpenPermission] 跳到Permissions页那一行。
 * Scheduled task页只在有要处理的项时放一行 [ScreenOffSummaryRow],点了跳到这里。
 */
@Composable
internal fun ScreenOffGroup(settings: DeviceAccessSettings, onOpenPermission: (String) -> Unit) {
    val readiness = rememberScreenOffReadiness(settings)
    val missing = buildList {
        if (readiness.battery == PlanBatteryPolicy.Restricted) add(SettingsFocusKey.SCREEN_OFF_BATTERY)
        if (!readiness.exactAlarm) add(SettingsFocusKey.SCREEN_OFF_ALARM)
    }

    GroupLabel(tr(R.string.plans_screen_off_title))
    GroupCard(note = tr(R.string.plans_screen_off_foot)) {
        DeviceAccessSection(settings)
        if (missing.isNotEmpty()) ListRow(
            VexiaZovexIcons.Exclaim, trPlural(R.plurals.perm_screen_off_hint, missing.size), tone = TileTone.Warn,
            onClick = { onOpenPermission(missing.first()) },
            modifier = Modifier.testTag("plan-screen-off-permissions"),
        ) {
            RowValue(tr(R.string.perm_go), ValueTone.Link)
            RowChevron()
        }
    }
}

/** 读三项条件;从系统Settings回来时重读,刚Change的Permissions", "电池Strategy", "锁屏方式要立刻反映出来。 */
@Composable
private fun rememberScreenOffReadiness(settings: DeviceAccessSettings): ScreenOffReadiness {
    val context = LocalContext.current
    val config by settings.config.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    val system = remember(resumes) { readSystem(context) }
    return ScreenOffReadiness(
        system.exactAlarm, system.battery,
        unlockReadiness(config, system.deviceSecure, CredentialUnlock.supported()),
        config.virtualDisplayWhileLocked,
    )
}

/** Scheduled task页底Down的一行:熄屏时有几项要处理;都OK了就不Show。点它跳到Phone control的 [ScreenOffGroup]。 */
@Composable
internal fun ScreenOffSummaryRow(settings: DeviceAccessSettings, onClick: () -> Unit) {
    val pending = rememberScreenOffReadiness(settings).pending
    if (pending == 0) return
    GroupCard(Modifier.padding(top = 12.dp)) {
        ListRow(VexiaZovexIcons.Alarm, tr(R.string.plans_screen_off_row), first = true, onClick = onClick, modifier = Modifier.testTag("plan-screen-off")) {
            RowValue(trPlural(R.plurals.plans_screen_off_pending, pending), ValueTone.Warn)
            RowChevron()
        }
    }
}

private data class SystemState(val exactAlarm: Boolean, val battery: PlanBatteryPolicy, val deviceSecure: Boolean)

private fun readSystem(context: Context): SystemState {
    val battery = runCatching {
        val activity = context.getSystemService(ActivityManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        when {
            activity?.isBackgroundRestricted == true -> PlanBatteryPolicy.Restricted
            power == null -> PlanBatteryPolicy.Unknown
            power.isIgnoringBatteryOptimizations(context.packageName) -> PlanBatteryPolicy.Unrestricted
            else -> PlanBatteryPolicy.Managed
        }
    }.getOrDefault(PlanBatteryPolicy.Unknown)
    // 读不到就当设了锁屏Password:宁可多Notes一句去存Credentials,也不误报「Ready」
    val secure = runCatching { context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure }.getOrNull() ?: true
    return SystemState(TriggerRuntime.canScheduleExactly(context), battery, secure)
}

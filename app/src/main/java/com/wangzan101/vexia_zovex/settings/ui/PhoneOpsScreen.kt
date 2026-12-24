package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupCopy
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.wangzan101.vexia_zovex.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import com.wangzan101.vexia_zovex.ui.components.StateCard
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.padding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestart
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.Problem
import com.wangzan101.vexia_zovex.settings.SystemStatus
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.components.ValueTone
import com.wangzan101.vexia_zovex.ui.components.focusHighlightTarget
import com.wangzan101.vexia_zovex.ui.components.FoldRow
import com.wangzan101.vexia_zovex.ui.components.LocalFocusTarget
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.memory.ui.Link
import com.wangzan101.vexia_zovex.core.cap.phone.OperatingPace

/**
 * Settings › Phone control:一页Speak完,不再分二级页;Works时用不着看的行不常驻。从Up往Down:
 * - Status卡:None障碍", "Built-in helper", "系统Versions合在一起Speak,就绪写经哪条路连着;有问题写哪里坏了,给和Settings首页同一个修复按钮。
 * - Connection:一行写In use哪条,点开就地Expand几条路——Wireless debugging(写PairingStatus,点了Pair again)", "Start from a computer(点开Show命令)", "
 *   Shizuku(点了Grantor看教程)", "root(Phone有 root 才出现)。没连Up", "or从Search找Wireless debugging / Shizuku 进来时DefaultExpand。
 *   Shizuku None选:装OK并Grant就优先用,用不了退回Wireless debugging。断开在系统的Wireless debugging", "Shizuku 里做,这里不放。
 * - While working:App access", "Folder access", "Operating pace;Down面一句Speak口袋模式(一直开着,不给开关)。
 *   Pay一律先问,不再有「Autonomous mode」。
 * - Screen off and locked:见 ScreenOffSetup.kt。
 * - 页底一张卡:Skip splash ads(You自己Open app 时Worked)", "Compatibility self-check。
 * 保持在线那几项(替我Turn on accessibility", "不受省电限制", "重启后AutomaticRestore", "AutomaticTurn on Wireless debugging)一直开着,不给开关;
 * Phone data的Permissions连Up后Automatic补齐,也不占一行。
 */
@Composable
fun PhoneOpsScreen(
    status: SystemStatus,
    androidRelease: String,
    onProblem: (Problem) -> Unit,
    onBack: () -> Unit,
    onRefreshShizuku: () -> Unit = {},
    /** Wireless debugging一行:点了Pair again。 */
    onRepair: () -> Unit = {},
    rootPresent: Boolean = false,
    /** 「Start from a computer」Expand后Show的命令和Copy。 */
    usbCommand: String = " ",
    onCopyUsbCommand: () -> Unit = {},
    onGrantShizuku: () -> Unit = {},
    onOpenShizukuGuide: () -> Unit = {},
    onOpenRoot: () -> Unit = {},
    /** 「Skip splash ads」:You自己Open app 时 Vexia Zovex 经None障碍替You点Skipped;为空时不Show。 */
    splashSkip: Boolean = true,
    onSplashSkip: ((Boolean) -> Unit)? = null,
    /** 已选的Device folders，传 null 时Hide入口。 */
    folders: List<String>? = null,
    onOpenFolders: () -> Unit = {},
    /** 页尾「Compatibility self-check」:Phone control不OKTime taken来这里跑一遍。 */
    onOpenSelfCheck: () -> Unit = {},
    /** 「App access」一行:禁用了几个 App(0 不写);为空时不Show。 */
    blockedApps: Int? = null,
    onOpenAppAccess: () -> Unit = {},
    /** 「While working」里的「Autonomous mode」(Default开):开着时Pay", "打Phone", "UninstallClear也不先问;为空时不Show。安卓 12 以Down也Show(渠道", "Scheduled task照样用得Up)。 */
    autonomous: Boolean? = null,
    onAutonomous: (Boolean) -> Unit = {},
    /** 「While working」里的Operating pace:Right边写全局档位,点了OpenOperating pace页;为空时不Show。 */
    operatingPace: OperatingPace? = null,
    onOpenPace: () -> Unit = {},
    /** Phone有距离和光线传感器时,「While working」Down面Speak一句口袋模式(一直开着)。 */
    pocketAvailable: Boolean = false,
    /** 「Screen off and locked」一组(Automatic解锁", "电池", "Exact alarms),排在ConnectionDown面;安卓 12 以Down也Show,提醒照样要靠它按时响。 */
    screenOff: (@Composable () -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onRefreshShizuku() }
    val check = Prerequisites.check(status, hasMainModel = true)
    PageScaffold(stringResource(R.string.settings_phone_ops), onBack, scrollState = scrollState) {
        val modern = status.sdkInt >= Prerequisites.MIN_SDK
        PhoneOpsStatusCard(status, check.problems, onProblem)
        // 安卓 12 以DownPhone control unavailable(Status卡已Speak明),不列Connection", "App access和开屏广告
        if (modern) {
            Spacer(Modifier.height(12.dp))
            ConnectionRows(status, rootPresent, usbCommand, onCopyUsbCommand, onRepair, onGrantShizuku, onOpenShizukuGuide, onOpenRoot)
        }
        WorkRows(
            blockedApps.takeIf { modern }, onOpenAppAccess, folders, onOpenFolders,
            autonomous, onAutonomous,
            operatingPace.takeIf { modern }, onOpenPace, modern && pocketAvailable,
        )
        screenOff?.invoke()
        // 不常Change的几项合成一张卡,不另起组Title
        val splash = if (modern) onSplashSkip else null
        if (splash != null || modern) GroupCard(Modifier.padding(top = 12.dp)) {
            var first = true
            fun takeFirst(): Boolean = first.also { first = false }
            splash?.let { change ->
                val label = stringResource(R.string.settings_splash_skip)
                ListRow(
                    VexiaZovexIcons.TouchControl, label, stringResource(R.string.settings_splash_skip_sub), first = takeFirst(),
                    onClick = { change(!splashSkip) },
                    modifier = Modifier.focusHighlightTarget(SettingsFocusKey.SPLASH_SKIP),
                ) {
                    VexiaZovexSwitch(splashSkip, change, Modifier.semantics { contentDescription = label })
                }
            }
            if (modern) {
                ListRow(
                    VexiaZovexIcons.ListChecks, stringResource(R.string.selfcheck_title), first = takeFirst(),
                    onClick = onOpenSelfCheck, modifier = Modifier.testTag("phone-self-check"),
                ) { RowChevron() }
            }
        }
    }
}

/** 「While working」一组:App access", "Folder access(Vexia Zovex 能碰PhoneUp的哪些 App", "哪些Device folders)", "Autonomous mode", "Operating pace,Down面一句Speak口袋模式。 */
@Composable
private fun WorkRows(
    blockedApps: Int?, onOpenAppAccess: () -> Unit,
    folders: List<String>?, onOpenFolders: () -> Unit,
    autonomous: Boolean?, onAutonomous: (Boolean) -> Unit,
    operatingPace: OperatingPace?, onOpenPace: () -> Unit,
    pocketAvailable: Boolean,
) {
    if (blockedApps == null && folders == null && autonomous == null && operatingPace == null) return
    GroupLabel(stringResource(R.string.phone_ops_group_work))
    GroupCard(note = if (pocketAvailable) stringResource(R.string.pocket_mode_summary) else null) {
        var first = true
        fun takeFirst(): Boolean = first.also { first = false }
        blockedApps?.let { n ->
            ListRow(VexiaZovexIcons.Apps, stringResource(R.string.appaccess_title), first = takeFirst(), onClick = onOpenAppAccess, modifier = Modifier.testTag("phone-app-access")) {
                if (n > 0) RowValue(stringResource(R.string.appaccess_blocked_count, n))
                RowChevron()
            }
        }
        folders?.size?.let { count ->
            ListRow(
                VexiaZovexIcons.Folder, stringResource(R.string.device_dirs_entry), first = takeFirst(),
                onClick = onOpenFolders, modifier = Modifier.testTag("phone-folders"),
            ) {
                RowValue(if (count == 0) stringResource(R.string.settings_not_set) else pluralStringResource(R.plurals.device_dirs_count, count, count))
                RowChevron()
            }
        }
        autonomous?.let { on ->
            val label = stringResource(R.string.dev_autonomy)
            ListRow(
                VexiaZovexIcons.Route, label, stringResource(R.string.dev_autonomy_sub), first = takeFirst(),
                onClick = { onAutonomous(!on) },
                modifier = Modifier.focusHighlightTarget(SettingsFocusKey.AUTONOMOUS),
            ) {
                VexiaZovexSwitch(on, onAutonomous, Modifier.testTag("work-autonomous").semantics { contentDescription = label })
            }
        }
        operatingPace?.let { pace ->
            ListRow(
                VexiaZovexIcons.Clock, stringResource(R.string.settings_pace), first = takeFirst(),
                onClick = onOpenPace,
                modifier = Modifier.focusHighlightTarget(SettingsFocusKey.OPERATING_PACE).testTag("work-pace"),
            ) {
                RowValue(paceName(pace))
                RowChevron()
            }
        }
    }
}

/**
 * Connection:一行写此刻经哪条路连着,点开就地Expand几条启动Built-in helper的路,Right边写各自在This phoneUp的Status。
 * 没连Up时", "or从Search / 修复按钮找Wireless debugging", "Shizuku 进来时DefaultExpand。root 只在Phone有 root 时出现。
 */
@Composable
private fun ConnectionRows(
    status: SystemStatus,
    rootPresent: Boolean,
    usbCommand: String,
    onCopyUsbCommand: () -> Unit,
    onRepair: () -> Unit,
    onGrantShizuku: () -> Unit,
    onOpenShizukuGuide: () -> Unit,
    onOpenRoot: () -> Unit,
) {
    var usbOpen by rememberSaveable { mutableStateOf(false) }
    val focusId = LocalFocusTarget.current?.current?.id
    var open by rememberSaveable {
        mutableStateOf(status.builtinShell != BuiltinShellStatus.Running || focusId == SettingsFocusKey.WIRELESS || focusId == SettingsFocusKey.SHIZUKU)
    }
    val helper = status.builtinShell
    val paired = status.wirelessPaired ?: (helper != BuiltinShellStatus.NotPaired)
    val shizuku = status.shizuku
    val installed = shizuku.installed || shizuku.running
    GroupCard {
        FoldRow(
            title = stringResource(R.string.phone_connection),
            expanded = open,
            onToggle = { open = !open },
            icon = VexiaZovexIcons.Globe,
            trailingText = if (helper == BuiltinShellStatus.Running) helperChannel(status) else null,
            first = true,
            bottomBreathingSpace = 0.dp,
            headerModifier = Modifier.testTag("phone-connection"),
        ) {
        // 点了就是Pair again:PairingStatus和Pair again是同一件事,不分两行
        ListRow(
            VexiaZovexIcons.Globe, stringResource(R.string.phone_transport_wireless), onClick = onRepair,
            modifier = Modifier.testTag("phone-wireless").focusHighlightTarget(SettingsFocusKey.WIRELESS),
        ) {
            RowValue(
                when {
                    helper == BuiltinShellStatus.WirelessDebuggingOff -> stringResource(R.string.phone_wireless_off)
                    paired -> stringResource(R.string.phone_wireless_paired)
                    else -> stringResource(R.string.phone_wireless_not_paired)
                },
                // 助手经别的路(USB", "Shizuku", "root)连着时,Not pairedWireless debugging不算问题
                if (paired || helper == BuiltinShellStatus.Running) ValueTone.Plain else ValueTone.Bad,
            )
            RowChevron()
        }
        ListRow(
            VexiaZovexIcons.Desktop, stringResource(R.string.phone_start_usb),
            onClick = { usbOpen = !usbOpen }, modifier = Modifier.testTag("helper-start-usb"),
        ) { RowChevron() }
        if (usbOpen) {
            Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                UsbStartCard(status.helperRestart, usbCommand, onCopyUsbCommand)
            }
        }
        // Shizuku 在跑却没就绪(多半是没Grant),才算出了问题
        val bad = !shizuku.ready && shizuku.running
        ListRow(
            VexiaZovexIcons.Shield, stringResource(R.string.phone_shizuku_group),
            tone = if (shizuku.ready) TileTone.Ok else if (bad) TileTone.Bad else TileTone.Neutral,
            // 要Grant就Grant", "装了就Open它", "没装就看教程
            onClick = if (installed) onGrantShizuku else onOpenShizukuGuide,
            modifier = Modifier.testTag("phone-shizuku-status").focusHighlightTarget(SettingsFocusKey.SHIZUKU),
        ) {
            RowValue(
                stringResource(
                    when {
                        !installed -> R.string.phone_shizuku_not_installed
                        !shizuku.running -> R.string.phone_shizuku_not_running
                        !shizuku.permissionGranted -> R.string.phone_shizuku_perm_needed
                        else -> R.string.phone_shizuku_ready
                    }
                ),
                when {
                    shizuku.ready -> ValueTone.Ok
                    bad -> ValueTone.Bad
                    else -> ValueTone.Plain
                },
            )
            RowChevron()
        }
        // root 只在Phone有 root 时出现
        if (rootPresent) ListRow(
            VexiaZovexIcons.Key, PhoneSetupCopy.ROOT_GROUP,
            onClick = onOpenRoot, modifier = Modifier.testTag("helper-start-root"),
        ) {
            RowValue(PhoneSetupCopy.ROOT_AVAILABLE)
            RowChevron()
        }
        }
    }
}

/**
 * Phone control页顶Up的Status卡:先Speak挡住ActionsPhone的问题(系统太旧", "Built-in helper", "None障碍),再Speak只是提醒的(切 App 可能抢焦点);
 * 都None就写「Vexia Zovex can use this phone」和经哪条路连着。Speak法和修复按钮与Settings首页顶Up同一套([StatusCopy.banner])。
 */
@Composable
private fun PhoneOpsStatusCard(status: SystemStatus, problems: List<Problem>, onProblem: (Problem) -> Unit) {
    val problem = problems.firstOrNull { it is Problem.SystemTooOld || it is Problem.PhoneHelper || it is Problem.Accessibility }
        ?: problems.firstOrNull { it == Problem.FocusMayLeak }
    if (problem == null) {
        val via = if (status.builtinShell == BuiltinShellStatus.Running) helperChannel(status) else null
        StateCard(
            VexiaZovexIcons.Check, stringResource(R.string.phone_ops_ready),
            via?.let { stringResource(R.string.phone_helper_via, it) }, TileTone.Ok, Modifier.testTag("phone-ops-status").focusHighlightTarget(SettingsFocusKey.ACCESSIBILITY),
        )
        return
    }
    val copy = StatusCopy.banner(problem)
    val calm = problem == Problem.FocusMayLeak ||
        (problem as? Problem.PhoneHelper)?.status == BuiltinShellStatus.Connecting
    StateCard(
        VexiaZovexIcons.Exclaim, copy.title, copy.detail, if (calm) TileTone.Neutral else TileTone.Bad,
        Modifier.testTag("phone-ops-status").focusHighlightTarget(SettingsFocusKey.ACCESSIBILITY),
    ) {
        VexiaZovexButton(copy.link, { onProblem(problem) }, kind = ButtonKind.Tonal, size = ButtonSize.Small)
    }
}

/** Built-in helper此刻经哪条路连着(Phone control页Status卡用):Shizuku 就绪就走它,否则看它是怎么起的;Speak不准就不写。 */
@Composable
internal fun helperChannel(status: SystemStatus): String? = when {
    status.shizuku.ready -> stringResource(R.string.phone_transport_shizuku)
    status.helperRestart == HelperRestart.Wireless -> stringResource(R.string.phone_transport_wireless)
    status.helperRestart == HelperRestart.UsbCommand || status.helperRestart == HelperRestart.LocalPort -> stringResource(R.string.phone_via_usb)
    else -> null
}

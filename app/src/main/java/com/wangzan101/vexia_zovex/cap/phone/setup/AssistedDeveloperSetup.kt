package com.wangzan101.vexia_zovex.cap.phone.setup

import android.content.Context
import android.content.Intent
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFix
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.PhoneSetupFlow
import com.wangzan101.vexia_zovex.cap.phone.shell.SystemIntents

/**
 * Automatic协助的结果:[Done] 做完orNone做;[Stopped] UserLeave了SettingsorNone障碍断了,没去点;[Failed] 点到一半没找到要点的地方;
 * [NeedsComputer] 系统里NoneWireless debugging:Developer options and USB debugging已经Open,剩Down的要用Computer运行一次启动命令。
 */
internal enum class AssistOutcome { Done, Stopped, Failed, NeedsComputer }

/**
 * User点了一次Automatic协助:替User点开Developer options", "USB debugging和Pairing窗口,系统弹出的确认仍由User自己点。
 * 系统里NoneWireless debugging时开完 USB debugging就停([AssistOutcome.NeedsComputer]),Steer页Use成Start from a computer。
 * Medium途没成([AssistOutcome.Failed])or要用Computer时,如果还停在系统Settings里,就把 Vexia Zovex 叫回前台。
 */
internal suspend fun runAssistedDeveloperSetup(
    phone: PhoneServices,
    source: Context,
    service: ScreenAccessibility,
    profile: DeveloperOptionsProfile,
): AssistOutcome {
    val outcome = assist(phone, source, service, profile)
    if ((outcome == AssistOutcome.Failed || outcome == AssistOutcome.NeedsComputer) && DeveloperOptionsNavigator.hasForegroundSettings(service)) {
        runCatching { service.startActivity(Intent().setClassName(service, SystemIntents.MAIN_PAGE_CLASS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    return outcome
}

private suspend fun assist(
    phone: PhoneServices,
    source: Context,
    service: ScreenAccessibility,
    profile: DeveloperOptionsProfile,
): AssistOutcome {
    val app = service.applicationContext
    val resolver = app.contentResolver
    fun canContinue(from: Context) = ScreenAccessibility.instance.value === service &&
        (from !== service || DeveloperOptionsNavigator.hasForegroundSettings(service))

    var from = source
    if (!canContinue(from)) return AssistOutcome.Stopped
    val progress = PhoneSetupProgress(service)
    try {
        if (!runCatching { DeveloperSettings.developerOptions(resolver) }.getOrDefault(false)) {
            val entry = when (profile.start) {
                DeveloperOptionsStart.AboutPhone -> DeveloperSettings.aboutPhone().take(1)
                DeveloperOptionsStart.DeveloperOptions -> DeveloperSettings.developerOptionsPage().take(1)
            }
            if (!openSetupSettings(from, entry) || !DeveloperOptionsNavigator.enable(app, profile, progress::waitingForConfirmation)) return AssistOutcome.Failed
            from = service
        }

        fun needsPairing(): Boolean = when (val status = PhoneSetupFlow.effectiveStatus(phone.shellControl.status.value, phone.pairing.repairing.value)) {
            BuiltinShellStatus.NotPaired -> true
            is BuiltinShellStatus.Failed -> status.reason.duringPairing || status.fix == BuiltinShellFix.RePair
            else -> false
        }
        if (!needsPairing()) return AssistOutcome.Done
        if (!canContinue(from)) return AssistOutcome.Stopped
        if (!runCatching { DeveloperSettings.usbDebugging(resolver) }.getOrDefault(false)) {
            if (!openSetupSettings(from, DeveloperSettings.usbDebuggingPage()) ||
                !DeveloperOptionsNavigator.enableUsbDebugging(app, service, progress::waitingForConfirmation)
            ) return AssistOutcome.Failed
            from = service
        }
        if (!needsPairing()) return AssistOutcome.Done
        // NoneWireless debugging的系统:Pairing这条路走不通,剩Down的交给Computer
        if (DeveloperSettings.wirelessDebuggingMissing(resolver)) return AssistOutcome.NeedsComputer
        if (!canContinue(from)) return AssistOutcome.Stopped
        if (!openSetupSettings(from, DeveloperSettings.wirelessDebuggingPage())) return AssistOutcome.Failed
        phone.pairing.begin()
        return if (WirelessPairingNavigator.openPairing(app, profile.wirelessLayout, progress::waitingForConfirmation)) AssistOutcome.Done
            else AssistOutcome.Failed
    } finally {
        progress.close()
    }
}

private fun openSetupSettings(source: Context, intents: List<Intent>): Boolean = intents.any { intent ->
    val target = DeveloperOptionsNavigator.trustedSettingsIntent(source, intent) ?: return@any false
    if (source is ScreenAccessibility) target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { source.startActivity(target) }.isSuccess
}

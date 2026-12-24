package com.wangzan101.vexia_zovex.task.ui

import com.wangzan101.vexia_zovex.settings.DeviceAccessConfig

/** 系统给 Vexia Zovex 的电池Strategy。Restricted时闹钟和前台Server都可能被拦,计划到点不一定能跑。 */
internal enum class PlanBatteryPolicy { Restricted, Managed, Unrestricted, Unknown }

/**
 * 锁屏时Scheduled task里的Phone步骤能不能自己解锁(#852 的机制:Scheduled task本机orRemote开关任一开着即可解锁,
 * 本机开关优先;都没开时Phone步骤等User解锁)。
 */
internal enum class PlanUnlockReadiness {
    /** 开关开着;设了锁屏Password的也已存OKCredentials。 */
    Ready,
    /** 开关开着,但设了锁屏Password却没存Credentials:到点会解锁Error,转为等User解锁。 */
    NeedsCredential,
    /** Up次解锁Error后停用,要User重New核对Credentials。 */
    Blocked,
    /** 系统Not supported在锁屏Up输Credentials(安卓 13 以Down)而Phone设了锁屏Password:锁屏时不能Automatic运行,Phone步骤等User解锁。 */
    Unsupported,
    /** 两个开关都没开:Phone步骤等User解锁,提醒", "Web", "Sandbox步骤不受影响。 */
    Off,
}

/** 熄屏时计划能不能按时跑的三项条件。Read only系统与Settings,不Change任何东西。 */
internal data class ScreenOffReadiness(
    val exactAlarm: Boolean,
    val battery: PlanBatteryPolicy,
    val unlock: PlanUnlockReadiness,
    val virtualDisplayWhileLocked: Boolean,
) {
    /** 要UserFix的几项:Exact alarms没开", "电池Restricted", "解锁要补Credentialsor被停用。User自己没开解锁", "系统Not supported的不算。 */
    val pending: Int get() = listOf(
        !exactAlarm,
        battery == PlanBatteryPolicy.Restricted,
        // 与 TaskGate 一致:在Virtual displayUp办时不尝试解锁实体屏。
        !virtualDisplayWhileLocked && (unlock == PlanUnlockReadiness.NeedsCredential || unlock == PlanUnlockReadiness.Blocked),
    ).count { it }
}

/**
 * Scheduled task走本机那个占位(见 RunPhoneStage.assembleGate),所以看本机的停用Mark。
 * [credentialUnlock] 是系统支Not supported在锁屏Up输Credentials(见 CredentialUnlock);Not supported且设了锁屏Password时开关怎么开都解不了。
 */
internal fun unlockReadiness(config: DeviceAccessConfig, deviceSecure: Boolean, credentialUnlock: Boolean = true): PlanUnlockReadiness {
    if (deviceSecure && !credentialUnlock) return PlanUnlockReadiness.Unsupported
    if (!config.enabled) return PlanUnlockReadiness.Off
    return when {
        config.localBlocked -> PlanUnlockReadiness.Blocked
        deviceSecure && config.kind == null -> PlanUnlockReadiness.NeedsCredential
        else -> PlanUnlockReadiness.Ready
    }
}

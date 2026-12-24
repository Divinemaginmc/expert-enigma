package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestart
import com.wangzan101.vexia_zovex.core.device.shell.PairingChannelHealth
import com.wangzan101.vexia_zovex.core.device.shell.ShizukuPlatformState

enum class AccessibilityState {
    Off,
    /** 系统Settings里是开着的,Server却没在运行(App 被强行Stop后常见),需要关掉再Open。 */
    EnabledNotRunning,
    On,
}

data class SystemStatus(
    val sdkInt: Int,
    /** Built-in helper的Status。 */
    val builtinShell: BuiltinShellStatus,
    val accessibility: AccessibilityState,
    val notificationsAllowed: Boolean,
    /** 「Needs you」Notifications频道被Useror系统调到了High优先级以Down(不弹出", "可能不响)。 */
    val attentionLowered: Boolean = false,
    /** 「Task results」Notifications频道同理。 */
    val resultLowered: Boolean = false,
    /** 「Pairing」Notifications频道:Pairing code填在这里,被关掉or调成不弹出时Steer页要Speak。 */
    val pairingChannel: PairingChannelHealth = PairingChannelHealth.Ready,
    /** 系统「Developer options」开着。 */
    val developerOptions: Boolean = false,
    /** 系统「Wireless debugging」开着。 */
    val wirelessDebugging: Boolean = false,
    /** 系统里根本None「Wireless debugging」这一项(没带这个功能):Steer页据此给「ChangeStart from a computer」。 */
    val wirelessDebuggingMissing: Boolean = false,
    /** 系统里打不开「Developer options」页:和 [wirelessDebuggingMissing] 一起成立时,这个环境Settings不了Phone control。 */
    val developerSettingsMissing: Boolean = false,
    /** 系统「USB debugging」开着:开着时 Wi-Fi 断开助手也不停。 */
    val usbDebugging: Boolean = true,
    /** UserOpen了「Start the phone helper with root」且此刻能用:看门狗经 su 起助手(不靠 Wi-Fi 和Wireless debugging)。 */
    val rootStart: Boolean = false,
    /** 系统可能拦着不让Turn on accessibility(安卓 13 起,没从Apply商店装的 App 要先AllowRestricted制的Settings)。 */
    val restrictedSettings: Boolean = false,
    /** 助手停了以后靠什么再起来:只用 USB 启动命令起过时,各处都不往Wireless debugging引,Speak清要再运行命令。 */
    val helperRestart: HelperRestart = HelperRestart.None,
    /** 开机后User还没解锁过一次([android.os.UserManager.isUserUnlocked] 为假):Accessibility service这时本来就绑不Up。 */
    val userLocked: Boolean = false,
    /** Shizuku 的安装", "运行和GrantStatus。 */
    val shizuku: ShizukuPlatformState = ShizukuPlatformState.Unavailable,
    /** Wireless debugging是否Paired;为空表示沿用 [builtinShell]。 */
    val wirelessPaired: Boolean? = null,
    /** 此刻是否优先经 Shizuku 启动助手。 */
    val shizukuStart: Boolean = false,
)


sealed interface Problem {
    /** 安卓 12 以Down未启用 Vexia Zovex 的Phone controlCapabilities。 */
    data object SystemTooOld : Problem
    /** Built-in helper没在运行(没Settings", "Wireless debugging is off", "正在连", "Error)。 */
    data class PhoneHelper(val status: BuiltinShellStatus) : Problem
    /** [userLocked] 为真时没在运行是因为开机后还没解锁过;[restrictedSettings] 为真时系统可能Block绑定。 */
    data class Accessibility(val state: AccessibilityState, val userLocked: Boolean = false, val restrictedSettings: Boolean = false) : Problem
    data object NoModel : Problem
    /** 不挡任务,只是看不到进度和「需要You」提醒。 */
    data object NotificationsOff : Problem
    /** 「Needs you」(接管", "提问", "确认)or「Task results」的Notifications被调Low了,不弹出,可能看不到;[attention]", "[result] Speak明是哪个。 */
    data class AttentionLowered(val attention: Boolean, val result: Boolean) : Problem
    /** 不挡任务:安卓 12", "13 的Virtual displayNone独立焦点,BackgroundActions可能让主屏的Input焦点短暂丢失。 */
    data object FocusMayLeak : Problem
}

/** Start前的检查;界面据此Notes,任务入口据此拦住。 */
object Prerequisites {
    /** Phone App Actions的最LowVersions;Chat", "Web和Sandbox不需要这项Capabilities。 */
    const val MIN_SDK = 31
    /** 安卓 14 起Virtual display能有自己的焦点,不再影响主屏。 */
    const val OWN_FOCUS_SDK = 34
    private fun isWarning(p: Problem) = p == Problem.NotificationsOff || p == Problem.FocusMayLeak || p is Problem.AttentionLowered

    data class Check(val problems: List<Problem>) {
        /** 挡住任务的问题。Phone control的系统Versions", "Built-in helper", "None障碍只在ActionsPhone App 时需要。 */
        val blockers: List<Problem> get() = problems.filter { !isWarning(it) && !phoneOnly(it) }
        val canStartTask: Boolean get() = blockers.isEmpty()
        /** 能ActionsPhone App。 */
        val phoneReady: Boolean get() = problems.none(::phoneOnly)
        /**
         * Settings首页顶UpNotes的那一个:只挑要先处理才能用的问题。Notifications", "焦点这类不挡任务的提醒是Preferences,
         * 在各自那一行和页面里Speak,不占顶Up。
         */
        val headline: Problem? get() = problems.firstOrNull { !isWarning(it) }
    }

    private fun phoneOnly(p: Problem) = p is Problem.SystemTooOld || p is Problem.PhoneHelper || p is Problem.Accessibility

    fun check(status: SystemStatus, hasMainModel: Boolean): Check = Check(
        buildList {
            if (status.sdkInt < MIN_SDK) add(Problem.SystemTooOld)
            // 安卓 12 以DownPhone功能Unavailable,已由 SystemTooOld Speak明
            if (status.sdkInt >= MIN_SDK && status.builtinShell != BuiltinShellStatus.Running) {
                add(Problem.PhoneHelper(status.builtinShell))
            }
            if (status.sdkInt >= MIN_SDK && status.accessibility != AccessibilityState.On) {
                add(Problem.Accessibility(status.accessibility, status.userLocked, status.restrictedSettings))
            }
            if (!hasMainModel) add(Problem.NoModel)
            if (!status.notificationsAllowed) add(Problem.NotificationsOff)
            else if (status.attentionLowered || status.resultLowered) add(Problem.AttentionLowered(status.attentionLowered, status.resultLowered))
            if (status.sdkInt in MIN_SDK until OWN_FOCUS_SDK) add(Problem.FocusMayLeak)
        },
    )
}

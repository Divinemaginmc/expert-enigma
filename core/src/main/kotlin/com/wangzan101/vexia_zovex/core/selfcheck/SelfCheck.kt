package com.wangzan101.vexia_zovex.core.selfcheck

import com.wangzan101.vexia_zovex.core.run.record.Redactor

/**
 * Compatibility self-check的一项。列的顺序就是跑的顺序;[needs] 里有一项没过(Erroror被Skipped)这一项就Skipped,并写明是缺了哪一项。
 * [key] 是Report里的英文名,[timeoutMs] 是这一项最多跑多久(整次自检另有总时限,见 [SelfCheckRunner.TOTAL_BUDGET_MS])。
 */
enum class SelfCheck(val key: String, val timeoutMs: Long) {
    /** 机型", "系统Versions", "处理器架构", "内存", "屏幕", "有NoneWireless debugging", "Vexia Zovex 的Versions。 */
    DEVICE("device", 5_000),
    /** None障碍开着且已绑定", "NotificationsAllow", "Unrestricted battery。 */
    PERMISSIONS("permissions", 5_000),
    /** Built-in helper在运行", "怎么起来的", "一次简单Calls来回多久。 */
    HELPER("helper", 15_000),
    /** 能建 Vexia Zovex 的Virtual display;安卓 14 起它有None自己的焦点。 */
    VIRTUAL_DISPLAY("virtual display", 10_000),
    /** 在Virtual displayUpOpen Vexia Zovex 自己的自检页,再Open系统Settings(只看不点),确认开在 Vexia Zovex 的屏Up", "不在主屏。 */
    APP_LAUNCH("app launch", 20_000),
    /** 自检页的控件树读得到", "要的控件都在;Virtual display的Screenshot不是一片黑or一片空。 */
    SCREEN_READING("screen reading", 10_000),
    /** 在自检页Up点按", "打英文和Chinese", "Scroll", "Back,每一样都回读核对。 */
    ACTIONS("actions", 20_000),
    /** 自检页一直在动的十几秒里,Virtual display的画面一直在变", "控件树一直读得到。 */
    STAYS_ALIVE("stays alive", 25_000),
    /** 主屏最Up面的任务从头到尾没变。 */
    MAIN_SCREEN("main screen", 5_000),
    /** Built-in browserOpen一页本地Web(Offline),读出Text", "Tapping按钮再核对。 */
    BROWSER("browser", 15_000),
    /** Sandbox里跑 `echo ok` 和一行 Python(只在 arm64 Up;Runtime没准备OK算Partial,不现装)。 */
    SANDBOX("sandbox", 20_000),
    /** 能Open里面 App 的另一份User(分身", "工作资料)有几份;只数,不列 App,私密空间不算。 */
    APP_COPIES("app copies", 10_000),
    ;

    /** Report里的编号,从 1 起。 */
    val number: Int get() = ordinal + 1

    /** 先要过的几项。 */
    val needs: List<SelfCheck>
        get() = when (this) {
            DEVICE, PERMISSIONS, BROWSER, SANDBOX -> emptyList()
            HELPER -> listOf(DEVICE)
            VIRTUAL_DISPLAY -> listOf(HELPER)
            APP_LAUNCH -> listOf(PERMISSIONS, VIRTUAL_DISPLAY)
            SCREEN_READING -> listOf(APP_LAUNCH)
            ACTIONS -> listOf(SCREEN_READING)
            STAYS_ALIVE -> listOf(SCREEN_READING)
            MAIN_SCREEN -> listOf(VIRTUAL_DISPLAY)
            APP_COPIES -> listOf(HELPER)
        }

    /**
     * 只排先后", "不要求Pass的项:等这些项跑完(不管结果)再From。几项可以并行跑,但共用同一块Virtual display的
     * 动作和观察不能同时来;要不要Skipped仍只看 [needs]。
     */
    val after: List<SelfCheck>
        get() = when (this) {
            STAYS_ALIVE -> listOf(ACTIONS)
            MAIN_SCREEN -> listOf(APP_LAUNCH, STAYS_ALIVE)
            else -> emptyList()
        }
}

enum class CheckStatus {
    Pending, Running, Pass, Partial, Fail, Skipped;

    /** 过了:能用,or部分能用。依赖它的项照跑。 */
    val passed: Boolean get() = this == Pass || this == Partial

    /** 已经有Conclusion(不再变)。 */
    val final: Boolean get() = this != Pending && this != Running
}

/**
 * 给User的一句话Speak的是哪种情况(界面按它取本地化的Text,Report里不写)。都是通用的Speak法:原因加Up能做的Next。
 */
enum class Advice {
    /** 系统VersionsLow于安卓 12,Phone control用不了。 */
    PhoneTooOld,
    /** 系统里NoneWireless debugging:SwitchComputerVia USB 启动。 */
    NoWirelessDebugging,
    /** 这个环境里Developer options和Wireless debugging都None,Actions不了Phone里的 App;Chat", "Web", "Files和计算照常Ready。 */
    PhoneControlUnavailable,
    /** None障碍没开。 */
    TurnOnAccessibility,
    /** None障碍开着却没在运行:关掉再Open。 */
    RestartAccessibility,
    /** Notifications没Allow:看不到进度和「需要You」的提醒。 */
    AllowNotifications,
    /** 电池Restricted制:Background可能被停掉。 */
    AllowBattery,
    /** Built-in helper没在运行:先DonePhone control的Settings。 */
    SetUpPhoneControl,
    /** 建不了Virtual display。 */
    DisplayFailed,
    /** 助手以 root(uid 0)身份运行:安卓不让 root 建Virtual display,要以 shell 身份起助手。 */
    RootHelper,
    /** 安卓 14 以DownVirtual displayNone自己的焦点,BackgroundActions时主屏的Input焦点可能短暂丢失。 */
    FocusShared,
    /** 页面没开到 Vexia Zovex 的屏Up。 */
    LaunchFailed,
    /** 系统Settings开到了主屏Up。 */
    OpenedOnMainScreen,
    /** 系统Settings正在You的主屏Up用着,这一步没Turn on它。 */
    SettingsInUse,
    /** 控件树读不到or缺控件。 */
    ReadFailed,
    /** Screenshot是一片黑or一片空。 */
    BlankFrames,
    /** 点按", "Type", "ScrollorBack没Worked。 */
    ActionFailed,
    /** Back等Press key被系统Refuse:Built-in helper缺注入Press key的Permissions(Developer options里的调试安全开关关着,#1107)。界面附Up按厂商的Change法。 */
    KeyInjectDenied,
    /** Virtual display的画面过一会儿就不动了。 */
    FramesStopped,
    /** 主屏最Up面的任务变了。 */
    MainScreenChanged,
    /** 系统里NoneReady的 WebView。 */
    NoWebView,
    /** Built-in browser没读出or没点成。 */
    WebFailed,
    /** Sandbox只在 arm64 PhoneUp有。 */
    SandboxUnsupported,
    /** Runtime还没准备OK。 */
    SandboxNotPrepared,
    /** 命令没跑出预期的结果。 */
    SandboxFailed,
    /** 这一项超时。 */
    TimedOut,
    /** 这一项Error。 */
    Error,
    /** 整次自检的Time用完了。 */
    OutOfTime,
    /** UserCancel了。 */
    Cancelled,
}

/**
 * 一项跑完的Conclusion。[detail] 是写进Report的一行事实(英文,不含个人Data:不写Account", "App 列表", "User的Content", "序列号);
 * [advice] 让界面给一句本地化的Large白话;Pass时一般为空。
 */
data class CheckOutcome(val status: CheckStatus, val detail: String, val advice: Advice? = null) {
    companion object {
        fun pass(detail: String) = CheckOutcome(CheckStatus.Pass, detail)
        fun partial(detail: String, advice: Advice) = CheckOutcome(CheckStatus.Partial, detail, advice)
        fun fail(detail: String, advice: Advice) = CheckOutcome(CheckStatus.Fail, detail, advice)
        fun skipped(detail: String, advice: Advice? = null) = CheckOutcome(CheckStatus.Skipped, detail, advice)
    }
}

/**
 * 命令Error时附带的Output:光有退出码看不出原因。只用于自检自己跑的固定命令的Output;
 * 异常的 message 仍不进Report(可能带个人Data),只记类名。
 * 先按Run records的规则打码(API key", "Bearer 等),空白压成一行,只留末尾至多 [MAX_TAIL] 个字符(报错一般在Last)。
 */
object SelfCheckDiagnostics {
    const val MAX_TAIL = 200
    private val SPACES = Regex("\\s+")

    fun tail(text: String?, max: Int = MAX_TAIL): String? {
        val line = text?.let(Redactor::text)?.replace(SPACES, " ")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (line.length <= max) return line
        var start = line.length - max
        // 起点落在一对代理Medium间时往后让一格,不留半个字符
        if (line[start].isLowSurrogate() && line[start - 1].isHighSurrogate()) start++
        return "…" + line.substring(start)
    }
}

/** 一项此刻的Status:还没跑", "在跑", "or者Conclusion;[blockedBy] 是因为它没过才Skipped的那一项。 */
data class CheckResult(
    val check: SelfCheck,
    val status: CheckStatus = CheckStatus.Pending,
    val detail: String = " ",
    val advice: Advice? = null,
    val blockedBy: SelfCheck? = null,
    val durationMs: Long = 0,
)

/**
 * Report抬头的Device事实,都From系统公开的API type;不含序列号", "Account这类能认出人的东西。
 * [wirelessDebugging] 系统里有NoneWireless debugging这一项,读不准为 null;[developerOptionsPage] 系统里打不打得开Developer options页,不知道为 null。
 * [phoneControlUnavailable] 是这个环境None能起助手的路(和Steer页同一个判断)。
 */
data class DeviceFacts(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdk: Int,
    val abis: List<String>,
    val ramBytes: Long,
    val screenWidth: Int,
    val screenHeight: Int,
    val wirelessDebugging: Boolean?,
    val appVersion: String,
    val appBuild: String,
    val developerOptionsPage: Boolean? = null,
    val phoneControlUnavailable: Boolean = false,
    /** 系统皮肤与Versions([com.wangzan101.vexia_zovex.core.device.DeviceProfile.rom]);没给不写。 */
    val rom: String? = null,
) {
    /** 机型:型号里已带厂商名时只写型号。 */
    val modelName: String get() = com.wangzan101.vexia_zovex.core.device.DeviceIdentity.modelName(manufacturer, model)

    val arm64: Boolean get() = ARM64 in abis

    companion object {
        const val ARM64 = "arm64-v8a"
        /** Phone control的最Low系统Versions(安卓 12)。 */
        const val MIN_PHONE_SDK = 31
        /** 安卓 14 起Virtual display能有自己的焦点。 */
        const val OWN_FOCUS_SDK = 34
    }
}

/**
 * 自检要的安卓Capabilities。界面那边的实Now app 里;单元TestUse成假的。
 * 每一项都可能因超时orUserCancel被打断,要能及时Stop;Error可以直接抛,跑的那一边按Error记。
 */
interface SelfCheckPort {
    /** 第一项「Device」的事实(Read only系统API type,很Fast)。 */
    suspend fun facts(): DeviceFacts

    /** 跑一项([SelfCheck.DEVICE] 以外;那一项由 [facts] 判)。 */
    suspend fun check(check: SelfCheck): CheckOutcome

    /** 放掉跑的过程Medium占着的一切(Virtual display", "自检页", "Web标签", "助手Connection)。跑完", "Cancel", "Error都会调,可能调不止一次。 */
    suspend fun release()
}

package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.screen.visual.FrameGrid
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val DOUBLE_TAP_UNSUPPORTED = "double_tap_unsupported"

const val CHORD_UNSUPPORTED = "key_chord_unsupported"

const val LONG_PRESS_UNSUPPORTED = "long_press_unsupported"

/** 两次Tap之间的Interval:够短才会被认成双击(安卓的双击时限是 300 毫秒)。 */
const val DOUBLE_TAP_GAP_MS = 120L

/** Swipe手势的Default时长。 */
const val DEFAULT_SWIPE_MS = 400L

/** 与 tap 的Use算互逆:n = round(p*999/(size-1)),夹在 0–999。 */
fun normalize(p: Int, size: Int): Int {
    if (size <= 1) return 0
    return min(999, max(0, (p * 999.0 / (size - 1)).roundToInt()))
}

/**
 * 屏幕Up的一个元素。ref 形如 "@e3";center 为像素(Port内部用,交给Model前Use成 0–999);bounds 为 [l,t,r,b],已归一到 0–999。
 * [hint]:Input框里Show的是Notes语/预置词(name 就是它),不是已经Input的Content。
 * [focused]:有Input焦点(Enter", "空格作用在它Up面)。
 * [secret]:Password框。
 * [placeholder]:Input框自己的Notes语(打了字之后也还在,和此刻Show的 [name] None关);None为 null。
 * [searchField]:控件按自己的语义就是Search框(Web的 type=search", "role=searchbox", "Enter键标成Search;安卓的Search框控件)。
 * [states]:控件此刻为真的Status([UiStates] 里的Name:选Medium", "勾Up", "Expand", "按Down", "Unavailable);判动作效果时开关一拨就看得出。
 * [href]:Web链接的目标(和Current页同一Source的只有路径,以 / 开头);Phone和不是链接的为 null。
 */
data class UiElement(
    val ref: String,
    val role: String,
    val name: String,
    val centerX: Int,
    val centerY: Int,
    val bounds: List<Int>,
    val resourceId: String?,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val hint: Boolean = false,
    val focused: Boolean = false,
    /** WebUp页面声明给这个控件的Fast捷键(aria-keyshortcuts", "accesskey Use成 Alt+键),写法同 web_interact 的 key。 */
    val keyShortcuts: List<String> = emptyList(),
    val secret: Boolean = false,
    val placeholder: String? = null,
    val searchField: Boolean = false,
    val states: Set<String> = emptySet(),
    val href: String? = null,
    /** 只能Long-pressing(按住才出Menu的列表行):能当Long-pressing的目标,点了常常没反应,所以不算 [clickable]。 */
    val longClickable: Boolean = false,
) {
    /** NoneName且不可交互的节点对ModelNone信息量。 */
    val meaningful: Boolean get() = name.isNotBlank() || clickable || editable || scrollable
}

/** 控件Status的Name,Phone与Web共用。 */
object UiStates {
    const val CHECKED = "checked"
    const val SELECTED = "selected"
    const val EXPANDED = "expanded"
    const val PRESSED = "pressed"
    const val DISABLED = "disabled"
    val ALL = setOf(CHECKED, SELECTED, EXPANDED, PRESSED, DISABLED)
}

/**
 * [changedDuringRead]:读这份列表的前后界面不一致(页面自己在动),列表可能和屏幕对不Up。
 * [protected]:有明确依据认定Current页面受系统防截屏保护,画面看不到。
 * [captureError]:画面不能作为CurrentContentUse,但None依据断言是防截屏;Value是通用错误码。
 * 此时仍可Use读到的None障碍元素,不能把黑帧or旧帧交给视觉Model。
 * [hasWindow]:屏Up有 App 窗口(根节点读不读得到都算);为 false 且None元素时才是真正的空屏。
 * [web]:WebReading the screen时的页面信息;PhoneReading the screen时为空。
 * [unreadableApp]:读不到窗口Content(安全窗口", "启动画面", "Show在别处),但Port按焦点窗口or最Up面的任务知道前台是哪个 App 时,
 * 它的Package名;读得到or不知道时为 null。有它时「None元素」不等于「没Open app」。
 */
data class ScreenSnapshot(
    val snapshotId: String,
    val packageName: String?,
    val elements: List<UiElement>,
    val width: Int,
    val height: Int,
    val changedDuringRead: Boolean = false,
    val protected: Boolean = false,
    val hasWindow: Boolean = true,
    val web: WebInfo? = null,
    val unreadableApp: String? = null,
    /** PhoneNone障碍窗口的完整可见层级;Web和TestPort可不提供。 */
    val windows: List<UiWindowTree> = emptyList(),
    /** Previous match动作过后才开到User主屏Up", "读this screen前刚挪回来的 App(见 [OpenedElsewhere]);None为 null。 */
    val opened: OpenedElsewhere? = null,
    /** 画面Unavailable但不是已证实的防截屏;见Up方 [captureError] Speak明。 */
    val captureError: String? = null,
)

/**
 * 动作让一个 App 开到了 Vexia Zovex 的屏以外", "User的主屏Up(App 不是从自己在 Vexia Zovex 屏Up的页面里Open它,系统就放到了主屏)。
 * [packageName] 那个 App(系统问Open哪一个时是问的那个窗口所在的Package),[app] 它的Show名。
 * [pulledBack]:已挪到 Vexia Zovex 的屏", "在最Up面;为 false 时它留在User的主屏Up没动(User正用着的那个 App,or系统在问User)。
 * [inProfile]:这个 App 装了两份(分身", "工作资料)时开的是哪一份,[MAIN_PROFILE] 本来那份", "[OTHER_PROFILE] 另一份;只装了一份or看不出为 null。
 * [picker]:开出来的是系统问「用哪一个Open」的窗口(同一 App 装了两份", "几个 App 都能Open等)。它从不挪:留给User在自己屏Up选,
 * 选之前任务停着等;[app] 是问的那个 App 的Name(认得出时)。
 * [closed]:User把那个问题关了,什么也没Open。[byUser]:选出来的 App 要User亲手处理,User在自己屏Up处理完", "点了Resume。
 * [needsUser]:冒到主屏Up的是要User亲手处理的弹窗(Sign inVerify", "Account确认", "Pay确认一类),留在主屏给他们点。
 */
data class OpenedElsewhere(
    val packageName: String, val app: String?, val pulledBack: Boolean, val inProfile: String? = null, val picker: Boolean = false,
    val closed: Boolean = false, val byUser: Boolean = false, val needsUser: Boolean = false,
) {
    /** 此刻还在User的主屏Up(User正用着,or系统正在问User)。 */
    val onUserScreen: Boolean get() = !pulledBack && !closed && !byUser

    fun toJson(): JsonObject = buildJsonObject {
        put("package", packageName)
        app?.let { put("app", it) }
        put("pulledBack", pulledBack)
        if (onUserScreen) put("onUserScreen", true)
        if (needsUser) put("needsUser", true)
        inProfile?.let { put("inProfile", it) }
        if (picker) put("picker", true)
        if (closed) put("closed", true)
        if (byUser) put("byUser", true)
    }

    companion object {
        const val MAIN_PROFILE = "main"
        const val OTHER_PROFILE = "other"
    }
}

/** 从Current任务的Virtual display收到的界面事件；Notifications事件可以From整台Device。 */
data class ScreenEvent(val type: String, val packageName: String?, val text: String?)

/** 开屏「Skipped」的定向查找结果(见 [ScreenPort.skipScan]):最Up面 App 窗口的Package", "按Text / 控件 id 命Medium的少数控件;[width]/[height] 是屏幕像素。 */
data class SkipScan(val packageName: String?, val nodes: List<SkipNode>, val width: Int, val height: Int)

/** 一个命Medium的控件:[bounds] 0–999,[centerX]/[centerY] 像素;[key] 交回 [ScreenPort.clickSkip]。 */
data class SkipNode(val key: Int, val text: String, val id: String?, val bounds: List<Int>, val centerX: Int, val centerY: Int)

/**
 * 记住每个 App 点掉过的开屏「Skipped」按钮的控件 id(完整的 `Package名:id/Name`),Down次Open先按它查,一次就命Medium。
 * 只是程序用的Small表,不进 App 知识和Notes词;Recent点Medium的排前面。
 */
interface SplashMemory {
    fun ids(pkg: String): List<String>
    fun remember(pkg: String, id: String)

    object None : SplashMemory {
        override fun ids(pkg: String) = emptyList<String>()
        override fun remember(pkg: String, id: String) {}
    }
}

/** 本机 OCR 从Current屏幕图像读出的Text行，边界采用与None障碍元素相同的 0–999 坐标；[confidence] 是Speech input给的 0–1 置信度，None为 null。 */
data class VisibleTextLine(val text: String, val bounds: List<Int>, val confidence: Float? = null)

/** Built-in helper以 Android shell 身份执行命令的结果。 */
data class SystemCommandResult(val exitCode: Int, val output: String)

/** Input后读回Input框的核对结果;读不回来(Password框", "读不到节点)为 UNKNOWN。 */
enum class Verification(val wire: String) { MATCH("match"), MISMATCH("mismatch"), UNKNOWN("unknown") }

sealed interface ActionResult {
    /**
     * 动作已Send。其余字段是Port事后核实到的事实,null/false 表示None核实or不适用:
     * [changed] 动作前后界面是否变化;[appSwitched] 前台已不是目标 App 时的CurrentPackage名;
     * [relocated] 编号已过期", "按原元素特征在New界面里找回后执行,[relocatedTo] 是找回的元素Now的Name;
     * [switchedByTarget] New前台是目标 App 在自己的任务里Open的(如Share到另一个 App),不是外来打断;[verification] Input回读结果;
     * [hint] Port对这次结果的补充Speak明(例如为什么核实不了),原样转给Model;
     * [secret] Input的目标是Password框(Run records据此不记原文);
     * [settled] Web有 DevTools 时动作后等到了网络空闲且页面安静为 true,到Up限还没静Down来为 false,其余为 null;
     * [coveredBy] Open的 App 已在最Up面,但另一个Package的窗口盖在它Up面(Permissions弹窗", "AccountChoose器)时那个Package;
     * [chooser] Open app 后系统先问「Open哪一个」(同一 App 装了两份等),选OK之前 App 还没到前台;
     * [opened] 这个动作让一个 App 开到了User的主屏Up(见 [OpenedElsewhere]);
     * [inProfile] 刚到前台的 App 装了两份时开的是哪一份(见 [OpenedElsewhere.inProfile]):系统问过Open哪一个之后,
     * 以及目标 App 列出过另一份", "or要的就是另一份时每次都报;[profileUser] 是此刻屏Up那一份所属的User编号,
     * [requestedUser] 是Open时要的那份User(要的是本来那份为 null)。
     */
    data class Ok(
        val changed: Boolean? = null,
        val appSwitched: String? = null,
        val relocated: Boolean = false,
        val relocatedTo: String? = null,
        val switchedByTarget: Boolean = false,
        val verification: Verification? = null,
        val hint: String? = null,
        val secret: Boolean = false,
        val settled: Boolean? = null,
        val coveredBy: String? = null,
        val chooser: LaunchChoice? = null,
        val opened: OpenedElsewhere? = null,
        val inProfile: String? = null,
        val profileUser: Int? = null,
        val requestedUser: Int? = null,
    ) : ActionResult

    /** Quoted已过期时 reason 为 "ref_expired"。[hint] 是Port的补充Speak明(例如盖住目标的是什么),原样附在错误Speak明后。 */
    data class Failed(val reason: String, val hint: String? = null) : ActionResult
}

/** Open app 时这个 App 正被另一个任务用着(同一个 App 同时只能在一块屏Up)。 */
const val APP_IN_USE_BY_OTHER_TASK = "app_in_use_by_other_task"

/** [ScreenPort.awaitAppFree] 的结果。 */
enum class AppWait {
    /** 放开了,可以Open了。 */
    Free,
    /** 等到时限仍被占着。 */
    TimedOut,
    /** 占着它的任务正在等这个任务手里的 App:等Down去谁也等不到,None等。 */
    WouldDeadlock,
    /** 这个Port不和别的任务争 App,没什么可等。 */
    Unsupported,
}

/** Agent 观察和ActionsPhone屏幕的唯一入口,由 Android 模块实现。 */
interface ScreenPort {
    val appAccess: com.wangzan101.vexia_zovex.core.device.access.AppAccessPolicy get() = com.wangzan101.vexia_zovex.core.device.access.AppAccessPolicy.ALLOW

    /** 仅核对窗口归属,不Read屏幕Content。空屏Ready;有窗口但归属Unknown时Refuse。 */
    suspend fun checkAppAccess() {}

    /** 确保底层屏幕Ready(如惰性Virtual display按需建OK);None需建屏的PortDefaultReady。 */
    suspend fun ensureDisplay(): ActionResult = ActionResult.Ok()

    suspend fun snapshot(): ScreenSnapshot

    /** 读一屏但不登记编号(Model手里的 ref 不受影响);不可逆判定用。 */
    suspend fun peek(): ScreenSnapshot = snapshot()
    suspend fun screenshotPng(): ByteArray?
    /** 可选的本机TextSpeech input；null 表示Current画面不可读orPortNone OCR。 */
    suspend fun readVisibleText(): List<VisibleTextLine>? = null
    suspend fun tapRef(ref: String, snapshotId: String): ActionResult
    suspend fun tapXY(x: Int, y: Int): ActionResult
    /** 双击(两次TapInterval在系统认双击的时限内);Not supported的Port报 double_tap_unsupported。 */
    suspend fun doubleTapRef(ref: String, snapshotId: String): ActionResult = ActionResult.Failed(DOUBLE_TAP_UNSUPPORTED)
    suspend fun doubleTapXY(x: Int, y: Int): ActionResult = ActionResult.Failed(DOUBLE_TAP_UNSUPPORTED)
    /**
     * Long-pressing:在目标Up按住 [holdMs] 毫秒再抬手,用于只在Long-pressing时才OpenMenu的控件。
     * 有控件自己的Long-pressing动作就发它,None就在控件Medium心原地按住;Not supported的Port报 long_press_unsupported。
     */
    suspend fun longPressRef(ref: String, snapshotId: String, holdMs: Long): ActionResult = ActionResult.Failed(LONG_PRESS_UNSUPPORTED)
    suspend fun longPressXY(x: Int, y: Int, holdMs: Long): ActionResult = ActionResult.Failed(LONG_PRESS_UNSUPPORTED)
    suspend fun typeText(ref: String?, snapshotId: String?, text: String): ActionResult
    suspend fun clearText(ref: String?, snapshotId: String?): ActionResult

    /**
     * 往这一点([x],[y] 为像素)Up的Input框里Type:先点它,点出了拿着焦点的Input框就照常打,树里看不到Input框时经ClipboardPaste", "
     * 比Type前后屏Up的字核对;Paste后前后一点没变为 point_not_typed(那一点多半不是Input框,or没拿到焦点)。
     * Default先点再按焦点Type,不另核对那一点。
     */
    suspend fun typeAt(x: Int, y: Int, text: String): ActionResult =
        tapXY(x, y).let { if (it is ActionResult.Ok) typeText(null, null, text) else it }

    /** Clear这一点Up的Input框,How-tos同 [typeAt]。 */
    suspend fun clearAt(x: Int, y: Int): ActionResult =
        tapXY(x, y).let { if (it is ActionResult.Ok) clearText(null, null) else it }
    suspend fun scroll(ref: String?, snapshotId: String?, down: Boolean): ActionResult
    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = DEFAULT_SWIPE_MS): ActionResult

    /**
     * 停留时顺手轻轻滚一Down([fraction] 个屏幕or视口High度,正为往Down),不点任何东西。Web走和往Down滚一样的原生Input", "不移动指针;
     * Phone在占了Large半屏的那块可ScrollContentUp慢慢划一Small段。这会儿不便滚(有弹框", "Input法开着", "Input框拿着焦点", "看不到可滚的Content)时不滚,
     * Back false;滚了为 true。Default不滚。
     */
    suspend fun idleScroll(fraction: Double): Boolean = false
    /** Multi-touch gesture；每条路径是按Time先后排列的像素点，所有手指同时移动。 */
    suspend fun gesture(paths: List<List<Pair<Int, Int>>>, durationMs: Long): ActionResult = ActionResult.Failed("unsupported")
    suspend fun back(): ActionResult
    suspend fun pressKey(keyCode: Int): ActionResult

    /** Fast捷键:按住 [modifiers] 按 [keyCode](如 Ctrl+A Select all)。按不了这个组合的PortBack [CHORD_UNSUPPORTED]。 */
    suspend fun pressChord(modifiers: Set<KeyModifier>, keyCode: Int): ActionResult = ActionResult.Failed(CHORD_UNSUPPORTED)
    suspend fun openApp(packageName: String, cold: Boolean = false): ActionResult

    /**
     * Open装在另一份User [userId] 里的那份 [packageName](分身", "工作资料,见 [appCopies]);其余同 [openApp]。
     * 那份User不能用", "or那里没装这个 App 时Error copy_not_found。Not supported的PortBack unsupported。
     */
    suspend fun openAppCopy(packageName: String, userId: Int, cold: Boolean = false): ActionResult = ActionResult.Failed("unsupported")

    /**
     * [packageName](另一份User [userId] 里的那份;null 是本来那份)正被另一个任务用着时([APP_IN_USE_BY_OTHER_TASK]),
     * 最多等 [timeoutMs] 到它放开。只是等,不Open:等到了Calls方再Open一次。占着它的任务自己正在等这个任务手里的
     * App(互相等,谁也等不到)时不等,当场Back [AppWait.WouldDeadlock]。不和别的任务争 App 的PortBack [AppWait.Unsupported]。
     */
    suspend fun awaitAppFree(packageName: String, userId: Int?, timeoutMs: Long): AppWait = AppWait.Unsupported

    /**
     * 在 Agent 的屏UpOpen一个链接or安卓Settings页([action] 为 null 时按 VIEW Open [uri]);[packageName] 限定由哪个 App Open。
     * Error原因:link_unresolved(None App 能Open)", "invalid_link", "app_in_use_by_user。Not supported的PortBack unsupported。
     */
    suspend fun openLink(action: String?, uri: String?, packageName: String?): ActionResult = ActionResult.Failed("unsupported")

    /**
     * 把一段TextShare给 [packageName](ACTION_SEND text/plain),在 Agent 的屏UpOpen它的Share页;只Open,不Send。
     * 这个 App None收TextShare的页面时Error cannot_share;其余和 [openApp] 一样(建屏", "User正In use", "系统问Open哪一个)。Not supported的PortBack unsupported。
     */
    suspend fun shareText(packageName: String, text: String): ActionResult = ActionResult.Failed("unsupported")

    /** 这个Port能不能ShareAudio;不能时PhoneTools不提供 phone_share_audio。 */
    val canShareAudio: Boolean get() = false

    /**
     * 把Workspace里的一段AudioShare给 [packageName](ACTION_SEND + EXTRA_STREAM,content URI AllowOther partyRead),在 Agent 的屏UpOpen它的Share页;
     * 只Open,不Send。这个 App None收AudioShare的页面时Error cannot_share;Not supported的PortBack unsupported。
     */
    suspend fun shareAudio(packageName: String, path: String, text: String?): ActionResult = ActionResult.Failed("unsupported")
    /** 这个Port能不能ShareImages(ACTION_SEND + EXTRA_STREAM);不能时PhoneTools不提供 phone_share_image。 */
    val canShareImage: Boolean get() = false

    /**
     * 把Workspace里的一张ImagesShare给 [packageName](ACTION_SEND + EXTRA_STREAM,content URI AllowOther partyRead),在 Agent 的屏UpOpen它的Share页;
     * 只Open,不Send。这个 App None收ImagesShare的页面时Error cannot_share;Not supported的PortBack unsupported。
     */
    suspend fun shareImage(packageName: String, path: String, text: String?): ActionResult = ActionResult.Failed("unsupported")

    /** 这个Port能不能ShareVideo;不能时PhoneTools不提供 phone_share_video。 */
    val canShareVideo: Boolean get() = false

    /**
     * 把Workspace里的一段VideoShare给 [packageName](ACTION_SEND + EXTRA_STREAM,content URI AllowOther partyRead),在 Agent 的屏UpOpenShare页;
     * 只Open,不Send。这个 App None收VideoShare的页面时Error cannot_share;Not supported的PortBack unsupported。
     */
    suspend fun shareVideo(packageName: String, path: String, text: String?): ActionResult = ActionResult.Failed("unsupported")

    /**
     * 经安卓StandardAPI type做一个系统动作(见 [SystemAction]):先查有None App 接,None报 not_supported;有就在 Agent 的屏Up交给它
     * (第一次Time taken建屏,User正在主屏用那个 App 时不Open)。Not supported的PortBack unsupported。
     */
    suspend fun systemAction(action: SystemAction): SystemActionResult = SystemActionResult(ActionResult.Failed("unsupported"))

    /**
     * 经安卓日历提供方一次写入一批日程，不Open日历界面。Calls方已完整校验All事件；
     * Permissions不足", "None可写日历or写入结果不确ScheduledBack对应Error原因，不AutomaticUse路径重写。
     */
    suspend fun bulkCalendarInsert(events: List<SystemAction.AddCalendarEvent>): SystemActionResult =
        SystemActionResult(ActionResult.Failed(SystemActionResult.NOT_SUPPORTED))

    /**
     * 把编号 [ref] 那个滚轮(or滚轮里的一项)转到Show [value]:在Port里一次做完(能Input就Input,能None障碍滚就一格格滚,
     * 都不行就按一格多High拖),每做几Down读回一次。Not supported的Port报 unsupported。
     */
    suspend fun setWheel(ref: String, snapshotId: String, value: String): WheelOutcome =
        WheelOutcome(false, null, null, 0, "none", error = "unsupported")
    /** 界面事件计数,只用来判断两次读数之间有NoneNew事件。None法跟踪的PortBack null。 */
    suspend fun uiRevision(): Long? = null
    suspend fun waitStable(timeoutMs: Long): Boolean
    /**
     * 等这块屏的Down一次界面变化,最多 [timeoutMs];等到Back true。事件驱动的Port在有界面事件(None障碍事件", "页面变动)时醒来,
     * Not supported的Port等满时限Back false,由Calls方按Interval重读。
     */
    suspend fun awaitChange(timeoutMs: Long): Boolean { delay(timeoutMs.coerceAtLeast(0)); return false }
    /** Wait事件驱动的界面条件；condition: appear/disappear/activity/stable。 */
    suspend fun waitFor(condition: String, value: String?, timeoutMs: Long): Boolean = false
    /** 监ListenVirtual display的界面事件，or全局Notifications；仅在Calls期间订阅。 */
    suspend fun nextEvent(kind: String, packageName: String?, timeoutMs: Long): ScreenEvent? = null
    /** 在一段Time内持续收集事件；单次订阅不会漏掉两次事件间的变化。 */
    suspend fun watchEvents(kind: String, packageName: String?, durationMs: Long, maxEvents: Int): List<ScreenEvent> =
        listOfNotNull(nextEvent(kind, packageName, durationMs))
    /** 直接经任务持有的 shell 助手执行命令。 */
    suspend fun systemCommand(command: String): SystemCommandResult? = null
    suspend fun listApps(): List<Pair<String, String>> // Package名, Show名

    /** 也装在This phone另一份User里(分身", "工作资料等)的 App:Package名 → 那几份User的Name。查不到orNot supported时为空。 */
    suspend fun otherProfiles(): Map<String, List<String>> = emptyMap()

    /** 能Open的另一份 App(装在分身", "工作资料一类的另一份User里,规则见 [AppCopies]);查不到orNot supported时为空。 */
    suspend fun appCopies(): List<AppCopy> = emptyList()

    /**
     * 任务Until时这份 App 怎么办(见 [AfterTaskMarks]):只Remember,此刻什么也不动。Not supported的Port(None任务Until时的去留)为 null。
     */
    val afterTask: AfterTaskMarks? get() = null

    /** 把User主屏Up正开着的 App 接到 Agent 的屏Up接着做;Not supported的Port报 unsupported。 */
    suspend fun takeUserApp(): ActionResult = ActionResult.Failed("unsupported")

    /** 把 Agent 屏Up正In use的 App 挪到User主屏的最Up面(Hand back给User)。 */
    suspend fun presentToUser(): ActionResult = ActionResult.Failed("unsupported")

    /** 屏幕诊断;PortNot supported时为 null,由Calls方按元素列表粗判。 */
    suspend fun checkScreen(): ScreenCheck? = null

    /** Current页面是否受系统防截屏保护。 */
    suspend fun isProtected(): Boolean = false

    /**
     * 开屏广告的定向查找:让系统在 App 进程里按「Skipped / skip」等字和常见广告控件 id 找,只传回命Medium的几个,不读整棵树(Large页面也Fast)。
     * [thorough] 为 false 时只查最常见的字(每查一样都要 App 答一次,刚启动时它正忙)。
     * [ids] 是记住的按钮 id(见 [SplashMemory]),每轮最先查,命Medium了这轮就不再查字。Not supported的Port为 null。
     */
    suspend fun skipScan(thorough: Boolean = true, ids: List<String> = emptyList()): SkipScan? = null

    /** This phoneUp记住的各 App Skipped按钮;Not supported的Port什么都不记。 */
    val splashMemory: SplashMemory get() = SplashMemory.None

    /** 最Up面 App 窗口里有字or可点的控件数,数到 [cap] 就停:分「开屏页 / Works页」用。Large页面要逐个取节点,慢(秒级),别放在要Fast的路径Up。 */
    suspend fun pageContent(cap: Int): Int? = null

    /** 点 [skipScan] Recent一次给出的 [key]:对控件(or可点的Up层)发None障碍Tap,不行再在Medium心做手势。 */
    suspend fun clickSkip(key: Int): Boolean = false

    /** 在 ([x],[y]) FastTapping,不等效果核对(Skipped按钮第二次点用,要Fast);Default走 [tapXY]。 */
    suspend fun tapSkip(x: Int, y: Int): Boolean = tapXY(x, y) is ActionResult.Ok

    /** 这块屏Up界面变了(Content", "页面", "窗口)的信号,只是个提醒,Don’t sendContent;Not supported的PortNone信号。 */
    fun uiChanges(): kotlinx.coroutines.flow.Flow<Unit> = kotlinx.coroutines.flow.emptyFlow()

    /** 此刻画面缩成的亮度格子(判动作效果用,见 [FrameGrid.sample]);None画面", "PortNot supported时为 null。要便宜:不编码Images。 */
    suspend fun frameGrid(): FrameGrid? = null
}

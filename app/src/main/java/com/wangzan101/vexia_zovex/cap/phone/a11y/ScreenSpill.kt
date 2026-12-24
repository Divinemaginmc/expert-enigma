package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.device.SystemPackages
import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.accounts.AccountManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.wangzan101.vexia_zovex.core.screen.uistate.LaunchChoice
import com.wangzan101.vexia_zovex.core.screen.uistate.LaunchChooser
import com.wangzan101.vexia_zovex.core.screen.uistate.OpenedElsewhere
import com.wangzan101.vexia_zovex.cap.phone.shell.MainScreenWatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 「App 被开到User主屏Up」的整块处理:动作前后盯梢主屏冒出来的任务,把开到主屏Up的 App 挪回 Vexia Zovex 的屏,
 * or等User在主屏Up选完/亲手处理完。共享 [AndroidScreen] 的字段与方法经 [screen] 后向Quoted访问。
 */
internal class ScreenSpill(private val screen: AndroidScreen) {

    /** 一次动作的盯梢:[since] From的时刻,[topBefore] 那时主屏最Up面的任务,[agentTopBefore] 那时 Vexia Zovex 屏Up最Up面的任务,
     * [userActiveBefore] 动作From前User刚在主屏Up动过手。 */
    internal class Watch(val since: Long, val topBefore: Int, val agentTopBefore: Int, val userActiveBefore: Boolean)

    /** 挪回来的 App 和(系统问Open哪一个时)认出的选项。 */
    internal class Spill(val opened: OpenedElsewhere, val chooser: LaunchChoice?)

    /** Recent一次动作的盯梢;过了 [AndroidScreen.SPILL_WINDOW_MS] 清掉。 */
    @Volatile internal var watch: Watch? = null

    /** 已经判过的Records到哪个时刻:同一条不判两次。 */
    @Volatile internal var consumed = 0L

    /** 从User主屏挪回 Vexia Zovex 屏Up的任务,和从它们里面Open的:它们在最Up面算目标 App Open的,不算被切走。 */
    internal val adopted: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    internal val _userPick = MutableStateFlow<AndroidScreen.UserPick?>(null)
    /** 正等着User在主屏Up选;任务据此停住,胶囊Up请User选一Down。 */
    internal val userPick: StateFlow<AndroidScreen.UserPick?> = _userPick.asStateFlow()

    /** 等User的那些事办完之后要告诉Model的,Down一次Reading the screenor动作时报出去。 */
    @Volatile internal var pendingReport: Spill? = null

    /** User在主屏Up点东西的时刻和Package(只在动作前后那一Small段里记)。 */
    internal val userTaps = java.util.concurrent.ConcurrentLinkedDeque<MainScreenSpill.Tap>()

    /** Up一次动作From时主屏交互计数;两次动作之间计数变了,Speak明User在主屏Up动过手(动作前的点按,Time点拿不到)。 */
    @Volatile internal var lastInteractions = -1L
    internal val spillScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile internal var tapWatch: Job? = null
    @Volatile internal var tapWatchUntil = 0L

    /** User回主屏桌面的导航证据；桌面 App 按 HOME 解析，不写死。 */
    internal val homeApps: Set<String> by lazy {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        runCatching { screen.a11y.packageManager.queryIntentActivities(home, 0).map { it.activityInfo.packageName } }.getOrDefault(emptyList()).toSet()
    }

    /** 不算开到主屏Up的:Vexia Zovex 自己", "桌面 App。 */
    internal val notSpills: Set<String> by lazy { homeApps + screen.a11y.packageName }

    /** User自己Open app 的系统入口:桌面", "系统界面(Notifications栏", "Recent任务)。 */
    internal val launchSurfaces: Set<String> by lazy { homeApps + SystemPackages.SYSTEM_UI }

    /** 系统记的Last一次启动是不是User从系统入口Open [pkg]([MainScreenSpill.userLaunched]);读不到算不是。 */
    internal fun userLaunched(pkg: String): Boolean {
        val dump = runCatching { screen.shell.runCommand("dumpsys activity starter").getString("output") }.getOrNull() ?: return false
        return MainScreenSpill.userLaunched(pkg, MainScreenSpill.lastStart(dump), launchSurfaces)
    }

    /** 动作之前:请Built-in helper盯着主屏,Remember此刻两块屏最Up面的任务;None屏", "接管Mediumor助手Not supported时为 null(不盯)。 */
    internal fun armSpillWatch(): Watch? {
        if (!screen.hasDisplay || screen.handedOver()) return null
        val count = ScreenAccessibility.mainInteractionCount()
        val userActiveBefore = MainScreenSpill.userActive(false, lastInteractions, count)
        lastInteractions = count
        val since = SystemClock.uptimeMillis()
        watchUserTaps(since + AndroidScreen.SPILL_WINDOW_MS)
        val top = runCatching { screen.shell.watchMainScreen(AndroidScreen.SPILL_WINDOW_MS.toInt()) }.getOrNull() ?: return null
        val agentTop = runCatching { screen.shell.topTaskId(screen.displayId) }.getOrDefault(-1)
        return Watch(since, top, agentTop, userActiveBefore).also { watch = it }
    }

    /** 盯梢期间RememberUser在主屏Up的点按(Vexia Zovex 自己的浮层不算);到期自己停。 */
    internal fun watchUserTaps(until: Long) {
        tapWatchUntil = maxOf(tapWatchUntil, until)
        if (tapWatch?.isActive == true) return
        tapWatch = spillScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val collecting = launch(start = CoroutineStart.UNDISPATCHED) {
                screen.a11y.eventsFor(Display.DEFAULT_DISPLAY).collect { e ->
                    val systemTouch = e.eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START
                    if (MainScreenSpill.isUserTap(e.eventType) &&
                        // Vexia Zovex 浮层自己的控件Tap不是UserOpen了别的 App;系统触摸事件None这种Package名歧义
                        (systemTouch || e.packageName?.toString() != screen.a11y.packageName)
                    ) {
                        // 系统触摸事件带有真实发生时刻;Notifications栏", "桌面等不发控件Tap事件的入口也不能漏掉
                        val at = if (systemTouch) e.eventTime else SystemClock.uptimeMillis()
                        userTaps.addLast(MainScreenSpill.Tap(at, e.packageName?.toString()))
                        while (userTaps.size > AndroidScreen.MAX_USER_TAPS) userTaps.pollFirst()
                    }
                }
            }
            while (true) {
                val left = tapWatchUntil - SystemClock.uptimeMillis()
                if (left <= 0) break
                delay(left)
            }
            collecting.cancel()
        }
    }

    /**
     * 动作之后:问Built-in helper这次动作From后主屏冒出来的任务,按 [MainScreenSpill] 判;开到主屏Up的挪回 Vexia Zovex 的屏,
     * 开在User正用着的 App 里的只报不动。None为 null。
     */
    internal suspend fun takeSpill(w: Watch?, userActiveBefore: Boolean = w?.userActiveBefore == true): Spill? {
        if (w == null || screen.handedOver()) return null
        val b = runCatching { screen.shell.mainArrivals(maxOf(w.since, consumed + 1)) }.getOrNull() ?: return null
        val arrivals = parseArrivals(b)
        arrivals.maxOfOrNull { it.at }?.let { consumed = maxOf(consumed, it) }
        var last: Spill? = null
        for (v in MainScreenSpill.decide(arrivals, w.since, AndroidScreen.SPILL_WINDOW_MS, w.topBefore, notSpills, userTaps.toList(), homeApps, userActiveBefore)) {
            val a = v.arrival
            val pkg = a.packageName ?: continue
            // User自己从桌面", "Notifications栏Open的不是这次动作开的,不挪也不报
            if (v is MainScreenSpill.PullBack && userLaunched(pkg)) {
                Log.i(AndroidScreen.TAG, "task ${a.taskId} ($pkg) was opened by the user from a launch surface; leaving it on the main screen")
                continue
            }
            // 开到User主屏Up的不在App access边界看的那块屏Up:被禁用的不挪", "不读
            screen.appAccess.current().denial(pkg)?.let { throw it }
            last = when (v) {
                // 系统问Open哪一个的先按Choose框处理;要User亲手处理的弹窗(Sign inVerify", "Account确认一类)留在主屏,不挪到 Vexia Zovex 的屏Up
                is MainScreenSpill.PullBack -> leaveForUser(a, pkg, w) ?: leavePopup(a, pkg) ?: pullBack(a, pkg) ?: last
                is MainScreenSpill.InUse -> Spill(OpenedElsewhere(pkg, screen.appLabel(pkg), pulledBack = false, inProfile = inProfileOf(pkg, a.userId)), null)
            }
        }
        if (last != null) Log.i(AndroidScreen.TAG, "opened on the main screen after an action: ${last.opened}")
        return last
    }

    /**
     * Up一次动作的盯梢还没过期时再问一次(那个动作过了一会儿才开出来的);过期了就清掉。
     * User在主屏Up选完", "处理完之后要Speak的,先Speak这个。
     */
    internal suspend fun lateSpill(): Spill? {
        pendingReport?.let { pendingReport = null; return it }
        val w = watch ?: return null
        // 动作Until到Down一次Reading the screen/动作之间User又动了主屏时,不能沿用动作前冻结的 userActiveBefore=false 把User刚开的 App 拉走;
        // 这里不推进 lastInteractions,免得吃掉紧接着 armSpillWatch 对Down一次动作的判断。
        val userActive = MainScreenSpill.userActive(w.userActiveBefore, lastInteractions, ScreenAccessibility.mainInteractionCount())
        val spill = takeSpill(w, userActive)
        if (SystemClock.uptimeMillis() > w.since + AndroidScreen.SPILL_WINDOW_MS) watch = null
        return spill
    }

    /**
     * 冒到主屏Up的是要User亲手处理的弹窗(Sign inVerify", "Account确认", "Pay确认一类):不挪,留在User屏Up。
     * 判据:系统AccountSign inServer(登记了Account认证器", "None桌面图标的Package)的页面,顶层窗口不是整屏(Conversations框", "底部弹层),窗口里有Password框,or页面本身不进Recent任务(excludeFromRecents)。
     * 这类窗口挪到 Vexia Zovex 的屏Up就从User眼前消失,User也就没法在主屏Up点确认。不是为 null。
     * noHistory 不算:很多 App 的开屏页带着它,算进来就把普通 App 当成了弹窗。
     */
    internal suspend fun leavePopup(a: MainScreenSpill.Arrival, pkg: String): Spill? =
        if (needsUserWindow(a, pkg)) popup(a, pkg) else null

    /** 主屏Up这个任务的顶层窗口是不是一个要User亲手处理的弹窗(见 [leavePopup])。最多多等两次 [AndroidScreen.POPUP_SETTLE_MS]。 */
    internal suspend fun needsUserWindow(a: MainScreenSpill.Arrival, pkg: String): Boolean {
        if (isAuthenticatorUi(pkg)) return true
        val activity = a.topActivity?.let {
            runCatching { screen.a11y.packageManager.getActivityInfo(ComponentName(pkg, it), 0) }.getOrNull()
        }
        if (activity != null && activity.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0) return true
        val metrics = screen.a11y.resources.displayMetrics
        // 刚冒出来的窗口可能还在开场动画里(画得比整屏Small),等它停稳再看一次,免得把普通 App 当成弹窗
        var window = topWindowOf(pkg)
        if (window == null) {
            delay(AndroidScreen.POPUP_SETTLE_MS)
            window = topWindowOf(pkg) ?: return false
        }
        if (isNarrow(window, metrics)) {
            delay(AndroidScreen.POPUP_SETTLE_MS)
            val settled = topWindowOf(pkg) ?: return false
            if (isNarrow(settled, metrics)) return true
            window = settled
        }
        return ScreenReader.read(listOf(window), metrics.widthPixels, metrics.heightPixels).passwordField
    }

    internal fun topWindowOf(pkg: String): AccessibilityWindowInfo? =
        ScreenReader.contentWindows(screen.a11y.windowsOn(Display.DEFAULT_DISPLAY)).firstOrNull { it.root?.packageName?.toString() == pkg }

    /**
     * 这个Package是不是系统的AccountSign inServer:登记了Account认证器(AccountManager.authenticatorTypes,平台Data),自己又None桌面图标
     * (None LAUNCHER 入口)。这种PackageNone自己的首页,冒到主屏Up的只会是加Account", "Sign in", "Verify", "CAPTCHA一类页面,本身就是User的事,
     * 整屏", "NonePassword框也不能挪到 Vexia Zovex 的屏Up。有桌面图标的认证器Package(同步联系人的Chat App", "邮箱 App 等)不算,
     * 它们的会话", "Share", "写信页照常挪回。认证器表每次现读:New装的认证器也认得出,这一步只在有页面冒到主屏时才走。
     */
    internal fun isAuthenticatorUi(pkg: String): Boolean {
        val authenticators = runCatching { AccountManager.get(screen.a11y).authenticatorTypes.mapNotNull { it.packageName }.toSet() }
            .getOrDefault(emptySet())
        if (pkg !in authenticators) return false
        // 有桌面图标的Package对 Vexia Zovex 一定看得见(清单里查了 LAUNCHER);查不到才算None
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        val hasLauncher = runCatching { screen.a11y.packageManager.queryIntentActivities(launcher, 0).isNotEmpty() }.getOrDefault(true)
        return MainScreenSpill.authenticatorUi(pkg, authenticators, hasLauncher)
    }

    /** 窗口None遮住整块屏:Conversations框", "底部弹层", "悬浮窗一类。 */
    internal fun isNarrow(window: AccessibilityWindowInfo, metrics: android.util.DisplayMetrics): Boolean {
        val bounds = Rect()
        window.getBoundsInScreen(bounds)
        return bounds.width() < metrics.widthPixels * AndroidScreen.FULL_SCREEN_SHARE || bounds.height() < metrics.heightPixels * AndroidScreen.FULL_SCREEN_SHARE
    }

    internal suspend fun popup(a: MainScreenSpill.Arrival, pkg: String): Spill =
        Spill(OpenedElsewhere(pkg, screen.appLabel(pkg), pulledBack = false, inProfile = inProfileOf(pkg, a.userId), needsUser = true), null)

    /**
     * 开到主屏Up的是系统问「用哪一个Open」的窗口(系统的Choose器,or系统Package的窗口里的选项对得Up装了两份的 App;
     * 各系统的Choose框不一定是原版那个):不挪,留给User在自己屏Up选,Remember来让任务等着。不是为 null。
     */
    internal suspend fun leaveForUser(a: MainScreenSpill.Arrival, pkg: String, w: Watch): Spill? {
        val system = screen.isSystemPackage(pkg)
        val choice = if (system) mainChooser(pkg) else null
        if (MainScreenSpill.handling(system, pkg in screen.systemPickers, choice != null) != MainScreenSpill.Handling.LeaveForUser) return null
        val app = choice?.options?.firstOrNull()?.label ?: screen.appLabel(pkg)
        _userPick.value = AndroidScreen.UserPick(a.taskId, pkg, app, w.topBefore, w.agentTopBefore, a.at)
        return Spill(OpenedElsewhere(pkg, app, pulledBack = false, picker = true), choice)
    }

    /** 把开到主屏Up的任务挪到 Vexia Zovex 的屏(只挪,不替它Open again),等它到最Up面;挪不动为 null。 */
    internal suspend fun pullBack(a: MainScreenSpill.Arrival, pkg: String, byUser: Boolean = false): Spill? {
        screen.markEventClock()
        if (!runCatching { screen.shell.moveTask(a.taskId, screen.displayId) }.getOrDefault(false)) {
            VexiaZovexLog.w(AndroidScreen.TAG, "could not move task ${a.taskId} ($pkg) from the main screen")
            return null
        }
        adopted += a.taskId
        // 事先不知道会开出哪个 App:挪回来后再占;占不到也不撤回
        if (screen.checkOtherTasks) screen.reserve(pkg)
        val deadline = SystemClock.uptimeMillis() + AndroidScreen.LAUNCH_WAIT_MS
        while (runCatching { screen.shell.topTaskId(screen.displayId) }.getOrDefault(-1) != a.taskId && SystemClock.uptimeMillis() < deadline) delay(AndroidScreen.POLL_MS)
        screen.settleOpened()
        val profile = if (screen.isSystemPackage(pkg)) null else inProfileOf(pkg, a.userId)
        return Spill(OpenedElsewhere(pkg, screen.appLabel(pkg), pulledBack = true, inProfile = profile, byUser = byUser), null)
    }

    /**
     * 主屏Up这个系统Package的窗口是不是在问Open哪一个:事先不知道是为哪个 App 问的,拿装了两份的 App 的Name去对窗口里的选项
     * (同一个 App 装了两份正是会这样问的情形);Read only这个系统窗口,对不Up为 null。
     */
    internal suspend fun mainChooser(pkg: String): LaunchChoice? {
        val w = ScreenReader.contentWindows(screen.a11y.windowsOn(Display.DEFAULT_DISPLAY)).firstOrNull { it.root?.packageName?.toString() == pkg } ?: return null
        val elements = ScreenReader.read(listOf(w), screen.display.width, screen.display.height).entries.map { it.element }
        for ((app, names) in screen.otherProfiles()) {
            val label = screen.appLabel(app) ?: continue
            LaunchChooser.options(label, elements, names)?.let { return LaunchChoice(pkg, it) }
        }
        return null
    }

    /**
     * 任务在Next matchChange动屏幕的动作前调:等User在主屏Up选完(选之前一直盯着主屏)。选完后,开到主屏Up的普通页面挪回 Vexia Zovex 的屏
     * (只挪,Open它的仍是原来那个 App);要User亲手处理的(要输Password", "窗口读不到,像Pay", "指纹)留在主屏,Back [AndroidScreen.PickResult.NeedsUser];
     * 开在了 Vexia Zovex 屏Up的一并算进来;User把问题关了就照实Speak。没在等时为 null。
     */
    suspend fun awaitUserPick(): AndroidScreen.PickResult? = withContext(Dispatchers.IO) {
        val p = _userPick.value ?: return@withContext null
        try {
            while (runCatching { screen.shell.displayOfTask(p.taskId) }.getOrDefault(-1) == Display.DEFAULT_DISPLAY) {
                runCatching { screen.shell.watchMainScreen(AndroidScreen.SPILL_WINDOW_MS.toInt()) }
                delay(AndroidScreen.PICK_POLL_MS)
            }
            val gone = SystemClock.uptimeMillis()
            runCatching { screen.shell.watchMainScreen(AndroidScreen.SPILL_WINDOW_MS.toInt()) }
            val deadline = gone + AndroidScreen.PICK_WAIT_MS
            while (true) {
                val arrivals = runCatching { screen.shell.mainArrivals(p.since) }.getOrNull()?.let(::parseArrivals).orEmpty()
                val opened = MainScreenSpill.picked(arrivals, p.taskId, gone, AndroidScreen.PICK_SLACK_MS, AndroidScreen.PICK_WAIT_MS, p.topBefore, notSpills, homeApps)
                arrivals.maxOfOrNull { it.at }?.let { consumed = maxOf(consumed, it) }
                if (opened != null) {
                    val pkg = opened.packageName!!
                    if (needsUser(pkg) || needsUserWindow(opened, pkg)) {
                        return@withContext AndroidScreen.PickResult.NeedsUser(opened.taskId, pkg, screen.appLabel(pkg) ?: p.app, opened.userId)
                    }
                    pendingReport = pullBack(opened, pkg)
                    return@withContext AndroidScreen.PickResult.Settled
                }
                // 选Medium的 App 开在了 Vexia Zovex 的屏Up(从那边Open的)
                val top = runCatching { screen.shell.topTaskId(screen.displayId) }.getOrDefault(-1)
                if (top >= 0 && top != p.agentTop && top !in adopted) {
                    adopted += top
                    screen.markEventClock()
                    screen.settleOpened()
                    val pkg = runCatching { screen.shell.packageOfTask(top) }.getOrNull() ?: p.packageName
                    val profile = inProfileOf(pkg, runCatching { screen.shell.userOfTask(top) }.getOrDefault(-1))
                    pendingReport = Spill(OpenedElsewhere(pkg, screen.appLabel(pkg), pulledBack = true, inProfile = profile), null)
                    return@withContext AndroidScreen.PickResult.Settled
                }
                if (SystemClock.uptimeMillis() >= deadline) break
                delay(AndroidScreen.POLL_MS)
            }
            pendingReport = Spill(OpenedElsewhere(p.packageName, p.app, pulledBack = false, picker = true, closed = true), null)
            AndroidScreen.PickResult.Settled
        } finally {
            _userPick.value = null
        }
    }

    /** User处理完([AndroidScreen.PickResult.NeedsUser])点了Resume:它还在主屏Up就挪回 Vexia Zovex 的屏接着做,已经关了就照实Speak。 */
    suspend fun afterUserStep(r: AndroidScreen.PickResult.NeedsUser) = withContext(Dispatchers.IO) {
        val still = runCatching { screen.shell.displayOfTask(r.taskId) }.getOrDefault(-1) == Display.DEFAULT_DISPLAY
        val moved = if (still) pullBack(MainScreenSpill.Arrival(r.taskId, r.packageName, r.userId, 0, Display.DEFAULT_DISPLAY, false, true, Display.DEFAULT_DISPLAY), r.packageName, byUser = true) else null
        pendingReport = moved ?: Spill(OpenedElsewhere(r.packageName, r.app, pulledBack = false, byUser = true), null)
    }

    /**
     * 主屏Up这个 App 的窗口要User亲手处理:有Password框,or树里读不出东西而截主屏时系统报防截屏窗口(截到的画面不留,马Up丢掉)。
     * 只看有None,不读里面写了什么。
     */
    internal suspend fun needsUser(pkg: String): Boolean {
        // 读的是User主屏Up的窗口,App access边界看不到:被禁用的不读
        screen.appAccess.current().denial(pkg)?.let { throw it }
        // 刚Up来的窗口要一会儿才读得到:读得到Content(or看到Password框)就DownConclusion,到时限还读不到再看是不是防截屏
        val deadline = SystemClock.uptimeMillis() + AndroidScreen.PICK_READ_MS
        while (true) {
            val mine = ScreenReader.contentWindows(screen.a11y.windowsOn(Display.DEFAULT_DISPLAY)).filter { it.root?.packageName?.toString() == pkg }
            val r = mine.takeIf { it.isNotEmpty() }?.let { ScreenReader.read(it, screen.display.width, screen.display.height) }
            val readable = r?.entries?.any { it.element.meaningful } == true
            if (r?.passwordField == true || readable) return MainScreenSpill.needsUser(r?.passwordField == true, readable, secureWindow = false)
            if (SystemClock.uptimeMillis() >= deadline) {
                val shot = runCatching { screen.a11y.takeMainScreenshot() }.getOrNull()
                (shot as? ScreenAccessibility.MainShot.Ok)?.bitmap?.recycle()
                return MainScreenSpill.needsUser(passwordField = false, readable = false, secureWindow = shot is ScreenAccessibility.MainShot.Secure)
            }
            delay(AndroidScreen.POLL_MS * 2)
        }
    }

    /**
     * 动作之前 Vexia Zovex 屏Up最Up面的是挪回来的任务(or从它里面Open的),动作之后最Up面Use成了另一个任务:
     * 这个也是那条路UpOpen的,一并算进来。装了两份的 App 报开的是哪一份。
     */
    internal suspend fun adoptFromAdopted(w: Watch?): String? {
        if (w == null || w.agentTopBefore !in adopted) return null
        val top = runCatching { screen.shell.topTaskId(screen.displayId) }.getOrDefault(-1)
        if (top < 0 || top == w.agentTopBefore || top in adopted || top == screen._target.value?.taskId) return null
        adopted += top
        val pkg = runCatching { screen.shell.packageOfTask(top) }.getOrNull() ?: return null
        return inProfileOf(pkg, runCatching { screen.shell.userOfTask(top) }.getOrDefault(-1))
    }

    /** 装了两份的 App 开的是哪一份:和 Vexia Zovex 同一个User的是本来那份;只装了一份or看不出为 null。 */
    internal suspend fun inProfileOf(pkg: String, userId: Int): String? {
        if (userId < 0 || pkg !in screen.otherProfiles()) return null
        return if (userId == AndroidScreen.myUser) OpenedElsewhere.MAIN_PROFILE else OpenedElsewhere.OTHER_PROFILE
    }

    internal fun parseArrivals(b: Bundle): List<MainScreenSpill.Arrival> {
        val tasks = b.getIntArray(MainScreenWatch.KEY_TASK) ?: return emptyList()
        val packages = b.getStringArray(MainScreenWatch.KEY_PACKAGE)
        val users = b.getIntArray(MainScreenWatch.KEY_USER)
        val at = b.getLongArray(MainScreenWatch.KEY_AT)
        val from = b.getIntArray(MainScreenWatch.KEY_FROM)
        val same = b.getBooleanArray(MainScreenWatch.KEY_SAME_TASK)
        val standard = b.getBooleanArray(MainScreenWatch.KEY_STANDARD)
        val activity = b.getStringArray(MainScreenWatch.KEY_ACTIVITY)
        val now = b.getIntArray(MainScreenWatch.KEY_NOW)
        if (packages == null || users == null || at == null || from == null || same == null || standard == null || now == null) return emptyList()
        return tasks.indices.map { i ->
            MainScreenSpill.Arrival(tasks[i], packages[i], users[i], at[i], from[i], same[i], standard[i], now[i], activity?.getOrNull(i))
        }
    }

    internal fun hintLateSpill(o: OpenedElsewhere): String {
        val name = "${o.app ?: o.packageName} (${o.packageName})"
        val copy = when (o.inProfile) {
            OpenedElsewhere.OTHER_PROFILE -> " It is the other copy of the app (clone or other profile): if the user did not ask for that copy, go back and pick the other option."
            OpenedElsewhere.MAIN_PROFILE -> " It is the main copy of the app."
            else -> " "
        }
        return when {
            o.closed -> "The user closed the system's question on their screen without picking, so nothing was opened. Decide what to do next; do not simply repeat the action."
            o.byUser && !o.pulledBack -> "$name needed the user; they handled it on their own screen and tapped continue, and it has closed. Observe before acting."
            o.byUser -> "$name needed the user; they handled it on their own screen and tapped continue. It is now in front on Vexia Zovex's screen. Observe before acting."
            o.needsUser && o.onUserScreen -> "It was $name: a popup on the user's screen that needs them (a sign-in, verification or confirmation step). " +
                "It was left there on purpose; do not repeat the action. Call hand_to_user so they can finish it, then observe before acting."
            o.pulledBack -> "It was $name, now in front on Vexia Zovex's screen.$copy Observe before acting."
            else -> "It was $name, which the user is using on their own screen, so it was left there. " +
                "Do not repeat the previous action: call hand_to_user with reason other so the user can do that step there, or wait and try again later."
        }
    }
}

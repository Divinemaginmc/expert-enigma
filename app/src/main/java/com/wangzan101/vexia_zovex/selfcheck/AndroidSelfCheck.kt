package com.wangzan101.vexia_zovex.selfcheck

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.cap.phone.a11y.SystemPickers
import com.wangzan101.vexia_zovex.cap.phone.display.AgentDisplay
import com.wangzan101.vexia_zovex.cap.phone.display.FrameMath
import com.wangzan101.vexia_zovex.cap.phone.display.LazyAgentDisplay
import com.wangzan101.vexia_zovex.cap.phone.setup.DeveloperSettings
import com.wangzan101.vexia_zovex.cap.phone.shell.ShellBinding
import com.wangzan101.vexia_zovex.cap.phone.shell.ShellService
import com.wangzan101.vexia_zovex.cap.sandbox.AndroidSandbox
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxState
import com.wangzan101.vexia_zovex.cap.web.WebHost
import com.wangzan101.vexia_zovex.cap.web.WebScreen
import com.wangzan101.vexia_zovex.cap.web.WebTabPool
import com.wangzan101.vexia_zovex.core.cap.sandbox.CommandResult
import com.wangzan101.vexia_zovex.device.MainScreen
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.selfcheck.Advice
import com.wangzan101.vexia_zovex.core.selfcheck.CheckOutcome
import com.wangzan101.vexia_zovex.core.selfcheck.CheckStatus
import com.wangzan101.vexia_zovex.core.selfcheck.DeviceFacts
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheck
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheckDiagnostics
import com.wangzan101.vexia_zovex.core.selfcheck.SelfCheckPort
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.KeyInjection
import com.wangzan101.vexia_zovex.core.device.shell.PhoneSetupFlow
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import com.wangzan101.vexia_zovex.core.screen.uistate.UiTreeNode
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.SystemStatus
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** None安全锁的Device即使Show了Swipe锁屏,isDeviceLocked 也一直为 false。 */
internal fun screenOffReady(screenOn: Boolean, secure: Boolean, deviceLocked: Boolean): Boolean =
    !screenOn && (!secure || deviceLocked)

/**
 * Compatibility self-check的安卓实现。Phone这几项走任务用的同一套:进程里共用的那条助手Connection([PhoneServices.sharedShell])", "
 * [AgentDisplay] 建屏", "[AndroidScreen] Open页面", "Reading the screen", "点按", "Type", "Scroll", "Back;Web走Built-in browser的 [WebScreen];
 * Sandbox走 [AndroidSandbox]。只碰 Vexia Zovex 自己的自检页和系统Settings(只Open", "不点),不Change a setting", "Offline。
 * Report里的事实只写Status和数字,不写别的 App 的Package名", "Account和User的Content。
 * [status] 是界面那边此刻的系统Status(None障碍", "Notifications", "Built-in helper)。
 */
class AndroidSelfCheck(context: Context, private val status: () -> SystemStatus) : SelfCheckPort {
    private val app = context.applicationContext
    private val phone = PhoneServices.of(app)

    @Volatile private var connection: ShellBinding? = null
    @Volatile private var shell: IVexiaZovexShell? = null
    @Volatile private var display: AgentDisplay? = null
    @Volatile private var screen: AndroidScreen? = null
    @Volatile private var web: Web? = null

    /** 开跑时主屏最Up面的任务;之后每到一个节点再看一次,变了的节点Remember来。几项并行跑,这几处会在不同线程Up读写。 */
    @Volatile private var mainBefore: Int? = null
    private val mainChanged = CopyOnWriteArrayList<String>()
    /** Virtual displayNone自己的焦点:主屏被动到时按已知限制报部分Supported。 */
    @Volatile private var focusShared = false

    private class Web(val host: WebHost, val pool: WebTabPool, val screen: WebScreen) {
        fun close() {
            runCatching { pool.closeAll(TASK) }
            runCatching { pool.close() }
            runCatching { host.close() }
        }
    }

    override suspend fun facts(): DeviceFacts = withContext(Dispatchers.IO) {
        val mem = ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val m = metrics()
        val st = status()
        val devPageMissing = DeveloperSettings.developerOptionsPageMissing(app.packageManager)
        val wirelessMissing = DeveloperSettings.wirelessDebuggingMissing(app.contentResolver)
        val d = com.wangzan101.vexia_zovex.device.DeviceProfiles.identity
        DeviceFacts(
            d.manufacturer, d.model, d.androidRelease, d.sdk, d.abis,
            mem.totalMem, m.widthPixels, m.heightPixels,
            wirelessDebugging = !wirelessMissing,
            appVersion = BuildConfig.VERSION_NAME, appBuild = BuildConfig.GIT_HASH,
            developerOptionsPage = !devPageMissing,
            phoneControlUnavailable = PhoneSetupFlow.unavailable(devPageMissing, wirelessMissing, st.builtinShell, st.helperRestart),
            rom = com.wangzan101.vexia_zovex.device.DeviceProfiles.current.rom,
        )
    }

    override suspend fun check(check: SelfCheck): CheckOutcome = when (check) {
        SelfCheck.DEVICE -> error("judged from facts()")
        SelfCheck.PERMISSIONS -> permissions()
        SelfCheck.HELPER -> helper()
        SelfCheck.VIRTUAL_DISPLAY -> virtualDisplay()
        SelfCheck.APP_LAUNCH -> appLaunch()
        SelfCheck.SCREEN_READING -> screenReading()
        SelfCheck.ACTIONS -> actions()
        SelfCheck.STAYS_ALIVE -> staysAlive()
        SelfCheck.MAIN_SCREEN -> mainScreen()
        SelfCheck.BROWSER -> browser()
        SelfCheck.SANDBOX -> sandbox()
        SelfCheck.APP_COPIES -> appCopies()
    }

    // ---------- Screen-off self-check(手动诊断) ----------

    /**
     * 手动诊断:主屏熄屏(设了安全锁时还要锁定)之后,任务用的那一套(Built-in helper", "Virtual display", "Open系统Settings", "读树", "Screenshot", "点按)还能不能工作。
     * 用真机Port,但持的是 PARTIAL 唤醒锁:不点亮主屏", "不走任务解锁。监视挂Up之后,主屏亮起", "User回到Phone", "
     * or有任务开跑,这次自检就作废,如实报「被打断」。每段结果经 [report] 交给界面。
     */
    internal suspend fun checkScreenOff(taskBusy: () -> Boolean, report: (Int, CheckOutcome) -> Unit) {
        val displays = app.getSystemService(DisplayManager::class.java)
        val power = app.getSystemService(PowerManager::class.java)
        val keyguard = app.getSystemService(KeyguardManager::class.java)
        val mainScreen = MainScreen(app)
        val secure = keyguard.isDeviceSecure
        fun readyForCheck() = screenOffReady(mainScreen.on, secure, keyguard.isDeviceLocked)
        val armed = AtomicBoolean()
        val invalidated = AtomicBoolean()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // NewVirtual display也会发全局 SCREEN_ON。按主屏的实际Status判断,User已Back则始终Interrupt。
                if (armed.get() && (intent.action == Intent.ACTION_USER_PRESENT || !readyForCheck())) invalidated.set(true)
            }
        }
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY && armed.get() && !readyForCheck()) invalidated.set(true)
            }
        }
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Vexia Zovex:ScreenOffSelfCheck")
        fun valid() = !invalidated.get() && !taskBusy() && readyForCheck()
        val waitStage = if (secure) R.string.selfcheck_screen_off_lock else R.string.selfcheck_screen_off_no_lock
        val finalStage = R.string.selfcheck_screen_off_start
        var stage = waitStage
        var registeredReceiver = false
        var registeredListener = false
        var completed = false
        var firstProblem: Pair<Int, CheckOutcome>? = null
        fun reportStep(label: Int, outcome: CheckOutcome) {
            if (outcome.status != CheckStatus.Pass && firstProblem == null) firstProblem = label to outcome
            report(label, outcome)
        }
        try {
            ContextCompat.registerReceiver(app, receiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
            registeredReceiver = true
            displays.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
            registeredListener = true
            lock.acquire(SCREEN_OFF_WAKE_LOCK_MS)
            // 等User按电源键熄屏,设了安全锁还要等锁定;期间有任务开跑就不From
            val ready = withTimeoutOrNull(SCREEN_OFF_READY_MS) {
                while (!readyForCheck() && !taskBusy()) delay(POLL_MS)
                !taskBusy()
            }
            if (ready != true) {
                reportStep(stage, CheckOutcome.fail(
                    if (taskBusy()) tr(R.string.selfcheck_task_running) else tr(R.string.selfcheck_advice_timeout),
                    Advice.TimedOut,
                ))
                return
            }
            armed.set(true)
            reportStep(stage, CheckOutcome.pass(tr(R.string.selfcheck_status_pass)))
            val finished = withTimeoutOrNull(SCREEN_OFF_STAGES_MS) {
                completed = runScreenOffStages(::valid, { stage = it }, ::reportStep)
                true
            }
            if (finished != true && valid()) reportStep(stage, CheckOutcome.fail(tr(R.string.selfcheck_advice_timeout), Advice.TimedOut))
        } catch (e: CancellationException) {
            throw e
        } catch (_: ScreenOffInterrupted) {
            // 主屏Status变了:收尾释放Virtual display之后统一报「被打断」
        } catch (e: Exception) {
            reportStep(stage, CheckOutcome.fail(e.javaClass.simpleName, Advice.Error))
        } finally {
            try {
                release()
                withContext(Dispatchers.Main.immediate) {
                    if (armed.get() && !valid()) {
                        report(finalStage, CheckOutcome.fail(tr(R.string.selfcheck_screen_off_interrupted), Advice.MainScreenChanged))
                    } else {
                        val problem = firstProblem
                        if (problem != null) {
                            val (label, outcome) = problem
                            report(finalStage, outcome.copy(detail = tr(label)))
                        } else if (completed) {
                            report(finalStage, CheckOutcome.pass(tr(R.string.selfcheck_status_pass)))
                        }
                    }
                }
            } finally {
                if (registeredListener) displays.unregisterDisplayListener(listener)
                if (registeredReceiver) app.unregisterReceiver(receiver)
                if (lock.isHeld) lock.release()
            }
        }
    }

    /** 主屏Status一变就Interrupt在跑的阶段;真正的「被打断」Report在Virtual display放掉之后才发。 */
    private class ScreenOffInterrupted : Exception()

    /**
     * Screen-off self-check的几段,顺序和Works自检一致:Built-in helper → Virtual display → Open系统Settings → 读树和Screenshot → 点按Search。
     * 每步前后都核一次主屏Status,变了立即Interrupt;任何一步不过就停。
     */
    private suspend fun runScreenOffStages(
        valid: () -> Boolean,
        starting: (Int) -> Unit,
        report: (Int, CheckOutcome) -> Unit,
    ): Boolean {
        fun verifyLock() {
            if (!valid()) throw ScreenOffInterrupted()
        }
        suspend fun step(label: Int, work: suspend () -> CheckOutcome): Boolean {
            starting(label)
            verifyLock()
            val outcome = work()
            verifyLock()
            report(label, outcome)
            return outcome.status == CheckStatus.Pass
        }
        if (!step(R.string.selfcheck_check_helper, ::helper)) return false
        if (!step(R.string.selfcheck_check_display, ::virtualDisplay)) return false
        val sh = checkNotNull(shell)
        val d = checkNotNull(display)
        val settings = SystemPickers.settingsPackage(app.packageManager)
        var deviceScreen: AndroidScreen? = null
        // Open系统Settings(只Open", "不点):主屏熄着,Settings要开在刚建OKVirtual displayUp
        if (!step(R.string.selfcheck_check_launch) {
            val a11y = ScreenAccessibility.instance.value
            if (a11y == null || settings == null) {
                return@step CheckOutcome.fail("Settings or accessibility unavailable", Advice.LaunchFailed)
            }
            val s = AndroidScreen(a11y, sh, LazyAgentDisplay(d.width, d.height) { d }.also { it.get() })
            screen = s
            deviceScreen = s
            verifyLock()
            // 开在NewOKVirtual displayUp;不去 force-stop 系统Settings
            val opened = s.openApp(settings, cold = false)
            if (opened is ActionResult.Ok && poll(PAGE_WAIT_MS) {
                    verifyLock()
                    topPackage(sh, d.displayId) == settings
                }) CheckOutcome.pass("Settings opened on the virtual display")
            else CheckOutcome.fail("Settings: ${reason(opened)}", Advice.LaunchFailed)
        }) return false
        val s = checkNotNull(deviceScreen)
        val pkg = checkNotNull(settings)
        val treeReadable = step(R.string.selfcheck_check_reading) {
            var readFailure = R.string.selfcheck_screen_off_no_app_window
            val readable = poll(PAGE_WAIT_MS) {
                verifyLock()
                val snapshot = s.peek()
                val settingsWindow = selfCheckWindowContent(snapshot, pkg)
                readFailure = when {
                    !snapshot.hasWindow -> R.string.selfcheck_screen_off_no_app_window
                    settingsWindow == null && snapshot.windows.any {
                        it.type == "application" && it.packageName == null
                    } -> R.string.selfcheck_screen_off_no_root
                    settingsWindow == null -> R.string.selfcheck_screen_off_no_settings_window
                    else -> R.string.selfcheck_screen_off_no_elements
                }
                settingsWindow?.elements?.isNotEmpty() == true
            }
            if (readable) CheckOutcome.pass(tr(R.string.selfcheck_screen_off_tree_readable))
            else CheckOutcome.fail(tr(readFailure), Advice.ReadFailed)
        }
        val frameReadable = step(R.string.selfcheck_screen_off_capture) {
            val frame = awaitFrame(d)
                ?: return@step CheckOutcome.fail(tr(R.string.selfcheck_screen_off_no_frame), Advice.BlankFrames)
            val black = try { FrameMath.isBlack(frame.width, frame.height, frame::getPixel) }
                finally { frame.recycle() }
            if (black) CheckOutcome.fail(tr(R.string.selfcheck_screen_off_black_frame), Advice.BlankFrames)
            else CheckOutcome.pass(tr(R.string.selfcheck_screen_off_frame_readable))
        }
        if (!treeReadable || !frameReadable) return false
        return step(R.string.selfcheck_check_actions) {
            val window = selfCheckWindowContent(s.snapshot(), pkg)
                ?: return@step CheckOutcome.fail("Settings window is no longer readable", Advice.ReadFailed)
            // vivo Settings把Tap交给与Search框同名的外层容器。
            val searchLabel = window.elements.firstOrNull {
                it.editable && !it.secret && it.resourceId == VIVO_SEARCH_EDIT && it.name.isNotBlank()
            }?.name
            val search = window.elements.firstOrNull { element ->
                element.clickable && !element.editable && !element.secret &&
                    (element.resourceId?.substringAfterLast('/') in SETTINGS_SEARCH_IDS ||
                        element.name in SETTINGS_SEARCH_LABELS || element.name == searchLabel)
            } ?: return@step CheckOutcome.partial("Settings search button not identified", Advice.ActionFailed)
            verifyLock()
            if (s.tapRef(search.ref, window.snapshotId) !is ActionResult.Ok) {
                return@step CheckOutcome.fail("Settings search tap failed", Advice.ActionFailed)
            }
            val changed = poll(PAGE_WAIT_MS) {
                verifyLock()
                val target = topPackage(sh, d.displayId)
                target != null && systemPackage(target) &&
                    selfCheckWindowContent(s.peek(), target)?.elements.orEmpty().any { element ->
                        settingsSearchActivated(window.elements, element)
                    }
            }
            if (changed) CheckOutcome.pass("Tapping Settings search opened a search field")
            else CheckOutcome.fail("Settings search did not open", Advice.ActionFailed)
        }
    }

    // ---------- 2 Permissions ----------

    private fun permissions(): CheckOutcome {
        val s = status()
        val battery = runCatching { app.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName) }.getOrNull()
        val detail = "accessibility " + when (s.accessibility) {
            AccessibilityState.On -> "on (bound)"
            AccessibilityState.EnabledNotRunning -> "enabled, not bound"
            AccessibilityState.Off -> "off"
        } + ", notifications " + (if (s.notificationsAllowed) "allowed" else "blocked") +
            ", battery " + when (battery) { true -> "unrestricted"; false -> "restricted"; null -> "unreadable" } +
            // None障碍没在运行", "Up次Automatic重启又是写系统SettingsError的:带Up系统给的原因
            (phone.recovery.accessibilityRepair.last.value?.takeIf { s.accessibility != AccessibilityState.On && !it.restarted }?.error
                ?.let { ", auto restart failed: $it" }.orEmpty())
        return when {
            s.accessibility == AccessibilityState.Off -> CheckOutcome.fail(detail, Advice.TurnOnAccessibility)
            s.accessibility == AccessibilityState.EnabledNotRunning -> CheckOutcome.fail(detail, Advice.RestartAccessibility)
            !s.notificationsAllowed -> CheckOutcome.partial(detail, Advice.AllowNotifications)
            battery == false -> CheckOutcome.partial(detail, Advice.AllowBattery)
            else -> CheckOutcome.pass(detail)
        }
    }

    // ---------- 3 Built-in helper ----------

    @Volatile private var helperUid = -1

    private suspend fun helper(): CheckOutcome {
        val st = status().builtinShell
        // 没配过对就不去连(连的时候会NotesSet up);配过对的,看门狗可能正在起它,等一会儿
        if (st == BuiltinShellStatus.NotPaired && !phone.shellControl.paired) return CheckOutcome.fail("not set up ($st)", Advice.SetUpPhoneControl)
        val conn = connection ?: phone.sharedShell.acquire().also { connection = it }
        val sh = withTimeoutOrNull(HELPER_WAIT_MS) { conn.shell.filterNotNull().first() }
            ?: return CheckOutcome.fail("not running (${phone.shellControl.status.value})", Advice.SetUpPhoneControl)
        shell = sh
        return withContext(Dispatchers.IO) {
            val uid = sh.identity().getOrNull(0) ?: -1
            helperUid = uid
            val path = when {
                uid == ROOT_UID -> "root"
                phone.shellControl.paired -> "paired wireless debugging"
                else -> "started from a computer (USB)"
            }
            val who = when (uid) { SHELL_UID -> "shell"; ROOT_UID -> "root"; else -> "uid $uid" }
            val times = List(LATENCY_CALLS) {
                val t0 = SystemClock.elapsedRealtimeNanos()
                sh.identity()
                (SystemClock.elapsedRealtimeNanos() - t0) / 1_000
            }.sorted()
            mainBefore = mainTop(sh)
            CheckOutcome.pass("running as $who, $path, round trip ${format(times[times.size / 2] / 1000.0)} ms")
        }
    }

    // ---------- 4 Virtual display ----------

    private suspend fun virtualDisplay(): CheckOutcome {
        val sh = shell ?: return CheckOutcome.fail("no helper", Advice.SetUpPhoneControl)
        val m = metrics()
        // 建屏不Medium途打断:建OK一定Remember,收尾时放掉
        val made = withContext(NonCancellable + Dispatchers.IO) {
            runCatching { AgentDisplay(sh, m.widthPixels, m.heightPixels, m.densityDpi, app.getSystemService(DisplayManager::class.java)) }.onSuccess { display = it }
        }
        val d = made.getOrElse {
            // 助手还是 uid 0(root 起的助手降成 shell 没成,见 HelperHandoff.mustDropRoot):安卓建Virtual display要核对「Package名属于Calls方 uid」,root 名DownNonePackage,一定建不成
            if (helperUid == ROOT_UID) return CheckOutcome.fail("could not be created: Android does not allow a root (uid 0) helper to create virtual displays", Advice.RootHelper)
            return CheckOutcome.fail("could not be created (${it.javaClass.simpleName})", Advice.DisplayFailed)
        }
        val flags = runCatching { app.getSystemService(DisplayManager::class.java).getDisplay(d.displayId)?.flags }.getOrNull()
        val own = flags?.let { it and ownFocusFlag() != 0 }
        val detail = "created ${d.width}x${d.height}, own focus " + when (own) { true -> "yes"; false -> "no"; null -> "unknown" }
        focusShared = Build.VERSION.SDK_INT < DeviceFacts.OWN_FOCUS_SDK || own == false
        return when {
            Build.VERSION.SDK_INT < DeviceFacts.OWN_FOCUS_SDK -> CheckOutcome.partial("$detail (own focus needs Android 14)", Advice.FocusShared)
            own == false -> CheckOutcome.partial(detail, Advice.FocusShared)
            else -> CheckOutcome.pass(detail)
        }
    }

    /** 安卓 14 起Show的「自己的焦点」标志;常量没公开,先按Name取,取不到用原版的Value。 */
    private fun ownFocusFlag(): Int = runCatching { Display::class.java.getField("FLAG_OWN_FOCUS").getInt(null) }.getOrDefault(1 shl 11)

    // ---------- 5 Open页面 ----------

    private suspend fun appLaunch(): CheckOutcome {
        val sh = shell ?: return CheckOutcome.fail("no helper", Advice.SetUpPhoneControl)
        val d = display ?: return CheckOutcome.fail("no display", Advice.DisplayFailed)
        val a11y = ScreenAccessibility.instance.value ?: return CheckOutcome.fail("accessibility service not connected", Advice.RestartAccessibility)
        val s = screen ?: AndroidScreen(a11y, sh, LazyAgentDisplay(d.width, d.height) { d }.also { it.get() }).also { screen = it }
        val own = s.openOwnPage(SelfCheckTargetActivity.intent(app))
        if (own !is ActionResult.Ok || topPackage(sh, d.displayId) != app.packageName) {
            return CheckOutcome.fail("Vexia Zovex's test page did not open on Vexia Zovex's display (${reason(own)})", Advice.LaunchFailed)
        }
        sampleMain(sh, "test page")
        // 先关掉自检页再开系统Settings:之后从头开一页,不靠把旧的那一页翻回前面
        withContext(Dispatchers.Main) { SelfCheckTargetActivity.finishOpen() }
        val settings = SystemPickers.settingsPackage(app.packageManager)
        val settingsNote = if (settings == null) "no system Settings app found" else when (val r = s.openApp(settings, cold = false)) {
            is ActionResult.Failed -> if (r.reason == "app_in_use_by_user") SETTINGS_IN_USE else "Settings did not open (${r.reason})"
            is ActionResult.Ok -> {
                val onVexiaZovex = withContext(Dispatchers.IO) { topPackage(sh, d.displayId) } == settings
                val onMain = withContext(Dispatchers.IO) { mainTop(sh)?.let { runCatching { sh.packageOfTask(it) }.getOrNull() } } == settings
                sampleMain(sh, "Settings")
                // 只看不点:Back一次Leave它
                s.back()
                when {
                    onMain -> SETTINGS_ON_MAIN
                    !onVexiaZovex -> "Settings did not come to the front of Vexia Zovex's display"
                    else -> null
                }
            }
        }
        // 后面几项在自检页Up做:Open again一次,从头来
        val again = s.openOwnPage(SelfCheckTargetActivity.intent(app))
        if (again !is ActionResult.Ok || !poll { withContext(Dispatchers.IO) { isTestPageOnTop(sh, d.displayId) } }) {
            return CheckOutcome.fail("Vexia Zovex's test page did not reopen after Settings (${reason(again)})", Advice.LaunchFailed)
        }
        return when (settingsNote) {
            null -> CheckOutcome.pass("Vexia Zovex's test page and Settings opened on Vexia Zovex's display")
            SETTINGS_ON_MAIN -> CheckOutcome.fail("test page ok; $settingsNote", Advice.OpenedOnMainScreen)
            SETTINGS_IN_USE -> CheckOutcome.partial("test page ok; $settingsNote", Advice.SettingsInUse)
            else -> CheckOutcome.partial("test page ok; $settingsNote", Advice.LaunchFailed)
        }
    }

    // ---------- 6 Reading the screen ----------

    private suspend fun screenReading(): CheckOutcome {
        val s = screen ?: return CheckOutcome.fail("no screen", Advice.LaunchFailed)
        val sh = shell ?: return CheckOutcome.fail("no helper", Advice.SetUpPhoneControl)
        val d = display ?: return CheckOutcome.fail("no display", Advice.DisplayFailed)
        s.waitStable(SETTLE_MS)
        // 页面刚开出来时树可能还没齐:只认 Vexia Zovex 自己窗口里的控件,最多等一会儿。
        // 系统覆盖窗口不属于New任务;完整系统Apply则会成为最Up层任务,不能一并容忍。
        suspend fun inspect(source: ScreenSnapshot) = readSelfCheckWindow(
            source, app.packageName, withContext(Dispatchers.IO) { topPackage(sh, d.displayId) }, EXPECTED, ::systemPackage,
        ) { key -> find(key) }
        var snap = s.snapshot()
        var inspected = inspect(snap)
        poll(PAGE_WAIT_MS) {
            snap = s.snapshot()
            inspected = inspect(snap)
            inspected.ready
        }
        val result = inspected
        if (!result.ready) {
            val wrongApp = if (result.wrongAppOnTop) "; another app is above Vexia Zovex" else " "
            return CheckOutcome.fail(
                "missing ${result.missing.joinToString().ifEmpty { "none" }}; ${seen(result.content ?: snap)}$wrongApp",
                Advice.ReadFailed,
            )
        }
        val content = result.content ?: return CheckOutcome.fail("Vexia Zovex's window is not readable", Advice.ReadFailed)
        val frame = awaitFrame(d) ?: return CheckOutcome.fail("tree ok; no screenshot from the display", Advice.BlankFrames)
        val blank = try {
            val grid = FrameMath.lumaGrid(frame.width, frame.height, frame::getPixel)
            FrameMath.isBlack(frame.width, frame.height, frame::getPixel) || grid.max() - grid.min() < BLANK_SPREAD
        } finally {
            frame.recycle()
        }
        if (blank) return CheckOutcome.fail("tree ok; screenshot is blank or black", Advice.BlankFrames)
        return CheckOutcome.pass("${content.elements.size} Vexia Zovex-window elements, all expected found; screenshot not blank")
    }

    // ---------- 7 动作 ----------

    private suspend fun actions(): CheckOutcome {
        val s = screen ?: return CheckOutcome.fail("no screen", Advice.LaunchFailed)
        val sh = shell ?: return CheckOutcome.fail("no helper", Advice.SetUpPhoneControl)
        val d = display ?: return CheckOutcome.fail("no display", Advice.DisplayFailed)
        val ok = mutableListOf<String>()
        val bad = mutableListOf<String>()
        fun mark(name: String, passed: Boolean) { if (passed) ok += name else bad += name }
        // 系统覆盖窗口存在时也只对 Vexia Zovex 的控件做动作;编号仍属于原始Fast照,可直接交给动作Port。
        fun own(source: ScreenSnapshot) = ownContent(source) ?: source.copy(elements = emptyList(), windows = emptyList())

        // 点按:计数加一
        var snap = own(s.snapshot())
        val before = snap.find(COUNT)?.number()
        val button = snap.find(BUTTON)
        if (button != null && before != null) {
            s.tapRef(button.ref, snap.snapshotId)
            mark("tap", poll { own(s.peek()).find(COUNT)?.number() == before + 1 })
        } else mark("tap", false)

        // Type:英文和Chinese各打一次,回读Input框
        snap = own(s.snapshot())
        mark("type ASCII", snap.find(INPUT)?.let { typed(s, it, snap, ASCII) } == true)
        snap = own(s.snapshot())
        mark("type Chinese", snap.find(INPUT)?.let { typed(s, it, snap, CHINESE) } == true)

        // Scroll:看得见的行Use了
        snap = own(s.snapshot())
        val rowsBefore = snap.rows()
        val list = snap.find(LIST)
        if (list != null && rowsBefore.isNotEmpty()) {
            s.scroll(list.ref, snap.snapshotId, down = true)
            mark("scroll", poll { own(s.peek()).rows().let { it.isNotEmpty() && it.first() != rowsBefore.first() } })
        } else mark("scroll", false)

        // Back:自检页Leave Vexia Zovex 屏的最Up面。刚打完字Input法多半还弹着,那几Down是CollapseInput法(安卓本来如此),不算在次数里
        val gone = BackPresses.until(
            tries = BACK_TRIES,
            maxPresses = BACK_MAX_PRESSES,
            keyboardUp = { withContext(Dispatchers.IO) { s.keyboardUp() } },
            press = { s.back() },
            left = { poll { withContext(Dispatchers.IO) { !isTestPageOnTop(sh, d.displayId) } } },
        )
        mark("back", gone)
        sampleMain(sh, "actions")

        // Press key(Back", "Delete", "Select all)被系统以缺注入PermissionsRefuse时照实Speak原因,界面给出去Developer options里Change哪个开关(#1107)
        val keyDenied = bad.isNotEmpty() &&
            withContext(Dispatchers.IO) { runCatching { sh.keyInjectState() }.getOrNull() } == KeyInjection.DENIED
        val detail = (ok.map { "$it ok" } + bad.map { "$it failed" }).joinToString(", ") +
            if (keyDenied) "; key presses refused by Android: helper lacks INJECT_EVENTS" else " "
        val advice = if (keyDenied) Advice.KeyInjectDenied else Advice.ActionFailed
        return when {
            bad.isEmpty() -> CheckOutcome.pass(detail)
            bad == listOf("type Chinese") -> CheckOutcome.partial(detail, advice)
            else -> CheckOutcome.fail(detail, advice)
        }
    }

    private suspend fun typed(s: AndroidScreen, field: UiElement, snap: ScreenSnapshot, text: String): Boolean {
        s.clearText(field.ref, snap.snapshotId)
        val fresh = ownContent(s.snapshot()) ?: return false
        val f = fresh.find(INPUT) ?: return false
        s.typeText(f.ref, fresh.snapshotId, text)
        return poll { ownContent(s.peek())?.find(INPUT)?.name?.let { SelfCheckText.contains(it, text) } == true }
    }

    // ---------- 8 一直在动 ----------

    private suspend fun staysAlive(): CheckOutcome {
        val s = screen ?: return CheckOutcome.fail("no screen", Advice.LaunchFailed)
        val d = display ?: return CheckOutcome.fail("no display", Advice.DisplayFailed)
        if (s.openOwnPage(SelfCheckTargetActivity.intent(app)) !is ActionResult.Ok) {
            return CheckOutcome.fail("Vexia Zovex's test page did not reopen", Advice.LaunchFailed)
        }
        val start = SystemClock.uptimeMillis()
        var lastChange = start
        var prev = frameHash(d)
        var lastTick = s.peek().find(TICK)?.number()
        var treeLostAt: Long? = null
        while (SystemClock.uptimeMillis() - start < ALIVE_MS) {
            delay(ALIVE_STEP_MS)
            val now = SystemClock.uptimeMillis()
            val h = frameHash(d)
            if (h != null && h != prev) lastChange = now
            prev = h
            if (now - lastChange > STALL_MS) {
                return CheckOutcome.fail("frames stopped after ${(lastChange - start + 500) / 1000} s", Advice.FramesStopped)
            }
            val tick = s.peek().find(TICK)?.number()
            if (tick == null || tick == lastTick) {
                if (treeLostAt == null) treeLostAt = now
            } else treeLostAt = null
            lastTick = tick
            treeLostAt?.let { lost ->
                if (now - lost > STALL_MS) return CheckOutcome.fail("tree stopped updating after ${(lost - start + 500) / 1000} s", Advice.FramesStopped)
            }
        }
        return CheckOutcome.pass("frames and tree kept changing for ${ALIVE_MS / 1000} s")
    }

    // ---------- 9 主屏 ----------

    private suspend fun mainScreen(): CheckOutcome {
        val sh = shell ?: return CheckOutcome.fail("no helper", Advice.SetUpPhoneControl)
        val before = mainBefore ?: return CheckOutcome.fail("main screen was not readable at the start", Advice.Error)
        sampleMain(sh, "end")
        val who = if (withContext(Dispatchers.IO) { runCatching { sh.packageOfTask(before) }.getOrNull() } == app.packageName) "Vexia Zovex" else "another app"
        return MainScreenOutcome.of(mainChanged.toList(), focusShared, who)
    }

    // ---------- 10 Built-in browser ----------

    private suspend fun browser(): CheckOutcome {
        if (runCatching { WebViewCompat.getCurrentWebViewPackage(app) == null }.getOrDefault(true)) return CheckOutcome.fail("no WebView on this device", Advice.NoWebView)
        val m = metrics()
        // 和任务一样在主线程建;建OK一定Remember,收尾时关掉。访问不记进网站列表(不给 registry)
        val built = withContext(NonCancellable + Dispatchers.Main) {
            runCatching {
                val host = WebHost(app, m.widthPixels, m.heightPixels, m.densityDpi)
                try {
                    val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(app)).build()
                    val pool = WebTabPool(app, host, assetLoaders = listOf(loader))
                    Web(host, pool, WebScreen(pool, TASK, host, SystemClock::uptimeMillis)).also { web = it }
                } catch (e: Exception) {
                    host.close()
                    throw e
                }
            }
        }
        val w = built.getOrElse { return CheckOutcome.fail("browser could not start (${it.javaClass.simpleName})", Advice.WebFailed) }
        val pageUrl = WEB_PAGE
        val clickedText = WEB_CLICKED
        val nav = w.screen.navigate(pageUrl, newTab = false)
        if (!nav.loaded) return CheckOutcome.fail("local page did not load (${nav.netError ?: "not loaded"})", Advice.WebFailed)
        val read = w.screen.readPage(MAX_CHARS, 0, scrollLazy = false).text
        if (!SelfCheckText.contains(read, WEB_MARKER)) return CheckOutcome.fail("page loaded but its text was not read", Advice.WebFailed)
        val snap = w.screen.snapshot()
        val button = snap.elements.firstOrNull { it.resourceId == WEB_BUTTON }
            ?: return CheckOutcome.fail("text read; button not found", Advice.WebFailed)
        w.screen.tapRef(button.ref, snap.snapshotId)
        val clicked = poll { SelfCheckText.contains(w.screen.readPage(MAX_CHARS, 0, scrollLazy = false).text, clickedText) }
        return if (clicked) CheckOutcome.pass("local page loaded, text read, button tap verified")
        else CheckOutcome.fail("text read; button tap did not change the page", Advice.WebFailed)
    }

    // ---------- 11 Sandbox ----------

    private suspend fun sandbox(): CheckOutcome {
        val state = SandboxState.get(app)
        when (val st = state.status.value) {
            is SandboxStatus.Unsupported -> return CheckOutcome.skipped("not supported on ${Build.SUPPORTED_ABIS.firstOrNull() ?: "this device"}", Advice.SandboxUnsupported)
            is SandboxStatus.Ready -> Unit
            // 不为自检现装Runtime(要OK几分钟);坏了的把Remember的原因带出来
            is SandboxStatus.Broken -> return CheckOutcome.partial("runtime broken: ${st.reason}", Advice.SandboxNotPrepared)
            is SandboxStatus.Installing -> return CheckOutcome.partial("runtime preparing (${st.percent}%, ${st.step})", Advice.SandboxNotPrepared)
            SandboxStatus.NotInstalled -> return CheckOutcome.partial("runtime not prepared (NotInstalled)", Advice.SandboxNotPrepared)
        }
        val box = AndroidSandbox(app, state)
        // 命令Error(比如Offline过滤装不Up被拒)照实Remember;Cancel照常往外抛
        suspend fun run(argv: List<String>): Result<CommandResult> = try {
            Result.success(box.run(SANDBOX_WORKSPACE, argv, null, COMMAND_MS) {})
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        val echo = run(listOf("sh", "-c", "echo ok"))
        val echoOk = echo.getOrNull()?.let { it.exitCode == 0 && it.output.trim() == "ok" } == true
        val py = run(listOf("python3", "-c", "print(1+1)"))
        val pyOk = py.getOrNull()?.let { it.exitCode == 0 && it.output.trim() == "2" } == true
        // Error时带UpOutput末尾(打码", "限长):退出码 0 却没Output预期Content时,只看退出码看不出原因
        fun what(r: Result<CommandResult>, ok: Boolean) = r.fold(
            {
                val head = if (it.timedOut) "timed out" else "exit ${it.exitCode}, ${it.durationMs} ms"
                val output = if (ok) " " else SelfCheckDiagnostics.tail(it.output)?.let { o -> ", output: $o" } ?: ", no output"
                head + output
            },
            { "error ${it.javaClass.simpleName}" },
        )
        val detail = "echo ${if (echoOk) "ok" else "failed"} (${what(echo, echoOk)}), python3 ${if (pyOk) "ok" else "failed"} (${what(py, pyOk)})"
        return when {
            echoOk && pyOk -> CheckOutcome.pass(detail)
            echoOk -> CheckOutcome.partial(detail, Advice.SandboxFailed)
            else -> CheckOutcome.fail(detail, Advice.SandboxFailed)
        }
    }

    // ---------- 12 另一份 App ----------

    private suspend fun appCopies(): CheckOutcome {
        val sh = shell ?: return CheckOutcome.fail("no helper", Advice.SetUpPhoneControl)
        val users = withContext(Dispatchers.IO) { runCatching { sh.appCopyUsers()?.getIntArray(ShellService.KEY_COPY_USERS) }.getOrNull() }
            ?: return CheckOutcome.partial("other users could not be read", Advice.Error)
        return CheckOutcome.pass("${users.size} usable other profile(s)")
    }

    // ---------- 收尾 ----------

    override suspend fun release() {
        withContext(NonCancellable) {
            withContext(Dispatchers.Main) {
                runCatching { SelfCheckTargetActivity.finishOpen() }
                web?.close()
                web = null
            }
            withContext(Dispatchers.IO) {
                display?.release()
                display = null
            }
            screen = null
            shell = null
            connection?.let {
                connection = null
                phone.sharedShell.release()
            }
        }
    }

    // ---------- SmallTools ----------

    private fun metrics(): DisplayMetrics = DisplayMetrics().also {
        @Suppress("DEPRECATION")
        app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it)
    }

    /** 主屏最Up面的任务;读不到为 null。 */
    private fun mainTop(sh: IVexiaZovexShell): Int? = runCatching { sh.topTaskId(Display.DEFAULT_DISPLAY) }.getOrNull()?.takeIf { it >= 0 }

    private suspend fun sampleMain(sh: IVexiaZovexShell, stage: String) {
        val before = mainBefore ?: return
        val now = withContext(Dispatchers.IO) { mainTop(sh) }
        if (now != before && stage !in mainChanged) mainChanged += stage
    }

    private fun topPackage(sh: IVexiaZovexShell, displayId: Int): String? = runCatching {
        sh.topTaskId(displayId).takeIf { it >= 0 }?.let(sh::packageOfTask)
    }.getOrNull()

    private fun isTestPageOnTop(sh: IVexiaZovexShell, displayId: Int): Boolean =
        runCatching { sh.topActivity(displayId) }.getOrNull()?.contains(SelfCheckTargetActivity::class.java.simpleName) == true

    private suspend fun awaitFrame(d: AgentDisplay): Bitmap? {
        repeat(FRAME_TRIES) {
            d.latestFrameBitmap()?.let { return it }
            delay(POLL_MS)
        }
        return null
    }

    /** Live view(缩Small的那一份)的指纹;None yet画面为 null。 */
    private fun frameHash(d: AgentDisplay): Int? {
        val bmp = d.frames.value ?: return null
        return runCatching {
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            px.contentHashCode()
        }.getOrNull()
    }

    private suspend fun poll(timeoutMs: Long = VERIFY_MS, block: suspend () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (block()) return true
            delay(POLL_MS)
        }
        return block()
    }

    private fun ownContent(source: ScreenSnapshot): ScreenSnapshot? = selfCheckWindowContent(source, app.packageName)

    /**
     * 自检页Up的一个控件:先按资源 id(Reading the screen给的是短名,也认完整写法的结尾),再按页面Up的Text(有字的控件Reading the screen时Don’t send资源 id)。
     * Text和自检页一样按 App Language取;比的时候不分LargeSmall写", "不计较空白(见 [SelfCheckText])。
     */
    private fun ScreenSnapshot.find(key: String): UiElement? =
        elements.firstOrNull { e -> e.resourceId?.let { it == key || it.endsWith("/$key") } == true }
            ?: elements.firstOrNull { e ->
                when (key) {
                    TITLE -> SelfCheckText.same(e.name, tr(R.string.selfcheck_target_title))
                    COUNT -> tapsText.matches(e.name)
                    BUTTON -> e.clickable && SelfCheckText.same(e.name, tr(R.string.selfcheck_target_button))
                    INPUT -> e.editable
                    TICK -> tickText.matches(e.name)
                    LIST -> e.scrollable
                    else -> false
                }
            }

    /** 自检页Up看得见的行(按从Up到Down)。 */
    private fun ScreenSnapshot.rows(): List<String> =
        elements.filter { rowText.matches(it.name) }.sortedBy { it.centerY }.map { it.name }

    /**
     * Reading the screen没找到自检页时写进Report的「看到了什么」:是自检页就写Package名和前几个控件;是系统界面只写Package名", "个数和控件的种类or id
     * (系统Settings顶Up可能有User的Name,不写Text);别的 App 连Package名都不写。
     */
    private fun seen(snap: ScreenSnapshot): String {
        val pkg = snap.packageName
        val n = snap.elements.size
        val first = snap.elements.take(SEEN_ELEMENTS)
        return when {
            pkg == app.packageName -> "saw Vexia Zovex, $n elements: " + first.joinToString { (it.resourceId ?: it.name).take(SEEN_CHARS) }
            pkg == null -> "saw no readable window, $n elements"
            systemPackage(pkg) -> "saw $pkg, $n elements: " + first.joinToString { (it.resourceId ?: it.role).take(SEEN_CHARS) }
            else -> "saw another app, $n elements"
        }
    }

    private fun systemPackage(pkg: String): Boolean = pkg == SystemPickers.settingsPackage(app.packageManager) || runCatching {
        app.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    }.getOrDefault(false)

    /** 带一个数字的Text(「点了 %d 次」「计时 %d」「第 %d 行」):按 App Language取,用来认控件。 */
    private fun numbered(res: Int) = SelfCheckText.Numbered(tr(res, SENTINEL), SENTINEL.toString())

    private val tapsText by lazy { numbered(R.string.selfcheck_target_taps) }
    private val tickText by lazy { numbered(R.string.selfcheck_target_tick) }
    private val rowText by lazy { numbered(R.string.selfcheck_target_row) }

    private fun UiElement.number(): Int? = Regex("\\d+").findAll(SelfCheckText.digitsToAscii(name)).lastOrNull()?.value?.toIntOrNull()

    private fun reason(r: ActionResult): String = (r as? ActionResult.Failed)?.reason ?: "not on top"

    private fun format(ms: Double) = String.format(java.util.Locale.ROOT, "%.1f", ms)

    private companion object {
        const val TASK = "self-check"
        const val SANDBOX_WORKSPACE = "self-check"
        const val SHELL_UID = 2000
        const val ROOT_UID = 0
        const val HELPER_WAIT_MS = 10_000L
        const val LATENCY_CALLS = 5
        const val SETTLE_MS = 2_000L
        const val VERIFY_MS = 2_000L
        const val POLL_MS = 100L
        const val FRAME_TRIES = 20
        const val BLANK_SPREAD = 8
        const val BACK_TRIES = 2
        /** 连CollapseInput法在内最多按这么多Down。 */
        const val BACK_MAX_PRESSES = 5
        const val ALIVE_MS = 15_000L
        const val ALIVE_STEP_MS = 500L
        /** 这么久画面一点没变就算停了(页面Up的数字每 250 毫秒跳一次)。 */
        const val STALL_MS = 3_000L
        const val COMMAND_MS = 8_000L
        const val MAX_CHARS = 4_000
        const val SETTINGS_IN_USE = "Settings is open on the main screen, so it was not opened"
        const val SETTINGS_ON_MAIN = "Settings opened on the main screen"
        /** 认系统Settings的Search入口:按资源 id 的末段,or按入口Name(Medium英文)。 */
        val SETTINGS_SEARCH_IDS = setOf("search", "search_icon", "search_action_bar_title", "search_button")
        val SETTINGS_SEARCH_LABELS = setOf("Search", "Search settings", "Search Settings", "Search", "Search settings", "搜尋", "搜尋設定")
        /** Screen-off self-check:唤醒锁Up限(不点亮主屏)", "等熄屏锁定的超时", "各阶段的总预算。 */
        const val SCREEN_OFF_WAKE_LOCK_MS = 90_000L
        const val SCREEN_OFF_READY_MS = 45_000L
        const val SCREEN_OFF_STAGES_MS = 35_000L

        const val COUNT = "selfcheck_count"
        const val BUTTON = "selfcheck_button"
        const val INPUT = "selfcheck_input"
        const val TICK = "selfcheck_tick"
        const val LIST = "selfcheck_list"
        const val TITLE = "selfcheck_title"
        val EXPECTED = listOf(TITLE, COUNT, BUTTON, INPUT, TICK, LIST)
        const val ASCII = "Vexia Zovex 123"
        const val CHINESE = "YouOK米卡"
        const val SENTINEL = 987_654_321
        /** Reading the screen一项等自检页出现最多这么久。 */
        const val PAGE_WAIT_MS = 5_000L
        const val SEEN_ELEMENTS = 5
        const val SEEN_CHARS = 24

        const val WEB_PAGE = "https://appassets.androidplatform.net/assets/selfcheck/page.html"
        const val WEB_MARKER = "SELFCHECK-READ-OK"
        const val WEB_BUTTON = "#selfcheck-button"
        const val WEB_CLICKED = "Clicked 1"
    }
}

internal data class SelfCheckWindowRead(
    val content: ScreenSnapshot?,
    val missing: List<String>,
    val wrongAppOnTop: Boolean,
) {
    val ready: Boolean get() = content != null && missing.isEmpty() && !wrongAppOnTop
}

/**
 * 把合并Reading the screen结果收窄到 Vexia Zovex 自己的Apply窗口,再检查控件。只有 Vexia Zovex 仍是最Up层任务时,
 * 系统Apply的覆盖窗口才不影响自检;完整系统Apply有自己的顶层任务,仍算切走。
 */
internal fun readSelfCheckWindow(
    screen: ScreenSnapshot,
    packageName: String,
    topTaskPackage: String?,
    expected: List<String>,
    isSystemPackage: (String) -> Boolean,
    find: ScreenSnapshot.(String) -> UiElement?,
): SelfCheckWindowRead {
    val content = selfCheckWindowContent(screen, packageName)
    val missing = expected.filter { key -> content?.let { it.find(key) } == null }
    val top = screen.packageName
    val wrongApp = when {
        topTaskPackage != null && topTaskPackage != packageName -> true
        top == null || top == packageName -> false
        !isSystemPackage(top) -> true
        // 任务归属读不到时不能把系统窗口认定为覆盖层,保持Error。
        else -> topTaskPackage != packageName
    }
    return SelfCheckWindowRead(content, missing, wrongApp)
}

private const val VIVO_SEARCH_EDIT = "vigour_search_edit"

/** 有的Settings首页已含Search框。点按后要看到New框,or原有Search框确实获得了焦点。 */
internal fun settingsSearchActivated(before: List<UiElement>, field: UiElement): Boolean {
    if (!field.editable || field.secret || !(field.searchField || field.focused)) return false
    val previous = before.filter { it.editable && it.resourceId == field.resourceId && it.name == field.name }
    return previous.isEmpty() || (field.focused && field.resourceId == VIVO_SEARCH_EDIT &&
        previous.none { it.focused || it.secret })
}

/** 原始Fast照的编号不变,只把元素和窗口树收窄到指定 App 的Apply窗口。 */
internal fun selfCheckWindowContent(screen: ScreenSnapshot, packageName: String): ScreenSnapshot? {
    val ownWindows = screen.windows.filter { it.type == "application" && it.packageName == packageName }
    if (ownWindows.isEmpty()) return null
    val refs = buildSet {
        fun visit(nodes: List<UiTreeNode>) {
            for (node in nodes) {
                node.ref?.let(::add)
                visit(node.children)
            }
        }
        ownWindows.forEach { visit(it.nodes) }
    }
    return screen.copy(
        packageName = packageName,
        elements = screen.elements.filter { it.ref in refs },
        windows = ownWindows,
    )
}

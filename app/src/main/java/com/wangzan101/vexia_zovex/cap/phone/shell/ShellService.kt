package com.wangzan101.vexia_zovex.cap.phone.shell

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.util.Log
import android.view.Display
import android.view.KeyCharacterMap
import android.view.Surface
import com.wangzan101.vexia_zovex.core.device.shell.DevtoolsSocket
import com.wangzan101.vexia_zovex.core.device.shell.HelperHandoff
import com.wangzan101.vexia_zovex.core.device.shell.KeyInjection
import com.wangzan101.vexia_zovex.core.screen.uistate.AppCopies
import com.wangzan101.vexia_zovex.device.MainScreen
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell

/**
 * 以 shell 身份(uid 2000)常驻,持有 Agent 的Virtual display,跑在Built-in helper进程([HelperMain])里。
 * 进程Until时Virtual display及其Up的 App 一并销毁,所以必须常驻而不是一次性命令。
 *
 * HideAPI type一律反射Calls,反射Error时退回到同等效果的 shell 命令。
 */
class ShellService(
    /** 只接受这个 uid(Vexia Zovex)的Calls。 */
    internal val allowedUid: Int,
    /** MuteRecords放的Directory;shell 身份能写的Location。 */
    stateDir: File = File("/data/local/tmp"),
) : IVexiaZovexShell.Stub() {
    internal val context: Context = ShellContext.create()
    internal val displays = HashMap<Int, VirtualDisplay>()
    internal var orientationWatch: DisplayOrientationWatch? = null
    internal val requestedOrientations = ConcurrentHashMap<Int, Int>()
    /** 被Mute的Package → Mute前的 PLAY_AUDIO 模式("default" 表示原先Not set),落在 [stateDir] 里,进程被杀后Down次启动接着Restore。 */
    internal val muted = AudioMuteLedger(File(stateDir, "vexia_zovex_audio_mute_$allowedUid"))
    /** PLAY_AUDIO 拦不住", "Change给Play器套Mute曲线的键([AppAudioKey])→ 套过的Play器编号;Restore PLAY_AUDIO 时一并撤掉。 */
    internal val silencedPlayers = HashMap<String, MutableSet<Int>>()
    internal val callAudio = ShellCallAudio(context)
    // Bundle 将嵌套的 PFD Copy到 reply，但不会关掉Server端原件。写完 reply 后Turn off，
    // 否则客户端关掉管道时，Audio线程永远收不到 EOF。
    internal val returnedCallPipes = ThreadLocal<List<ParcelFileDescriptor>>()
    internal data class FilePolicyState(val session: String, val revision: Long, val policy: DeviceFilePolicy)
    internal val filePolicyLock = Any()
    @Volatile internal var filePolicy: FilePolicyState? = null
    /** Vexia Zovex 所在的User:本来那份 App 装在这里;别的User里的是另一份(分身", "工作资料)。 */
    internal val myUser = allowedUid / PER_USER_RANGE

    // 不能用 getSystemService:那样拿到的 DisplayManager 绑的是系统Context,Package名与 shell uid 对不Up
    @SuppressLint("PrivateApi")
    internal val displayManager: DisplayManager =
        DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(context)

    // Clipboard要以 shell Package名访问(系统只对From shell 的Clipboard认「不弹Copied浮层」的Mark);Read绕开 ClipboardManager 里 shell 进程走不通的 Settings 查询
    internal val clipboard = ShellClipboard(context)
    internal val clipLock = Any()
    /** 查占用和启动之间不能插进另一个任务的启动:两个任务同时开同一个 App 时只有一个能成。 */
    internal val launchLock = Any()
    /** setClipText 之前User的Clipboard(null 表示原先确实是空的,读不到的不会Use出);[clipSaved] 为 false 表示None待还原的。 */
    internal var savedClip: ClipData? = null
    internal var clipSaved = false
    /** Vexia Zovex Last放进去的Text;还原前据此判断Clipboard还是不是 Vexia Zovex 的(UserMedium途Copy了别的就不动)。 */
    internal var ourText: String? = null

    internal val taskManager: Any by lazy {
        Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)!!
    }

    /** IActivityTaskManager.startActivityAsUser 的 12 参数Versions;查一次留着(Binder 类的方法有Up百个)。查不到时每次用都抛,Calls方退回别的路。 */
    internal val startActivityAsUser: Method by lazy {
        taskManager.javaClass.methods.first { it.name == "startActivityAsUser" && it.parameterTypes.size == 12 }
    }

    override fun createDisplay(surface: Surface, width: Int, height: Int, dpi: Int): Int = try {
        createVirtualDisplay(surface, width, height, dpi, trusted = true)
    } catch (t: Throwable) {
        if (!retryWithoutTrust(t)) {
            VexiaZovexLog.e(TAG, "createDisplay failed", t)
            -1
        } else {
            // shell None ADD_TRUSTED_DISPLAY 时(有的系统不给):去掉只对可信屏Ready的几项再建一次。
            // 退回后这块屏None自己的焦点,自检页读它的标志会报「own focus no」并给出主屏焦点可能受影响的Notes(Advice.FocusShared)。
            VexiaZovexLog.w(TAG, "createDisplay without trusted display flags, retrying", t)
            try {
                createVirtualDisplay(surface, width, height, dpi, trusted = false)
            } catch (t: Throwable) {
                VexiaZovexLog.e(TAG, "createDisplay failed", t)
                -1
            }
        }
    }

    override fun resizeDisplay(displayId: Int, surface: Surface, width: Int, height: Int, dpi: Int): Boolean = synchronized(displays) {
        val vd = displays[displayId] ?: return@synchronized false
        if (width !in 1..4096 || height !in 1..4096 || dpi !in 72..1000 || !surface.isValid) return@synchronized false
        val old = android.util.DisplayMetrics().also { vd.display.getRealMetrics(it) }
        val oldMode = vd.display.mode
        val oldSurface = vd.surface
        try {
            vd.resize(width, height, dpi)
            vd.surface = surface
            oldSurface?.release()
            true
        } catch (e: Exception) {
            runCatching { vd.resize(oldMode.physicalWidth, oldMode.physicalHeight, old.densityDpi); vd.surface = oldSurface }
            VexiaZovexLog.w(TAG, "resizeDisplay failed", e)
            false
        }
    }

    /** 自成一组的Virtual display一直不睡,见 [DisplayAwake]。 */
    internal val awake by lazy {
        val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "vexia_zovex-display-awake").apply { isDaemon = true } }
        DisplayAwake(::pokeDisplay, { r ->
            val f = timer.scheduleWithFixedDelay(r, 0, DisplayAwake.PERIOD_MS, TimeUnit.MILLISECONDS)
            return@DisplayAwake { f.cancel(false) }
        }, wake = ::wakeOwnDisplay, mainOn = { mainScreen.on }, now = SystemClock::uptimeMillis, pause = SystemClock::sleep)
    }

    /** User的主屏亮没亮(不看 Vexia Zovex Virtual display那一组),见 [MainScreen]。 */
    internal val mainScreen by lazy { MainScreen(context) }
    internal val screenOffFocus by lazy { if (Build.VERSION.SDK_INT >= 36) ScreenOffFocus(this) else null }

    /**
     * 只唤醒 Vexia Zovex 自己这块Virtual display所在的组,主屏不动,见 [DisplayWake]。主屏和别人的屏不碰;
     * 系统None按屏号唤醒的API type时Back false,不退回会点亮主屏的全局唤醒。
     */
    internal fun wakeOwnDisplay(displayId: Int): Boolean =
        displayId > Display.DEFAULT_DISPLAY && ownDisplay(displayId) &&
            DisplayWake.wake(powerService, wakeWithDisplay, context.opPackageName, SystemClock.uptimeMillis(), displayId)

    /** 系统的 IPowerManager;拿不到为 null。 */
    @get:SuppressLint("PrivateApi")
    private val powerService: Any? by lazy {
        runCatching {
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "power")
            Class.forName("android.os.IPowerManager\$Stub").getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)!!
        }.onFailure { VexiaZovexLog.w(TAG, "IPowerManager unavailable: ${it.message}") }.getOrNull()
    }

    /** IPowerManager 和它按屏报UserActions的方法;拿不到为 null(只记一次,屏照常用,只是没人替它续亮)。 */
    internal val userActivity: Pair<Any, Method>? by lazy {
        runCatching {
            val power = powerService ?: error("no IPowerManager")
            power to (DisplayAwake.userActivityMethod(power.javaClass) ?: error("no per-display userActivity"))
        }.onFailure { VexiaZovexLog.w(TAG, "display keep-awake unavailable: ${it.message}") }.getOrNull()
    }

    /** IPowerManager Up按屏号唤醒的方法,见 [DisplayWake];None为 null。 */
    private val wakeWithDisplay: Method? by lazy {
        powerService?.let { DisplayWake.method(it.javaClass) }.also { if (it == null) Log.i(TAG, "no wakeUpWithDisplayId: legacy main-screen wake, no per-display wake") }
    }

    override fun releaseDisplay(displayId: Int) {
        awake.stop(displayId)
        screenOffFocus?.remove(displayId)
        // 锁里只摘Down来,关监Listen(binder)和放屏在锁外做
        val (vd, watch) = synchronized(displays) {
            displays.remove(displayId) to (if (displays.isEmpty()) orientationWatch.also { orientationWatch = null } else null)
        }
        watch?.close()
        if (watch != null) requestedOrientations.clear()
        vd?.release()
    }

    /**
     * 先确认User没在主屏用这个 App:若它在主屏有可见的任务就不启动(Back [START_IN_USE_ON_MAIN]),
     * 否则系统会把User正在看的界面挪走or打断。Background任务可以被拉到Virtual displayUp。
     * 再解析启动入口(Package里有些 Activity 是跳板,直接启动会立刻跳走", "只在Virtual display留Down空任务),
     * 以 shell Package名Calls IActivityTaskManager.startActivityAsUser,带 ActivityOptions.setLaunchDisplayId。
     * 占用只看本来那份(Vexia Zovex 所在User里的):User在主屏用着装在别的User里的那份时,不挡这一份。
     */
    override fun startApp(displayId: Int, packageName: String): Int = start(displayId, packageName, myUser)

    /** ILauncherApps(LauncherApps 背后的系统Server);拿不到为 null。 */
    internal val launcherApps: Any? by lazy {
        runCatching {
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "launcherapps")
            Class.forName("android.content.pm.ILauncherApps\$Stub").getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
        }.onFailure { VexiaZovexLog.w(TAG, "launcherapps service unavailable", it) }.getOrNull()
    }

    /**
     * 只有这个 App 的任务全在 Vexia Zovex 的屏Up时才Until进程再启动(回到初始页面)。
     * 它在别的屏Up还有任务(User的Status)就绝不Until,Change为普通启动并Back [START_OK_COLD_IGNORED];
     * User正在主屏用它时不启动。
     */
    override fun restartApp(displayId: Int, packageName: String): Int = restart(displayId, packageName, myUser)

    /** 在另一份User里Open:只认 [appCopyUsers] 判为能用的那几份(私密空间", "别人的User一律不碰),规则见 [AppCopies]。 */
    override fun startAppInUser(displayId: Int, packageName: String, userId: Int, cold: Boolean): Int {
        if (userId == myUser) return if (cold) restartApp(displayId, packageName) else startApp(displayId, packageName)
        if (!ownDisplay(displayId)) return START_ERROR
        val usable = try {
            users()?.let { AppCopies.usable(myUser, it) }
        } catch (t: Throwable) {
            VexiaZovexLog.e(TAG, "cannot read users", t)
            null
        } ?: return START_ERROR
        if (userId !in usable) {
            VexiaZovexLog.w(TAG, "refused to start $packageName in user $userId")
            return START_USER_NOT_ALLOWED
        }
        return if (cold) restart(displayId, packageName, userId) else start(displayId, packageName, userId)
    }

    override fun appCopyUsers(): Bundle? = try {
        users()?.let { users ->
            Bundle().apply {
                putIntArray(KEY_COPY_USERS, AppCopies.usable(myUser, users).toIntArray())
                putString(KEY_COPY_SUMMARY, AppCopies.summary(myUser, users))
            }
        }
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "appCopyUsers failed", t)
        null
    }

    /**
     * Open linkorSettings页。外壳这边再按 [ShellLinks] 查一次链接;解析不到Back [START_UNRESOLVED]。
     * 能Open它的 App 在主屏有任务就不启动:带 NEW_TASK 的链接可能落进那个任务,出NowUser眼前。
     * 只有一个 App 能Open时直接指定到那个页面,免得系统另选。
     */
    override fun startView(displayId: Int, action: String?, uri: String?, packageName: String?): Int =
        launchView(displayId, action, uri, packageName)

    /**
     * 把TextShare给 [packageName]:ACTION_SEND text/plain 带 EXTRA_TEXT,只交给这个Package。它None收TextShare的页面Back [START_UNRESOLVED];
     * 和 [startApp] 一样,User在主屏用着它时不启动。只有一个收Share的页面时直接指定,有几个时由系统问用哪一个。
     */
    override fun startShare(displayId: Int, packageName: String, text: String): Int = launchShare(displayId, packageName, text)

    /**
     * 把一个WorkspaceFilesShare给 [packageName]:ACTION_SEND + EXTRA_STREAM,content URI AllowOther party读,只交给这个Package。
     * 它None收这类Share的页面Back [START_UNRESOLVED];User在主屏用着它时不启动。只OpenShare页,发不发由Model在那一页Up点。
     */
    override fun startShareFile(displayId: Int, packageName: String, uri: String, mime: String, text: String): Int =
        launchShareFile(displayId, packageName, uri, mime, text)

    /**
     * 系统动作(见 [SystemIntents]):只放行那几种 intent。None页面接Back [START_UNRESOLVED];和 [startView] 一样,
     * 接手的 App 在主屏有任务就不启动。先以 shell 身份启动;不成(接手的页面要求 shell None的Permissions,如Set alarm)时Send Vexia Zovex 做OK
     * [asVexiaZovex]:以 Vexia Zovex 的身份启动(Permissions按 Vexia Zovex 查),屏和Background启动按Send的这一方(shell)查,仍落在这块屏Up。
     */
    override fun startSystemAction(displayId: Int, intent: Intent, asVexiaZovex: android.app.PendingIntent?): Int =
        launchSystemAction(displayId, intent, asVexiaZovex)

    override fun displayOfTask(taskId: Int): Int = try {
        task(taskId)?.let { TASK_INFO.getField("displayId").getInt(it) } ?: -1
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "displayOfTask failed", t)
        -1
    }

    override fun displayOfPackage(packageName: String): Int = try {
        val ours = synchronized(displays) { displays.keys.toSet() }
        val displayField = TASK_INFO.getField("displayId")
        allTasks().filter { packageName in packagesOf(it) }.map { displayField.getInt(it) }.firstOrNull { it in ours } ?: -1
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "displayOfPackage failed", t)
        -1
    }

    override fun displayOfPackageInUser(packageName: String, userId: Int): Int = try {
        val ours = synchronized(displays) { displays.keys.toSet() }
        val displayField = TASK_INFO.getField("displayId")
        allTasks().filter { isCopy(it, packageName, userId) }.map { displayField.getInt(it) }.firstOrNull { it in ours } ?: -1
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "displayOfPackageInUser failed", t)
        -1
    }

    override fun packageOfTask(taskId: Int): String? = try {
        task(taskId)?.let { t ->
            listOf("topActivity", "baseActivity").firstNotNullOfOrNull { (TASK_INFO.getField(it).get(t) as? ComponentName)?.packageName }
        }
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "packageOfTask failed", t)
        null
    }

    override fun findTaskForPackage(packageName: String, userId: Int, displayId: Int): IntArray? = try {
        val user = TASK_INFO.getField("userId")
        val display = TASK_INFO.getField("displayId")
        val appUser = userId.takeIf { it >= 0 } ?: myUser
        val current = allTasks().asSequence()
            .filter { user.getInt(it) == appUser && packageName in packagesOf(it) }
            .minByOrNull {
                when (display.getInt(it)) {
                    displayId -> 0
                    Display.DEFAULT_DISPLAY -> 1
                    else -> 2
                }
            }
        if (current == null) intArrayOf()
        else intArrayOf(TASK_INFO.getField("taskId").getInt(current), display.getInt(current))
    } catch (e: Exception) {
        VexiaZovexLog.w(TAG, "findTaskForPackage failed", e)
        null
    }

    override fun topTaskId(displayId: Int): Int = try {
        tasksOn(displayId).firstOrNull()?.let { TASK_INFO.getField("taskId").getInt(it) } ?: -1
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "topTaskId failed", t)
        -1
    }

    override fun topActivity(displayId: Int): String? = try {
        if (!ownDisplay(displayId)) null else tasksOn(displayId).firstOrNull()?.let {
            (TASK_INFO.getField("topActivity").get(it) as? ComponentName)?.className
        }
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "topActivity failed", t)
        null
    }

    /**
     * IActivityTaskManager.moveRootTaskToDisplay(taskId, displayId),即 `am display move-stack` 背后的Calls。
     * 真机(安卓 14)手动Verify:任务在Virtual display与主屏之间双向都能挪。Vexia Zovex 启动的任务都是根任务。
     */
    override fun moveTask(taskId: Int, displayId: Int): Boolean = try {
        taskManager.javaClass.getMethod("moveRootTaskToDisplay", Int::class.java, Int::class.java)
            .invoke(taskManager, taskId, displayId)
        true
    } catch (t: Throwable) {
        VexiaZovexLog.w(TAG, "moveRootTaskToDisplay unavailable, falling back to am", t)
        exec("am", "display", "move-stack", "$taskId", "$displayId") == 0
    }

    /**
     * 任务Until时留在主屏后面的任务:任务编号 → 键([AppsAfterTask.keyOf])和Remember的时刻。Down次 Vexia Zovex Open同一份 App 时把它挪回来([resumeKept])。
     * 之后User自己把它拉到过前台的就是User的了,不再挪", "不再关([KeptTask.userTookOver])。
     * 只在内存里:助手重启后不认得,Open时照常走启动入口(系统多半也会把这个Background任务拉过来)。
     */
    internal val kept = HashMap<Int, KeptTask>()

    /**
     * 任务Until:按 [AppsAfterTask] 定Down这块屏Up每个任务的去留,留Down的挪到主屏Last面,再释放这块屏(屏带着
     * FLAG_DESTROY_CONTENT_ON_REMOVAL,没挪走的随屏关掉)。顺序:定去留 → 挪留Down的 → 再看一眼出声的 → 等它们退到看不见([SettleBehind])
     * → 还看得见的挪回这块屏 → 释放。Mute由 Vexia Zovex 在这之后还原,留Down的 App 不会在还原时突然出声。
     *
     * 挪到Last面的How-tos(都是安卓原版的API type):先用 WindowContainerTransaction.setHidden 把任务藏起来,
     * 再 moveRootTaskToDisplay 挪到主屏(系统总是把它放在最Up面,藏着就不Show", "不拿焦点", "不让User正In use的页面Pause),
     * 接着在同一个事务里 reorder 到Last面并CancelHide。Hideor移动本身Error时照旧随屏关掉。
     *
     * 挪和收尾在 [launchLock] 里做;Medium间等过渡(最多 [SettleBehind.TIMEOUT_MS])不占着锁,别的任务照常能Open app。
     * 这段Time里被别的任务拿到它屏Up的不再管;留Down的任务也要等收尾时才记进 [kept],等的时候 [resumeKept] 不会拿它。
     */
    override fun finishDisplay(displayId: Int, keep: Array<String>?, close: Array<String>?): Bundle? {
        val sorting = synchronized(launchLock) {
            if (!ownDisplay(displayId)) return null
            sortAndMove(displayId, keep, close)
        }
        val settled = settleBehind(sorting.moved.mapTo(LinkedHashSet()) { it.task.id })
        return synchronized(launchLock) { closeOut(displayId, sorting, settled) }
    }

    /** [finishDisplay] 的第一段:留Down的([moved])已挪到主屏;[hidden] 是挪过去以后CancelHide没做成的。 */
    internal class Sorting(
        val moved: MutableList<AppsAfterTask.Fate>,
        val closed: MutableList<String>,
        val notes: MutableSet<String>,
        val hidden: Set<Int>,
    )

    /** OK:挪到主屏Last面了;HIDDEN:挪过去了,但CancelHide没做成,还藏着;UNSUPPORTED:这台系统挪不了。 */
    internal enum class Behind { OK, HIDDEN, UNSUPPORTED }

    internal val ownPackages: Set<String> by lazy {
        runCatching { context.packageManager.getPackagesForUid(allowedUid)?.toSet() }.getOrNull().orEmpty()
    }

    /** 主屏任务的Records:Agent 动作前From盯,见 [MainScreenWatch]。第一次用到才建(线程", "任务栈监Listen)。 */
    internal val mainWatch by lazy { MainScreenWatch({ taskManager }, ::taskRows) }

    override fun watchMainScreen(windowMs: Int): Int = try {
        mainWatch.watch(windowMs)
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "watchMainScreen failed", t)
        -1
    }

    override fun mainArrivals(sinceUptimeMs: Long): Bundle? = try {
        mainWatch.arrivals(sinceUptimeMs)
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "mainArrivals failed", t)
        null
    }

    override fun userOfTask(taskId: Int): Int = try {
        task(taskId)?.let { TASK_INFO.getField("userId").getInt(it) } ?: -1
    } catch (t: Throwable) {
        VexiaZovexLog.e(TAG, "userOfTask failed", t)
        -1
    }

    /** Recent一次Press key注入的结果([KeyInjection] 的取Value),在 ShellInputOps.kt 的注入入口里记。 */
    @Volatile internal var keyInjectResult = KeyInjection.UNKNOWN

    /** 还没注入过Press key时,查一Down助手有None INJECT_EVENTS:有的系统关着调试安全开关时 shell None它(#1107)。 */
    override fun keyInjectState(): Int {
        val r = keyInjectResult
        if (r != KeyInjection.UNKNOWN) return r
        val granted = runCatching {
            context.checkPermission(INJECT_EVENTS, Process.myPid(), Process.myUid()) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(true)
        return if (granted) KeyInjection.UNKNOWN else KeyInjection.NOT_GRANTED
    }

    // Press key", "Text", "触摸的注入见 ShellInputOps.kt
    override fun injectKey(displayId: Int, keyCode: Int): Boolean = sendKey(displayId, keyCode)

    /** 自有Virtual displayUp的 Ctrl+A / Ctrl+V,同时Send修饰键按Down和抬起;松开修饰键Error不会把已经Send的正文判成未Send。 */
    override fun injectCtrlKey(displayId: Int, keyCode: Int): Int = sendCtrlKey(displayId, keyCode)

    override fun injectAsciiText(displayId: Int, taskId: Int, packageName: String, text: String): Int = sendAsciiText(displayId, taskId, packageName, text)

    override fun injectTap(displayId: Int, x: Int, y: Int): Boolean = sendTap(displayId, x, y)

    /**
     * 一根手指的一笔:按Down", "按 [times] 逐点移动", "在Last一点抬起;每个事件到了它的时刻才注入(事件Time就是那一刻),
     * App 看到的速度就是 Vexia Zovex 排OKFast慢。只发到 Vexia Zovex 自己的屏。按Down没注入OKBack false(Calls方Change走别的路);
     * 按Down之后Medium途哪个点没注入OK也照样往Down走,Last一定补发抬起,不让手指一直按着。
     */
    override fun injectStroke(displayId: Int, xs: IntArray, ys: IntArray, times: LongArray): Boolean = sendStroke(displayId, xs, ys, times)

    override fun injectTouchEvent(
        displayId: Int,
        action: Int,
        downTime: Long,
        eventTime: Long,
        pointerIds: IntArray?,
        xs: FloatArray?,
        ys: FloatArray?,
    ): Boolean = sendTouchEvent(displayId, action, downTime, eventTime, pointerIds, xs, ys)

    override fun listUsers(): String? = sh("pm", "list", "users").takeIf { it.first == 0 }?.second

    override fun listPackages(userId: Int): String? =
        sh("pm", "list", "packages", "--user", "$userId").takeIf { it.first == 0 }?.second

    override fun isSystemPackage(packageName: String): Boolean = try {
        val flags = context.packageManager.getApplicationInfo(packageName, 0).flags
        flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * `appops set <pkg> PLAY_AUDIO deny`;首次Mute时Remember原模式(同时落Files),Unmute时Restore。
     * 用 deny 而不是 ignore:`ignore` 只是把Sound压掉,App 仍处于「在播」", "仍持有Audio焦点,会抢走前台正在播的 App 的Sound(#483/#228);
     * `deny` 让它的Audio起不来,也就不占焦点。原来没Settings过的Restore成 allow,不写 default(见 [AudioMuteLedger.restoreMode])。
     * 命令ErrorBack false,且不Records原模式(读不到原Value就不Change)。作用在 Vexia Zovex 所在的UserUp(本来那份)。
     */
    override fun setAudioMuted(packageName: String, muted: Boolean): Boolean = audioMuted(packageName, null, muted)

    /** 同 [setAudioMuted],作用在 [userId] 那份User里的那份(分身", "工作资料);Records按 [AppAudioKey] 分开记。 */
    override fun setAudioMutedInUser(packageName: String, userId: Int, muted: Boolean): Boolean {
        if (userId == myUser) return audioMuted(packageName, null, muted)
        return audioMuted(packageName, otherUser(userId) ?: return false, muted)
    }

    /** 启动时把Up次没来得及Restore的Package还原(只动Records里的)。 */
    fun recoverMuted() {
        synchronized(muted) { muted.restoreAll(::writeRecorded) }
    }

    override fun getAudioMode(packageName: String): String? = audioMode(packageName, null)

    override fun getAudioModeInUser(packageName: String, userId: Int): String? {
        if (userId == myUser) return audioMode(packageName, null)
        return audioMode(packageName, otherUser(userId) ?: return null)
    }

    /** "default"(没Settings过)按 allow 写,理由同 [AudioMuteLedger.restoreMode]。 */
    override fun setAudioMode(packageName: String, mode: String): Boolean = audioMode(packageName, null, mode)

    override fun setAudioModeInUser(packageName: String, userId: Int, mode: String): Boolean {
        if (userId == myUser) return audioMode(packageName, null, mode)
        return audioMode(packageName, otherUser(userId) ?: return false, mode)
    }

    /**
     * [keys](Mute的键,见 [AppAudioKey])里的 App 和 Vexia Zovex 的屏 [displayId] Up的 App 里,此刻真在出声的(在播且没被任何原因静掉,
     * 规则见 [AudiblePlayback])。系统不报Play器的Mute原因(安卓 14 以前)or读不到时为 null。
     */
    override fun audibleApps(displayId: Int, keys: Array<String>?): Array<String>? = try {
        audibleKeysOn(displayId, keys)
    } catch (t: Throwable) {
        VexiaZovexLog.w(TAG, "cannot read audible apps", t)
        null
    }

    /** PLAY_AUDIO 拦不住时的第二条路:给这份 App 此刻在播的Play器套Mute曲线;套Up了至少一个Back true。Restore PLAY_AUDIO 时一并撤掉。 */
    override fun silencePlayers(packageName: String, userId: Int): Boolean {
        val user = if (userId == myUser) null else otherUser(userId) ?: return false
        return try {
            silenceApp(packageName, user)
        } catch (t: Throwable) {
            VexiaZovexLog.w(TAG, "cannot silence players", t)
            false
        }
    }

    /**
     * 该Package([userId] 那份User里的)在主屏Up有看得见的任务:User正在主屏用它。Mute按Package作用,这时静了它User手Up的也没声了,
     * Vexia Zovex 据此不去静它。看不清主屏时按「In use」答,宁可不静也不把User正In use的静了。
     */
    override fun visibleOnMainScreen(packageName: String, userId: Int): Boolean =
        try {
            inUseOnMainScreen(packageName, userId)
        } catch (t: Throwable) {
            VexiaZovexLog.e(TAG, "cannot inspect main-screen tasks", t)
            true
        }

    /**
     * 只有读得到User原来的Clipboard才动它:读不到就分不清「原来是空的」和「有Content但看不到」,
     * 覆盖了就还原不回去,这时Back [CLIP_UNREADABLE],Clipboard保持原样。
     */
    override fun setClipText(text: String): Int = putClipText(text)

    override fun restoreClip(): Boolean = restoreSavedClip()

    override fun savedClipText(): String? = savedClipTextNow()

    override fun readClipText(): String? = runCatching {
        if (!canReadClipboard()) return@runCatching null
        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()

    override fun restoreClipText(original: String, ours: String): Boolean = restoreClipTextTo(original, ours)

    private val systemAudio by lazy { ShellSystemAudio(context) }

    override fun recordSystemAudio(seconds: Int, info: Bundle): android.os.ParcelFileDescriptor? = try {
        val (fd, meta) = systemAudio.open(seconds)
        info.putAll(meta)
        fd
    } catch (t: Throwable) {
        VexiaZovexLog.w(TAG, "recordSystemAudio failed", t)
        info.putString("error", t.message ?: t.javaClass.simpleName)
        null
    }

    public override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        // Built-in helper的进程不跟着 Vexia Zovex Until,Binder 也可能被别人拿到:只有 Vexia Zovex 能CallsAPI type方法
        if (code in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION &&
            Binder.getCallingUid() != allowedUid
        ) {
            throw SecurityException("caller ${Binder.getCallingUid()} is not allowed")
        }
        try {
            return super.onTransact(code, data, reply, flags)
        } finally {
            returnedCallPipes.get()?.let { pipes ->
                returnedCallPipes.remove()
                pipes.forEach { runCatching { it.close() } }
            }
        }
    }

    override fun setDeviceFilePolicy(protocol: Int, session: String?, revision: Long, enabled: Boolean): Bundle = asCallAudioShell {
        synchronized(filePolicyLock) {
            fun reply(status: String) = Bundle().apply {
                putString("status", status); putInt("protocol", DEVICE_FILE_POLICY_PROTOCOL)
                putString("session", session); putLong("revision", revision)
            }
            if (protocol != DEVICE_FILE_POLICY_PROTOCOL || session.isNullOrBlank() || session.length > 64 || revision < 0)
                return@synchronized reply("invalid")
            val previous = filePolicy?.takeIf { it.session == session }
            if (previous != null && revision <= previous.revision) {
                return@synchronized reply(if (revision == previous.revision && enabled == previous.policy.enabled) "ok" else "stale_policy")
            }
            filePolicy = FilePolicyState(session, revision, DeviceFilePolicy(myUser, enabled))
            reply("ok")
        }
    }

    override fun listFiles(afterName: String?, limit: Int): Bundle = deviceFileCall { ShellFiles.list(afterName, limit, it) }

    override fun searchFiles(name: String?, extension: String?, modifiedAfter: Long, modifiedBefore: Long,
        maxResults: Int, maxEntries: Int, timeoutMs: Int,
    ): Bundle = deviceFileCall { ShellFiles.search(name, extension, modifiedAfter, modifiedBefore, maxResults, maxEntries, timeoutMs, it) }

    override fun openFile(name: String?): Bundle = deviceFileCall { ShellFiles.open(name, it) }

    override fun probeCallAudio(mode: Int): Bundle = asCallAudioShell { callAudio.probe(mode) }

    override fun openCallAudio(mode: Int, owner: IBinder): Bundle = asCallAudioShell {
        callAudio.open(mode, owner).also { result ->
            if (result.getBoolean("ready")) {
                val down = result.getParcelable<ParcelFileDescriptor>("downlink")
                val up = result.getParcelable<ParcelFileDescriptor>("uplink")
                returnedCallPipes.set(listOfNotNull(down, up))
            }
        }
    }

    override fun stopCallAudio(owner: IBinder) = asCallAudioShell { callAudio.stop(owner) }

    override fun flushCallAudio(owner: IBinder): Boolean = asCallAudioShell { callAudio.flush(owner) }

    override fun callAudioStats(owner: IBinder): Bundle = asCallAudioShell { callAudio.stats(owner) }

    override fun identity(): IntArray = intArrayOf(Process.myUid(), Process.myPid())

    /**
     * 本Server是 root 时(Shizuku 的 root 模式Down UserService 跟着 Shizuku 是 uid 0)起一个Built-in helper:它也是 root,
     * 入口里照 adbd 是 root 时的How-tos降成 shell 再起(见 HelperProcess.relaunchAsShell),交接和Wireless debugging起的一样。
     * 本进程不能自己降:Binder 认的是Open /dev/binder 时的身份,而且降了这个Server就没法再用。
     */
    override fun startShellHelper(apkPath: String, packageName: String, appUid: Int, certPin: String, nonce: String): Boolean {
        if (!HelperHandoff.mustDropRoot(Process.myUid())) return false
        return try {
            val p = ProcessBuilder(HelperHandoff.helperArgs(packageName, appUid, certPin))
                .apply { environment()["CLASSPATH"] = apkPath }
                .redirectOutput(File("/dev/null")).redirectError(File("/dev/null"))
                .start()
            p.outputStream.use { it.write(HelperHandoff.stdinLine(nonce)) }
            true
        } catch (t: Throwable) {
            VexiaZovexLog.w(TAG, "could not start a shell helper", t)
            false
        }
    }

    override fun runSystemCommand(displayId: Int, command: String): Bundle {
        if (!ownDisplay(displayId)) return commandResult(-1, "No task display is active.")
        return exec(command, displayId)
    }

    override fun runCommand(command: String): Bundle = exec(command, null)

    /** 助手进程看 Vexia Zovex 交来的心愿(见 [setRestoreWish]);Vexia Zovex 死后据此决定要不要把它拉起来。 */
    @Volatile var onRestoreWish: ((Int) -> Unit)? = null

    override fun setRestoreWish(flags: Int) {
        onRestoreWish?.invoke(flags)
    }

    internal val deviceUnlock by lazy { DeviceUnlockInput(context,
        inject = { inject(it, Display.DEFAULT_DISPLAY, waitForFinish = true) },
        injectTo = { event, uid -> injectTo(event, Display.DEFAULT_DISPLAY, uid) },
        command = { exec(*it.toTypedArray()) == 0 },
        wakeMain = { DisplayWake.wake(powerService, wakeWithDisplay, context.opPackageName, SystemClock.uptimeMillis(), Display.DEFAULT_DISPLAY) }) }

    override fun wakeDevice(): Boolean = deviceUnlock.wake()
    override fun dismissDeviceKeyguard(): Boolean = deviceUnlock.dismiss()
    override fun revealDeviceCredential(): Boolean = deviceUnlock.reveal()
    override fun revealDeviceCredentialTap(x: Int, y: Int): Boolean = deviceUnlock.tap(x, y)
    override fun enterDeviceCredential(kind: Int, credential: ByteArray, clear: Int): Boolean = deviceUnlock.enter(kind, credential, clear)

    override fun openDevtoolsSocket(name: String): ParcelFileDescriptor? {
        val pid = DevtoolsSocket.pidOf(name) ?: return null
        // 只连 Vexia Zovex 自己进程的调试套接字:别的 App 的Web不经这里
        val uid = runCatching { DevtoolsSocket.procUid(File("/proc/$pid/status").readText()) }.getOrNull()
        if (uid != allowedUid) {
            VexiaZovexLog.w(TAG, "devtools socket refused: pid $pid is not Vexia Zovex's (uid $uid)")
            return null
        }
        val socket = LocalSocket()
        return try {
            socket.connect(LocalSocketAddress(name, LocalSocketAddress.Namespace.ABSTRACT))
            ParcelFileDescriptor.dup(socket.fileDescriptor)
        } catch (e: Exception) {
            VexiaZovexLog.w(TAG, "devtools socket $name: ${e.message}")
            null
        } finally {
            // 交出去的是Copy的 fd,这一份关掉
            runCatching { socket.close() }
        }
    }

    override fun releaseAll() {
        synchronized(filePolicyLock) { filePolicy = null }
        asCallAudioShell { callAudio.stopAll() }
        restoreClip()
        synchronized(muted) { muted.packages() }.forEach { key ->
            AppAudioKey.parse(key)?.let { (pkg, user) -> audioMuted(pkg, user, false) } ?: synchronized(muted) { muted.remove(key) }
        }
        awake.stopAll()
        screenOffFocus?.clear()
        val (all, watch) = synchronized(displays) {
            displays.values.toList().also { displays.clear() } to orientationWatch.also { orientationWatch = null }
        }
        watch?.close()
        all.forEach { it.release() }
    }

    override fun destroy() {
        releaseAll()
        exitProcess(0)
    }

    companion object {
        internal const val TAG = "VexiaZovexShell"
        internal const val INJECT_EVENTS = "android.permission.INJECT_EVENTS"
        internal const val MAX_TASKS = 100
        internal const val TAP_MS = 50L
        // injectStroke 一笔的Up限:点数", "从按Down到抬起的毫秒数
        internal const val STROKE_MAX_POINTS = 1_024
        internal const val STROKE_MAX_MS = 10_000L
        internal const val CMD_TIMEOUT_S = 10L
        internal const val COMMAND_OUTPUT_MAX = 64 * 1024
        internal const val READER_JOIN_MS = 1_000L
        internal val MODE_RE = Regex("[a-z_]+")
        internal const val PER_USER_RANGE = 100_000

        const val START_OK = 0
        const val START_IN_USE_ON_MAIN = 1
        const val START_NOT_FOUND = 2
        const val START_ERROR = 3
        /** 冷启动被Change成了普通启动:App 在 Vexia Zovex 的屏以外还有任务。 */
        const val START_OK_COLD_IGNORED = 4
        /** startView:None App 能Open这个链接。 */
        const val START_UNRESOLVED = 5
        /** startView:链接不AllowOpen(见 [ShellLinks])。 */
        const val START_INVALID_LINK = 6
        /** 这个 App 正在 Vexia Zovex 的另一块屏Up给别的任务用。 */
        const val START_IN_USE_BY_OTHER = 7
        /** startAppInUser:那份User不在能用之列(见 [AppCopies])。 */
        const val START_USER_NOT_ALLOWED = 8

        // appCopyUsers 的 Bundle
        const val KEY_COPY_USERS = "users"
        const val KEY_COPY_SUMMARY = "summary"
        // UserProperties.PROFILE_API_VISIBILITY_HIDDEN
        internal const val PROFILE_API_VISIBILITY_HIDDEN = 1

        // setClipText 的结果
        const val CLIP_SET = 0
        const val CLIP_UNREADABLE = 1
        const val CLIP_FAILED = 2
        internal const val CLIP_LABEL = "Vexia Zovex"
        // AppOpsManager 里这个Name是Hide的
        internal const val OPSTR_READ_CLIPBOARD = "android:read_clipboard"
        internal const val READ_CLIPBOARD_IN_BACKGROUND = "android.permission.READ_CLIPBOARD_IN_BACKGROUND"

        internal val TASK_INFO: Class<*> by lazy { Class.forName("android.app.TaskInfo") }
        internal val WCT: Class<*> by lazy { Class.forName("android.window.WindowContainerTransaction") }
        internal const val INJECT_MODE_ASYNC = 0 // InputManager.INJECT_INPUT_EVENT_MODE_ASYNC
        internal const val INJECT_MODE_WAIT_FOR_RESULT = 1 // InputManager.INJECT_INPUT_EVENT_MODE_WAIT_FOR_RESULT
        internal const val INJECT_MODE_WAIT_FOR_FINISH = 2 // InputManager.INJECT_INPUT_EVENT_MODE_WAIT_FOR_FINISH
        internal const val VIRTUAL_KEYBOARD = -1 // KeyCharacterMap.VIRTUAL_KEYBOARD
        internal const val USER_CURRENT = -2 // UserHandle.USER_CURRENT
        // WindowConfiguration.ACTIVITY_TYPE_*:桌面", "Recent任务", "助理等是别的种类
        internal const val ACTIVITY_TYPE_UNDEFINED = 0
        internal const val ACTIVITY_TYPE_STANDARD = 1

        // DisplayManager.VIRTUAL_DISPLAY_FLAG_*(部分为Hide常量)
        internal const val FLAG_PUBLIC = 1 shl 0
        internal const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
        internal const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        internal const val FLAG_ROTATES_WITH_CONTENT = 1 shl 7
        internal const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        internal const val FLAG_TRUSTED = 1 shl 10
        internal const val FLAG_OWN_DISPLAY_GROUP = 1 shl 11
        internal const val FLAG_ALWAYS_UNLOCKED = 1 shl 12
        internal const val FLAG_TOUCH_FEEDBACK_DISABLED = 1 shl 13
        internal const val FLAG_OWN_FOCUS = 1 shl 14
        internal const val FLAG_STEAL_TOP_FOCUS_DISABLED = 1 shl 16

        /**
         * 建Virtual display用的标志。[trusted] 为 false 时去掉依赖可信屏的那几项:有的系统里 shell None
         * ADD_TRUSTED_DISPLAY,带Up TRUSTED 会被系统以 SecurityException Refuse;OWN_DISPLAY_GROUP", "ALWAYS_UNLOCKED
         * 和 OWN_FOCUS/STEAL_TOP_FOCUS_DISABLED 同样只对可信屏Ready。其余几项与可信与否None关,照旧。
         */
        internal fun displayFlags(sdk: Int, trusted: Boolean, focusWindow: Boolean = false): Int {
            var flags = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or
                FLAG_ROTATES_WITH_CONTENT or FLAG_DESTROY_CONTENT_ON_REMOVAL
            if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                flags = flags or FLAG_TOUCH_FEEDBACK_DISABLED
                if (trusted) flags = flags or FLAG_TRUSTED or FLAG_OWN_DISPLAY_GROUP or FLAG_ALWAYS_UNLOCKED
            }
            // 只有 OWN_FOCUS 时,Virtual displayUp启动 App or App 自己开New页面都会让它成为「最Up层焦点屏」,
            // 主屏的焦点窗口随之Clear;STEAL_TOP_FOCUS_DISABLED(需同时有 OWN_FOCUS", "TRUSTED)让它不抢主屏的焦点
            if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && trusted) {
                flags = flags or FLAG_OWN_FOCUS
                // 只有随亮屏销毁的临时空白窗口可以取得顶层焦点,任务屏始终保持隔离。
                if (!focusWindow) flags = flags or FLAG_STEAL_TOP_FOCUS_DISABLED
            }
            return flags
        }

        /**
         * 注入方式。Press key等到系统定Down投给谁(WAIT_FOR_RESULT):屏UpNone能接Press key的窗口时注入报Error,Calls方才会退回 shell 命令
         * or报动作Error,不再「发了就算成」;只等派发", "不等 App 处理完,最多等到系统自己的注入超时。
         * 触摸照旧不等(ASYNC):一笔划要按Time逐点送,等派发会打乱Fast慢。[waitForFinish] 的(主屏解锁Input)等 App 处理完。
         */
        internal fun injectMode(key: Boolean, waitForFinish: Boolean): Int = when {
            waitForFinish -> INJECT_MODE_WAIT_FOR_FINISH
            key -> INJECT_MODE_WAIT_FOR_RESULT
            else -> INJECT_MODE_ASYNC
        }

        /**
         * 一对按Down/抬起:只有按Down就没注入OK时才走 [fallback](shell 命令);按Down已送达后再退回会造成一次多余的完整Tap/Press key,
         * 这时只补发抬起(ErrorRetry一次)。
         */
        internal inline fun sendPair(down: () -> Boolean, up: () -> Boolean, fallback: () -> Boolean): Boolean {
            if (!down()) return fallback()
            return up() || up()
        }

        /**
         * 有None可定向注入的目标 uid。安卓 13 起才有定向注入重载(`injectInputEvent(event, mode, targetUid)`),
         * Earlier只能走非定向注入;Package名缺失or uid 解析为负(未装)也视为不可定向。
         */
        internal fun resolveTargetUid(sdkInt: Int, packageName: String?, userId: Int, uidLookup: (String, Int) -> Int): Int? =
            if (sdkInt < 33 || packageName == null) null else uidLookup(packageName, userId).takeIf { it >= 0 }

        /** 只有缺Permissions(SecurityException,如 shell None ADD_TRUSTED_DISPLAY)才Value得去掉可信标志再试;别的Error照旧报错。 */
        internal fun retryWithoutTrust(t: Throwable): Boolean = t is SecurityException

        /** 注入被系统以缺PermissionsRefuse:反射调Time taken SecurityException Package在 InvocationTargetException 里,顺着 cause 找。 */
        internal fun deniedByPermission(t: Throwable): Boolean = generateSequence(t) { it.cause }.any { it is SecurityException }

        // WindowManager.DISPLAY_IME_POLICY_LOCAL = 0, _FALLBACK_DISPLAY = 1, _HIDE = 2。
        // 真机(安卓 14)实测 LOCAL:在Virtual display聚焦Input框后Input法窗口出NowVirtual displayUp,主屏焦点不变,None需 HIDE。
        internal const val IME_POLICY = 0

        // SystemUI 的约定:From shell 的Clipboard带Up它就不Show「Copied」浮层(否则会弹在User的主屏Up)
        internal const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE" // ClipDescription.EXTRA_IS_SENSITIVE(API 33)
        internal const val EXTRA_SUPPRESS_CLIPBOARD_OVERLAY = "com.android.systemui.SUPPRESS_CLIPBOARD_OVERLAY"

        /**
         * 一个任务(页面所在的Package [taskPackages]", "所属User [taskUser],读不到为 null)是不是 [packageName] 在 [userId] 那份User里的那份。
         * [userId] 为空时不分哪一份;任务的User读不到时算是(宁可当成占用,不冒险打扰User)。
         */
        internal fun sameCopy(taskPackages: Collection<String>, taskUser: Int?, packageName: String, userId: Int?): Boolean =
            packageName in taskPackages && (userId == null || taskUser == null || taskUser == userId)

        /** 解析 `appops get <pkg> PLAY_AUDIO`:"PLAY_AUDIO: ignore; time=..." → "ignore";Not set → "default"。 */
        internal fun parsePlayAudioMode(output: String): String = AudioMuteLedger.parseSetMode(output) ?: "default"
    }
}

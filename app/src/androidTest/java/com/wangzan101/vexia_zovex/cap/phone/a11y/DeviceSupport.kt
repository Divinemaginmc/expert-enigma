package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.app.UiAutomation
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.cap.phone.display.AgentDisplay
import com.wangzan101.vexia_zovex.cap.phone.display.LazyAgentDisplay
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import com.wangzan101.vexia_zovex.cap.phone.shell.ShellBinding
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.wangzan101.vexia_zovex.a11y.VexiaZovexAccessibilityService

/** 真机Test共用:shell Connection", "Accessibility service", "Virtual displayUp的 AndroidScreen。需要Built-in helper在运行(Paired", "Wireless debugging开着)且 Vexia Zovex Accessibility serviceOn。 */
object DeviceSupport {
    const val SETTINGS = "com.android.settings"
    /**
     * Test APK 自己的Package名,按实际装Up的算:`-PdevInstall` 并排装的那份是 com.wangzan101.vexia_zovex.dev.test。
     * Test里凡是指向TestPackage的(组件名", "链接", "Package名)都从这里来,别再写死,不然两份TestPackage同时装着时会对错Package。
     */
    val TEST_PACKAGE: String get() = InstrumentationRegistry.getInstrumentation().context.packageName
    private var connection: ShellBinding? = null
    private val phone get() = PhoneServices.of(InstrumentationRegistry.getInstrumentation().targetContext)

    /**
     * 与 App 共用进程内的那条 shell Connection并一直占着:各自绑定再各自解绑会让先解绑的一方Until shell Server,
     * 另一方手里的 binder 随之失效。
     */
    @Synchronized
    fun shell(): IVexiaZovexShell {
        val c = connection ?: phone.sharedShell.acquire().also {
            connection = it
            rebindAccessibility()
        }
        return awaitShell(c)
    }

    /** 等Connection拿到活着的助手;等不到就带着CurrentStatusError,Notes先Pairing。助手被杀后看门狗重起要一会儿,断开回调到达前也可能还拿着已死的 binder。 */
    fun awaitShell(c: ShellBinding, timeoutMs: Long = 30_000): IVexiaZovexShell = runBlocking {
        withTimeoutOrNull(timeoutMs) { c.shell.filterNotNull().first { it.asBinder().pingBinder() } }
    } ?: error(
        "Vexia Zovex's phone helper is not running (status=${phone.shellControl.status.value}): " +
            "pair it once in Vexia Zovex (Set up phone control) with Wireless debugging on, keep Wireless debugging on, then rerun",
    )

    /** Server掉线(前面的TestUntil了本进程的绑定等)时先促使系统重绑,再等它连Up。 */
    fun service(): ScreenAccessibility {
        if (ScreenAccessibility.instance.value == null) rebindAccessibility()
        return runBlocking {
            withTimeoutOrNull(10_000) { ScreenAccessibility.instance.filterNotNull().first() }
        } ?: error("Vexia Zovex accessibility service is not enabled")
    }

    class Agent(val display: AgentDisplay, val screen: AndroidScreen) {
        fun release() = display.release()
    }

    fun newAgent(): Agent {
        val shell = shell()
        val d = AgentDisplay(shell, 720, 1600, 320, InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.hardware.display.DisplayManager::class.java))
        return Agent(d, AndroidScreen(service(), shell, ready(d)))
    }

    /** 已经建OK屏:Test自己先建屏(还可能先往Up放 App),Reading the screen不必等 phone_launch_app。 */
    fun ready(d: AgentDisplay): LazyAgentDisplay = LazyAgentDisplay(d.width, d.height) { d }.also { runBlocking { it.get() } }

    /**
     * 启动Test时系统会强停本 App,Accessibility service随之被记为已崩溃", "不再Automatic重绑。
     * On时把它从Turn on列表里摘Down再放回,促使系统Link again;没Turn on就不动。
     */
    private fun rebindAccessibility() {
        if (ScreenAccessibility.instance.value != null) return
        val key = "enabled_accessibility_services"
        val pkg = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        val full = "$pkg/${VexiaZovexAccessibilityService::class.java.name}"
        // 组件名有「Package名/.类名」与完整类名两种写法;App 自己的Restore(PermissionCommands.accessibilityService)写的是短形式,两种都要认,不然重绑被Skipped
        val short = "$pkg/" + VexiaZovexAccessibilityService::class.java.name.removePrefix("$pkg.")
        val enabled = sh("settings get secure $key").trim().split(':')
        if (enabled.none { it == full || it == short }) return
        try {
            sh("settings put secure $key ${enabled.filter { it != full && it != short }.joinToString(":").ifEmpty { "\"\" " }}")
            Thread.sleep(500)
        } finally {
            sh("settings put secure $key ${enabled.joinToString(":")}")
        }
    }

    fun sh(cmd: String): String {
        // 不压制OtherAccessibility service,否则 Vexia Zovex 的Server会在Test期间被Pause
        val ua = InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val pfd = ua.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    /** 在Virtual displayUpOpenTestPackage里的页面(按类给,类名和清单里登记的一致)。 */
    fun startTestActivity(displayId: Int, activity: Class<out android.app.Activity>) {
        sh("am start --display $displayId -n $TEST_PACKAGE/${activity.name}")
    }

    /**
     * 主屏Status:系统的最Up层焦点屏", "0 号屏的焦点窗口与焦点 Activity", "主屏最Up面的任务。
     * Agent 在Virtual displayUp做任何事,这些都不应该变。
     */
    fun mainScreenState(shell: IVexiaZovexShell): String {
        val topDisplay = sh("dumpsys window").lines().map { it.trim() }
            .firstOrNull { it.startsWith("mTopFocusedDisplayId=") }
        checkNotNull(topDisplay) { "mTopFocusedDisplayId not found in dumpsys window" }
        val section = sh("dumpsys window displays").substringAfter("Display: mDisplayId=0", " ")
            .substringBefore("Display: mDisplayId=").lines().map { it.trim() }
        val focus = section.firstOrNull { it.startsWith("mCurrentFocus=") }
        checkNotNull(focus) { "mCurrentFocus not found for display 0" }
        val focusedApp = section.firstOrNull { it.startsWith("mFocusedApp=") }
            ?.let { Regex("u0 (\\S+)").find(it)?.groupValues?.get(1) }
        return "$topDisplay $focus focusedApp=$focusedApp topTask=${shell.topTaskId(android.view.Display.DEFAULT_DISPLAY)}"
    }

    /**
     * 每个要用到主屏or「Settings」的真机TestFrom前调一次:回桌面,关掉Test会开的 App。
     * 前一个Test留Down的Status(App 停在子页面Up", "仍在User屏Up)会让后面的TestOpen时落在别处,or被当成「User正In use」拒掉。
     */
    fun resetScreens(vararg packages: String = arrayOf(SETTINGS)) {
        sh("input keyevent KEYCODE_HOME")
        for (p in packages) sh("am force-stop $p")
        Thread.sleep(500)
    }

    /**
     * 在 [displayId] Up替User按坐标点 [x],[y]。落点被 Vexia Zovex 自己的窗口(Floating capsule", "Notes条)盖住时不点", "Back false:
     * 按坐标点Down去会点到 Vexia Zovex 的按钮Up(胶囊Up的「Stop」会把任务Cancel),而真人看得见胶囊,不会这样点。
     */
    fun tapAsUser(displayId: Int, x: Int, y: Int): Boolean {
        if (coveredByVexiaZovex(displayId, x, y)) return false
        sh("input -d $displayId tap $x $y")
        return true
    }

    /** [x],[y] 是否落在 Vexia Zovex 自己的窗口里。 */
    fun coveredByVexiaZovex(displayId: Int, x: Int, y: Int): Boolean {
        val vexia_zovex = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        return service().windowsOn(displayId).any { w ->
            w.root?.packageName?.toString() == vexia_zovex && android.graphics.Rect().also(w::getBoundsInScreen).contains(x, y)
        }
    }

    /**
     * [displayId] Up [packageName] 的窗口里,User会去点的第一行:可点", "不是开关orInput框", "看得见字(字常在子节点Up,
     * 可点的是外面那一行),且没被 Vexia Zovex 的窗口盖住。Back它在屏Up的范围;NoneBack null。
     * 只认自己带字的节点会漏掉Large多数列表行,只剩Search框这类Input框;Package着Input框的那一行(Settings首页的Search栏)也不算,
     * 点Down去是进Search", "弹键盘,Back只Collapse键盘,页面停在Search里。
     */
    fun userTappable(displayId: Int, packageName: String): android.graphics.Rect? {
        val root = service().windowsOn(displayId).mapNotNull { it.root }.firstOrNull { it.packageName?.toString() == packageName } ?: return null
        fun label(n: android.view.accessibility.AccessibilityNodeInfo, depth: Int = 0): String? =
            n.text?.toString()?.takeIf { it.isNotBlank() }
                ?: n.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                ?: if (depth < 4) (0 until n.childCount).firstNotNullOfOrNull { i -> n.getChild(i)?.let { label(it, depth + 1) } } else null
        fun hasField(n: android.view.accessibility.AccessibilityNodeInfo, depth: Int = 0): Boolean =
            n.isEditable || depth < 4 && (0 until n.childCount).any { i -> n.getChild(i)?.let { hasField(it, depth + 1) } == true }
        fun find(n: android.view.accessibility.AccessibilityNodeInfo): android.graphics.Rect? {
            if (n.isClickable && !n.isCheckable && n.isVisibleToUser && !hasField(n) && label(n) != null) {
                val r = android.graphics.Rect().also(n::getBoundsInScreen)
                if (!r.isEmpty && !coveredByVexiaZovex(displayId, r.centerX(), r.centerY())) return r
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { c -> find(c)?.let { return it } }
            return null
        }
        return find(root)
    }

    /** [userTappable] 找不到时的Speak明:[packageName] 窗口里每个可点节点的字", "标志和是否被 Vexia Zovex 盖住。 */
    fun describeClickables(displayId: Int, packageName: String): String {
        val root = service().windowsOn(displayId).mapNotNull { it.root }.firstOrNull { it.packageName?.toString() == packageName }
            ?: return "no $packageName window"
        val out = mutableListOf<String>()
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo) {
            if (n.isClickable) {
                val r = android.graphics.Rect().also(n::getBoundsInScreen)
                out += "${n.className?.toString()?.substringAfterLast('.')}'${n.text ?: n.contentDescription ?: " "}'${r.toShortString()}" +
                    (if (n.isCheckable) " checkable" else " ") + (if (n.isEditable) " editable" else " ") +
                    (if (!n.isVisibleToUser) " hidden" else " ") + (if (coveredByVexiaZovex(displayId, r.centerX(), r.centerY())) " under Vexia Zovex" else " ")
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let(::walk)
        }
        walk(root)
        return out.joinToString("; ").ifEmpty { "none" }
    }

    /**
     * 让屏幕熄掉(Test锁屏时的行为)。Phone设了锁屏Password时,熄屏就Up锁,只有人能解开:None人Value守时Skipped这个Test,
     * 不然后面所有Test都卡在「等解锁」。有人在旁边准备解锁时加 `-e allowLock true` 运行。
     */
    fun sleepScreen() {
        val secure = InstrumentationRegistry.getInstrumentation().targetContext
            .getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure
        org.junit.Assume.assumeTrue(
            "locking a phone with a screen lock needs a person to unlock it; rerun with -e allowLock true",
            !secure || InstrumentationRegistry.getArguments().getString("allowLock") == "true",
        )
        sh("input keyevent KEYCODE_SLEEP")
    }

    fun <T : Any> pollUntil(timeoutMs: Long, block: () -> T?): T? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            block()?.let { return it }
            Thread.sleep(100)
        }
        return block()
    }
}

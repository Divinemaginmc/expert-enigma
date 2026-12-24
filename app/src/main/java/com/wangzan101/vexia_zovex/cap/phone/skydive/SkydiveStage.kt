package com.wangzan101.vexia_zovex.cap.phone.skydive

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.phone.display.AgentDisplay
import com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveCredentials
import com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveLauncher
import com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydivePort
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.CHORD_UNSUPPORTED
import com.wangzan101.vexia_zovex.core.screen.uistate.DOUBLE_TAP_GAP_MS
import com.wangzan101.vexia_zovex.core.screen.uistate.KeyModifier
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import kotlin.math.roundToInt

/**
 * Realtime操控页自己的一块Virtual display:经Built-in helper建屏,Up面先放 Vexia Zovex 的「桌面」页(列出PhoneUp的 App);
 * Skydive 的Instructions和User在页面Up的触摸都由Built-in helper直接注入这块屏,不走任务那套每步核实", "Waiting for the screen稳定的流程。
 * 一次只开一块([current]);Leave页面时 [close] 放掉屏", "还原Clipboard。
 */
internal class SkydiveStage private constructor(
    val context: Context,
    private val shell: IVexiaZovexShell,
    val display: AgentDisplay,
    /** 桌面页 Activity 的类名(功能层给)。 */
    private val homeActivity: String,
) {
    val displayId: Int get() = display.displayId
    val frames: StateFlow<Bitmap?> get() = display.frames
    val width: Int get() = display.width
    val height: Int get() = display.height
    @Volatile private var clipSet = false

    /** 这块屏Up的屏幕API type(Skydive 的Instructions经它执行)。 */
    val screen: ScreenPort = object : ScreenPort {
        override suspend fun snapshot() = ScreenSnapshot("skydive", null, emptyList(), width, height)
        override suspend fun screenshotPng(): ByteArray? = display.latestFramePng()
        override suspend fun tapRef(ref: String, snapshotId: String) = ActionResult.Failed("unsupported")
        // Skydive 的Tap:点在空白", "附近有能点的控件时靠过去(见 TapSnap)
        override suspend fun tapXY(x: Int, y: Int) = io {
            val (tx, ty) = snapped(x, y)
            shell.injectTap(displayId, tx, ty)
        }
        override suspend fun longPressXY(x: Int, y: Int, holdMs: Long) = stroke(listOf(x to y, x to y), holdMs)
        override suspend fun typeText(ref: String?, snapshotId: String?, text: String) = io { type(text) }
        override suspend fun clearText(ref: String?, snapshotId: String?) = io {
            shell.injectCtrlKey(displayId, KeyEvent.KEYCODE_A) >= 1 && shell.injectKey(displayId, KeyEvent.KEYCODE_DEL)
        }
        override suspend fun scroll(ref: String?, snapshotId: String?, down: Boolean): ActionResult {
            val x = width / 2
            return if (down) swipe(x, height * 3 / 4, x, height / 4, 400) else swipe(x, height / 4, x, height * 3 / 4, 400)
        }
        override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long) = stroke(listOf(x1 to y1, x2 to y2), durationMs)
        override suspend fun gesture(paths: List<List<Pair<Int, Int>>>, durationMs: Long): ActionResult =
            paths.firstOrNull()?.let { stroke(it, durationMs) } ?: ActionResult.Failed("invalid_gesture")
        override suspend fun back() = io { shell.injectKey(displayId, KeyEvent.KEYCODE_BACK) }.also { keepSomethingShown() }
        override suspend fun pressKey(keyCode: Int): ActionResult =
            // 主页键在副屏Up会把桌面叫到User的主屏:这块屏的「主页」是 Vexia Zovex 的桌面页
            when (keyCode) {
                KeyEvent.KEYCODE_HOME -> io { showHome() }
                else -> io { shell.injectKey(displayId, keyCode) }.also { keepSomethingShown() }
            }
        override suspend fun pressChord(modifiers: Set<KeyModifier>, keyCode: Int): ActionResult =
            if (modifiers != setOf(KeyModifier.Control)) ActionResult.Failed(CHORD_UNSUPPORTED)
            else io { shell.injectCtrlKey(displayId, keyCode) >= 1 }
        override suspend fun doubleTapXY(x: Int, y: Int) = io {
            val (tx, ty) = snapped(x, y)
            shell.injectTap(displayId, tx, ty) && run { Thread.sleep(DOUBLE_TAP_GAP_MS); shell.injectTap(displayId, tx, ty) }
        }
        override suspend fun openApp(packageName: String, cold: Boolean) = io { openAppNow(packageName) }
        override suspend fun waitStable(timeoutMs: Long) = true
        override suspend fun listApps(): List<Pair<String, String>> = emptyList()
    }

    /**
     * 屏Up的 App 都退掉了(Back退到底", "App 自己关了)时把桌面页放回去:空屏Up什么都点不到,
     * 推出去的却还是Last一帧,Skydive 会以为画面没变", "一直点空。
     */
    private suspend fun keepSomethingShown() {
        kotlinx.coroutines.delay(400)
        val empty = withContext(Dispatchers.IO) { runCatching { shell.topTaskId(displayId) < 0 }.getOrDefault(false) }
        if (empty) withContext(Dispatchers.IO) { showHome() }
    }

    /**
     * 把字打进这块屏Up有焦点的Input框,和 Vexia Zovex 自己的任务一样按这个顺序,每一步看Input框里的字真变了才算:
     * 1. None障碍对焦点Input框「Paste」(Clipboard先由Built-in helper放OK);
     * 2. None障碍直接写(原来的字 + New打的字);
     * 3. 都不行(树里None焦点Input框,App 自己画界面)才发 Ctrl+V。
     * 有的 App 的ChatInput框不理会 Ctrl+V Fast捷键(按了没反应),只发 Ctrl+V 时字就丢了。
     */
    private fun type(text: String): Boolean {
        clipSet = true
        val clip = shell.setClipText(text) == 0
        val field = focusedField()
        android.util.Log.i(TAG, "type len=${text.length} clip=$clip a11y=${ScreenAccessibility.instance.value != null} " +
            "field=${field?.className}/${field?.viewIdResourceName} top=${topPackage()}")
        if (field != null) {
            val before = field.currentText()
            val pasted = clip && field.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            if (pasted && field.changedFrom(before)) { android.util.Log.i(TAG, "type ok by paste"); return true }
            val args = android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, before + text)
            }
            val set = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (set && field.changedFrom(before)) { android.util.Log.i(TAG, "type ok by set_text"); return true }
            VexiaZovexLog.w(TAG, "type a11y failed pasteAction=$pasted setAction=$set")
        }
        val keyed = clip && shell.injectCtrlKey(displayId, KeyEvent.KEYCODE_V) >= 1
        android.util.Log.i(TAG, "type by ctrl+v sent=$keyed")
        return keyed
    }

    /** 吸附半径:Large约半个手指宽(24dp)。 */
    private val snapRadius: Int = (24 * context.resources.displayMetrics.density).roundToInt()

    /** 落点按屏Up能点的控件吸附;None障碍没开", "读不到树时照原样。 */
    private fun snapped(x: Int, y: Int): Pair<Int, Int> {
        val a11y = ScreenAccessibility.instance.value ?: return x to y
        val targets = runCatching {
            val out = mutableListOf<TapSnap.Box>()
            val r = android.graphics.Rect()
            fun walk(n: AccessibilityNodeInfo?, depth: Int) {
                if (n == null || depth > 40 || out.size > 400) return
                if (n.isVisibleToUser && n.isEnabled && (n.isClickable || n.isEditable || n.isCheckable || n.isLongClickable)) {
                    n.getBoundsInScreen(r)
                    // 太Large的(整屏", "整块列表)不算目标:靠过去等于没靠
                    if (r.width() > 0 && r.height() > 0 && r.width() * r.height() < width * height / 4) out += TapSnap.Box(r.left, r.top, r.right, r.bottom)
                }
                for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
            }
            a11y.windowsOn(displayId).forEach { walk(it.root, 0) }
            out
        }.getOrDefault(emptyList())
        val s = TapSnap.snap(x, y, targets, snapRadius) ?: return x to y
        android.util.Log.i(TAG, "tap snapped ($x,$y) -> $s")
        return s
    }

    /** 这块屏Up拿着Input焦点", "能Edit的那个控件;None障碍没开or树里None为 null。 */
    private fun focusedField(): AccessibilityNodeInfo? {
        val a11y = ScreenAccessibility.instance.value ?: return null
        return runCatching {
            a11y.windowsOn(displayId).firstNotNullOfOrNull { w -> w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } }
        }.getOrNull()
    }

    /** Input框里此刻的字;Show的是Notes语(还没Type)时当作空。 */
    private fun AccessibilityNodeInfo.currentText(): String =
        if (isShowingHintText) " " else text?.toString().orEmpty()

    /** 等一Down再读:字和 [before] 不一样了才算写进去了。 */
    private fun AccessibilityNodeInfo.changedFrom(before: String): Boolean {
        repeat(4) {
            Thread.sleep(60)
            if (refresh() && currentText() != before) return true
        }
        return false
    }

    /** 一笔:按时长均匀排每个点的时刻,由Built-in helper逐点注入。 */
    private suspend fun stroke(points: List<Pair<Int, Int>>, durationMs: Long): ActionResult {
        if (points.isEmpty()) return ActionResult.Failed("invalid_gesture")
        // 两点的Swipe补出Medium间点,App 看到的是连续的手指移动
        val pts = if (points.size == 2) (0..10).map { i ->
            val t = i / 10.0
            (points[0].first + (points[1].first - points[0].first) * t).roundToInt() to
                (points[0].second + (points[1].second - points[0].second) * t).roundToInt()
        } else points
        val times = LongArray(pts.size) { if (pts.size == 1) 0 else durationMs * it / (pts.size - 1) }
        return io { shell.injectStroke(displayId, IntArray(pts.size) { pts[it].first }, IntArray(pts.size) { pts[it].second }, times) }
    }

    private suspend fun io(block: suspend () -> Boolean): ActionResult = withContext(Dispatchers.IO) {
        val ok = runCatching { block() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; VexiaZovexLog.w(TAG, "shell call failed: ${it.javaClass.simpleName}") }.getOrDefault(false)
        if (ok) ActionResult.Ok() else ActionResult.Failed("inject_failed")
    }

    /** 在这块屏UpOpen一个 App(桌面页点了图标", "orUser的话里点了名);Open了记进「Last used」。 */
    fun openAppNow(packageName: String): Boolean =
        runCatching { shell.startApp(displayId, packageName) == 0 }.getOrDefault(false).also { if (it) SkydiveRecents.add(context, packageName) }

    /** 这块屏最Up面是哪个 App;空屏or读不到为 null。 */
    fun topPackage(): String? = runCatching {
        val task = shell.topTaskId(displayId)
        if (task < 0) null else shell.packageOfTask(task)
    }.getOrNull()

    /** 把 Vexia Zovex 的桌面页放到这块屏最Up面;[search] 时直接进Search(Skydive 按了 Cmd+空格)。 */
    fun showHome(search: Boolean = false, searchId: Int = 0): Boolean = runCatching {
        val component = "${context.packageName}/$homeActivity"
        val r = shell.runSystemCommand(displayId, homeStartCommand(displayId, component, search, searchId))
        r?.getInt("exitCode", -1) == 0
    }.getOrDefault(false)

    private val searchGate = SearchFocusGate(SEARCH_FOCUS_MS)

    /** 桌面页的Search框拿到焦点", "可以Type了(桌面页自己来Speak)。 */
    fun onSearchReady(token: Int) { searchGate.notifyReady(token) }

    /** 这块屏的桌面。进Search时等到Search框真拿到焦点再Back:它常常紧接着就Type,早了字会丢。 */
    private val launcher = SkydiveLauncher { search ->
        launchHome(search, searchGate) { isSearch, token ->
            withContext(Dispatchers.IO) {
                runCatching { showHome(search = isSearch, searchId = token) }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        VexiaZovexLog.w(TAG, "showHome failed: ${it.javaClass.simpleName}")
                    }
                    .getOrDefault(false)
            }
        }
    }

    /** User在页面Up点了一Down([nx]", "[ny] 是 0–1 的比例)。 */
    /** User自己点:点在哪就是哪,不吸附。 */
    suspend fun userTap(nx: Float, ny: Float) {
        val x = (nx * width).roundToInt().coerceIn(0, width - 1)
        val y = (ny * height).roundToInt().coerceIn(0, height - 1)
        io { shell.injectTap(displayId, x, y) }
    }

    /** User在页面Up划了一笔(比例坐标和各点相对第一点的毫秒数)。 */
    suspend fun userStroke(points: List<Triple<Float, Float, Long>>) {
        if (points.size < 2) return
        val xs = IntArray(points.size) { (points[it].first * width).roundToInt().coerceIn(0, width - 1) }
        val ys = IntArray(points.size) { (points[it].second * height).roundToInt().coerceIn(0, height - 1) }
        val ts = LongArray(points.size) { points[it].third }
        io { shell.injectStroke(displayId, xs, ys, ts) }
    }

    /** 给 Skydive 的入口:Video取这块屏。 */
    fun port(http: OkHttpClient, credentials: suspend (Boolean) -> SkydiveCredentials, mic: Boolean): SkydivePort = object : SkydivePort {
        override val http = http
        override suspend fun credentials(fresh: Boolean) = credentials(fresh)
        override val launcher = this@SkydiveStage.launcher
        override val clientVersion get() = (context.applicationContext as VexiaZovexApp).skydiveVersions.current
        override suspend fun newerClientVersion() = (context.applicationContext as VexiaZovexApp).skydiveVersions.fetch()
        override suspend fun open() = SkydiveWebRtc.open(context, width, height, mic = mic) { w -> display.latestFrameScaled(w) }
    }

    fun close() {
        searchGate.close()
        if (current === this) current = null
        runCatching { if (clipSet) shell.restoreClip() }
        runCatching { display.release() }
        PhoneServices.of(context).sharedShell.release()
    }

    companion object {
        private const val TAG = "SkydiveStage"
        /** 等Search框拿到焦点最多这么久。 */
        internal const val SEARCH_FOCUS_MS = 1_200L
        /** 桌面页的 intent extra:Open时直接进Search。 */
        const val EXTRA_SEARCH = "skydive_search"
        /** 桌面页的 intent extra:本次Search聚焦请求编号,避免旧请求的迟到回调顶替Down一次就绪。 */
        const val EXTRA_SEARCH_ID = "skydive_search_id"
        internal const val SEARCH_FOCUS_TIMEOUT = "search_focus_timeout"
        internal const val SEARCH_FOCUS_CANCELLED = "search_focus_cancelled"
        /** 复用桌面单实例并把NewSearch意图送进 onNewIntent,不堆叠重复桌面。 */
        internal val HOME_LAUNCH_FLAGS: Int =
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP

        /** 组装在Virtual display拉起桌面页的 am start 命令。 */
        internal fun homeStartCommand(displayId: Int, component: String, search: Boolean, searchId: Int = 0): String {
            val flags = "0x${HOME_LAUNCH_FLAGS.toString(16)}"
            val extra = if (search) " --ez $EXTRA_SEARCH true --ei $EXTRA_SEARCH_ID $searchId" else " "
            return "am start --display $displayId -n $component -f $flags$extra"
        }

        /**
         * 执行一次「切到Virtual display桌面」:
         * - 非Search模式只需唤起命令OK;
         * - Search模式必须先登记带编号的Wait者再唤起,等对应编号的聚焦就绪回调;超时", "CancelorTurn off时明确BackError。
         */
        internal suspend fun launchHome(
            search: Boolean,
            gate: SearchFocusGate,
            start: suspend (search: Boolean, token: Int) -> Boolean,
        ): ActionResult {
            if (!search) return if (start(false, 0)) ActionResult.Ok() else ActionResult.Failed("inject_failed")
            return when (gate.awaitFocus { token -> start(true, token) }) {
                SearchFocusGate.Outcome.Ready -> ActionResult.Ok()
                SearchFocusGate.Outcome.TimedOut -> {
                    VexiaZovexLog.w(TAG, "search focus timed out")
                    ActionResult.Failed(SEARCH_FOCUS_TIMEOUT)
                }
                SearchFocusGate.Outcome.Cancelled -> ActionResult.Failed(SEARCH_FOCUS_CANCELLED)
                null -> ActionResult.Failed("inject_failed")
            }
        }
        @Volatile var current: SkydiveStage? = null
            private set

        /** 连Built-in helper", "建屏", "放Up桌面页;助手没在运行Back null。 */
        suspend fun open(context: Context, homeActivity: String): SkydiveStage? = withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val conn = PhoneServices.of(app).sharedShell.acquire()
            val shell = withTimeoutOrNull(10_000) { conn.shell.filterNotNull().first() }
            if (shell == null) {
                PhoneServices.of(app).sharedShell.release()
                return@withContext null
            }
            val dm = app.getSystemService(DisplayManager::class.java)
            val metrics = DisplayMetrics().also { @Suppress("DEPRECATION") dm.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it) }
            val display = try {
                AgentDisplay(shell, metrics.widthPixels, metrics.heightPixels, metrics.densityDpi, dm)
            } catch (e: Exception) {
                VexiaZovexLog.w(TAG, "create display failed", e)
                PhoneServices.of(app).sharedShell.release()
                return@withContext null
            }
            SkydiveStage(app, shell, display, homeActivity).also {
                current?.close()
                current = it
                it.showHome()
            }
        }
    }
}

/**
 * Virtual display桌面Search框聚焦Wait闸门:
 * 每次Search分配递增编号 [token],仅匹配同编号的 [notifyReady];
 * 超时", "Failed to start", "协程Cancel", "被New请求覆盖or舞台 [close] 时均立刻ClearSuspendWait者并明确BackError。
 */
internal class SearchFocusGate(
    private val timeoutMs: Long = SkydiveStage.SEARCH_FOCUS_MS,
) {
    enum class Outcome { Ready, TimedOut, Cancelled }

    private class Pending(val token: Int, val ready: CompletableDeferred<Boolean>)

    private val lock = Any()
    private var nextToken = 0
    private var closed = false
    private var pending: Pending? = null

    internal val hasPending: Boolean
        get() = synchronized(lock) { pending != null }

    suspend fun awaitFocus(launch: suspend (token: Int) -> Boolean): Outcome? {
        val current = synchronized(lock) {
            if (closed) return Outcome.Cancelled
            val token = ++nextToken
            val p = Pending(token, CompletableDeferred())
            pending?.ready?.complete(false)
            pending = p
            p
        }
        try {
            if (!launch(current.token)) return null
            val ok = if (current.ready.isCompleted) {
                current.ready.await()
            } else {
                withTimeoutOrNull(timeoutMs) { current.ready.await() }
            }
            return when (ok) {
                true -> Outcome.Ready
                false -> Outcome.Cancelled
                null -> Outcome.TimedOut
            }
        } finally {
            synchronized(lock) {
                if (pending === current) pending = null
            }
            current.ready.complete(false)
        }
    }

    fun notifyReady(token: Int): Boolean {
        val target = synchronized(lock) {
            val p = pending
            if (p != null && p.token == token) {
                pending = null
                p
            } else {
                null
            }
        } ?: return false
        return target.ready.complete(true)
    }

    fun close() {
        val dropped = synchronized(lock) {
            closed = true
            pending.also { pending = null }
        }
        dropped?.ready?.complete(false)
    }
}

package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.core.screen.uistate.KeyModifier
import com.wangzan101.vexia_zovex.core.screen.uistate.PressKeys
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.device.access.AppAccessPolicy
import com.wangzan101.vexia_zovex.core.screen.uistate.AfterTaskMarks
import com.wangzan101.vexia_zovex.core.screen.uistate.AppCopy
import com.wangzan101.vexia_zovex.core.screen.uistate.AppWait
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenCheck
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenEvent
import com.wangzan101.vexia_zovex.core.screen.uistate.VisibleTextLine
import com.wangzan101.vexia_zovex.core.screen.uistate.SystemCommandResult
import com.wangzan101.vexia_zovex.core.screen.uistate.SystemAction
import com.wangzan101.vexia_zovex.core.screen.uistate.SystemActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.WheelOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** ActionsPhone App 需要的(Built-in helper", "None障碍)此刻None;[hint] 是告诉Model和User怎么弄OK一句话。 */
class PhoneUnavailable(val hint: String) : Exception(hint)

/**
 * 用到时才接Up的PhonePort:第一次 launch_app / open_link,orSystem command", "事件Tools时才调 [acquire](连Built-in helper", "等None障碍", "备OKVirtual display;屏在这些动作用到时才建);
 * 只用WeborSandbox的任务从头到尾不需要Built-in helper和None障碍。没接Up之前Reading the screen是一块空屏", "其余动作报 no_app_open,
 * 和接Up后No app open yet 时一样。接不Up时这次动作报 phone_unavailable(附怎么弄OK),Down次再试。
 * 装了哪些 App 只问Package管理器([listApps]),None接Up;另一份User里的 App 没接Up时问 [appCopies](Built-in helper已连着才有,不为它去接)。
 */
class LazyPhoneScreen(
    private val width: Int,
    private val height: Int,
    private val listApps: suspend () -> List<Pair<String, String>>,
    private val appCopies: suspend () -> List<AppCopy> = { emptyList() },
    override val canShareAudio: Boolean = false,
    override val canShareImage: Boolean = false,
    override val canShareVideo: Boolean = false,
    private val calendarBulkWriter: (suspend (List<SystemAction.AddCalendarEvent>) -> SystemActionResult)? = null,
    /** 音量", "媒体键(整机Worked):None接UpPhone就能按;null 时和别的键一样投给屏幕。 */
    private val deviceKey: ((Int) -> ActionResult)? = null,
    private val acquire: suspend () -> ScreenPort,
) : ScreenPort {
    private val lock = Mutex()
    @Volatile private var port: ScreenPort? = null

    /** Model标Down的任务Until时各 App 的去留;收尾时由任务交给Built-in helper执行(没接Up过Phone就None可处理的)。 */
    override val afterTask = AfterTaskMarks()

    /** 本任务用过Phone(AddedUp)。 */
    val acquired: Boolean get() = port != null

    private suspend fun built(): ScreenPort? = lock.withLock {
        port ?: try {
            acquire().also { port = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PhoneUnavailable) {
            lastProblem = e.hint
            null
        }
    }

    @Volatile private var lastProblem: String? = null

    private fun unavailable() = ActionResult.Failed(PHONE_UNAVAILABLE, lastProblem)

    override val appAccess: AppAccessPolicy get() = port?.appAccess ?: AppAccessPolicy.ALLOW
    override suspend fun checkAppAccess() { port?.checkAppAccess() }
    override suspend fun ensureDisplay(): ActionResult {
        val screen = built() ?: return unavailable()
        return screen.ensureDisplay()
    }

    override suspend fun openApp(packageName: String, cold: Boolean): ActionResult = built()?.openApp(packageName, cold) ?: unavailable()
    override suspend fun takeUserApp(): ActionResult = built()?.takeUserApp() ?: unavailable()
    override suspend fun presentToUser(): ActionResult = port?.presentToUser() ?: ActionResult.Failed("nothing_to_present")
    override suspend fun openAppCopy(packageName: String, userId: Int, cold: Boolean): ActionResult =
        built()?.openAppCopy(packageName, userId, cold) ?: unavailable()
    // 被别的任务占着才会等,那时Phone早AddedUp;没接Up就没什么可等
    override suspend fun awaitAppFree(packageName: String, userId: Int?, timeoutMs: Long): AppWait =
        port?.awaitAppFree(packageName, userId, timeoutMs) ?: AppWait.Unsupported
    override suspend fun openLink(action: String?, uri: String?, packageName: String?): ActionResult =
        built()?.openLink(action, uri, packageName) ?: unavailable()
    override suspend fun shareText(packageName: String, text: String): ActionResult = built()?.shareText(packageName, text) ?: unavailable()
    override suspend fun shareAudio(packageName: String, path: String, text: String?): ActionResult =
        built()?.shareAudio(packageName, path, text) ?: unavailable()
    override suspend fun shareImage(packageName: String, path: String, text: String?): ActionResult =
        built()?.shareImage(packageName, path, text) ?: unavailable()
    override suspend fun shareVideo(packageName: String, path: String, text: String?): ActionResult =
        built()?.shareVideo(packageName, path, text) ?: unavailable()
    override suspend fun systemAction(action: SystemAction): SystemActionResult = built()?.systemAction(action) ?: SystemActionResult(unavailable())
    override suspend fun bulkCalendarInsert(events: List<SystemAction.AddCalendarEvent>): SystemActionResult =
        calendarBulkWriter?.invoke(events)
            ?: built()?.bulkCalendarInsert(events)
            ?: SystemActionResult(unavailable())
    override suspend fun setWheel(ref: String, snapshotId: String, value: String): WheelOutcome =
        port?.setWheel(ref, snapshotId, value) ?: WheelOutcome(false, null, null, 0, "none", error = "no_app_open")

    // ---------- 没接Up之前:None yetOpen的 App ----------

    override suspend fun snapshot(): ScreenSnapshot = port?.snapshot() ?: empty()
    override suspend fun peek(): ScreenSnapshot = port?.peek() ?: empty()
    override suspend fun screenshotPng(): ByteArray? = port?.screenshotPng()
    override suspend fun readVisibleText(): List<VisibleTextLine>? = port?.readVisibleText()
    override suspend fun tapRef(ref: String, snapshotId: String) = port?.tapRef(ref, snapshotId) ?: NO_APP_OPEN
    override suspend fun tapXY(x: Int, y: Int) = port?.tapXY(x, y) ?: NO_APP_OPEN
    override suspend fun doubleTapRef(ref: String, snapshotId: String) = port?.doubleTapRef(ref, snapshotId) ?: NO_APP_OPEN
    override suspend fun doubleTapXY(x: Int, y: Int) = port?.doubleTapXY(x, y) ?: NO_APP_OPEN
    override suspend fun longPressRef(ref: String, snapshotId: String, holdMs: Long) = port?.longPressRef(ref, snapshotId, holdMs) ?: NO_APP_OPEN
    override suspend fun longPressXY(x: Int, y: Int, holdMs: Long) = port?.longPressXY(x, y, holdMs) ?: NO_APP_OPEN
    override suspend fun typeText(ref: String?, snapshotId: String?, text: String) = port?.typeText(ref, snapshotId, text) ?: NO_APP_OPEN
    override suspend fun clearText(ref: String?, snapshotId: String?) = port?.clearText(ref, snapshotId) ?: NO_APP_OPEN
    override suspend fun typeAt(x: Int, y: Int, text: String) = port?.typeAt(x, y, text) ?: NO_APP_OPEN
    override suspend fun clearAt(x: Int, y: Int) = port?.clearAt(x, y) ?: NO_APP_OPEN
    override suspend fun scroll(ref: String?, snapshotId: String?, down: Boolean) = port?.scroll(ref, snapshotId, down) ?: NO_APP_OPEN
    override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long) = port?.swipe(x1, y1, x2, y2, durationMs) ?: NO_APP_OPEN
    override suspend fun idleScroll(fraction: Double): Boolean = port?.idleScroll(fraction) ?: false
    override suspend fun gesture(paths: List<List<Pair<Int, Int>>>, durationMs: Long) = port?.gesture(paths, durationMs) ?: NO_APP_OPEN
    override suspend fun back() = port?.back() ?: NO_APP_OPEN
    override suspend fun pressKey(keyCode: Int) =
        deviceKey?.takeIf { PressKeys.isDeviceKey(keyCode) }?.invoke(keyCode) ?: port?.pressKey(keyCode) ?: NO_APP_OPEN
    override suspend fun pressChord(modifiers: Set<KeyModifier>, keyCode: Int) = port?.pressChord(modifiers, keyCode) ?: NO_APP_OPEN
    override suspend fun uiRevision(): Long? = port?.uiRevision()
    override suspend fun waitStable(timeoutMs: Long) = port?.waitStable(timeoutMs) ?: true
    override suspend fun awaitChange(timeoutMs: Long): Boolean = port?.awaitChange(timeoutMs) ?: super.awaitChange(timeoutMs)
    override suspend fun waitFor(condition: String, value: String?, timeoutMs: Long) = port?.waitFor(condition, value, timeoutMs) ?: false
    override suspend fun nextEvent(kind: String, packageName: String?, timeoutMs: Long): ScreenEvent? {
        val screen = built() ?: return null
        if (kind != "notification") (screen as? AndroidScreen)?.ensureDisplay()
        return screen.nextEvent(kind, packageName, timeoutMs)
    }
    override suspend fun watchEvents(kind: String, packageName: String?, durationMs: Long, maxEvents: Int): List<ScreenEvent> {
        val screen = built() ?: return emptyList()
        if (kind != "notification") (screen as? AndroidScreen)?.ensureDisplay()
        return screen.watchEvents(kind, packageName, durationMs, maxEvents)
    }
    override suspend fun systemCommand(command: String): SystemCommandResult? {
        val screen = built() as? AndroidScreen ?: return null
        screen.ensureDisplay()
        return screen.systemCommand(command)
    }
    override suspend fun listApps(): List<Pair<String, String>> = port?.listApps() ?: listApps.invoke()
    // 要问Built-in helper:没接Up之前不为它去接(接不Up会请UserSettings),Open过 App 之后才有
    override suspend fun otherProfiles(): Map<String, List<String>> = port?.otherProfiles() ?: emptyMap()
    override suspend fun appCopies(): List<AppCopy> = port?.appCopies() ?: appCopies.invoke()
    override suspend fun checkScreen(): ScreenCheck? = port?.checkScreen()
    override suspend fun isProtected() = port?.isProtected() ?: false
    override suspend fun frameGrid() = port?.frameGrid()
    override suspend fun skipScan(thorough: Boolean, ids: List<String>) = port?.skipScan(thorough, ids)
    override val splashMemory get() = port?.splashMemory ?: com.wangzan101.vexia_zovex.core.screen.uistate.SplashMemory.None
    override suspend fun pageContent(cap: Int) = port?.pageContent(cap)
    override suspend fun clickSkip(key: Int) = port?.clickSkip(key) ?: false
    override suspend fun tapSkip(x: Int, y: Int) = port?.tapSkip(x, y) ?: false
    override fun uiChanges() = port?.uiChanges() ?: kotlinx.coroutines.flow.emptyFlow()

    private fun empty() = ScreenSnapshot(snapshotId(), null, emptyList(), width, height, hasWindow = false)

    companion object {
        const val PHONE_UNAVAILABLE = "phone_unavailable"
        private val NO_APP_OPEN = ActionResult.Failed("no_app_open")
    }
}

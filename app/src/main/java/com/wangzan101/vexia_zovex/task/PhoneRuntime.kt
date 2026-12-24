package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.pm.ApplicationInfo
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.MimeTypeMap
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen
import com.wangzan101.vexia_zovex.cap.phone.a11y.AppCopyReader
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.cap.phone.display.AgentDisplay
import com.wangzan101.vexia_zovex.cap.phone.display.LazyAgentDisplay
import com.wangzan101.vexia_zovex.cap.phone.display.PipInput
import com.wangzan101.vexia_zovex.cap.phone.shell.AppAudioKey
import com.wangzan101.vexia_zovex.cap.sandbox.AndroidSandbox
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceKey
import com.wangzan101.vexia_zovex.cap.phone.display.scaleTouchToDisplay
import com.wangzan101.vexia_zovex.core.agent.RunProgress
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.run.ManualControl
import com.wangzan101.vexia_zovex.core.workspace.SandboxPaths
import com.wangzan101.vexia_zovex.media.AudioShareExporter
import com.wangzan101.vexia_zovex.media.ShareableFile
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import com.wangzan101.vexia_zovex.takeover.Takeover
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** AddedUp的Phone侧:shell", "None障碍", "Virtual display", "Mute。 */
internal class PhoneSide(
    val shell: IVexiaZovexShell, val a11y: ScreenAccessibility, val screen: AndroidScreen,
    val display: LazyAgentDisplay, val audio: AppMuter,
)

/** Small窗Input和控制权切Use共用同一把锁。切Use前用Recent送达的触点Cancel未Until的手势。 */
internal class PipInputImpl(
    private val shell: IVexiaZovexShell,
    private val display: AgentDisplay,
    private val manualControl: ManualControl,
    private val beginControlFn: suspend (ManualControl.Session) -> Boolean,
    private val endControlFn: () -> Deferred<Unit>,
    private val releaseControlFn: (ManualControl.Session) -> Unit,
    private val targetReady: suspend () -> Boolean,
) : PipInput {
    private data class Touch(
        val downTime: Long,
        val eventTime: Long,
        val ids: IntArray,
        val xs: FloatArray,
        val ys: FloatArray,
    ) {
        fun withoutPointer(index: Int): Touch = copy(
            ids = ids.filterIndexed { i, _ -> i != index }.toIntArray(),
            xs = xs.filterIndexed { i, _ -> i != index }.toFloatArray(),
            ys = ys.filterIndexed { i, _ -> i != index }.toFloatArray(),
        )
    }

    // 只在 ManualControl 的Input锁内Read和修Change。
    private var activeTouch: Touch? = null

    override val controlState: StateFlow<ManualControl.State> get() = manualControl.state
    override val controlVersion: Long get() = manualControl.version

    override suspend fun beginControl(session: ManualControl.Session): Boolean = beginControlFn(session)

    override fun endControl(): Deferred<Unit> = endControlFn()

    override fun releaseControl(session: ManualControl.Session) {
        session.cancel()
        releaseControlFn(session)
    }

    override fun onInteractiveChanged(interactive: Boolean) = display.setInteractiveQuality(interactive)

    override suspend fun injectTouch(
        version: Long,
        action: Int,
        downTime: Long,
        eventTime: Long,
        pointerIds: IntArray,
        normXs: FloatArray,
        normYs: FloatArray,
    ): Boolean = sendInput(version) {
        val count = pointerIds.size
        if (count == 0 || count != normXs.size || count != normYs.size) return@sendInput false
        val masked = action and MotionEvent.ACTION_MASK
        if (masked == MotionEvent.ACTION_DOWN) cancelActiveTouch()
        else if (activeTouch?.downTime != downTime) return@sendInput false
        val width = display.width
        val height = display.height
        val touch = Touch(
            downTime, eventTime, pointerIds,
            FloatArray(count) { scaleTouchToDisplay(normXs[it], width) },
            FloatArray(count) { scaleTouchToDisplay(normYs[it], height) },
        )
        if (!inject(action, touch)) {
            cancelActiveTouch()
            return@sendInput false
        }
        activeTouch = when (masked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> null
            MotionEvent.ACTION_POINTER_UP -> touch.withoutPointer(
                (action and MotionEvent.ACTION_POINTER_INDEX_MASK) shr MotionEvent.ACTION_POINTER_INDEX_SHIFT,
            )
            else -> touch
        }
        true
    }

    override suspend fun cancelTouch(version: Long, downTime: Long) {
        manualControl.userInput {
            if (controlVersion == version && activeTouch?.downTime == downTime) cancelActiveTouch()
        }
    }

    /** Calls方持有Input锁，Package括Hand back", "Change尺寸和Turn off屏幕。 */
    suspend fun cancelActiveTouch() {
        val touch = activeTouch ?: return
        activeTouch = null
        withContext(NonCancellable + Dispatchers.IO) {
            inject(MotionEvent.ACTION_CANCEL, touch.copy(eventTime = maxOf(touch.eventTime, SystemClock.uptimeMillis())))
        }
    }

    private fun inject(action: Int, touch: Touch): Boolean = runCatching {
        shell.injectTouchEvent(display.displayId, action, touch.downTime, touch.eventTime, touch.ids, touch.xs, touch.ys)
    }.getOrDefault(false)

    override suspend fun tap(version: Long, fx: Float, fy: Float) {
        sendInput(version) {
            shell.injectTap(
                display.displayId,
                scaleTouchToDisplay(fx, display.width).toInt(), scaleTouchToDisplay(fy, display.height).toInt(),
            )
        }
    }

    override suspend fun swipe(version: Long, points: List<Pair<Float, Float>>, durationMs: Long) {
        if (points.size < 2) {
            points.singleOrNull()?.let { (x, y) -> tap(version, x, y) }
            return
        }
        sendInput(version) {
            val width = display.width
            val height = display.height
            shell.injectStroke(
                display.displayId,
                IntArray(points.size) { scaleTouchToDisplay(points[it].first, width).toInt() },
                IntArray(points.size) { scaleTouchToDisplay(points[it].second, height).toInt() },
                LongArray(points.size) { durationMs * it / (points.size - 1) },
            )
        }
    }

    override suspend fun back(version: Long) {
        sendInput(version) {
            cancelActiveTouch()
            shell.injectKey(display.displayId, KeyEvent.KEYCODE_BACK)
        }
    }

    private suspend fun sendInput(version: Long, send: suspend () -> Boolean): Boolean = withContext(Dispatchers.IO) {
        val session = manualControl.currentSession ?: return@withContext false
        manualControl.userInput(session) {
            if (controlVersion != version) return@userInput false
            try {
                if (targetReady() && !session.isCancelled) send()
                else {
                    cancelActiveTouch()
                    false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                cancelActiveTouch()
                false
            }
        } == true
    }
}

/**
 * Phone侧运行时:浮层Sound", "Mute规则", "目标 App 监视", "Browser页触摸Pause", "以及若干Phone侧Small助手。
 * 原 TaskRun 里的对应函数整体搬到这里;需要读/写的 TaskRun 瞬时字段经 lambda 注入。
 */
internal class PhoneRuntime(
    private val service: TaskService,
    private val conversationId: String,
    private val scope: CoroutineScope,
    private val state: TaskRunState,
    private val publish: (TaskState) -> Unit,
    private val phone: () -> PhoneSide?,
    private val takeover: () -> Takeover?,
    private val gate: () -> TaskGate?,
    private val handoverRef: () -> Takeover?,
    private val sideScope: () -> CoroutineScope?,
    private val sandbox: () -> AndroidSandbox,
    private val setMuteFailedFor: (String?) -> Unit,
    private val workspaceKey: () -> WorkspaceKey = { WorkspaceKey.Conversation(conversationId) },
) {
    /** 浮层Up的Sound开关:此刻有声的([pipSoundOn])按一次静Up,真静着的按一次Restore(重复TapRetry真实动作);NonePhone侧or目标 App 时不动。 */
    fun togglePipSound() {
        scope.launch(Dispatchers.IO) {
            val soundOn = pipSoundOn()
            val targetPkg = phone()?.screen?.target?.value?.packageName
            val handed = takeover()?.handedOverPackage
            Log.i(TAG, "togglePipSound soundOn=$soundOn target=$targetPkg handed=$handed unmuted=${phone()?.audio?.userUnmuted?.value}")
            if (soundOn) mutePipSound(takeover()) {
                val p = phone() ?: return@mutePipSound
                val target = p.screen.target.value ?: return@mutePipSound
                if (!p.audio.muteAgain(target.packageName, copyUser(target.userId))) {
                    VexiaZovexLog.w(TAG, "could not mute again ${target.packageName} from pip")
                }
            } else restorePipSound(takeover()) {
                val p = phone() ?: return@restorePipSound
                val target = p.screen.target.value ?: return@restorePipSound
                if (!p.audio.unmute(target.packageName, copyUser(target.userId))) {
                    VexiaZovexLog.w(TAG, "could not restore sound of ${target.packageName} from pip")
                }
            }
        }
    }

    /**
     * Small窗Current目标此刻有声:接管Medium看交出去的Package,否则看Virtual display目标;键的取法与 unmute/muteAgain 一致。
     * 只有真静着的([AppMuter.silenced]:静Up了", "核对Down来没在出声)才算没声;UserRestore过的", "没静成的", "静了还在出声的都算有声。
     */
    fun pipSoundOn(): Boolean {
        val p = phone() ?: return false
        val target = p.screen.target.value
        val pkg = takeover()?.handedOverPackage ?: target?.packageName ?: return false
        val user = target?.takeIf { it.packageName == pkg }?.let { copyUser(it.userId) }
        return AppAudioKey.of(pkg, user) !in p.audio.silenced.value
    }

    internal suspend fun shareWorkspaceAudio(path: String): ShareableFile? = withContext(Dispatchers.IO) {
        val trimmed = path.trim()
        val prefix = SandboxPaths.WORKSPACE + "/"
        if (!trimmed.startsWith(prefix)) return@withContext null
        val rel = trimmed.removePrefix(prefix)
        if (rel.isEmpty() || rel.split('/').any { it.isEmpty() || it == "." || it == ".." }) return@withContext null
        val dirs = SandboxDirs(service)
        val bytes = dirs.tree.shared {
            dirs.gate.openRead(dirs.workspace(workspaceKey()), rel).use { g ->
                if (g.size > 20L * 1024 * 1024) null else g.read(0, g.size.toInt())
            }
        } ?: return@withContext null
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(trimmed.substringAfterLast('.', " ").lowercase())
            ?.takeIf { it.startsWith("audio/") } ?: "audio/wav"
        AudioShareExporter(service).save(bytes, mime, trimmed.substringAfterLast('/'))
    }

    /**
     * 这次任务的Mute规则(见 [AppMuter]):Vexia Zovex 自己不静;None桌面入口的系统Package不静(系统界面", "Choose框一类);
     * User在主屏Up看得见的不静;没静成的Remember,Task progressUpNotes可能出声。
     */
    fun appMuter(shell: IVexiaZovexShell, audio: AudioMute): AppMuter {
        val pm = service.packageManager
        val own = service.packageName
        fun system(pkg: String) = runCatching {
            pm.getApplicationInfo(pkg, 0).flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        }.getOrElse { runCatching { shell.isSystemPackage(pkg) }.getOrDefault(false) }
        return AppMuter(
            audio,
            mutable = { pkg -> pkg != own && (runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull() != null || !system(pkg)) },
            onMainScreen = { pkg, user -> runCatching { shell.visibleOnMainScreen(pkg, user ?: AppCopyReader.myUser) }.getOrDefault(true) },
            failed = { pkg ->
                setMuteFailedFor(pkg)
                publish(state._state.value)
            },
            audible = { displayId, keys -> runCatching { shell.audibleApps(displayId, keys.toTypedArray())?.toSet() }.getOrNull() },
        )
    }

    /** 任务所属的User → Mute按哪一份:本来那份(or读不到)为 null,另一份User里的为那个User编号。 */
    fun copyUser(userId: Int): Int? = userId.takeIf { it >= 0 && it != AppCopyReader.myUser }

    /**
     * 系统在User主屏Up问Open哪一个(见 [AndroidScreen.userPick]):停在这里,胶囊Up请User在屏幕Up选一Down,选OKAutomatic接着做;
     * 选出来的 App 要User亲手处理的,留在主屏,请UserDone点Resume。不在等时直接Back。
     */
    suspend fun awaitUserPick(screen: AndroidScreen, gate: TaskGate, setWaiting: (TaskState?) -> Unit) {
        val pick = screen.userPick.value ?: return
        setWaiting(TaskState.Held(TaskGate.userStep(TaskGate.pickCopy(pick.app))))
        val r = screen.awaitUserPick() as? AndroidScreen.PickResult.NeedsUser ?: return
        gate.pauseForUser(TaskGate.finishCopy(r.app), setWaiting)
        screen.afterUserStep(r)
    }

    /**
     * 目标 App Use了就Mute(启动前多半已静Up,这里补Up没静成的),并盯着它有None被User挪到主屏。
     */
    fun watchTarget(p: PhoneSide, states: DeviceStateWatcher) {
        val side = sideScope() ?: return
        side.launch(Dispatchers.IO) {
            p.screen.foregroundApps().collect { t ->
                if (handoverRef()?.handedOver == true) return@collect
                // User在主屏Up点Notifications", "图标Open的 App 落到了 Vexia Zovex 屏Up(焦点在这块屏时系统往这儿开):挪回User主屏,任务不被顶掉
                if (p.screen.openedByUser(t) && p.screen.sendToMain(t)) {
                    Log.i(TAG, "user-opened ${t.packageName} moved off Vexia Zovex's display")
                    return@collect
                }
                p.audio.opened(t.packageName, copyUser(t.userId))
                delay(FOREGROUND_GAP_MS)
            }
        }
        // 已静的 App 跑到User主屏Up看得见(自己Open", "挪过去", "点Notifications):窗口一变就把Sound还回去,不管任务Working还是停着
        side.launch(Dispatchers.IO) {
            p.a11y.windowChanges().conflate().collect {
                p.audio.releaseShownOnMain()
                delay(MAIN_CHECK_GAP_MS)
            }
        }
        side.launch(Dispatchers.IO) {
            val stage = takeover()?.stage ?: MutableStateFlow(Takeover.Stage.None)
            combine(p.screen.target, p.audio.silenced, stage) { _, _, _ -> }.collect {
                state._pipSoundOn.value = pipSoundOn()
            }
        }
        // 静Up的是不是真没声:系统Report还在出声的照实Notes", "走第二条路,Small窗跟着Change(见 AppMuter.check)
        side.launch(Dispatchers.IO) {
            while (true) {
                delay(PLAYBACK_CHECK_MS)
                if (handoverRef()?.handedOver == true) continue
                p.audio.check(p.display.current?.displayId ?: -1)
            }
        }
        side.launch(Dispatchers.IO) {
            p.screen.target.filterNotNull().collectLatest { t ->
                state._appShown.value = true
                if (handoverRef()?.handedOver != true) p.audio.opened(t.packageName, copyUser(t.userId))
                val displayId = p.display.current?.displayId
                if (t.taskId >= 0 && displayId != null) {
                    states.taskMovedAway(displayId, t.taskId).collect {
                        if (handoverRef()?.handedOver == true) return@collect
                        gate()?.onTaskMovedAway()
                        publish(state._state.value)
                    }
                }
            }
        }
    }

    /**
     * User在Browser页Up亲手摸了借给这个任务的页面:正Working时马UpShowPause,Next match会Change动屏幕的Tools之前Stop,
     * User点「Resume」再接着做(见 [TaskGate.onUserOnPage])。等UserAnswer", "接管Medium等别的Status不动。主线程。
     */
    fun userOnPage() {
        if (state._state.value !is TaskState.Running) return
        val g = gate() ?: return
        g.onUserOnPage()
        publish(state._state.value)
    }

    /** 主屏Up该Package最Up面那个窗口的Title;窗口按从Up到Down排列。 */
    fun mainWindowTitle(a11y: ScreenAccessibility, packageName: String): String? = runCatching {
        a11y.windowsOn(Display.DEFAULT_DISPLAY).firstNotNullOfOrNull { w ->
            w.title?.toString()?.takeIf { it.isNotBlank() && w.root?.packageName?.toString() == packageName }
        }
    }.getOrNull()

    /** Sandbox这一步的Speak明写到任务卡片Up(Current这一步的 note)。 */
    fun sandboxNote(text: String) {
        val s = state._state.value as? TaskState.Running ?: return
        publish(s.copy(note = text))
    }

    fun sandboxOnline() = (sandbox().status() as? SandboxStatus.Ready)?.network == true

    /**
     * 等另一个任务放开 [app] 的这段Time:对外的进展写「等另一个任务用完 [app]」,仍是 Running,不是Pause", "也不Needs you;
     * 等完(放开了", "等不到", "被停掉)把等之前那一句放回去。等之前不Working(比如已经Stop来Needs you)就不Change。
     */
    suspend fun <T> waitingForApp(app: String, wait: suspend () -> T): T {
        val before = state._state.value as? TaskState.Running ?: return wait()
        val waiting = before.copy(progress = RunProgress.WaitingForApp(app))
        publish(waiting)
        try {
            return wait()
        } finally {
            if (state._state.value == waiting) publish(before)
        }
    }

    @Suppress("DEPRECATION")
    fun mainScreenMetrics(): DisplayMetrics = DisplayMetrics().also {
        service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it)
    }

    private companion object {
        const val TAG = "VexiaZovexTask"
        /** Vexia Zovex 屏Up的前台 App 两次重读之间至少隔这么久。 */
        const val FOREGROUND_GAP_MS = 300L
        /** 窗口变化后查一次主屏Up有None已静的 App,两次之间至少隔这么久。 */
        const val MAIN_CHECK_GAP_MS = 500L
        /** 核对静Up的 App 是否真没声的Interval;连着两次在出声才算数。 */
        const val PLAYBACK_CHECK_MS = 3_000L
    }
}

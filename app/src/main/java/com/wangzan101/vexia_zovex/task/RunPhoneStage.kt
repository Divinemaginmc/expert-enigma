package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.core.device.DeviceAccess
import com.wangzan101.vexia_zovex.core.cap.phone.AppPacePlan
import com.wangzan101.vexia_zovex.core.device.shell.AccessibilityRepair
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestart
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.DeadObjectException
import android.os.IBinder
import android.util.DisplayMetrics
import android.os.RemoteException
import android.util.Log
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen
import com.wangzan101.vexia_zovex.cap.phone.a11y.AppCopyReader
import com.wangzan101.vexia_zovex.cap.phone.a11y.CalendarBulkWriter
import com.wangzan101.vexia_zovex.cap.phone.a11y.LazyPhoneScreen
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.cap.phone.a11y.PhoneUnavailable
import com.wangzan101.vexia_zovex.cap.phone.a11y.launchableApps
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.agent.GateReason
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.device.access.AppAccessDenied
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.safety.gate.TargetAppRestoreFailed
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.cap.phone.display.AgentDisplay
import com.wangzan101.vexia_zovex.cap.phone.display.LazyAgentDisplay
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.settings.Prerequisites
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.wangzan101.vexia_zovex.core.cap.web.WEB
import com.wangzan101.vexia_zovex.task.TaskRun.Companion.SHELL_WAIT_MS
import com.wangzan101.vexia_zovex.task.TaskRun.Companion.DISPLAY_RETRY_MS
import com.wangzan101.vexia_zovex.task.TaskRun.Companion.WAITING_DISPLAY
import com.wangzan101.vexia_zovex.task.TaskRun.Companion.A11Y_WAIT_MS
import com.wangzan101.vexia_zovex.task.TaskRun.Companion.NO_PHONE_HELPER
import com.wangzan101.vexia_zovex.task.TaskRun.Companion.NO_PHONE_HELPER_USB
import com.wangzan101.vexia_zovex.task.TaskRun.Companion.NO_PHONE_HELPER_SHIZUKU
import com.wangzan101.vexia_zovex.task.TaskRun.Companion.TAG

// 运行装配:接Phone", "准备PhonePort", "锁屏关卡
internal suspend fun TaskRun.assemblePhone(a: RunAssembly): RunPhone {
    var watcher by a::watcher
    var afterTask by a::afterTask
    var accessGuard by a::accessGuard
    val appAccess = (service.application as VexiaZovexApp).appAccess
    val metrics = phoneRuntime.mainScreenMetrics()
    // 在 App 里Actions的节奏(Settings › Phone control › Operating pace,未覆盖的 App Follow global;评测", "真机验收按钩子覆盖,
    // 钩子设了档位时按Apply覆盖不参与——评测要的是Confirm)
    val hooked = env.evalHooks.operatingPace
    val pace = AppPacePlan(hooked ?: FeatureFlags.get(service).operatingPace(), if (hooked == null) FeatureFlags.get(service).appPaceOverrides() else emptyMap())
    // 助手是否连着;没接UpPhone之前当作连着(Web", "Sandbox的步骤不看它)
    val shellUp = MutableStateFlow(true)
    val states = DeviceStateWatcher(service) { id -> phone?.shell?.topTaskId(id) ?: -1 }.also { watcher = it }

    val phoneScreen = LazyPhoneScreen(metrics.widthPixels, metrics.heightPixels,
        listApps = { withContext(Dispatchers.IO) { launchableApps(service.packageManager, service.packageName) } },
        // 另一份User里的 App 要问Built-in helper:助手已经连着才问,不为它去接
        appCopies = {
            phoneServices.hub.shell.value?.let { s ->
                withContext(Dispatchers.IO) { runCatching { AppCopyReader.read(s, launchableApps(service.packageManager, service.packageName)) }.getOrNull() }
            }.orEmpty()
        },
        // Audio", "Images", "Video的ShareFiles总会交给 AndroidScreen(见 connectPhone),这里直接报能Share,不为查Capabilities去接Phone
        canShareAudio = true,
        canShareImage = true,
        canShareVideo = true,
        calendarBulkWriter = { events ->
            withContext(Dispatchers.IO) { CalendarBulkWriter.insert(service, events) }
        },
        // 音量", "媒体键交给系统AudioServer:整机Worked,None先Open app
        deviceKey = com.wangzan101.vexia_zovex.cap.phone.DeviceKeys(service)::press,
    ) { connectPhone(a, appAccess, metrics, pace, shellUp, states) }
    val accessedPhone = com.wangzan101.vexia_zovex.core.screen.uistate.AppAccessScreenPort(
        phoneScreen, appAccess,
        packages = { phone?.screen?.accessPackages().orEmpty() },
        protectedUi = { appAccess.sensitiveUi }, ownPackage = service.packageName,
        windowToken = { ScreenAccessibility.windowGeneration() },
    ).also { accessGuard = it }
    afterTask = phoneScreen.afterTask
    return RunPhone(appAccess, metrics, pace, shellUp, states, phoneScreen, accessedPhone)
}

/**
 * 第一次接Phone前取一个Phone座位(座位一直留到任务收尾,由 [TaskCenter] 收尾时放)。
 * 没座位时停在「等「Conversations」用完Phone」,点了跳到占着第一个座位的那个Conversations;取到后放回等之前那一句。
 * 等的话可能在取到之后才Send来(先来先等,和放座位抢),所以只在Status仍是自己发的那句时才放回。
 */
private suspend fun TaskRun.takePhoneSeat() {
    val before = runState._state.value
    var waiting: TaskState? = null
    service.center.seats.take(key) { holders ->
        val holderConv = holders.firstOrNull()?.let { service.center.byKey(it) }?.conversationId
        val title = holderConv?.let { ConversationStore.shared(service).title(it) }
        val held = TaskState.Held(GateReason.waitingSeat(seatWaitCopy(title), holderConv))
        waiting = held
        publish(held)
    }
    // 被Cancel", "Pause打断时不放回:收尾orPause自己会发Status
    if (waiting != null && runState._state.value == waiting) publish(before)
}

/** 接UpPhone:连Built-in helper", "等None障碍", "备OK(到第一次 launch_app 才建的)Virtual display;缺一样就报 phone_unavailable。 */
internal suspend fun TaskRun.connectPhone(a: RunAssembly, appAccess: com.wangzan101.vexia_zovex.settings.AppAccessStore, metrics: DisplayMetrics, pace: AppPacePlan, shellUp: MutableStateFlow<Boolean>, states: DeviceStateWatcher): AndroidScreen {
    var connection by a::connection
    var mute by a::mute
    var shellDeath by a::shellDeath
    var shellBinder by a::shellBinder
    var dispatcher by a::dispatcher
    val resources = a.resources
    val side = a.side
    // Versions要求只属于Phone control;旧系统仍可Chat", "UseWeb和Sandbox,也不应被Steer去PairingNot supported的助手。
    if (Build.VERSION.SDK_INT < Prerequisites.MIN_SDK) throw PhoneUnavailable(TaskService.TOO_OLD)
    takePhoneSeat()
    val conn = connection ?: phoneServices.sharedShell.acquire().also { connection = it }
    val shell = withTimeoutOrNull(SHELL_WAIT_MS) { conn.shell.filterNotNull().first() }
        ?: run {
            phoneServices.setupPrompt.request(conversationId, runState.runId.value)
            // 只用 USB 命令起过的助手停了:照实Speak要再运行命令,不让人去找Wireless debugging
            throw PhoneUnavailable(
                when (phoneServices.shellControl.restart) {
                    HelperRestart.UsbCommand, HelperRestart.LocalPort -> NO_PHONE_HELPER_USB
                    HelperRestart.Shizuku -> NO_PHONE_HELPER_SHIZUKU
                    HelperRestart.Wireless, HelperRestart.None -> NO_PHONE_HELPER
                },
            )
        }
    // Server卡在「开着却没运行」", "正在Automatic重启时多等一会儿,修OK了接着做,Discard了照常报错
    val a11y = AccessibilityRepair.awaitService(ScreenAccessibility.instance, phoneServices.recovery.accessibilityRepair.phase, A11Y_WAIT_MS)
        ?: throw PhoneUnavailable(StatusCopy.accessibilityUnavailable(phoneServices.recovery.accessibility.value.enabled))
    recovery.beginRun(shell, key)
    // 只有用过Phone的任务才跟着 shell 的死活:shell 没了,Virtual display和Up面的 App 一起没了
    shellDeath = IBinder.DeathRecipient {
        shellDied = true
        val running = loop
        if (running != null) running.cancel() else job?.cancel()
    }.also { shell.asBinder().linkToDeath(it, 0) }
    shellBinder = shell.asBinder()
    side.launch { conn.shell.map { it != null }.collect { shellUp.value = it } }
    val agentDisplay = LazyAgentDisplay(metrics.widthPixels, metrics.heightPixels, sizeOf = { it.width to it.height }) {
        suspend fun create() = resources.acquire(Dispatchers.IO, AgentDisplay::release) { AgentDisplay(shell, metrics.widthPixels, metrics.heightPixels, metrics.densityDpi, service.getSystemService(DisplayManager::class.java)) }
        try {
            create()
        } catch (e: Exception) {
            if (e is CancellationException || e !is IllegalStateException && e !is RemoteException) throw e
            if (!service.otherRunHasDisplay(this@connectPhone)) throw e
            // 外壳建不出第二块屏:本任务排在后面,等别的任务的屏都放掉再建
            publish(TaskState.Held(GateReason.queued(WAITING_DISPLAY)))
            while (service.otherRunHasDisplay(this@connectPhone)) delay(DISPLAY_RETRY_MS)
            create()
        }.also { d ->
            activePhoneDisplay = d
            runState._displayId.value = d.displayId
            runState._pipInput.value = PipInputImpl(
                shell,
                d,
                manualControl,
                ::beginScreenControl,
                ::continueAfterPipControl,
                ::releaseScreenControl,
                { pipTargetReady(d.displayId) },
            )
            side.launch {
                combine(d.frames, runState._appShown.flow) { frame, shown -> frame to shown }.collect { (frame, shown) ->
                    if (dispatcher?.surface != WEB) {
                        val allowed = frame.takeIf { a.previewAllowed() }
                        if (dispatcher?.surface != WEB) {
                            runState._frames.value = allowed
                            runState._phoneFrames.value = allowed.takeIf { shown }
                        }
                    }
                }
            }
            side.launch {
                appAccess.state.collect {
                    if (dispatcher?.surface != WEB && !a.previewAllowed()) {
                        runState._frames.value = null
                        runState._phoneFrames.value = null
                    }
                }
            }
        }
    }
    val audio = recovery.audioMute(shell, key).also { mute = it }
    val muter = phoneRuntime.appMuter(shell, audio)
    // 占用登记里的Name:另一份User里的那份单独占,和本来那份互不挡;占着的任务还在不In use它,问Built-in helper
    fun claimKey(pkg: String, user: Int?) = if (user == null) pkg else "$pkg@$user"
    fun stillUsed(pkg: String, user: Int?): () -> Boolean = {
        runCatching { if (user == null) shell.displayOfPackage(pkg) else shell.displayOfPackageInUser(pkg, user) }.getOrDefault(-1) >= 0
    }
    val screen = AndroidScreen(
        a11y, shell, agentDisplay, { recovery.markClipHeld(it) },
        clipLock = service.clipLock, checkOtherTasks = true,
        reserve = { pkg -> service.reservePackage(pkg, key, stillUsed(pkg, null)) },
        reserveCopy = { pkg, user -> service.reservePackage(claimKey(pkg, user), key, stillUsed(pkg, user)) },
        appFree = { pkg, user -> service.packageFree(claimKey(pkg, user), key, stillUsed(pkg, user)) },
        // Model要了等:等的时候界面写「等另一个任务用完某 App」(仍是Working,不算Needs you),等完放回原来那句
        awaitApp = { pkg, user, timeoutMs, free ->
            phoneRuntime.waitingForApp(ConfirmationNotifier.appLabel(service, pkg)) { service.awaitPackage(claimKey(pkg, user), key, timeoutMs, free) }
        },
        clipSaved = { original, ours -> recovery.saveClip(original, ours) },
        handedOver = { handoverRef?.handedOver == true },
        // Type一段一段出来;限制浏览Fast慢的 App(Settings里Human-like/覆盖)打得更慢
        typing = { pkg -> pace.of(pkg).typing() },
        // 启动前就静Up,开头几秒也没声;启动被拒就还原
        onBeforeOpen = muter::beforeOpen,
        notOpened = muter::notOpened,
        appAccess = appAccess,
        shareAudioFile = { path -> phoneRuntime.shareWorkspaceAudio(path) },
        shareImageFile = { path -> shareWorkspaceImage(path) },
        shareVideoFile = { path -> shareWorkspaceVideo(path) },
    )
    val side0 = PhoneSide(shell, a11y, screen, agentDisplay, muter)
    phone = side0
    phoneRuntime.watchTarget(side0, states)
    return screen
}

    // 挪回Virtual display后等窗口出现,Agent 接Down来Reading the screen才读得到
    internal suspend fun TaskRun.moveTask(taskId: Int, to: Int): Boolean {
        val p = phone ?: return false
        val moved = withContext(Dispatchers.IO) { runCatching { p.shell.moveTask(taskId, to) }.getOrDefault(false) }
        if (moved && to == p.display.current?.displayId) p.screen.awaitContent()
        return moved
    }
    // 挪回去的 App 原本就在Virtual displayUp,屏一定已经建OK;None屏就None可挪回的
    internal suspend fun TaskRun.moveBackToAgent(taskId: Int): Boolean {
        val id = phone?.display?.current?.displayId ?: return false
        return moveTask(taskId, id)
    }

internal suspend fun TaskRun.moveBackTarget(ph: RunPhone, fromMainOnly: Boolean = false): Boolean {
    val p = phone ?: return false
    val displayId = p.display.current?.displayId ?: return false
    val target = p.screen.target.value ?: return true
    return try {
        withContext(Dispatchers.IO) {
            restoreTargetApp(p.screen._target, p.shell, displayId, fromMainOnly, ::moveBackToAgent) { app ->
                try {
                    if (app.userId >= 0) ph.accessedPhone.openAppCopy(app.packageName, app.userId, cold = false)
                    else ph.accessedPhone.openApp(app.packageName, cold = false)
                } catch (e: AppAccessDenied) {
                    ActionResult.Failed(e.code)
                }
            }
        }
    } catch (_: DeadObjectException) {
        false
    } catch (_: RemoteException) {
        throw TargetAppRestoreFailed(target.packageName, "Couldn't check the current task for ${target.packageName}.")
    }
}

/**
 * 解锁Error给User看的一句,都指向「Phone control › Wake and unlock」。这条分流的Automatic解锁Paused([paused]:InputCredentials后没解开,
 * 存着「可能输错」的占位)时补UpRestore办法——开关和Credentials看着都Works,只有重NewSaveCredentials才Restore。按存储的占位判断", "不看Status码:
 * 落Down占位的是第一次Error(unlock_failed / input_failed 等),attempt_blocked 只是之后每次被挡。
 */
internal fun unlockFailureLine(paused: Boolean): String =
    tr(R.string.device_local_unlock_failed) + if (paused) " " + tr(R.string.device_local_unlock_paused) else " "

internal suspend fun TaskRun.assembleGate(ph: RunPhone): TaskGate {
    val shellUp = ph.shellUp
    val states = ph.states
    val app = service.application as VexiaZovexApp
    // 「Wake and unlock」一个开关管所有Source(判定每次重查);渠道任务另要渠道认得是绑定的本人。
    val unlockAuthorized = taskUnlockAuthorization(provenance.origin, channelPeer,
        unlockEnabled = { app.deviceAccess.settings.enabled }, channelUnlock = app.channels::unlockCheck)
    // 本机任务(界面/Scheduled)走本机那个占位;RemoteSource走Remote占位,一次Error互不连累
    fun useLocalUnlock() = (provenance.origin == RunOrigin.Ui || provenance.origin == RunOrigin.Trigger) &&
        app.deviceAccess.settings.enabled
    var unlockWasLocal = false
    val taskGate = TaskGate(states.locked, shellUp,
        refreshLocked = states::refresh,
        // 没人在等它点「Resume」的运行,这条Pause最多等到Up限(见 TaskGate.resumeTimeoutFor)
        resumeTimeoutMs = TaskGate.resumeTimeoutFor(provenance.attendance),
        unattendedUnlock = unlockAuthorized?.let { authorized ->
            {
                // 回锁走None障碍的全局动作", "守卫走Notifications;两样都不在就立不住「锁回去」的义务,不去解锁。
                // 熄屏一夜后Accessibility service可能正断开重连or在Automatic修复:和接Phone时同一个有界Wait,等不到照旧不解锁
                if (AccessibilityRepair.awaitService(ScreenAccessibility.instance,
                        phoneServices.recovery.accessibilityRepair.phase, A11Y_WAIT_MS) == null) {
                    states.refresh()
                    "accessibility_unavailable"
                } else if (!service.startUnlockGuard()) {
                    states.refresh()
                    "notification_unavailable"
                } else {
                    unlockWasLocal = useLocalUnlock()
                    val result = try {
                        if (unlockWasLocal) app.deviceAccess.access.unlockLocal(authorized)
                        else app.deviceAccess.access.unlock(authorized)
                    } catch (e: CancellationException) {
                        // Cancel后系统仍可能Done已注入的Input:Use常驻警告,提醒User检查锁屏
                        service.notifyRelockFailed()
                        throw e
                    } catch (e: Exception) {
                        service.notifyRelockFailed()
                        throw e
                    }
                    // 真的解开了才挂Up回锁义务;本来就没锁(UserIn use)的,摘掉刚挂的守卫
                    if (result.performedUnlock) service.noteTaskUnlock() else service.clearUnlockGuardIfSafe()
                    states.refresh()
                    Log.i(TAG, "${provenance.origin} unlock finished: ${result.status}")
                    result.status
                }
            }
        },
        // 本地Grant(本机存着的Grant)的任务解锁Error后不杀:转为等User手动解锁
        recoverUnlockFailure = { unlockAuthorized != null },
        onRecoveryFailure = { status -> service.notifyUnlockRecoveryNeeded(conversationId, status) },
        unlockFailureMessage = { status ->
            // 界面任务只有本机分流;Scheduled task按这次实际走的分流;渠道和Computer任务走Remote分流
            val local = provenance.origin == RunOrigin.Ui || unlockWasLocal
            val config = app.deviceAccess.settings.config.value
            when {
                // Press key被系统Refuse:不是开关orCredentials的事,按厂商点名Developer options里的那个开关(占位已撤掉,NonePause)
                status == DeviceAccess.KEYS_REFUSED -> unlockKeysRefusedMessage()
                else -> unlockFailureLine(paused = if (local) config.localBlocked else config.blocked)
            }
        },
        // 开了「Work on the virtual display while locked」:锁屏不挡任何Source,只在HideVirtual displayUp读写", "不物理解锁
        allowVirtualDisplayWhileLocked = {
            app.deviceAccess.settings.config.value.virtualDisplayWhileLocked
        },
    ) {
        moveBackTarget(ph)
    }
    gate = taskGate
    return taskGate
}

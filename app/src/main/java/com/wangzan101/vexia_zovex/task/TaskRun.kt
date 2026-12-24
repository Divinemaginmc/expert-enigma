package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.graphics.Bitmap
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.browser.UserBrowser
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.phone.display.AgentDisplay
import com.wangzan101.vexia_zovex.cap.phone.display.PhoneViewport
import com.wangzan101.vexia_zovex.cap.phone.display.PipInput
import com.wangzan101.vexia_zovex.cap.phone.display.phoneViewport
import com.wangzan101.vexia_zovex.cap.sandbox.AndroidSandbox
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxState
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceKey
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.core.action.ConfirmChoice
import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.JudgedOutcome
import com.wangzan101.vexia_zovex.core.agent.LearnGate
import com.wangzan101.vexia_zovex.core.agent.NoticeTurn
import com.wangzan101.vexia_zovex.core.agent.OutcomeJudge
import com.wangzan101.vexia_zovex.core.agent.RunOutcome
import com.wangzan101.vexia_zovex.core.agent.StopSummary
import com.wangzan101.vexia_zovex.core.agent.TaskStages
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.core.run.ChildAgentRunner
import com.wangzan101.vexia_zovex.core.model.ModelSession
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.run.ResourceScope
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.ManualControl
import com.wangzan101.vexia_zovex.core.run.RunInbox
import com.wangzan101.vexia_zovex.core.run.RunProvenance
import com.wangzan101.vexia_zovex.core.model.usage.PriceBook
import com.wangzan101.vexia_zovex.core.model.usage.RunUsageTally
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.memory.MemoryRuntime
import com.wangzan101.vexia_zovex.record.RunHandle
import com.wangzan101.vexia_zovex.knowledge.FileRouteStore
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.imageModel
import com.wangzan101.vexia_zovex.settings.ttsModel
import com.wangzan101.vexia_zovex.settings.videoModel
import com.wangzan101.vexia_zovex.takeover.Takeover
import com.wangzan101.vexia_zovex.voice.model.settingsProtocol
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 浮层Turn sound back on的路由:只有真正把 App 交到User手Up的接管才处理;接管对象从任务开跑起就一直存在,
 * 不能仅凭非空提前Back。Wait接管", "Web接管orNone接管目标时都落到普通PhoneAudio路径。
 */
internal fun restorePipSound(takeover: Takeover?, restorePhone: () -> Unit) {
    if (takeover?.unmute() != true) restorePhone()
}

/** 浮层再静Up的路由,条件与 [restorePipSound] 相同。 */
internal fun mutePipSound(takeover: Takeover?, mutePhone: () -> Unit) {
    if (takeover?.muteBack() != true) mutePhone()
}

/** Resolve file-transcription exposure when phone tools are assembled; a stale voice selection only removes this tool. */
internal fun taskTranscribePort(
    run: com.wangzan101.vexia_zovex.core.run.RunProvenance,
    stt: com.wangzan101.vexia_zovex.voice.model.SttSelectionController,
    legacyPort: () -> com.wangzan101.vexia_zovex.core.cap.transcribe.TranscribePort?,
    migratedPort: () -> com.wangzan101.vexia_zovex.core.cap.transcribe.TranscribePort,
): com.wangzan101.vexia_zovex.core.cap.transcribe.TranscribePort? {
    if (!OriginCapabilities.of(run).media) return null
    if (!stt.migrated) return legacyPort()
    return try {
        if (stt.batchModel() == null) null else migratedPort()
    } catch (_: com.wangzan101.vexia_zovex.voice.model.VoiceModelError) {
        null
    }
}

private val priceBook by lazy { PriceBook(ProviderStore.modelHttp) }

/**
 * 一个任务的AllStatus:Virtual display", "循环", "关卡", "接管", "Mute", "监视。[TaskService] 只管Server生命周期", "意图分发与Notifications。
 * 本任务自己的流只在它是「ShowMedium」的任务([service.taskState.shownRun])时同步写到Server对外的流;
 * 别的任务", "or被New任务UseDown去的旧任务的写入只落在自己这份,不会盖掉ShowMedium的那个。
 * [scope] 是Server的作用域:旁路协程挂在它Down面,不随任务协程一起Cancel,由 [execute] 收尾时Cancel。
 * [slot] 决定它的Notifications编号与按钮请求码。
 */
class TaskRun(
    val conversationId: String,
    val goal: String,
    internal val service: TaskService,
    private val scope: CoroutineScope,
    val slot: Int = 0,
) : ScreenControl {
    override val manualControl = ManualControl { (pipInput.value as? PipInputImpl)?.cancelActiveTouch() }
    internal data class ManualTarget(val port: com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort, val identity: String, val width: Int, val height: Int, val inputWidth: Int, val inputHeight: Int)
    private var manualTarget: ManualTarget? = null
    internal var manualTargetNow: (suspend () -> ManualTarget?)? = null

    /** 只给Current运行的实际画面接管，已有主屏接管orNone画面时不开放Input。 */
    override suspend fun beginScreenControl(): Boolean = beginScreenControl(ManualControl.Session())

    internal suspend fun beginScreenControl(session: ManualControl.Session): Boolean {
        if (stopPressed || job?.isActive != true || !manualControl.begin(session = session)) return false
        return try {
            val ready = manualControl.userInput(session) {
                val target = manualTargetNow?.invoke() ?: return@userInput false
                manualTarget = target
                true
            } == true
            if (ready) loop?.state?.value?.let(::publish) else endScreenControl(session)
            ready
        } catch (e: CancellationException) {
            withContext(NonCancellable) { endScreenControl(session) }
            throw e
        } catch (_: Exception) {
            endScreenControl(session)
            false
        }
    }

    private suspend fun endScreenControl(session: ManualControl.Session? = null): Boolean {
        var released = false
        manualControl.end(session) {
            manualTarget = null
            released = manualControl.state.value == ManualControl.State.Manual
            true
        }
        loop?.state?.value?.let(::publish)
        return released
    }

    override suspend fun continueAfterScreenControl() {
        val waitingTakeover = takeover?.stage?.value == Takeover.Stage.Waiting
        endScreenControl()
        if (waitingTakeover) takeover?.handBack()
    }

    /** 明确Tap「Resume」后由Task doneHand back，CollapseSmall窗不会Cancel它。 */
    internal fun continueAfterPipControl(): Deferred<Unit> {
        val session = manualControl.currentSession
        val waiting = takeover?.takeIf { it.stage.value == Takeover.Stage.Waiting }
        val waitKey = waiting?.waitKey
        return scope.async {
            if (session != null && endScreenControl(session)) waiting?.handBack(waitKey)
        }
    }

    /** Small窗退出只Hand back它取得的控制权，任务仍可WaitUser确认接管结果。 */
    internal fun releaseScreenControl(session: ManualControl.Session) {
        scope.launch { endScreenControl(session) }
    }

    internal suspend fun pipTargetReady(displayId: Int): Boolean {
        val target = manualTarget ?: return false
        val current = manualTargetNow?.invoke() ?: return false
        // Preview清晰度可以变化，触点仍按同一块屏的逻辑尺寸映射。
        return current.identity == "phone:$displayId" && current.identity == target.identity &&
            current.inputWidth == target.inputWidth && current.inputHeight == target.inputHeight
    }

    private suspend fun manualInput(width: Int, height: Int, act: suspend (ManualTarget) -> com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult): Boolean {
        val version = manualControl.version
        return manualControl.userInput {
            if (manualControl.version != version) return@userInput false
            val current = manualTargetNow?.invoke() ?: return@userInput false
            val target = manualTarget ?: return@userInput false
            if (target.identity != current.identity || width != current.width || height != current.height ||
                target.width != width || target.height != height || target.inputWidth != current.inputWidth || target.inputHeight != current.inputHeight) return@userInput false
            try { target.port.checkAppAccess(); act(target) is com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult.Ok }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { false }
        } ?: false
    }

    @Volatile internal var activePhoneDisplay: AgentDisplay? = null
    private var appliedViewport: Pair<Int, PhoneViewport>? = null

    override suspend fun resizeScreen(width: Int, height: Int): Boolean {
        if (width < 64 || height < 64 || job?.isActive != true) return false
        // Web的Mobile/桌面版视口由Browser自己管理；这里调整BackgroundPhone屏。
        if (runState._webOpen.value) return false
        val display = activePhoneDisplay ?: return false
        val viewport = phoneViewport(width, height, service.resources.displayMetrics.densityDpi)
        if (appliedViewport == (display.displayId to viewport)) return true
        return manualControl.reconfigure {
            withContext(NonCancellable) {
                if (runState._webOpen.value || job?.isActive != true || activePhoneDisplay !== display || takeover?.handedOver == true) return@withContext false
                if (!display.resize(viewport.width, viewport.height, viewport.dpi)) return@withContext false
                appliedViewport = display.displayId to viewport
                manualTarget = manualTarget?.takeIf { it.identity == "phone:${display.displayId}" }?.copy(
                    width = display.previewWidth, height = display.previewHeight, inputWidth = display.width, inputHeight = display.height)
                // New Surface 的首帧之前不接受旧画面Input；任务仍在同一个 displayId Up。
                withTimeoutOrNull(2_000) { display.frames.filterNotNull().first() }
                true
            }
        }
    }

    override suspend fun touchScreen(width: Int, height: Int, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long, swipe: Boolean): Boolean {
        if (width <= 0 || height <= 0 || x1 !in 0 until width || x2 !in 0 until width || y1 !in 0 until height || y2 !in 0 until height) return false
        return manualInput(width, height) { target ->
            val start = controlPoint(x1, y1, width, height, target.inputWidth, target.inputHeight)
            val end = controlPoint(x2, y2, width, height, target.inputWidth, target.inputHeight)
            if (swipe) target.port.swipe(start.first, start.second, end.first, end.second, durationMs.coerceIn(50, 2_000))
            else target.port.tapXY(start.first, start.second)
        }
    }

    override suspend fun screenBack(width: Int, height: Int) = manualInput(width, height) { it.port.back() }
    override suspend fun screenText(width: Int, height: Int, text: String) = manualInput(width, height) { it.port.typeText(null, null, text) }
    internal val chipStages = TaskStages {
        try { service.refreshNotifications(this) } catch (e: RuntimeException) {
            // The action already ran. A notification failure must never turn it into a failed tool call.
            VexiaZovexLog.w(TAG, "could not refresh stage notification", e)
        }
    }
    internal var provenance = RunProvenance()
    /**
     * 创建(入队)时这个Conversations的持久代次,和运行账本里存的是同一份;收尾写回带Up它,
     * Conversations在收尾前被删了(代次已加一)的那一轮就写不回来。
     */
    @Volatile internal var conversationEpoch: Long = 0L
    internal var triggerWindowKey: String? = null
    internal var triggerActionGoal: String? = null
    /** 条件检查运行时User写的条件原文;Conversations和NotificationsShow它,不ShowGenerate的检查目标 [goal]。 */
    internal var triggerCondition: String? = null
    internal var preauthorizedCallNumber: String? = null
    /** Mini appsData source的 Run:只许写这个Mini apps(见 [com.wangzan101.vexia_zovex.core.run.RunSpec.miniappScope]);别的为 null。 */
    internal var miniappScope: String? = null
    /** 为哪条Data source跑(见 [com.wangzan101.vexia_zovex.core.run.RunSpec.miniappFeed]);别的为 null。 */
    internal var miniappFeed: String? = null
    /**
     * Mini appsData source的 Run 给人看的那句(Data source的Name,见 [com.wangzan101.vexia_zovex.core.miniapp.Feeds.runTitle]);
     * [goal] 是给None人在场的 Run 的,带着固定的英文收尾和Mini apps id。别的为 null。
     */
    internal var feedTitle: String? = null
    /**
     * 给人看的User那句:条件检查Show条件原文,Data source的 Run Show它的Name,别的Show [goal](Mini apps页面填进来的Value前后那对看不见的Mark去掉,见 [PageValues])。
     * Conversations", "Notifications", "胶囊卡片", "Browser页内卡片", "屏幕列表", "RemoteView都Show这一句,不Show [goal]。
     */
    internal val shownGoal: String get() = triggerCondition ?: feedTitle ?: PageValues.plain(goal)
    internal var triggerThreadId: String? = null
    internal var mcpExternalId: String? = null
    /** 前台派活时附的补充Speak明;进任务Context时是 Vexia Zovex 的Speak明,不是User原话。None为 null。 */
    internal var brief: String? = null
    internal var channelPeer: ChannelPeer? = null
    /** 这个任务向机主提问时发到的渠道Conversations(渠道任务就是它的Conversations;Scheduled task是机主绑定的私聊);在PhoneUp问为 null。 */
    @Volatile internal var askThread: String? = null
    /**
     * 群里不是主人的人 @Vexia Zovex", "主人又没让别人用Phone的一轮(见 ChannelRuntime.allowsPhoneTasks):只Chat。
     * 不装Phone", "Browser", "Sandbox这些Capabilities,不给碰主人Data的Tools(RunSpec.guest),Notes词里不放主人的Memory", "资料卡", "
     * 个人Skills和知识笔记,也不从这一轮学东西", "记任务摘要。开跑时定Down,Medium途不变。
     */
    @Volatile internal var guest = false
    internal var channelMessageId: String? = null
    /** 主循环已经给出结局的Time；与结果实际Send之间的耗时用于定位渠道回传延迟。 */
    @Volatile internal var resultReadyAtMs = 0L
        private set
    internal val conditionCheck get() = triggerActionGoal != null
    @Volatile internal var children: ChildAgentRunner? = null
    /** 这次任务连Up的外部 MCP server;Until时Turn off会话。 */
    @Volatile internal var mcpConnections: com.wangzan101.vexia_zovex.settings.McpConnections? = null

    /**
     * 这次任务接Up的All外部 MCP 端点,交给 toolDispatcher 的就这一份。别的Source(以后的Extensions等)也提供这类端点时在这里拼Up,
     * 不给 toolDispatcher 另加参数;各Source连Up的都要归任务的 ResourceScope,收尾时一起关。
     */
    internal fun mcpEndpoints(): List<com.wangzan101.vexia_zovex.core.cap.mcp.McpConnection> = buildList {
        mcpConnections?.let { addAll(it.connections) }
    }
    /** 本次任务Use的SandboxWorkspace(同ProjectConversations共用 `p:<projectId>`,其余沿用Conversation workspaces)。 */
    internal val workspaceKey: WorkspaceKey by lazy { WorkspaceResolver.resolveFor(service, conversationId) }

    /** 自己的一份;ShowMedium时同步写到Server对外的那份。[show] 时整份抄过去。 */
    /** App 给的Model source", "评测钩子", "屏幕画面的开关。 */
    internal val env = TaskEnvironment.of(service)
    /** 这段Conversations对外的会话号:这次运行建的Model(主", "轻量", "View image,及Check", "意图判断", "Stop交代等旁路)都用它。 */
    internal val session = ModelSession.of(conversationId)
    /** execute 开局构造一次；主/轻量/视觉", "备援与ErrorNotes都Read only这份。 */
    @Volatile internal var modelSnapshot: TaskModelSnapshot? = null
        private set
    /** App 给的PhoneServer(共用的 shell Connection", "「Set up」Notes)", "Memory", "经验路线", "异常退出后的Restore。 */
    internal val phoneServices = PhoneServices.of(service)
    internal val memoryRuntime = MemoryRuntime.of(service)
    internal val routeStore = FileRouteStore.shared(service)
    internal val recovery = TaskRecovery.of(service)

    /** 本任务的界面可见Status(14 个 Mirrored Status流 + 发布锁 + Until标志)。 */
    internal val runState = TaskRunState(service, conversationId, env) { service.taskState.shownRun === this }

    /** Mute等RestoreRecords按它分开,几个任务各记各的。 */
    override val key: String = UUID.randomUUID().toString()
    internal val inbox = RunInbox()
    /** 插话的收发", "去向与撤回。 */
    private val steerCoordinator = SteerCoordinator(
        service, conversationId, runState, inbox,
        loop = { loop }, stopPressed = { stopPressed }, mcpExternalId = { mcpExternalId },
    )
    /** 生命周期控制与User交互(Cancel", "接管", "问答", "确认", "收尾)。 */
    private val runControl = TaskRunControl(
        service, conversationId, scope, runState, inbox,
        loop = { loop }, gate = { gate }, takeover = { takeover },
        children = { children }, job = { job },
        cancelRequested = { cancelRequested }, setCancelRequested = { cancelRequested = it },
        shownRef = { service.taskState.shownRun === this },
        publish = ::publish,
        key = key,
        setStopPressed = { stopPressed = it },
    )
    /** 收尾后的交代与学习。 */
    private val runTeardown = RunTeardown(
        service, conversationId, goal, runState,
        kit = { kit }, env = env, memoryRuntime = memoryRuntime, snapshot = { modelSnapshot },
        routeStore = routeStore,
        noticeTainted = { noticeTainted }, provenance = { provenance },
    )
    /** Phone侧运行时(浮层Sound", "Mute", "目标监视", "Browser页触摸Pause)。 */
    internal val phoneRuntime = PhoneRuntime(
        service, conversationId, scope, runState,
        publish = ::publish,
        phone = { phone }, takeover = { takeover }, gate = { gate },
        handoverRef = { handoverRef }, sideScope = { sideScope }, sandbox = { sandbox },
        setMuteFailedFor = { muteFailedFor = it },
        workspaceKey = { workspaceKey },
    )

    val state: StateFlow<TaskState> get() = runState.state
    val runId: StateFlow<String?> get() = runState.runId
    /** 本任务Export的Files;Until时随这一轮存进Conversations。 */
    val sharedFiles: StateFlow<List<SharedFile>> get() = runState.sharedFiles
    /** 本任务Generate并留在Workspace里的Audio;Until时随这一轮存进Conversations。 */
    val audios: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedAudio>> get() = runState.audios
    /** 本任务Generate并留在Workspace里的图;Until时随这一轮存进Conversations。 */
    val photos: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto>> get() = runState.photos
    val videos: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedVideo>> get() = runState.videos
    val miniapps: StateFlow<List<com.wangzan101.vexia_zovex.core.miniapp.MiniAppMark>> get() = runState.miniapps
    val takeoverStage: StateFlow<Takeover.Stage> get() = runState.takeoverStage
    val frames: StateFlow<Bitmap?> get() = runState.frames
    /** Personal Assistant的缩略图只收本任务获准展示的Phone画面。 */
    val phoneFrames: StateFlow<Bitmap?> get() = runState.phoneFrames
    /** 本任务到此刻的活动(实际做过的事);Floating capsule的卡片按任务取,不只看ShowMedium的那个。 */
    val activities: StateFlow<List<RunEvent.Activity>> get() = runState.activities
    /** 本任务的Virtual display编号;屏到用到System command", "事件Toolsor第一次Open app 时才建,之前和释放之后为 -1。 */
    val displayId: StateFlow<Int> get() = runState.displayId
    /** 本任务Small窗的直接Actions口;屏建OK才有,释放后回到 null。 */
    val pipInput: StateFlow<PipInput?> get() = runState.pipInput
    /** 本任务Small窗目标的Sound是否被UserRestore过;界面据此把按钮Show成「Turn sound back on」or「Mute」。 */
    val pipSoundOn: StateFlow<Boolean> get() = runState.pipSoundOn
    /** 此刻In useBuilt-in browser(Tools的界面是Web);没用", "任务Until后为 false。 */
    val webOpen: StateFlow<Boolean> get() = runState.webOpen
    /** 本任务Running插的话和它们的去向;Floating capsule的Conversations卡片按任务取。 */
    val steers: StateFlow<List<SteerNote>> get() = runState.steers

    /** 让界面Show这个任务:成为ShowMedium的任务,并把自己的各项抄到Server对外的流。 */
    fun show() = synchronized(service.taskState.shownLock) {
        service.taskState.shownRun = this
        runState.copyOut()
    }

    /** 跑 [execute] 的协程,由Server启动后填Up。 */
    @Volatile var job: Job? = null
        internal set(v) {
            field = v
            if (cancelRequested) v?.cancel()
        }
    @Volatile private var cancelRequested = false
    /** User点了Stop:还没交给Model的插话一起作废,不当成Down一件事。 */
    @Volatile internal var stopPressed = false
    @Volatile internal var loop: AgentLoop? = null
    val activeAsk: Delivery.Ask? get() = runControl.activeAsk
    @Volatile internal var gate: TaskGate? = null
    @Volatile var takeover: Takeover? = null
        internal set
    @Volatile var muteFailedFor: String? = null
        private set
    @Volatile private var awake: KeepAwake? = null
    /**
     * 收尾时还有任务排着:先替接班的拿一份屏幕锁再放开自己的,Server收尾时交给放出来的那个,它开跑拿Up自己那份后放开;
     * 没人接班", "or没跑起来就Until了,由Server放开。否则这里一放开,屏幕若已过了系统的熄屏Time就当场熄掉,
     * 接班的拿锁点不亮屏幕,一开跑就停在等解锁。重复放开不会多算(见 [SharedWakeLock])。
     */
    @Volatile internal var wakeHandoff: WakeLockPort? = null
    /** shell 进程没了,Virtual display和Up面的 App 一起没了;任务没法接着做。 */
    @Volatile var shellDied = false
        internal set
    /** AddedUp的Phone侧;浮层Turn sound back on据此找到Current目标 App,收尾时Clear。 */
    @Volatile internal var phone: PhoneSide? = null

    fun cancel() {
        runControl.cancel()
        if (manualControl.state.value != com.wangzan101.vexia_zovex.core.run.ManualControl.State.Automatic) {
            scope.launch { manualControl.close() }
        }
    }

    fun resume() {
        if (manualControl.state.value == com.wangzan101.vexia_zovex.core.run.ManualControl.State.Manual) {
            scope.launch { continueAfterScreenControl() }
            return
        }
        runControl.resume()
    }
    private fun takeoverAction(action: suspend (Takeover) -> Boolean) {
        val current = takeover ?: return
        scope.launch {
            manualControl.end {
                action(current).also { if (it) manualTarget = null }
            }
        }
    }

    fun takeOver(waitKey: Int?) = takeoverAction { it.handOver(waitKey) }
    fun handBack(waitKey: Int?) = takeoverAction { it.handBack(waitKey) }
    fun finishedMyself(waitKey: Int?) = takeoverAction { it.finishedMyself(waitKey) }
    fun skip(waitKey: Int?) = takeoverAction { it.skip(waitKey) }
    fun putAside(waitKey: Int?) = takeoverAction { it.putAside(waitKey) }

    /** 浮层Up的Sound开关:Restore过Sound的再按一次静回去,没Restore的按一次Restore(重复TapRetry真实动作);NonePhone侧or目标 App 时不动。 */
    fun togglePipSound() = phoneRuntime.togglePipSound()

    /** Answer提问;已经不在等(超时后才答", "已答过)时调 [tooLate] 告诉User这条Answer没用Up。 */
    fun answer(text: String, tooLate: () -> Unit) = runControl.answer(text, tooLate)

    /** 渠道已经核对过提问编号；仍由同一个收件箱Answer，避免绕过运行生命周期。 */
    suspend fun answerFromChannel(text: String, askId: String): Boolean = runControl.answerFromChannel(text, askId)
    suspend fun confirmFromChannel(choice: ConfirmChoice, askId: String): Boolean = runControl.confirmFromChannel(choice, askId)

    /** NewInstructions取代尚未Answer的普通提问；旧任务按Cancel收尾，Queue的NewInstructions随后执行。 */
    fun cancelAsk(askId: String): Boolean = runControl.cancelAsk(askId)

    /** 同一Conversations在任务Running的New原话，交给Down一次Model步；准备阶段也会先排在 Inbox。 */
    fun steer(text: String, messageId: String = UUID.randomUUID().toString()) = steerCoordinator.steer(text, messageId)

    /** Remote追加只归Current任务;与Status发布互斥,收件箱再原子核对是否已经Until/Cancel。 */
    fun steerRemote(text: String): String? = steerCoordinator.steerRemote(text)

    /** 撤回PhoneUp插的", "Model还没取走的那句;已取走", "已收尾or是Computer追加的(收件箱Refuse)Back false,去向不变。 */
    fun withdrawSteer(messageId: String): Boolean = steerCoordinator.withdrawSteer(messageId)

    /** Phone插话可转Down一任务;Remote插话只能用于Current任务,未消费的一律作废,不Change变Source和Permissions。 */
    fun handoffUnconsumed(cancelled: Boolean = stopPressed) = steerCoordinator.handoffUnconsumed(cancelled)

    /** 这次任务真的用过的Capabilities组(Phone", "Web", "Sandbox);记进这一轮,Down一轮开局预先Expand。 */
    @Volatile var usedGroups: List<String> = emptyList()
        private set

    fun joinedSteers(): List<String> = steerCoordinator.joinedSteers()

    /** 和 [joinedSteers] 一一对应:每句插话打断的那段Reply,没打断的是空串。 */
    fun joinedInterrupted(): List<String> = steerCoordinator.joinedInterrupted()

    /** 和 [joinedSteers] 一一对应:每句插话交给Model之前已经Speak完的那段Reply,None的是空串。 */
    fun joinedFinished(): List<String> = steerCoordinator.joinedFinished()

    /** 运行事件里界面要跟的两样:实际做过的事,和插话已交给Model。 */
    internal val liveEvents = object : RunSink {
        override fun event(e: RunEvent) {
            when {
                e is RunEvent.Activity -> synchronized(service.taskState.shownLock) {
                    val n = synchronized(runState.activityLog) { runState.activityLog += e; runState.activityLog.size }
                    runState._activities.value = runState.logView(n)
                }
                e is RunEvent.State && e.name == RunEvent.State.REPLY_INTERRUPTED -> steerCoordinator.onInterrupted(e.detail)
                e is RunEvent.State && e.name == RunEvent.State.REPLY_FINISHED_BEFORE_STEER -> steerCoordinator.onFinished(e.detail)
                e is RunEvent.State && e.name == RunEvent.State.STEER_RECEIVED -> steerCoordinator.onSteerReceived(e.detail)
            }
        }
    }

    /** Notifications和卡片的按钮都带着它所属的申报 [key];点在已经Use掉的旧Notifications", "旧卡片Up不算数。 */
    fun confirm(choice: ConfirmChoice, key: Int?) = runControl.confirm(choice, key)

    /**
     * 任务的终态:[execute] 收尾之后才写,不经 [publish]。不论Show的是不是自己,都先把本次的运行编号记到
     * 自己Conversations名Down([TaskService.endedRunIds]),界面收到UntilStatus时按Conversations取;ShowMedium时也写 [TaskService.endedRunId]。
     */
    fun end(end: TaskState) = runControl.end(end)

    /** 超出并行Up限在Queue;放出来开跑时 [dequeue]。 */
    fun queue(position: Int) = runControl.queue(position)
    fun dequeue() = runControl.dequeue()

    /** 本任务的Sandbox:一个任务一份(Export额度按任务算),Workspace是本Conversations的。 */
    internal val sandbox by lazy { AndroidSandbox(service, SandboxState.get(service), onShared = ::addShared, keeper = { g, n -> com.wangzan101.vexia_zovex.chat.KeptFiles.keep(service, conversationId, g, n) }) }

    internal val audioSettings by lazy { com.wangzan101.vexia_zovex.settings.VoiceSettings.get(service) }

    /** 未迁移的任务保持原有的一次性Port决定;只有迁移后的DirectoryChoose需要动态Refresh。 */
    private val legacyTranscribePort by lazy {
        val voiceModels = com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(service)
        val choice = com.wangzan101.vexia_zovex.voice.SpeechSettings.get(service).choice.value as? com.wangzan101.vexia_zovex.voice.SpeechChoice.Provider
            ?: return@lazy null
        ProviderStore.get(service).provider(choice.providerId) ?: return@lazy null
        com.wangzan101.vexia_zovex.media.AndroidTranscribePort(service, conversationId, choice, voiceModels.stt) { workspaceKey }
    }

    /** 迁移后的转写Port:Directory与执行都按Current批量 STT 决定,Configuring失效只让转写ToolsUnavailable。 */
    internal val transcribePort: com.wangzan101.vexia_zovex.core.cap.transcribe.TranscribePort?
        get() {
            if (!OriginCapabilities.of(provenance).media) return null
            val voiceModels = com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(service)
            return taskTranscribePort(
                provenance,
                voiceModels.stt,
                legacyPort = { legacyTranscribePort },
                migratedPort = {
                    com.wangzan101.vexia_zovex.media.AndroidTranscribePort(service, conversationId, null, voiceModels.stt) { workspaceKey }
                },
            )
        }

    /**
     * 本任务的AudioPort:UserConfiguring并Open了Voice model", "且这是机主自己的任务(PhoneUp", "私聊渠道", "Scheduled)时才建。
     * 群聊", "Computer", "子任务None它,AudioTools也就不会发给Model。
     */
    internal val imageSettings by lazy { com.wangzan101.vexia_zovex.settings.ImageModelSettings.get(service) }

    /** 本任务的ImagesPort:User选了ImagesServer和Model", "且这是机主自己的任务时才建。 */
    internal val imagePort by lazy {
        val state = imageSettings.state.value
        val choice = state.choice
        if (!state.active || choice == null || !OriginCapabilities.of(provenance).media) null
        else imageSettings.capabilities()?.let { caps ->
            com.wangzan101.vexia_zovex.settings.ProviderStore.get(service).imageModel(choice, caps, imageSettings)?.let { model ->
                com.wangzan101.vexia_zovex.media.AndroidImagePort(service, conversationId, model, caps, onGenerated = runState::addPhoto, onSaved = runState::addSaved)
            }
        }
    }

    /** 把Workspace里的一张图Copy成别的 App 可读的 content URI(Share用);越界", "不是Images", "太Large时为 null。 */
    internal suspend fun shareWorkspaceImage(path: String): com.wangzan101.vexia_zovex.media.ShareableFile? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val trimmed = path.trim()
        val prefix = com.wangzan101.vexia_zovex.core.workspace.SandboxPaths.WORKSPACE + "/"
        if (!trimmed.startsWith(prefix)) return@withContext null
        val rel = trimmed.removePrefix(prefix)
        if (rel.isEmpty() || rel.split('/').any { it.isEmpty() || it == "." || it == ".." }) return@withContext null
        val dirs = com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs(service)
        val bytes = dirs.tree.shared {
            dirs.gate.openRead(dirs.workspace(com.wangzan101.vexia_zovex.chat.WorkspaceResolver.resolveFor(service, conversationId)), rel).use { g ->
                if (g.size > 20L * 1024 * 1024) null else g.read(0, g.size.toInt())
            }
        } ?: return@withContext null
        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val mime = opts.outMimeType?.takeIf { it.startsWith("image/") } ?: return@withContext null
        com.wangzan101.vexia_zovex.media.ShareFileExporter(service).save(bytes, mime, trimmed.substringAfterLast('/'))
    }

    /**
     * 把Workspace里的一段VideoCopy成别的 App 可读的 content URI(Share用),和Images走同一个 [com.wangzan101.vexia_zovex.media.ShareFileExporter];
     * 边读边写,不整段读进内存。越界", "不是Video", "太Large时为 null。
     */
    internal suspend fun shareWorkspaceVideo(path: String): com.wangzan101.vexia_zovex.media.ShareableFile? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val trimmed = path.trim()
        val prefix = com.wangzan101.vexia_zovex.core.workspace.SandboxPaths.WORKSPACE + "/"
        if (!trimmed.startsWith(prefix)) return@withContext null
        val rel = trimmed.removePrefix(prefix)
        if (rel.isEmpty() || rel.split('/').any { it.isEmpty() || it == "." || it == ".." }) return@withContext null
        val mime = android.webkit.MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(trimmed.substringAfterLast('.', " ").lowercase())
            ?.takeIf { it.startsWith("video/") } ?: return@withContext null
        val dirs = com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs(service)
        dirs.tree.shared {
            dirs.gate.openRead(dirs.workspace(com.wangzan101.vexia_zovex.chat.WorkspaceResolver.resolveFor(service, conversationId)), rel).use { g ->
                if (g.size > com.wangzan101.vexia_zovex.media.AndroidVideoPort.MAX_BYTES) null
                else com.wangzan101.vexia_zovex.media.ShareFileExporter(service).save(g.input(), mime, trimmed.substringAfterLast('/'))
            }
        }
    }

    /** 本任务的VideoPort:机主自己的任务才给。 */
    internal val videoPort by lazy {
        if (!OriginCapabilities.of(provenance).media) null
        else com.wangzan101.vexia_zovex.media.AndroidVideoPort(service, conversationId)
    }

    internal val videoSettings by lazy { com.wangzan101.vexia_zovex.settings.VideoSettings.get(service) }

    /**
     * 本任务的VideoGeneratePort:User选了VideoServer和Model", "选的ServerNow仍能Generate video", "且这是机主自己的任务时才建。
     * 哪家", "什么协议由 [com.wangzan101.vexia_zovex.settings.videoModel] By provider的声明决定;Choose对不Up时不建,Tools也就不出现。
     */
    internal val videoGenerationPort by lazy {
        val state = videoSettings.state.value
        if (!state.active || !OriginCapabilities.of(provenance).media) null
        else com.wangzan101.vexia_zovex.settings.ProviderStore.get(service).videoModel(state.choice, videoSettings)?.let { model ->
            com.wangzan101.vexia_zovex.media.AndroidVideoGenerationPort(
                service, conversationId, model,
                com.wangzan101.vexia_zovex.settings.ProviderStore.modelHttp,
                onProgress = { stage -> statusNote(tr(videoStageText(stage))) },
                onGenerated = ::addVideo,
            )
        }
    }

    internal val audioPort by lazy {
        val state = audioSettings.state.value
        if (!state.enabled || !OriginCapabilities.of(provenance).media) null
        else {
            val voiceModels = com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(service)
            if (voiceModels.tts.migrated) migratedAudioPort(voiceModels, state) else legacyAudioPort(state)
        }
    }

    private fun legacyAudioPort(state: com.wangzan101.vexia_zovex.settings.VoiceSettingsState): com.wangzan101.vexia_zovex.media.AndroidAudioPort? {
        val choice = state.choice ?: return null
        return audioSettings.capabilities()?.let { caps ->
            com.wangzan101.vexia_zovex.settings.ProviderStore.get(service).ttsModel(choice, caps)?.let { model ->
                buildAudioPort(model, caps, choice.voice, choice.speed)
            }
        }
    }

    private fun migratedAudioPort(
        voiceModels: com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment,
        state: com.wangzan101.vexia_zovex.settings.VoiceSettingsState,
    ): com.wangzan101.vexia_zovex.media.AndroidAudioPort? {
        val ref = voiceModels.tts.current() ?: return null
        return try {
            val protocol = voiceModels.tts.requireModel(ref).model.tts?.protocol
                ?.let { it.settingsProtocol() } ?: return null
            val caps = audioSettings.capabilities(protocol)
            val model = voiceModels.tts.createSpeaker(service, ref, caps)
            buildAudioPort(model, caps, state.voice, state.speed)
        } catch (_: com.wangzan101.vexia_zovex.voice.model.VoiceModelError) {
            null
        }
    }

    private fun buildAudioPort(
        model: com.wangzan101.vexia_zovex.core.model.TtsModel,
        caps: com.wangzan101.vexia_zovex.core.model.TtsCapabilities,
        defaultVoice: String,
        defaultSpeed: Float,
    ): com.wangzan101.vexia_zovex.media.AndroidAudioPort =
        com.wangzan101.vexia_zovex.media.AndroidAudioPort(
            service, conversationId, model, caps, onSaved = ::addSavedAudio,
            onGenerated = ::addAudio, defaultVoice = defaultVoice.ifBlank { null }, defaultSpeed = defaultSpeed,
            onSpeak = { response -> (service.application as com.wangzan101.vexia_zovex.VexiaZovexApp).voicePlayer.play(response.bytes, response.mime) },
            resolveWorkspace = { workspaceKey },
        )

    /** SandboxExport了一个Files(share_file or `vexia_zovex share`)。 */
    fun addShared(f: SharedFile) = runState.addShared(f)

    /** AudioCapabilitiesGenerate了一段Audio(写进Workspace时由Port回调)。 */
    fun addAudio(a: com.wangzan101.vexia_zovex.core.agent.GeneratedAudio) = runState.addAudio(a)

    /** AudioCapabilities把一段Audio存进了音乐库:当作这一轮Export的Files,Chat里出现卡片。 */
    fun addSavedAudio(s: com.wangzan101.vexia_zovex.core.model.SavedAudio) = runState.addSavedAudio(s)

    fun addVideo(v: com.wangzan101.vexia_zovex.core.agent.GeneratedVideo) = runState.addVideo(v)
    fun addMiniApp(m: com.wangzan101.vexia_zovex.core.miniapp.MiniAppMark) = runState.addMiniApp(m)

    fun addSaved(s: com.wangzan101.vexia_zovex.core.cap.image.SavedImage) = runState.addSaved(s)

    fun clearTakeoverStage() = runState.clearTakeoverStage()

    /** 此刻要Show的Status;已收尾时为空,不再RedrawNotifications。 */
    fun shownState(): TaskState? = runState.shownState()

    /** 因ModelError", "Main model在它那家还没TestPass时,Notes去那家「Test again」(见 [RetestHint])。TestUse了Main model时不看Settings里的Configuring。 */
    private fun withRetestHint(end: TaskState): TaskState {
        if (end !is TaskState.Failed || env.modelFactory !== TaskEnvironment.defaultModelFactory) return end
        return RetestHint.apply(end, modelSnapshot?.retestProvider) { tr(R.string.fail_model_untested, it) }
    }

    /** execute 收尾;拆成独立函数以缩Small execute 的 suspend Status机(超Large suspend 函数会被 ART 校验器Refuse)。 */
    private suspend fun cleanup(c: RunAssembly) {
        withContext(NonCancellable) { manualControl.close() }
        manualTarget = null
        manualTargetNow = null
        activePhoneDisplay = null
        if (resultReadyAtMs == 0L) resultReadyAtMs = SystemClock.elapsedRealtime()
        handoffUnconsumed()
        c.side.cancel()
        c.approval?.let { (service.application as VexiaZovexApp).approvalControl.end(it) }
        runState._frames.value = null
        runState._phoneFrames.value = null
        runState._webOpen.value = false
        synchronized(runState.publishLock) { runState.ended = true }
        if (awake != null && service.hasQueuedRuns()) wakeHandoff = service.wakeLock.lease().also { it.acquire() }
        awake?.close()
        awake = null
        c.shellDeath?.let { d -> runCatching { c.shellBinder?.unlinkToDeath(d, 0) } }
        loop = null
        children = null
        // 早点关:后面收尾要等屏和Web;resources 关时还会再关一次(只关一次,不重复)
        mcpConnections?.close()
        mcpConnections = null
        c.mcpEvents?.close()
        c.liveFeed?.close()
        gate = null
        takeover = null
        handoverRef = null
        sideScope = null
        // 借来的页面还回Browser页(在关掉Web这一套之前)
        withContext(Dispatchers.Main + NonCancellable) { runCatching { UserBrowser.existing()?.loans?.end(key) } }
        withContext(Dispatchers.IO + NonCancellable) {
            // 前面哪步抛错,屏和WebShow也照放(按建的反序)
            try {
                // 先定 Vexia Zovex 屏Up App 的去留(留Down的挪到主屏后面", "正在出声的关掉)并释放屏,再还原Mute:留Down的不会突然出声
                val apps = phone?.takeIf { !shellDied }?.let { p ->
                    p.display.current?.let { d -> AppsAfterTaskEnd.finish(p.shell, d.displayId, c.afterTask) }
                }
                c.record?.let { r ->
                    apps?.let { r.event(RunEvent.State(System.currentTimeMillis(), "apps_after_task", it.detail)) }
                    val cost = c.tally.cost?.let { usage ->
                        val tables = usage.tariffsWithUsage().associateWith { id ->
                            withTimeoutOrNull(2_000L) { priceBook.table(id) }.also {
                                if (it == null && BuildConfig.DEBUG) Log.d(TAG, "$id 价目表暂Unavailable")
                            }
                        }
                        usage.estimate(tables)
                    }
                    r.event(c.tally.event(System.currentTimeMillis(), cost))
                    r.close()
                    if (BuildConfig.DEBUG) c.runRecords?.mirrorToExternal(r.runId)
                }
                // Restore抛错也要撤掉「在跑」的登记,否则这份Records永远不归Restore处理
                try { c.mute?.restoreAll() } finally { recovery.endRun(key) }
                // None别的任务在跑了就还原系统动画(本进程能直接写,助手断了也还原得了)
                if (c.connection != null) runCatching { recovery.releaseAnimations(phone?.shell?.takeIf { !shellDied }) }
                c.watcher?.close()
            } finally {
                c.resources.close()
            }
        }
        phone = null
        // 屏释放后", "对外报Until前清掉:界面看到任务Until时已经None屏了
        runState._displayId.value = -1
        // 屏放了座位一起放(onEnded 里还会再放一次,重复放None害):不然两个用Phone的任务同时收尾,
        // 各自回锁时都看见Other party还占着座位而都等,Phone就一直不回锁
        service.center.seats.release(key)
        runState._pipInput.value = null
        runState._pipSoundOn.value = false
        runState._appShown.value = false
        if (c.connection != null) phoneServices.sharedShell.release()
        // 这次运行解锁过Phone才挂着回锁义务;还有别的任务在跑就等,都Until了在这里锁回去(None义务时立即Back)
        withContext(Dispatchers.Main + NonCancellable) { service.finishTaskRelock(this@TaskRun) }
    }

    suspend fun execute(priorTurns: List<Turn>): TaskState {
        noticeTainted = NoticeTurn.tainted(priorTurns)
        guest = channelPeer?.let { peer ->
            peer.group != null && (service.application as VexiaZovexApp).channels.runtimeFor(peer.channelId)?.allowsPhoneTasks(peer) != true
        } ?: false
        phone = null
        val a = RunAssembly(
            traces = (service.application as VexiaZovexApp).detailedTraces,
            // 任务期间的旁路协程(助手ConnectionStatus", "Mute与挪走监视", "Status发布),任务Until一并Cancel
            side = CoroutineScope(
                scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) +
                    CoroutineExceptionHandler { _, e -> VexiaZovexLog.w(TAG, "task side job failed", e) },
            ),
        )
        sideScope = a.side
        try {
            // 开跑就按此刻的Status(Preparing)拿Up唤醒锁,而且是 execute 的第一件事:
            // 读ConversationsSettings", "开Model", "读知识", "选路线", "判断意图这些第一步之前的准备和Reasoning期间屏幕也不熄。
            // 准备工作一律放在这之后,别再挪到锁前面
            awake = KeepAwake(service.wakeLock.lease(), a.side).also { it.onState(runState._state.value) }
            // 前一个任务替这个拿着的那份,自己的拿Up了就放开
            wakeHandoff?.release()
            wakeHandoff = null
            // 每次启动（UI", "Scheduled", "渠道都一样）重读所属Conversations（前台派出的子Conversations跟着前台Conversations）；此后整次运行只用这一份不可变路由。
            val (choice, effort) = withContext(Dispatchers.IO) {
                runCatching {
                    val conversations = ConversationStore.shared(service)
                    conversations.runMainChoice(conversationId) to conversations.runReasoningEffort(conversationId)
                }.getOrDefault(null to null)
            }
            val snapshot = env.modelSnapshot(service, session, choice, effort).also { modelSnapshot = it }
            val m = assembleModels(snapshot) ?: return TaskState.Failed(tr(R.string.fail_no_main_model), FailKind.Environment)
            val ph = assemblePhone(a)
            val taskGate = assembleGate(ph)
            val rec = assembleRecord(a)
            val mem = assembleMemory(m, ph)
            // 系统里None WebView 时NoneWebTools
            val web = assembleWeb(a, ph)
            if (conditionCheck && web == null) return TaskState.Failed(tr(R.string.fail_no_web), FailKind.Environment)
            lendPage(a, m, ph, web)
            val pr = assemblePrompt(a, priorTurns)
            val t = assembleTools(a, m, ph, mem, rec, pr, web)
            val agent = assembleAgent(a, m, ph, taskGate, mem, rec, pr, web, t, priorTurns)
            assembleTakeover(a, agent, ph, t)
            val end = withContext(a.tally) { agent.run(pr.runSpec, inbox) }
            resultReadyAtMs = SystemClock.elapsedRealtime()
            return end.also { manualControl.awaitAutomatic(); usedGroups = agent.usedGroups.toList() }.let(::localizeTaskFailure).let(::withRetestHint)
        } finally {
            cleanup(a)
        }
    }

    @Volatile internal var handoverRef: Takeover? = null
    @Volatile private var sideScope: CoroutineScope? = null

    /** 任务收尾后判结局", "学东西要用的;[execute] 里填Up。 */
    @Volatile internal var kit: LearnKit? = null

    /** Stop时正在写的那段字(Model请求已流出的可见Text);收尾前取,收尾后Status就Use成终态了。 */
    fun draftText(): String? = runState.draftText()

    /** Stop后有None可交代的:做过至少一件事,orStop时已经写出了字。 */
    fun hasStopMaterial(draft: String?): Boolean = runState.hasStopMaterial(draft)

    /** 真正Error后的断点交代:只按Records拼,不再请Model,也不把短Error原因Change写成OK。 */
    suspend fun checkpointSummary(): String? = runTeardown.checkpointSummary()

    /**
     * UserStop之后:按这次已经做了的事写几行交代(见 [StopSummary]),Read onlyRun records,不再Actions任何东西。
     * Light model优先,没配Use main model;没Model", "Error", "超时就按Records直接拼。没什么可交代的为 null。
     */
    suspend fun stopSummary(draft: String?): String? = runTeardown.stopSummary(draft)

    /**
     * 结果交给User之后Calls(不拖慢", "不Change交出的Answer):Answer按User的要求判结局([OutcomeJudge],Light model优先),
     * 记进Run records和这一轮Conversations;只有办成的([LearnGate])才记路线", "给回放的路线记OK。
     * Discard", "Error", "Cancel的不判(结局已经清楚),Back null;判不成是 [RunOutcome.Unknown]。
     */
    suspend fun settleOutcome(end: TaskState, conversations: ConversationStore): JudgedOutcome? = runTeardown.settleOutcome(end, conversations)

    /**
     * 结果NotificationsSend之后Calls:Remember用到的个人Skills的结果", "提取Memory", "起草Skills,Notes挂到这一轮的结果卡片Up并存进Conversations。
     * 在进程级的作用域里跑,Server退出也不Interrupt。
     */
    /** 开工时这段Conversations里有NoneNotifications提醒(见 [NoticeTurn]);[execute] 一From按存着的All轮次定。 */
    @Volatile internal var noticeTainted = false

    suspend fun learnAfter(end: TaskState, outcome: RunOutcome?, conversations: ConversationStore) = runTeardown.learnAfter(end, outcome, conversations)

    private fun videoStageText(stage: com.wangzan101.vexia_zovex.core.model.VideoJobStage): Int = when (stage) {
        com.wangzan101.vexia_zovex.core.model.VideoJobStage.Submitted -> R.string.task_video_submitted
        com.wangzan101.vexia_zovex.core.model.VideoJobStage.Queued -> R.string.task_video_queued
        com.wangzan101.vexia_zovex.core.model.VideoJobStage.Running -> R.string.task_video_running
    }

    /** Background一步的Speak明写到任务卡片Up(Current这一步的 note);不Working(Paused/Until)时不动。 */
    private fun statusNote(text: String) {
        val s = state.value as? TaskState.Running ?: return
        publish(s.copy(note = text))
    }

    internal fun publish(state: TaskState) {
        // 被挪走后到 gate 拦Down之前,循环可能还在Reasoning:对外先ShowPause
        // 循环自己报的终态不往外发:终态只由 [end] 在记OK运行编号之后写,否则界面先收到Until", "拿不到编号
        if (!TaskService.loopMayPublish(state)) return
        val shown = when {
            state is TaskState.Running && manualControl.state.value in setOf(com.wangzan101.vexia_zovex.core.run.ManualControl.State.Requesting, com.wangzan101.vexia_zovex.core.run.ManualControl.State.Manual) ->
                TaskState.Held(TaskGate.paused(tr(R.string.gate_user_on_page)))
            state is TaskState.Running && gate?.movedAwayPending == true -> TaskState.Held(TaskGate.paused(TaskGate.MOVED_AWAY))
            // User在借出的页面UpActions:到关卡之前也先ShowPause
            state is TaskState.Running && gate?.userOnPagePending == true -> TaskState.Held(TaskGate.paused(TaskGate.USER_ON_PAGE))
            else -> state
        }
        synchronized(runState.publishLock) {
            if (runState.ended) return
            runState.setState(shown)
            awake?.onState(state)
        }
        service.refreshNotifications(this)
    }

    /** Web接管界面顶部的Speak明:接管原因的话,Pay时再带Up商品", "金额", "Address。 */
    internal fun takeoverMessage(state: TaskState): String? = runControl.takeoverMessage(state)

    internal companion object {
        /** Web界面时画Medium画取画面的Interval。 */
        const val WEB_FRAME_MS = 500L
        const val SHELL_WAIT_MS = 15_000L
        const val DISPLAY_RETRY_MS = 1_000L
        val WAITING_DISPLAY: String get() = tr(R.string.task_waiting_display)
        const val A11Y_WAIT_MS = 5_000L
        val NO_PHONE_HELPER: String get() = tr(R.string.task_no_phone_helper)
        val NO_PHONE_HELPER_USB: String get() = tr(R.string.task_no_phone_helper_usb)
        val NO_PHONE_HELPER_SHIZUKU: String get() = tr(R.string.task_no_phone_helper_shizuku)
        const val TAG = "VexiaZovexTask"
    }
}

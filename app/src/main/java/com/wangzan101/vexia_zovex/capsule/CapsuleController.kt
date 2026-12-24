package com.wangzan101.vexia_zovex.capsule

import android.animation.ValueAnimator
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.TypedValue
import android.view.Gravity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.snapshotFlow
import android.graphics.Rect
import com.wangzan101.vexia_zovex.record.RunRecordStore
import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.core.cap.web.KeptPageClose
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.CurrentChat
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayDrag
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayHold
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayPlacement
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayWindow
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.task.DeviceStateWatcher
import com.wangzan101.vexia_zovex.task.TaskCenterState
import com.wangzan101.vexia_zovex.task.TaskRun
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.task.TaskService.Companion.isActive
import com.wangzan101.vexia_zovex.takeover.TakeoverQueue
import com.wangzan101.vexia_zovex.chat.ui.FollowUpMode
import com.wangzan101.vexia_zovex.chat.ui.ChatViewModel
import com.wangzan101.vexia_zovex.chat.ui.Exchange
import com.wangzan101.vexia_zovex.chat.ui.ExchangeStatus
import com.wangzan101.vexia_zovex.ui.ToolLabels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Floating capsule的接线:把各任务的Status([TaskCenterState.runs] 和每个 [TaskRun] 的Status", "接管阶段", "活动)", "开关", "
 * Vexia Zovex 界面在不在前台([AppForeground])", "屏幕亮没亮([DeviceStateWatcher])", "Accessibility service在不在交给 [CapsuleModel],
 * 按它的结果经 [com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayHost] 加Up", "挪动or拆掉浮层窗口。
 * 点一颗or胶囊马Up沿它停的那条边Expand一圈扇形入口(见 [openArc]", "[ArcOverlay]:一块浮层窗口,只盖扇形那片;再点胶囊", "点扇形里按钮以外的地方or外面Collapse,
 * 扇形开着时一颗让开);有急事", "App 已交到You手Up时照旧直接Expand卡片([CapsuleLauncher.opensArc]),扇形开着时变成急事就Collapse。
 * 扇形里的Status入口Expand卡片([CapsuleCards] 定Content,只Speak一件事),点卡片外面", "Collapse按钮orBack收回成一颗(看过的不再Expand,Model记着);卡片和胶囊Up的按钮都转成任务Server现有的动作。
 * 一颗和卡片各在一个窗口里", "各待各的Location(见 [window]):Expand时一颗那个窗口显式Hide,卡片在自己的窗口里从那一颗的方位缩放", "淡入,
 * Collapse时缩回去,一颗再在边Up冒出来([OverlayMotion]:只动图层,不挪窗口,也不逐帧Change窗口LargeSmall)。
 * Reading the screen时胶囊Up的「Send屏幕」Actions([previewScreen])把User此刻的屏幕截进那张卡片的Input框Preview,
 * 不Send now出;User看过Preview", "按Send后才和在卡片里发一句话走同一条路。卡片Input框Left边的截屏按钮也挂在Input框Up面,可以补一句再发。
 * 截的时候浮层先藏起来,截完再出来,一颗Up闪一Down。
 * 卡片底部的Input框点开时浮层才能接收键盘,Send", "Collapse", "点外面", "按Back时马Up还回去;Input法弹出时胶囊和卡片挪到它Up面。
 * Long-pressing一颗or胶囊Talk(见 [CapsuleTalk]", "[CapsuleVoicePanel]):按着时整屏压暗", "胶囊旁边浮出面板和「Cancel」「Edit」两个落点,
 * 松开Send now给 [expand] 会Expand的那张卡片(和Send屏幕同一套找目标),拖到「Edit」Open卡片", "字在Input框里,拖到「Cancel」丢掉;
 * Send", "没Listen清", "用不了时胶囊Up闪一句([note])。面板在一颗那个窗口Down面的另一个窗口里,不接触摸。
 * 卡片Expand时才收那件事的画面(每秒至多 [PREVIEW_FPS] 张,没变不推)。平时是一颗图标,有事要Speak时Expand成胶囊(Model定);
 * 可以拖,松手贴到Recent的Left边orRight边;停的Location按边和High度比例记在 [FeatureFlags],转屏后按比例重New摆。
 * 开了Auto-hide at screen edge([CapsuleEdge])时缩成贴边半圆:窗口**一直是一颗那么Large**,只是整块挪到屏幕外只留 [SLIVER_DP],
 * UseStatus时只挪窗口", "不Change窗口尺寸(系统不会跑窗口缩放过渡)。Collapse先放Collapse动效([CapsuleOverlays]),Tapping半圆照常
 * Expand,只有**从半圆拖出来**这一Down直接到位", "从第一帧就跟手。
 * 卡片LeftRight居Medium(Conversations卡片固定High,任务卡片按ContentHigh", "最多一样High),按着Title栏UpDown拖,Up边的比例另记一份,Use卡片时Up边不动;
 * Conversations卡片的来回从 [ConversationStore] 读(和Conversations页同一份),
 * Actions过的 App 从那一轮的Run records([RunRecordStore])里读。
 * 浮层画不出来(Server刚断开", "系统不让)时这个Server实例Up不再Retry,胶囊不出现,Notifications照旧。All在主线程。
 */
class CapsuleController(
    internal val context: Context,
    internal val tasks: TaskCenterState,
    internal val foreground: AppForeground,
    /** 几个任务共用的接管队列:卡片和那一条Up的先后从这里读。 */
    internal val takeoverQueue: TakeoverQueue,
) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val model = CapsuleModel(::reasonLabel)
    internal val flags = FeatureFlags.get(context)
    /** 任务Until后留在Background运行的那一页(None任务时胶囊Speak它,卡片里能View screen", "关掉)。 */
    internal val keeper get() = (context.applicationContext as VexiaZovexApp).pageKeeper
    internal val toolLabels by lazy { ToolLabels() }
    internal val appLabels = HashMap<String, String>()
    /** 各任务这一问一答此刻的Look,和Conversations页同一套推法(步骤", "要You做的事", "结果)。 */
    internal val exchanges = HashMap<String, Exchange>()

    internal var view by mutableStateOf<CapsuleView.Shown?>(null)
    internal var card by mutableStateOf<CardView?>(null)
    /** 同进程的Queue队列;卡片按自己的Conversations数明确Queue的项。 */
    internal var followUps by mutableStateOf<List<com.wangzan101.vexia_zovex.task.QueuedFollowUp>>(emptyList())
    internal var preview by mutableStateOf<Bitmap?>(null)
    internal var zoomed by mutableStateOf(false)
    internal var dock by mutableStateOf(flags.capsuleDock())
    internal var edgeHidden by mutableStateOf(false)
    internal var inputUi by mutableStateOf(CardInputUi())
    /** 截到一屏时加一:一颗Up闪一Down。 */
    internal var flash by mutableIntStateOf(0)
    /** 点开胶囊后的扇形(见 [openArc]):开着None,此刻的按钮(从Up到Down),它们在扇形窗口里的Location。 */
    internal var arcOpen by mutableStateOf(false)
    internal var arcItems by mutableStateOf<List<ArcItem>>(emptyList())
    internal var arcFrame by mutableStateOf<ArcFrame?>(null)
    /** 扇形正在Collapse:按钮缩回胶囊里,胶囊已经回来,放完([arcClosed])才把扇形窗口藏起来;这时扇形里的按钮点了不算。 */
    internal var arcClosing by mutableStateOf(false)
    /** Expand扇形前胶囊那个窗口多Large:扇形窗口把这块也盖住(见 [ArcFrame.cover])。 */
    internal var arcFoot: IntSize? = null
    /** 点了扇形里去卡片的入口", "卡片还没出来(见 [launchCard]):胶囊一直让开,点它不算。[launchJob] 是那一Down还在等的(读盘)。 */
    internal var launching by mutableStateOf(false)
    internal var launchJob: Job? = null

    /** 正在截屏(浮层藏着):这时的点按", "再截都不算。 */
    internal var capturing = false
    /** 正在进行的框选:胶囊Collapse", "拆掉时随 [hide] 一起关掉(见 [RegionSession])。 */
    internal val regionSession = com.wangzan101.vexia_zovex.capsule.region.RegionSession()
    /** 在卡片里发了话的那个Conversations:Expand时跟着它的任务,OK看到Answer。 */
    internal var follow: String? = null
    /** 空闲卡片接着的Recent那段Conversations(点开空闲图标时读一次)。 */
    internal var idle: CardView.Chat? = null
    /**
     * 扇形入口指定的Chat卡片(见 [launchTarget]:有任务在进行时是New chat):Expand着时卡片就是它,不经 [CapsuleCards.of] 挑。
     * Collapse([resetCard])", "在里面FromSpeak了([startIn] 之后卡片跟着 [follow] 看Answer)", "胶囊变成急事时清掉。
     */
    internal var pinned: CardView.Chat? = null
    /** 卡片里此刻是Saved tasks的Small列表(扇形里点了「Saved tasks」,见 [SavedCard]);替掉卡片Content。 */
    /** 钉在四格里的Mini apps(编号 → Name),Background读([refreshMiniApps]);还没读到为 null,那格照留", "用「Mini apps」兜底。 */
    internal var miniAppNames: Map<String, String>? = null
    internal var savedList by mutableStateOf(false)
    /** 卡片里此刻在填一条Saved tasks的空(见 [FillCard]),填OK发进 [pinned];和 [savedList] 一样替掉卡片Content", "一起清掉。 */
    internal var savedFill by mutableStateOf<SavedFill?>(null)

    /** Long-pressingTalk;[talkIdle] 是空闲图标UpFromSpeak时去读的Recent那段Conversations(Speak完发给它)。 */
    internal val talk = CapsuleTalk(context, { (context.applicationContext as VexiaZovexApp).voice }, scope, ::spoken)
    internal var talkIdle: Deferred<CardView.Chat>? = null
    /** 从扇形「Talk」From的这一段Speak完发去哪(见 [beginTalk]);Long-pressingTalk", "Reading the screen的「Talk」时为 null,照旧按卡片挑。 */
    internal var talkInto by mutableStateOf<CardView.Chat?>(null)
    /** 胶囊Up临时闪的一句(已Send", "没Listen清", "用不了);到时自己消失。 */
    internal var note by mutableStateOf<CapsuleNote?>(null)
    internal var noteJob: Job? = null
    internal var noteCount = 0

    /**
     * Conversations卡片的来回:[threadOf] 那个ConversationsRemember的All轮次([past],Background从 [ConversationStore] 读,和Conversations页同一份;还没读到为 null),
     * 排Last [shownTurns] 轮,接Up还没记进去的任务;[thread] 是此刻给界面的。[threadMark] 是Up次读时这个Conversations里有哪些任务", "UntilNone,
     * 变了(任务Until", "拿掉,那一轮这时才记进Conversations)就重读。[placesOf] 按Run records编号记着那一轮Actions过的 App 和网站。
     */
    internal var thread by mutableStateOf<ChatThread?>(null)
    internal var threadOf: String? = null
    internal var past: List<PastTurn>? = null
    /** 这个Conversations起OKTitle(None时卡片用第一句话)。 */
    internal var pastTitle: String? = null
    internal var shownTurns = CapsuleThreads.PAGE
    internal var threadMark: Any? = null
    internal var threadJob: Job? = null
    internal val placesOf = HashMap<String, List<String>>()
    internal val runRecords: RunRecordStore get() = (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).runRecords

    /** 卡片看得见的MaximumHigh度(像素,按屏幕和Input法定);0 是还没摆过。[cardFraction] 是卡片Up边的比例,记在 [FeatureFlags]。 */
    internal var cardHeight by mutableIntStateOf(0)
    internal var cardFraction = flags.capsuleCardFraction()
    /** 卡片Title栏在窗口里的Location:只有按着它能拖卡片。 */
    internal var cardHandle: Rect? = null
    /** User屏幕UpInput法的Up边;没弹出为 null。胶囊和卡片都让开它。 */
    internal var imeTop: Int? = null
    /**
     * 这一轮Input法弹出期间摆卡片用的Up边:键盘变High时马Up跟,变矮时Ignore候选行", "Tools栏那种一行的High度
     * (见 [CapsuleDocking.tallestImeTop])。ChineseInput法打拼音时Input法多一行少一行,卡片不跟着反复变High矮", "UpDown挪。
     * Input法Collapse时清掉,Down次弹出重New记。
     */
    internal var cardImeTop: Int? = null
    internal var imeJob: Job? = null

    /** 胶囊此刻的透明度(不碰它几秒后淡Down去);[lastActive] 是Up次碰到orStatus变了的时刻。 */
    internal var alpha by mutableStateOf(1f)
    internal var lastActive = 0L
    internal var look: CapsuleLook? = null
    internal var lastLook: CapsuleLook? = null
    internal var fadeJob: Job? = null

    /** 卡片Expand着;[closing] 是正在缩回胶囊那边(动效做完才真的Collapse)。 */
    internal var expanded = false
    internal var closing by mutableStateOf(false)
    /** 卡片真的From出来了:这时一颗才让开(卡片排版", "出来前一颗还在原处,不空着);卡片From往回缩时一颗就回来。 */
    internal var cardOut by mutableStateOf(false)
    /** Expand前那一颗的Medium心(屏幕纵坐标)和卡片窗口的Up边:卡片从那一颗的方位长出来", "缩回去。 */
    internal var anchorY = 0
    internal var cardTop by mutableIntStateOf(0)
    internal var previewKey: String? = null
    internal var previewJob: Job? = null

    /** 「Your turn」那一条的High度比例(只在这次运行里记着)。 */
    internal var barFraction = 0f
    internal var dragging = false
    /** 这一次是从贴边半圆拖出来的:一颗直接到位(见 [CapsuleOverlay]),不走Expand动效,从第一帧就跟手。 */
    internal var revealInstant by mutableStateOf(false)
    /** 正在放Collapse动效:这一颗正朝边Up缩Small淡出,播完([finishTuck])才Use成贴边半圆。 */
    internal var tucking by mutableStateOf(false)
    /** Collapse动效放完", "窗口已经挪到屏幕外,等Down一帧再Use成半圆(这一帧画面Up什么都None,不闪)。 */
    internal var tuckPending by mutableStateOf(false)
    internal var tuckJob: Job? = null
    internal var dragStartX = 0
    internal var dragStartY = 0
    internal var placedY = 0
    /** 卡片窗口的Up边。 */
    internal var cardY = 0
    internal var snap: ValueAnimator? = null

    /**
     * 两个浮层窗口,各自待在自己的LocationUp,Expand", "Collapse时谁都不挪:[window] 放一颗", "胶囊和那一条,停在边Up;[cardWindow] 放卡片,
     * LeftRight居Medium(Collapse时显式设为不可见,里面随后空出来,不挡Down面的 App)。一个窗口在一颗和卡片的Location间来回挪,系统会把挪动做成滑过去的动画
     * (安卓原版的窗口移动动画),看Up去是一颗从Medium间滑回边Up", "卡片从边Up滑到Medium间。
     */
    internal var window: OverlayWindow? = null
    internal var cardWindow: OverlayWindow? = null
    /** 扇形那一块窗口,在卡片窗口Up面;平时显式设为不可见", "里面是空的,不挡Down面的 App。 */
    internal var arcWindow: OverlayWindow? = null
    /** Long-pressingTalk时的面板,在一颗那个窗口Down面(压暗不盖住胶囊);平时空着NoneLargeSmall。加不Up时不能Long-pressingTalk。 */
    internal var panelWindow: OverlayWindow? = null
    /** 窗口加在哪个Server实例Up;ServerUse了,旧窗口已随旧实例拆掉。 */
    internal var windowOn: ScreenAccessibility? = null
    /** 在这个Server实例Up加窗口Error过:不再试,等Server重连。 */
    internal var failedOn: ScreenAccessibility? = null
    internal var tick: Job? = null
    internal val ticks = MutableStateFlow(0)
    internal var last: Snapshot? = null

    internal val _showing = MutableStateFlow(false)
    /** 胶囊此刻真的Show在亮着的屏幕Up;任务Server据此把「需要You」Notifications发得安静些。 */
    val showing: StateFlow<Boolean> = _showing.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        val screen = DeviceStateWatcher(context) { -1 }
        val mode = flags.capsuleModeChanges()
        val fullscreen = combine(flags.capsuleHideFullscreenChanges(), ScreenAccessibility.instance, mode) { enabled, service, m ->
            service.takeIf { enabled && m != CapsuleMode.Off }
        }.flatMapLatest { service -> service?.overlays()?.fullscreenChanges() ?: flowOf(false) }
        scope.launch {
            combine(
                combine(
                    runs(),
                    combine(
                        mode,
                        flags.capsuleIdleOpacityChanges(),
                        flags.capsuleHideAtEdgeChanges(),
                        flags.capsuleCardScaleChanges(),
                    ) { m, opacity, hideAtEdge, cardScale -> RenderSettings(m, opacity, hideAtEdge, cardScale) },
                    foreground.visible, screen.locked, ScreenAccessibility.instance,
                ) { r, settings, f, l, a ->
                    Snapshot(r, settings.mode, f, l, a,
                        opacity = settings.opacity, hideAtEdge = settings.hideAtEdge, cardScale = settings.cardScale)
                }.combine(fullscreen) { s, full -> s.copy(fullscreen = full) },
                ticks,
                keeper.page,
                // 主动Capabilities判为Worth a look", "还没看的条数(只要个数)
                com.wangzan101.vexia_zovex.proactive.NoticeHintList.unseenCount(context),
            ) { s, _, kept, notices -> s.copy(kept = kept, notices = notices) }
                // User在 Vexia Zovex 里开着哪个Conversations:开着办完那件的Conversations就算看过结果
                .combine(ConversationStore.shared(context).current) { s, current -> s.copy(viewing = (current as? CurrentChat.Open)?.id) }
                .collect(::render)
        }
        // 「Hold capsule to talk」开关变了:Long-pressing马Up按New的来(见 [applyDrag])
        scope.launch { flags.capsuleHoldToTalkChanges().collect { applyDrag() } }
        // Settings里Use了", "排了固定四格:扇形开着时按New的四格重拼(正在Collapse时不动,让它缩完)
        scope.launch { flags.capsuleSlotsChanges().collect { refreshMiniApps(); if (arcOpen && !arcClosing) layoutArc() } }
        // Mini apps存了NewVersions(可能Change了名)", "回退了:钉着的那格跟着UseName
        scope.launch { com.wangzan101.vexia_zovex.miniapp.MiniApps.get(context).changes.collect { refreshMiniApps() } }
        // Talk面板出来时铺满整屏(压暗背后),Collapse时显式收掉(见 [syncPanelWindow])
        scope.launch { snapshotFlow { talk.active to talkCancellable() }.collect { syncPanelWindow() } }
        // Queue条:卡片按自己的ConversationsShow还有几件
        scope.launch { (context.applicationContext as VexiaZovexApp).followUpQueue.changes.collect { followUps = it } }
        // Stop后的交代写OK(or写不成)时那一轮已Change进Conversations:重读Remember的轮次
        scope.launch { tasks.summarizing.collect { threadOf?.let(::loadPast) } }
        // Conversations删掉了:见 [forget]
        scope.launch { ConversationStore.shared(context).deletions.collect(::forget) }
        // 卡片Up这个Conversations的Title变了(User在SidebarChange了名", "Background起OK了Title):卡片顶Up「接着「…」聊」跟着Use
        scope.launch {
            val store = ConversationStore.shared(context)
            store.changes.collect { id ->
                if (id != threadOf) return@collect
                val title = withContext(Dispatchers.IO) { store.title(id) }
                if (id == threadOf && title != pastTitle) {
                    pastTitle = title
                    rebuildThread()
                }
            }
        }
        // 转屏:按Remember的边和比例重New摆;系统给New尺寸可能稍晚一点,过一会儿再摆一次
        context.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                // 扇形按转屏前的Location摆的:直接Collapse(不放动效),再Tapping按New的LocationExpand
                closeArc(instant = true)
                // 屏幕尺寸Use了,Up一轮记的Input法Location不再作数;等Input法窗口的Down一次变化重New记
                cardImeTop = null
                place()
                scope.launch {
                    delay(ROTATE_SETTLE_MS)
                    place()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
    }

    /** Import backup后Turn off Vexia Zovex:马Up拆掉浮层,不等进程Until([com.wangzan101.vexia_zovex.VexiaZovexRestart])。 */
    fun stopNow() {
        hide(clearLastLook = true)
    }

    internal data class RenderSettings(
        val mode: CapsuleMode,
        val opacity: CapsuleIdleOpacity,
        val hideAtEdge: Boolean,
        val cardScale: CapsuleCardScale,
    )

    internal data class Snapshot(
        val runs: List<CapsuleRun>, val mode: CapsuleMode, val vexia_zovexInForeground: Boolean, val locked: Boolean,
        val service: ScreenAccessibility?,
        /** 任务Until后留在Background运行的那一页。 */
        val kept: KeptPage? = null,
        val opacity: CapsuleIdleOpacity = CapsuleIdleOpacity.DEFAULT,
        val notices: Int = 0,
        /** Expand卡片的缩放档位,Change了当场Worked(见 [CardOverlay])。 */
        val cardScale: CapsuleCardScale = CapsuleCardScale.DEFAULT,
        val hideAtEdge: Boolean = false,
        val fullscreen: Boolean = false,
        /** User在 Vexia Zovex 里此刻开着的Conversations(见 [CapsuleInputs.viewing])。 */
        val viewing: String? = null,
    )

    /**
     * 各任务此刻的Look。任务收尾后会从 [TaskCenterState.runs] 里拿掉;拿掉时它的Status已是终态,
     * 还带着它(到任务列表再变为止),Model才能Remember「Done」并停一会儿,停完以后再列着它Model也不算。
     * 没到终态就被拿掉的(Server被销毁)直接不算。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal fun runs(): Flow<List<CapsuleRun>> {
        var previous = emptyList<TaskRun>()
        return tasks.runs.flatMapLatest { current ->
            val gone = previous.filter { r -> current.none { it === r } && !r.state.value.isActive() }
            previous = current
            val all = current + gone
            exchanges.keys.retainAll(all.map { it.key }.toSet())
            if (all.isEmpty()) flowOf(emptyList())
            else combine(all.map { r ->
                // 此刻在Actions画面:有自己的Virtual display,or正In useBuilt-in browser(卡片据此选任务卡片还是Conversations卡片)。
                // 卡片Up写的是给人看的那句([TaskRun.shownGoal]):Data source", "条件检查的 goal 是写给Model的
                combine(r.state, r.takeoverStage, r.activities, r.displayId, r.webOpen) { s, st, acts, display, web ->
                    CapsuleRun(
                        r.key, r.conversationId, s, st, r.shownGoal, exchange(r, s, acts),
                        runId = r.runId.value, onScreen = display >= 0 || web,
                    )
                }.combine(r.steers) { c, steers -> c.copy(steers = steers) }
            }) { it.toList() }.combine(takeoverQueue.changes) { list, _ ->
                // 接管队里的先后:Queue变了(前面那件Hand back了)就重读,Down一件马Up成为「需要You」
                list.map { c ->
                    val owner = all.firstOrNull { it.key == c.key }?.takeover ?: return@map c
                    val ahead = takeoverQueue.ahead(owner)
                    if (ahead < 0) c else c.copy(queueAhead = ahead, queueBehind = takeoverQueue.behind(owner))
                }
            }
        }
    }

    internal fun exchange(r: TaskRun, s: TaskState, acts: List<RunEvent.Activity>): Exchange {
        val before = exchanges[r.key] ?: Exchange(r.shownGoal, emptyList(), ExchangeStatus.Working, live = true)
        return ChatViewModel.reduce(before.copy(activities = acts), s, ::appLabel, toolLabels::label).also { exchanges[r.key] = it }
    }

    /** 示范From后Collapse卡片，免得盖住User要指的地方。 */
    fun yieldToTeaching() {
        if (expanded) collapse()
    }

    /** 按着Title栏UpDown拖卡片(LeftRight居Medium不动);松手RememberUp边的比例,Down次Expand", "Use卡片和转屏后按它摆。 */
    internal val cardDrag = object : OverlayDrag {
        override fun start() {
            dragging = true
            dragStartY = cardY
        }

        override fun move(dx: Float, dy: Float) {
            val w = cardWindow ?: return
            val a = cardArea() ?: return
            if (!dragging) return
            val base = area(ime = false) ?: a
            w.place(OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, CardDocking.dragY(dragStartY, dy, base, a, cardFull(base), w.height)))
        }

        override fun end(dx: Float, dy: Float) {
            val w = cardWindow
            val a = cardArea()
            val was = dragging
            dragging = false
            if (!was || w == null || a == null) return
            val base = area(ime = false) ?: a
            val full = cardFull(base)
            cardFraction = CardDocking.release(CardDocking.dragY(dragStartY, dy, base, a, full, w.height), base, full)
            flags.setCapsuleCardFraction(cardFraction)
            place()
        }
    }

    /** 拖胶囊(LeftRightUpDown)or「Your turn」那一条(只UpDown);卡片见 [cardDrag]。 */
    internal val drag = object : OverlayDrag {
        override fun start() {
            val w = window ?: return
            val a = area() ?: return
            snap?.cancel()
            val wasHidden = edgeHidden || tuckPending
            // 刚Collapse", "还差一帧Use半圆时抓住它:就当作已经藏起来了
            tuckPending = false
            // 先立起 dragging:紧接着的 wake() 里会 fade,那里看见正在拖就不再 place,窗口不先跳回停靠位。
            // 从半圆拖出来这一Down直接到位(拖动要跟手),点开", "AutomaticHide仍照常放动效
            dragging = true
            revealInstant = wasHidden
            wake()
            // 窗口一直是能拖的那颗那么Large(藏起来时也一样,见 [CapsuleEdge.tuckedOffset]):
            // 拖出来只是挪Location", "不Change窗口尺寸,系统不会跑缩放过渡,从第一帧就跟手
            dragStartX = if (wasHidden) CapsuleDocking.tuckedX(dock.side, a, w.width)
                else CapsuleDocking.dockedX(dock.side, a, w.width)
            dragStartY = placedY
        }

        override fun move(dx: Float, dy: Float) {
            val w = window ?: return
            val a = area() ?: return
            if (!dragging) return
            val y = CapsuleDocking.fitY(dragStartY + dy.toInt(), a, w.height)
            if (isBar()) w.place(OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, y))
            else w.place(OverlayPlacement(Gravity.TOP or Gravity.LEFT, CapsuleDocking.dragX(dragStartX + dx.toInt(), a, w.width), y))
        }

        override fun end(dx: Float, dy: Float) {
            val w = window
            val a = area()
            if (!dragging || w == null || a == null) {
                dragging = false
                revealInstant = false
                return
            }
            dragging = false
            revealInstant = false
            val y = CapsuleDocking.fitY(dragStartY + dy.toInt(), a, w.height)
            if (isBar()) {
                barFraction = CapsuleDocking.fraction(y, a, dp(BAR_DP))
                place()
                return
            }
            val x = CapsuleDocking.dragX(dragStartX + dx.toInt(), a, w.width)
            val base = area(ime = false) ?: a
            dock = CapsuleDocking.release(x, y, w.width, w.height, a, base)
            flags.setCapsuleDock(dock)
            wake()
            snapTo(x, y, CapsuleDocking.dockedX(dock.side, a, w.width))
        }
    }

    /** 一颗那个窗口交来的Long-pressing:FromSpeak", "手指移动算落点", "松开按落点收尾。 */
    internal val talkHold = object : OverlayHold {
        override fun start(rawX: Float, rawY: Float) = beginTalk(byTouch = true)

        override fun move(rawX: Float, rawY: Float) {
            if (talk.byTouch) talk.move(rawX, rawY, dp(TARGET_SLOP_DP))
        }

        override fun end(rawX: Float, rawY: Float) {
            if (!talk.byTouch) return
            talk.finish(CapsuleVoice.drop(rawX, rawY, talk.cancelAt, talk.editAt, dp(TARGET_SLOP_DP)))
        }

        override fun cancel() {
            if (talk.byTouch) talk.abort()
        }
    }

    /** 关了「Hold capsule to talk」时的Long-pressing:截Down来什么都不做,不震", "不Talk,也不当成点了一Down。 */
    internal val ignoreHold = object : OverlayHold {
        override fun start(rawX: Float, rawY: Float) = Unit
        override fun move(rawX: Float, rawY: Float) = Unit
        override fun end(rawX: Float, rawY: Float) = Unit
        override fun cancel() = Unit
        override val haptic = false
    }

    internal val actions = object : CardActions {
        override fun collapse() = this@CapsuleController.collapse()
        override fun stop(runKey: String) = TaskService.cancel(context, runKey)
        override fun takeOver(runKey: String) {
            // 和NotificationsUp的「I’ll handle it」一样带着这次Wait的编号:点在已经Use掉的旧WaitUp不算数
            TaskService.takeOver(context, waitKey = runFor(runKey)?.takeover?.waitKey, runKey = runKey)
            collapse()
        }
        override fun resume(runKey: String) = TaskService.resume(context, runKey)
        override fun answer(runKey: String, text: String) = TaskService.answer(context, text, runKey)
        override fun approve(runKey: String, requestKey: Int) = TaskService.approve(context, requestKey, runKey)
        override fun approveForTask(runKey: String, requestKey: Int) = TaskService.approveForTask(context, requestKey, runKey)
        override fun decline(runKey: String, requestKey: Int) = TaskService.decline(context, requestKey, runKey)
        override fun openVexiaZovex(conversationId: String) {
            open(conversationId)
            collapse()
        }
        override fun zoom(on: Boolean) = this@CapsuleController.zoom(on)
        override fun openInput() = this@CapsuleController.openInput()
        override fun draft(text: String) {
            inputUi = inputUi.copy(draft = text)
        }
        override fun send() = this@CapsuleController.send()
        override fun freshChat(fresh: Boolean) = this@CapsuleController.freshChat(fresh)
        override fun loadEarlier() = this@CapsuleController.loadEarlier()
        override fun captureScreen() = captureForCard()
        override fun captureRegion() = startRegionCapture()
        override fun dropScreen() {
            inputUi = inputUi.copy(screen = null)
        }
        override fun setFollowUpMode(mode: FollowUpMode) {
            inputUi = inputUi.copy(followUpMode = mode)
        }
        override fun closeKeptPage() {
            keeper.close(KeptPageClose.User)
            collapse()
        }
        override fun teach() {
            openTeach(inputUi.draft.trim().takeIf { it.isNotEmpty() })
            collapse()
        }
        override fun voiceChat() {
            val intent = com.wangzan101.vexia_zovex.task.TaskService.openAppIntent(context)
                .putExtra(com.wangzan101.vexia_zovex.ui.MainActivity.EXTRA_OPEN_VOICE_CALL, true)
            runCatching { context.startActivity(intent) }
            collapse()
        }
        override fun hideCapsule() {
            // 和Settings › Floating capsule里选「Turn off」同一处:开关一变,render 按 CapsuleModel 收掉胶囊和卡片(hide),任务和Notifications不受影响
            flags.setCapsuleMode(CapsuleMode.Off)
            android.widget.Toast.makeText(context, CardCopy.hiddenHint(tile = CapsuleTileService.isAvailable(context)), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    internal fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    internal companion object {
        const val TAG = "VexiaZovexCapsule"
        /** 看得见的胶囊离屏幕LeftRight边", "离Status栏和底部。 */
        const val EDGE_MARGIN_DP = 12
        const val TOP_GAP_DP = 8
        /** 胶囊", "那一条连同阴影边的窗口High度(按比例摆High度时用)。 */
        const val PILL_DP = 40 + 16
        /**
         * 一颗(圆形图标)连同四周阴影边的窗口宽High:胶囊窗口平时就是这个LargeSmall,**藏起来时也不变Small**,
         * 只是整块挪到屏幕外只留 [SLIVER_DP];出来时窗口尺寸不变,系统不会跑缩放过渡,拖动第一帧就跟手。
         */
        const val BALL_DP = 40 + 16
        /** 藏起来时露在屏幕边Up的半圆宽度。 */
        const val SLIVER_DP = 20
        const val BAR_DP = 48 + 16
        const val SNAP_MS = 220L
        /** Collapse动效放完后等Down一帧才Use半圆;超过这么久还没等到帧(浮层帧停了)就直接Use。 */
        const val TUCK_COMMIT_MS = 50L

        const val ROTATE_SETTLE_MS = 300L
        /**
         * Input法一Down矮了这么多(dp)才当作Use了面板(表情", "手写这类),卡片跟着还原;拼音候选行", "Tools栏
         * 多一行少一行远不到这个High度,不跟,免得Type时卡片一直变LargeSmall(见 [CapsuleDocking.tallestImeTop])。
         */
        const val IME_SHRINK_JUMP_DP = 120
        /** Talk时两个落点各自外扩多少算拖到了。 */
        const val TARGET_SLOP_DP = 14
        /** 胶囊Up闪的那句停多久:Send了", "没Listen清", "Erroror用不了。 */
        const val NOTE_SENT_MS = 1_500L
        const val NOTE_SHORT_MS = 2_000L
        const val NOTE_LONG_MS = 3_500L
        /** 截屏前Collapse卡片里的Input法,最多等它这么久Down去。 */
        const val IME_GONE_MS = 700L
        const val IME_POLL_MS = 30L
    }
}

/**
 * 一颗和卡片两个窗口此刻该不该Show;卡片收尾Done后None论动画停在哪一帧都不能再Show。扇形开着时一颗让开,扇形一FromCollapse([arcClosing])就回来。
 * [launching]:点了扇形里去卡片的入口,卡片还没出来(在读盘", "在排版):一颗一直让开,不先回来再被卡片顶走", "看着像没点Up。
 */
internal data class CapsuleWindowVisibility(val capsule: Boolean, val card: Boolean)

internal fun capsuleWindowVisibility(
    expanded: Boolean, cardOut: Boolean, closing: Boolean, arcOpen: Boolean, arcClosing: Boolean = false, launching: Boolean = false,
): CapsuleWindowVisibility =
    CapsuleWindowVisibility(capsule = !launching && (!arcOpen || arcClosing) && (!expanded || !cardOut || closing), card = expanded)

/** 胶囊Up临时闪的一句:[kind] 定前面的Mark(Done是勾", "Could not finish it是叹号);[opensVexiaZovex] 时点它Open Vexia Zovex;[id] 每句不同(胶囊按它重New定宽)。 */
internal data class CapsuleNote(val text: String, val kind: CapsuleKind, val opensVexiaZovex: Boolean, val id: Int)

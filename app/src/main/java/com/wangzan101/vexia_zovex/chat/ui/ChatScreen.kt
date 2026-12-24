package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.scrollBy
import com.wangzan101.vexia_zovex.export.ExportConversationDialog
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.ui.components.GlassSurface
import com.wangzan101.vexia_zovex.voicecall.ui.CallRecordsSheet
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPhase
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.RecommendedTask
import com.wangzan101.vexia_zovex.settings.TaskTemplate
import com.wangzan101.vexia_zovex.settings.RecommendedTaskStore
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.PageBackground
import com.wangzan101.vexia_zovex.ui.components.ScrollToBottomButton
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.wangzan101.vexia_zovex.ui.components.scrollListToBottom
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexMotion
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.theme.WordmarkWeight
import com.wangzan101.vexia_zovex.voice.HoldToTalk
import com.wangzan101.vexia_zovex.voice.VoiceSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.files.ui.DeviceFileBrowser
import com.wangzan101.vexia_zovex.settings.ui.PhoneSetupLine
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import com.wangzan101.vexia_zovex.task.ui.RecommendedTaskDialog
import com.wangzan101.vexia_zovex.task.ui.TaskFillDialog
import com.wangzan101.vexia_zovex.ui.LocalAdaptiveLayout
import com.wangzan101.vexia_zovex.voice.ui.voiceDim

/**
 * Conversations页:顶栏(Left边OpenSidebar", "Medium间ConversationsTitle和此刻在做什么", "Right边New chat),Conversations在顶栏和玻璃Input栏之间Scroll。
 * Running是一行Status加一条竖线步骤,不套卡片;Needs you时停在Current步,Down面一张白卡;Done后过程收成一行,Answer直接排在背景Up。
 * Agent 的Virtual display以悬浮Small窗([AgentPip])盖在ConversationsUp,不占布局。
 */
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    check: Prerequisites.Check,
    frames: StateFlow<Bitmap?>,
    webOpen: StateFlow<Boolean>,
    /** Small窗直接Actions的入口(点/滑/Back注入到Virtual display);屏没建OKor任务Until时为 null。 */
    pipInput: StateFlow<com.wangzan101.vexia_zovex.cap.phone.display.PipInput?> = MutableStateFlow(null),
    /** 此刻有Virtual display(or开着Web)的任务所在的会话:前台派出去的事有画面时Small窗跟它。 */
    screens: StateFlow<Set<String>> = MutableStateFlow(emptySet()),
    /** Small窗目标 App 的Sound被UserRestore过:Sound按钮Show「Mute」,否则「Turn sound back on」。 */
    pipSoundOn: StateFlow<Boolean> = MutableStateFlow(false),
    reduceMotion: Boolean,
    /** LeftUp角Menu:OpenSidebar。 */
    onOpenDrawer: () -> Unit,
    /** 被拦Down的Notes里的「Set up」。 */
    openSettings: () -> Unit,
    /** 用量面板里的「View token usage」:跳到Settings里的 Token usage页。 */
    openUsage: () -> Unit = {},
    /** 「＋」面板里的「Browser」:OpenBuilt-in browser。 */
    onOpenBrowser: () -> Unit = {},
    openRun: (String) -> Unit = {},
    /** 任务要用Phone而Phone control没准备OK:在那轮问答Down面放一行Set up(配不Up具体轮次时挂在Last)。 */
    phoneSetupNeed: com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupPrompt.Need? = null,
    openPhoneSetup: () -> Unit = {},
    /** Input栏Hold to talk从这里开会话;null 时只能Type。 */
    voice: VoiceSource? = null,
    /** 「Voice input isn’t ready」里的「Pick one」。 */
    openSpeechModel: () -> Unit = {},
    /** 「Voice input isn’t ready」里的「Download an offline voice pack」。 */
    openVoicePacks: () -> Unit = {},
    /** Input框里还没Send的字，交给「教 Vexia Zovex」预填，不会自己From。 */
    onOpenTeach: (String) -> Unit = {},
    /** 首页Recommended任务。不传时用本机Save的那一份;Test传入单独的存储,避免Change到User的Data。 */
    recommendations: RecommendedTaskStore? = null,
    /** PersonaChoose器里的「管理Persona」:OpenSettings里的Persona页。 */
    onOpenPersonas: () -> Unit = {},
    /** Input栏的Listen筒按钮:进Voice call;为 null 时不Show(Works常驻,Unavailable时进门禁页Steer)。 */
    onVoiceCall: (() -> Unit)? = null,
    /** 前台派出的一件的「ViewDetailed过程」:Open它这次运行的过程,找不到运行时Open它的Conversations(阶段决定认哪次运行)。 */
    openDeskRun: (taskId: String, phase: com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPhase) -> Unit = { _, _ -> },
    /** RightUp角 ⋯ 里的「通话Settings」。 */
    openCallSettings: () -> Unit = {},
    /** RightUp角 ⋯ 里的「Skydive live control」;为 null 时不Show。 */
    onSkydive: (() -> Unit)? = null,
) {
    val recommendationStore = recommendations
        ?: (LocalContext.current.applicationContext as? VexiaZovexApp)?.recommendedTasks
    val appContext = LocalContext.current.applicationContext
    val recommendedTasksFlow = remember(recommendationStore) {
        recommendationStore?.also {
            it.ensureLoaded(seed = { ChatCopy.recommendationSeeds() }, retired = { ChatCopy.retiredRecommendationSeeds(appContext) })
        }?.tasks
            ?: MutableStateFlow<List<RecommendedTask>>(emptyList())
    }
    val recommendedTasks by recommendedTasksFlow.collectAsState()
    val ui by vm.ui.collectAsState()
    val projects by vm.projects.collectAsState()
    val currentProject = remember(projects, ui.projectId) { ui.projectId?.let { pid -> projects.firstOrNull { it.id == pid } } }
    var deviceBrowserConversation by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(ui.conversationId, deviceBrowserConversation) {
        if (deviceBrowserConversation != null && deviceBrowserConversation != vm.ui.value.conversationId) deviceBrowserConversation = null
    }
    deviceBrowserConversation?.takeIf { it == ui.conversationId }?.let { id ->
        DeviceFileBrowser(vm, id, ui.attachments.size) { deviceBrowserConversation = null }
    }
    val pendingJump by vm.jump.collectAsState()
    val callLog by remember(ui.conversationId) { vm.calls(ui.conversationId) }.collectAsState(emptyList())
    val calls = remember(ui.exchanges, callLog) { callMarks(ui.exchanges, callLog) }
    val others by vm.otherRunning.collectAsState()
    val keptAny by vm.keptPage.collectAsState()
    // 只管这个Conversations留Down的那一页
    val kept = keptAny?.takeIf { it.conversationId == ui.conversationId }
    val live by frames.collectAsState()
    val webLive by webOpen.collectAsState()
    val pipInputLive by pipInput.collectAsState()
    // 任务一UntilVirtual display就释放了;Done时Small窗还要停留几秒打勾,ResumeShowLast一帧
    var lastFrame by remember { mutableStateOf<Bitmap?>(null) }
    var lastFrameWasWeb by remember { mutableStateOf(false) }
    LaunchedEffect(live, webLive, ui.pip.mode) {
        live?.let {
            lastFrame = it
            if (webLive) lastFrameWasWeb = true
            else if (ui.pip.mode != PipMode.Done) lastFrameWasWeb = false
        }
    }
    val frame = live ?: lastFrame.takeIf { ui.pip.visible && ui.pip.mode == PipMode.Done }
    val webContent = if (ui.pip.mode == PipMode.Done) lastFrameWasWeb else webLive
    // 前台接的会话自己None任务在跑时,Small窗跟它派出去的事:在做orNeeds you", "有画面的几件里,Needs you的优先,再取Recent动过的;
    // 让ServerShow它,画面跟着Use。放Large", "关掉记在页面里,按事情分开;不止一件On it时Small窗Up写是哪件
    val screenTasks by screens.collectAsState()
    val deskPip = if (ui.pip.visible) null else ui.deskTasks
        .filter { (it.state == DeskTaskPhase.Running || it.state == DeskTaskPhase.NeedsYou) && it.taskId in screenTasks }
        .sortedWith(compareBy<DeskTaskView> { if (it.state == DeskTaskPhase.NeedsYou) 0 else 1 }.thenByDescending { it.updatedAt })
        .firstOrNull()
    LaunchedEffect(deskPip?.taskId) { deskPip?.let { vm.showDeskScreen(it.taskId) } }
    var deskPipExpanded by remember(ui.conversationId) { mutableStateOf<String?>(null) }
    var deskPipClosed by remember(ui.conversationId) { mutableStateOf(emptySet<String>()) }
    val pip = deskPip?.let {
        PipUi(
            visible = true, mode = if (it.state == DeskTaskPhase.NeedsYou) PipMode.NeedsYou else PipMode.Running,
            expanded = deskPipExpanded == it.taskId && it.taskId !in deskPipClosed, closed = it.taskId in deskPipClosed,
        )
    } ?: ui.pip
    val pipLabel = deskPip?.title?.takeIf { trayOrder(ui.deskTasks).size > 1 }
    // 注册Text的 Android StatusSave;平时由进程内的 ViewModel 管理完整会话草稿。
    rememberSaveable(vm, saver = androidx.compose.runtime.saveable.listSaver(
        save = { model: ChatViewModel -> model.saveDraftTexts() },
        restore = { saved -> vm.also { it.restoreDraftTexts(saved) } },
    )) { vm }
    val input = ui.input
    // Recommended任务可以直接填进空Input框;已有Content时先确认,不能因误触把草稿Use掉。
    var pendingExample by rememberSaveable(ui.conversationId) { mutableStateOf<String?>(null) }
    var showUsage by rememberSaveable(ui.conversationId) { mutableStateOf(false) }
    var showRecords by rememberSaveable(ui.conversationId) { mutableStateOf(false) }
    var showTasks by rememberSaveable(ui.conversationId) { mutableStateOf(false) }
    var showExport by rememberSaveable(ui.conversationId) { mutableStateOf(false) }
    // 面板开着时选Photo会把首页的草稿提升成Conversations(id 从 null 变成NewValue),所以不跟Conversations id 绑;UseConversations时User本来就会先关掉
    var showPlus by rememberSaveable { mutableStateOf(false) }
    var showMainModel by rememberSaveable(ui.conversationId) { mutableStateOf(false) }
    var showThinking by rememberSaveable(ui.conversationId) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var saveTaskPrompt by remember(ui.conversationId) { mutableStateOf<String?>(null) }
    var fillTaskPrompt by rememberSaveable(ui.conversationId) { mutableStateOf<String?>(null) }
    var fillTaskTitle by rememberSaveable(ui.conversationId) { mutableStateOf(" ") }
    val fillDraft: (String) -> Unit = { prompt ->
        if (vm.ui.value.input.isEmpty()) vm.input(prompt) else pendingExample = prompt
    }
    val pickTask: (RecommendedTask) -> Unit = { task ->
        if (task.fillIn && TaskTemplate.fields(task.prompt).isNotEmpty()) {
            fillTaskTitle = task.title
            fillTaskPrompt = task.prompt
        } else fillDraft(task.prompt)
    }
    var branchFileNotice by remember { mutableStateOf<Pair<String, String>?>(null) }
    var voiceHolding by remember { mutableStateOf(false) }
    var editRequest by remember { mutableIntStateOf(0) }
    var composerHeight by rememberSaveable { mutableIntStateOf(0) }
    // Input框有None焦点:空Conversations的示例跟它同步进退(收键盘的动画None等)
    var composerFocused by remember { mutableStateOf(false) }
    var topHeight by rememberSaveable { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // 从SearchorFiles库Skipped来时,短暂High亮目标行;New跳转带New serial,会重New计时。
    var jumpHighlight by remember { mutableStateOf<ChatJump?>(null) }
    LaunchedEffect(jumpHighlight) {
        val active = jumpHighlight ?: return@LaunchedEffect
        delay(JUMP_HIGHLIGHT_MS)
        if (jumpHighlight == active) jumpHighlight = null
    }

    var confirmEditSave by remember(ui.conversationId) { mutableStateOf(false) }
    var confirmResendTurn by remember(ui.conversationId) { mutableStateOf<Int?>(null) }
    androidx.activity.compose.BackHandler(enabled = ui.editing != null && !confirmEditSave) { vm.cancelEditMessage() }
    var cardFlash by remember { mutableStateOf<CardFlash?>(null) }
    LaunchedEffect(cardFlash) {
        val active = cardFlash ?: return@LaunchedEffect
        delay(JUMP_HIGHLIGHT_MS)
        if (cardFlash == active) cardFlash = null
    }

    // 只有原本跟着最NewMessages时才Resume跟随。这个Status与列表Location一起跨页面Save。
    var followingTail by rememberSaveable { mutableStateOf(true) }
    var scrollingToBottom by remember(ui.conversationId) { mutableStateOf(false) }
    var scrollToBottomJob by remember(ui.conversationId) { mutableStateOf<Job?>(null) }
    var previousScrollMarker by rememberSaveable { mutableStateOf<String?>(null) }
    var previousConversation by rememberSaveable { mutableStateOf<String?>(null) }
    val tailThresholdPx = with(density) { 240.dp.roundToPx() }
    LaunchedEffect(listState, tailThresholdPx) {
        var wasScrolling = false
        snapshotFlow { listState.isScrollInProgress to listState.nearTail(tailThresholdPx) }.collect { (scrolling, nearTail) ->
            if (!scrollingToBottom && (scrolling || wasScrolling)) followingTail = nearTail
            wasScrolling = scrolling
        }
    }

    // BackChat时同一条Content不重NewScroll；New进展仅在跟随末尾时Scroll。
    // 目标行直接由Current UI Status计算:layoutInfo 还是Up一帧的测量结果,Send后立即读它会滚到旧的末尾。
    val last = ui.exchanges.lastOrNull()
    val setupRow = phoneSetupRow(phoneSetupNeed, ui.conversationId, ui.exchanges)
    // 前台派出去的每件事挂在发起它那一轮Down面一张卡片;找不到那一轮", "此刻又在等You的几件:Conversations末尾各一张问题卡
    val desk = remember(ui.exchanges, ui.deskTasks) { DeskCards.of(ui.exchanges, ui.deskTasks) }
    // 没经前台直接开跑的第一件,卡片Up用Conversations起OKTitle(起Title在开跑之后,所以多做了一步", "Status变了都再读一次)
    val lastTurn = ui.exchanges.lastOrNull()
    val conversationTitle by produceState<String?>(null, ui.conversationId, ui.exchanges.size, lastTurn?.steps?.size, lastTurn?.status?.javaClass) {
        value = ui.conversationId?.let { id -> vm.deskTaskTitles(listOf(id))[id] }
    }
    val needs = ui.deskTasks.filter { it.need != null && it.taskId !in desk.carded }.map { it.taskId }
    val rowCount = chatItemCount(ui.exchanges, kept, setupRow, hasBlocked = ui.blocked != null, calls, needs, desk)
    // 此刻露在顶栏和Input栏之间的行;On it的事卡片不在里面时,Input栏Up方出一行Notes
    val visibleMarginPx = with(density) { 32.dp.roundToPx() }
    val visibleKeys by remember(listState, visibleMarginPx) {
        derivedStateOf {
            val info = listState.layoutInfo
            val top = info.viewportStartOffset + info.beforeContentPadding + visibleMarginPx
            val bottom = info.viewportEndOffset - info.afterContentPadding - visibleMarginPx
            info.visibleItemsInfo.filter { it.offset + it.size > top && it.offset < bottom }.mapNotNullTo(HashSet()) { it.key as? String }
        }
    }
    val deskHidden = ui.deskTasks.filter { it.inProgress && deskCardKey(it.taskId) !in visibleKeys && needCardKey(it.taskId) !in visibleKeys }
    val canScrollForward by remember { derivedStateOf { listState.canScrollForward } }
    val showScrollToBottom = ui.exchanges.isNotEmpty() && !followingTail && canScrollForward
    val scrollMarker = "${ui.conversationId}:${ui.exchanges.size}:${last?.steps?.size}:${last?.steers?.size}:${last?.status?.hashCode()}:${ui.blocked?.hashCode()}" +
        ":${callLog.size}:${callLog.lastOrNull()?.endMs}"
    val jump = pendingJump?.takeIf { it.conversationId == ui.conversationId }
    // 目标行的High亮:只在目标还是CurrentConversations时算。
    val highlightKey = cardFlash?.takeIf { it.conversationId == ui.conversationId }?.key ?: jumpHighlight
        ?.takeIf { it.conversationId == ui.conversationId }
        ?.let { chatTargetKey(ui.exchanges, it.target) }
    val openDeskTask: (String) -> Unit = { id ->
        val view = ui.deskTasks.firstOrNull { it.taskId == id }
        openDeskRun(id, view?.state ?: DeskTaskPhase.Done)
    }
    // 滚到前台派出的一件任务的卡片(找不到发起那一轮时是末尾的问题卡)并短暂High亮;两样都None时Back false
    val jumpToTask: (String) -> Boolean = { taskId ->
        val key = if (taskId in desk.carded) deskCardKey(taskId) else needCardKey(taskId)
        val index = chatItemKeys(ui.exchanges, kept, setupRow, hasBlocked = ui.blocked != null, calls, needs, desk).indexOf(key)
        if (index < 0) false
        else {
            scrollToBottomJob?.cancel()
            followingTail = false
            // 卡片停在屏幕约三分之一处,不贴着顶栏(RightUp角的Small画面会挡住卡头的Time taken和「See how it went」)
            val lower = -(listState.layoutInfo.viewportSize.height / 3)
            scope.launch { if (reduceMotion) listState.scrollToItem(index, lower) else listState.animateScrollToItem(index, lower) }
            cardFlash = CardFlash(ui.conversationId, key, System.nanoTime())
            true
        }
    }
    LaunchedEffect(scrollMarker, jump) {
        // 从SearchorFiles库过来:先滚到目标Messages,期间不要跟末尾;目标不在了就退回原来的逻辑。
        if (jump != null) {
            val keys = chatItemKeys(ui.exchanges, kept, setupRow, hasBlocked = ui.blocked != null, calls, needs, desk)
            val index = chatTargetKey(ui.exchanges, jump.target)?.let(keys::indexOf) ?: -1
            if (index >= 0) {
                previousScrollMarker = scrollMarker
                previousConversation = ui.conversationId
                scrollToBottomJob?.cancel()
                followingTail = false
                listState.scrollToItem(index)
                jumpHighlight = jump
                vm.consumeJump(jump)
                return@LaunchedEffect
            }
            vm.consumeJump(jump)
        }
        if (previousScrollMarker == scrollMarker) return@LaunchedEffect
        val firstEntry = previousScrollMarker == null
        val changedConversation = previousConversation != ui.conversationId
        previousScrollMarker = scrollMarker
        previousConversation = ui.conversationId
        if (changedConversation) {
            scrollToBottomJob?.cancel()
            followingTail = true
        }
        if (!firstEntry && !changedConversation && !followingTail) return@LaunchedEffect
        if (rowCount > 0) {
            if (firstEntry || changedConversation || reduceMotion) listState.scrollToItem(rowCount - 1)
            else listState.animateScrollToItem(rowCount - 1)
        }
    }
    // 流式Text增长时跟住底部；User主动向Up翻看过程时不拉回去。
    LaunchedEffect(last?.draft?.length) {
        if (last?.draft.isNullOrEmpty() || !followingTail || listState.isScrollInProgress) return@LaunchedEffect
        val layout = listState.layoutInfo
        val end = layout.totalItemsCount - 1
        val draft = layout.visibleItemsInfo.firstOrNull { it.index == end } ?: return@LaunchedEffect
        val tailGap = draft.offset + draft.size - layout.viewportEndOffset
        if (tailGap > with(density) { 240.dp.roundToPx() }) return@LaunchedEffect
        val viewport = layout.viewportEndOffset - layout.viewportStartOffset
        val offset = (draft.size - viewport + with(density) { 12.dp.roundToPx() }).coerceAtLeast(0)
        listState.scrollToItem(end, offset)
    }

    // Input栏变High(多半是Input法弹起,也可能是Attachments", "多行Input):原本跟着最NewMessages时,Conversations流一起往Up顶同样的距离,
    // Last一条仍贴着Input栏;User正往Up翻看时不动。变矮时列表到底自己会收回来。
    var lastComposerHeight by remember { mutableIntStateOf(composerHeight) }
    LaunchedEffect(composerHeight) {
        val grown = composerHeight - lastComposerHeight
        lastComposerHeight = composerHeight
        if (grown > 0 && followingTail && !listState.isScrollInProgress) listState.scrollBy(grown.toFloat())
    }

    val context = LocalContext.current

    val c = VexiaZovexTheme.colors
    val haze = remember { HazeState() }
    /** Long-pressing了的那条Messages;Menu开着(Collapse的动画放完才清掉)。 */
    var menu by remember(ui.conversationId) { mutableStateOf<MessageTarget?>(null) }
    var showAutoRead by remember(ui.conversationId) { mutableStateOf(false) }
    val canSpeak by vm.canSpeak.collectAsState()
    val reading by vm.reading.collectAsState()
    var queueActions by remember(ui.conversationId) { mutableStateOf<com.wangzan101.vexia_zovex.task.QueuedFollowUp?>(null) }
    /** 选了「Select text」的那条:它Use回系统的Long-pressing选Medium;UseConversations时清掉。 */
    var selecting by remember(ui.conversationId) { mutableStateOf<String?>(null) }
    /** Menu出现的进度:0 是None,1 是完全出来;关了动画时直接到位。 */
    val lift = remember { Animatable(0f) }
    val adaptive = LocalAdaptiveLayout.current
    val screenDocked = LocalOperationScreenDocked.current
    LaunchedEffect(adaptive) {
        menu = null
        lift.snapTo(0f)
    }
    LaunchedEffect(menu) {
        if (menu != null) {
            if (reduceMotion) lift.snapTo(1f) else lift.animateTo(1f, tween(MENU_IN_MS, easing = VexiaZovexMotion.Decelerate))
        }
    }
    LaunchedEffect(ui.pendingSharedDraft, ui.sharedDraft) {
        if (ui.pendingSharedDraft != null || ui.sharedDraft != null) {
            pendingExample = null
            fillTaskPrompt = null
            if (menu != null) {
                lift.snapTo(0f)
                menu = null
            }
        }
    }
    /** CollapseMenu:倒着放一遍出现的动画,放完再清掉;[then] 当场做。 */
    fun closeMenu(then: () -> Unit = {}) {
        then()
        scope.launch {
            if (reduceMotion) lift.snapTo(0f) else lift.animateTo(0f, tween(MENU_OUT_MS, easing = VexiaZovexMotion.Decelerate))
            menu = null
        }
    }
    val menuHost = remember(vm, ui.conversationId, selecting) {
        MessageMenuHost(selecting, vm::quote, open = { menu = it }, quoteSelection = { from, text ->
            selecting = null
            vm.addAnnotated(from, text)
        })
    }
    val menuOpen = menu != null
    /** 空Conversations:只有问候和Recommended卡片,LeftRight不套Messages列表那圈留白,由卡片自己和Input栏对齐。 */
    val emptyConversation = ui.exchanges.isEmpty() && ui.blocked == null && calls.isEmpty()
    PageBackground {
        CompositionLocalProvider(
            LocalMessageMenu provides menuHost,
            LocalResendEditedTurn provides { idx -> if (vm.editableTurn("u$idx") != null) confirmResendTurn = idx },
        ) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("chat-list").behindMenu(menuOpen) { lift.value }.voiceDim(voiceHolding, reduceMotion).hazeSource(haze),
                state = listState,
                contentPadding = with(density) {
                    PaddingValues(
                        start = if (emptyConversation) 0.dp else 16.dp, end = if (emptyConversation) 0.dp else 16.dp,
                                        top = topHeight.toDp() + 4.dp, bottom = composerHeight.toDp() + if (emptyConversation) 0.dp else 12.dp,
                    )
                },
            ) {
                if (emptyConversation) {
                    item("empty") {
                        EmptyState(ui.conversationId, Modifier.fillParentMaxHeight(), reduceMotion = reduceMotion, fieldFocused = composerFocused, onSkydive = onSkydive, onPick = pickTask)
                    }
                }
                ui.exchanges.forEachIndexed { i, ex ->
                    callMarkRows(calls.before(i), highlightKey, reduceMotion)
                    timeMarkAt(ui.exchanges, i, calls)?.let { at -> item(timeMarkKey(i)) { TimeMarkLine(at, timeMarkKey(i)) } }
                    exchange(
                        i, ex, ui.conversationId, ui.takeoverStage, vm, reduceMotion, openRun, kept,
                        highlightKey = highlightKey,
                        gapAbove = turnGapAbove(ui.exchanges, i),
                        deskCards = desk.at(i),
                        onTaskDetail = openDeskTask,
                        taskTitle = if (ex.deskReply == null) directTitle(ui.exchanges, i, conversationTitle) else " ",
                        via = viaShown(ui.exchanges, i),
                    )
                    // 「Set up」挂在发现Phone没就绪的那一轮后面;配不Up具体轮次时(Down面)照旧挂在Last
                    if (setupRow == i) item("ps$i") { PhoneSetupLine(openPhoneSetup) }
                }
                callMarkRows(calls.tail, highlightKey, reduceMotion)
                deskNeedRows(ui.deskTasks.filter { it.taskId !in desk.carded }, highlightKey, reduceMotion, vm::answerDeskTask, vm::cancelDeskTask, vm)
                if (setupRow == -1) item("phone-setup") { PhoneSetupLine(openPhoneSetup) }
                ui.blocked?.let { problems ->
                    item("blocked") {
                        NeedCard(
                            stringResource(R.string.chat_cannot_start),
                            stringResource(R.string.chat_missing, problems.joinToString(stringResource(R.string.list_sep)) { StatusCopy.banner(it).title }),
                        ) {
                            CardButton(stringResource(R.string.ok_got_it), onClick = vm::dismissBlocked)
                            CardButton(stringResource(R.string.chat_go_settings), primary = true, onClick = { vm.dismissBlocked(); openSettings() })
                        }
                    }
                }
            }
        }

        // Status栏和顶栏后面从页面底色淡出到透明:往Up滚的Content不和Time", "电量叠在一起
        val topFade = VexiaZovexTheme.colors.bg.let { bg -> remember(bg) { Brush.verticalGradient(0f to bg, 0.4f to bg, 1f to bg.copy(alpha = 0f)) } }
        Column(Modifier.behindMenu(menuOpen) { lift.value }.background(topFade).onSizeChanged { topHeight = it.height }) {
            // 悬浮玻璃三块:Left组(Menu", "New chat) / Title / Right组(通话", "More),不铺一整条
            Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)) {
                // Title按整行居Medium,不跟着两边挤
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    // LeftRight各一块玻璃,组里几个图标共用这一块底:Left边Menu + New chat,Right边通话 + More
                    GlassSurface(haze = haze, modifier = Modifier.align(Alignment.CenterStart), shape = TopBarShape) {
                        Row(Modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            // 别的Conversations里还有任务在跑(并行时):MenuRightUp角一个Small圆点,Sidebar「Running」里能切过去
                            if (!adaptive.hasNavigation || screenDocked) {
                                TopBarIcon(VexiaZovexIcons.Menu, stringResource(R.string.chat_menu), "chat-menu", badge = others.isNotEmpty(), onClick = onOpenDrawer)
                            }
                            TopBarIcon(VexiaZovexIcons.New, stringResource(R.string.chat_new), "chat-new") { vm.newConversation() }
                        }
                    }
                    GlassSurface(haze = haze, modifier = Modifier.align(Alignment.Center), shape = TopBarShape) {
                        Row(Modifier.clip(TopBarShape).clickable(role = Role.Button, onClickLabel = stringResource(R.string.chat_usage_title)) { showUsage = true }
                            .testTag("chat-usage-title").height(VexiaZovexSize.IconButton + 4.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(ChatCopy.APP_TITLE, style = VexiaZovexType.Title.copy(fontWeight = WordmarkWeight), color = c.ink, maxLines = 1)
                        }
                    }
                    GlassSurface(haze = haze, modifier = Modifier.align(Alignment.CenterEnd), shape = TopBarShape) {
                        Row(Modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            // Voice call是整段Conversations的事,入口放顶栏,不挤在Input框里
                            if (onVoiceCall != null) {
                                TopBarIcon(VexiaZovexIcons.Wave, stringResource(R.string.voicecall_menu), "chat-call", onClick = onVoiceCall)
                            }
                            ChatMoreMenu(
                                haze,
                                onRecords = { showRecords = true },
                                onTasks = { showTasks = true },
                                onAutoRead = { showAutoRead = true },
                                onCallSettings = openCallSettings,
                                onSkydive = onSkydive,
                                onExport = { showExport = true }.takeIf { ui.conversationId != null && ui.exchanges.isNotEmpty() },
                                bare = true,
                            )
                        }
                    }
                }
                if (currentProject != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        GlassSurface(haze = haze, modifier = Modifier.testTag("chat-project-pill")) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(VexiaZovexIcons.Folder, stringResource(R.string.chat_project_shared), Modifier.size(12.dp), tint = c.ink2)
                                Text(currentProject.name, style = VexiaZovexType.Hint, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            if (reading) {
                GlassSurface(haze = haze, modifier = Modifier.align(Alignment.CenterHorizontally), shape = TopBarShape) {
                    Row(
                        Modifier.clip(TopBarShape).clickable(role = Role.Button, onClick = vm::stopSpeaking)
                            .testTag("chat-stop-reading").height(VexiaZovexSize.IconButton).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(VexiaZovexIcons.Stop, null, Modifier.size(16.dp), tint = c.accent)
                        Text(stringResource(R.string.chat_stop_reading), style = VexiaZovexType.BodyStrong, color = c.accent)
                    }
                }
            }
        }

        Composer(
            Modifier.align(Alignment.BottomCenter).behindMenu(menuOpen) { lift.value }.onSizeChanged { composerHeight = it.height },
            haze = haze,
            text = input,
            draftKey = ui.conversationId,
            onText = vm::input,
            mode = ui.composer,
            hasHistory = ui.exchanges.isNotEmpty(),
            onSend = { vm.submitComposer(check) { confirmEditSave = true } },
            onStop = vm::stopAll,
            working = ui.deskTasks.any { it.inProgress } || ui.exchanges.any { it.deskReply != null && it.status == ExchangeStatus.Working },
            queued = ui.queued,
            onQueueActions = { queueActions = it },
            onCancelQueued = { id ->
                if (!vm.cancelQueued(id)) Toast.makeText(context, context.getString(R.string.follow_up_already_started), Toast.LENGTH_SHORT).show()
            },
            onEditQueued = { id -> vm.editQueued(id)?.let { editRequest++ } },
            onStartQueued = vm::startQueued,
            // 「+」所有Phone都有:Not supportedRuntime时面板里只是None附Images和Files那几项
            onPlus = {
                focusManager.clearFocus()
                keyboardController?.hide()
                showPlus = true
            },
            // 接了前台时随时能加Attachments;没接前台时Attachments跟着一件直接开跑的任务走,这条会话自己在跑任务时加不了(见 [ChatSession.canAttach])
            attachBlocked = ui.attachEnabled && !ui.importing && vm.deskFor(ui.conversationId) == null && ui.composer != ComposerMode.Idle,
            attachments = ui.attachments,
            importing = ui.importing,
            rejected = ui.rejectedAttachments,
            overLimit = ui.overLimit,
            reduceMotion = reduceMotion,
            onRemove = vm::removeAttachment,
            onDismissRejected = vm::dismissRejected,
            onFieldFocusChanged = { composerFocused = it },
            quote = ui.quote,
            onRemoveQuote = vm::removeQuote,
            onNoteQuote = vm::updateNote,
            editing = ui.editing,
            onCancelEdit = { confirmEditSave = false; vm.cancelEditMessage() },
            mainModel = ui.mainModel,
            onMainModel = { showMainModel = true },
            onResetMainModel = { vm.chooseMainModel(null) },
            voice = voice,
            // Speak的话接在已有的字后面;任务在跑时先作为补充MessagesQueue
            onVoiceText = { vm.input(HoldToTalk.join(vm.ui.value.input, it)) },
            onVoiceSend = { spoken -> vm.submitComposer(check, spoken) { confirmEditSave = true } },
            onPickSpeech = openSpeechModel,
            onOpenVoicePacks = openVoicePacks,
            steerTarget = null,
            onVoiceHolding = { voiceHolding = it },
            editRequest = editRequest,
            deskHidden = deskHidden,
            onTaskOpen = { if (!jumpToTask(it)) openDeskTask(it) },
        )

        val composerBottomDp = with(density) { composerHeight.toDp() }
        ScrollToBottomButton(
            visible = showScrollToBottom,
            onClick = {
                if (rowCount <= 0) return@ScrollToBottomButton
                scrollToBottomJob?.cancel()
                followingTail = true
                scrollToBottomJob = scope.launch {
                    scrollingToBottom = true
                    try {
                        scrollListToBottom(listState, density, reduceMotion)
                        followingTail = listState.nearTail(tailThresholdPx)
                    } finally {
                        scrollingToBottom = false
                    }
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .behindMenu(menuOpen) { lift.value }
                .voiceDim(voiceHolding, reduceMotion)
                .padding(bottom = composerBottomDp + 8.dp),
            haze = haze,
            reduceMotion = reduceMotion,
        )

        if (showMainModel) {
            MainModelSheet(
                ui = ui.mainModel,
                onPick = vm::chooseMainModel,
                onMore = openSettings,
                onDismiss = { showMainModel = false },
            )
        }
        if (showThinking) {
            ThinkingLevelDialog(ui = ui.mainModel, onPick = vm::chooseReasoningEffort, onDismiss = { showThinking = false })
        }
        if (showPlus) {
            ChatPlusSheet(
                selected = ui.attachments,
                canAttach = ui.attachEnabled,
                mainModel = ui.mainModel,
                onMainModel = { showPlus = false; showMainModel = true },
                onThinking = { showPlus = false; showThinking = true },
                onDismiss = { showPlus = false },
                onPicked = { uris ->
                    vm.attach(uris, ui.conversationId)
                    showPlus = false
                },
                onToggle = vm::toggleAttachment,
                onFull = { Toast.makeText(context, AttachCopy.FULL, Toast.LENGTH_SHORT).show() },
                onDeviceFiles = {
                    showPlus = false
                    deviceBrowserConversation = vm.libraryTargetConversation()
                },
                onPaste = {
                    val pasted = readClipboardText(context)
                    if (pasted.isNullOrBlank()) {
                        Toast.makeText(context, context.getString(R.string.plus_clipboard_empty), Toast.LENGTH_SHORT).show()
                    } else {
                        showPlus = false
                        val now = vm.ui.value.input
                        vm.input(if (now.isEmpty()) pasted else now.trimEnd() + "\n" + pasted)
                        editRequest++
                    }
                },
                onTeach = if (ui.composer == ComposerMode.Idle) ({
                    showPlus = false
                    onOpenTeach(vm.ui.value.input.trim())
                }) else null,
                tasks = recommendedTasks,
                onPickTask = { showPlus = false; pickTask(it) },
                onPickSkill = { skill ->
                    showPlus = false
                    val prefix = context.getString(R.string.plus_skill_directive, skill.display)
                    vm.input(prefix + vm.ui.value.input)
                    editRequest++
                },
            )
        }

        // 面板里的「the current model」跟着本Conversations在Main model入口里存的Choose走,和这个ConversationsDown一次任务用的一致
        if (showUsage) ConversationUsageSheet(ui.conversationId, onDismiss = { showUsage = false }, onOpenUsage = openUsage,
            mainOverride = ui.mainModel.override)
    if (showExport) {
        ui.conversationId?.let { id ->
            ExportConversationDialog(id, ChatCopy.title(ui.exchanges), onDismiss = { showExport = false })
        }
    }
    if (showRecords) {
        CallRecordsSheet(
            callLog, current = callLog.lastOrNull { it.endMs == null }?.id.orEmpty(),
            onPick = { call -> showRecords = false; ui.conversationId?.let { vm.openConversationAt(it, ChatTarget.Call(call)) } },
            onDismiss = { showRecords = false },
        )
    }
    if (showTasks) {
        val items = remember(ui.exchanges, ui.deskTasks) { deskTaskItems(ui.exchanges, ui.deskTasks) }
        val titles by produceState(emptyMap<String, String>(), items) { value = vm.deskTaskTitles(items.map { it.taskId }) }
        DeskTasksSheet(items, titles, onPick = { showTasks = false; openDeskTask(it.taskId) }, onDismiss = { showTasks = false })
    }

        if (!screenDocked) AgentPip(
            pip = pip,
            frame = frame,
            webContent = webContent,
            pipInput = pipInputLive,
            soundOn = pipSoundOn.collectAsState().value,
            reduceMotion = reduceMotion,
            topInset = topHeight.toFloat(),
            bottomInset = composerHeight.toFloat(),
            onExpand = { if (deskPip != null) deskPipExpanded = deskPip.taskId else vm.expandPip() },
            onCollapse = { if (deskPip != null) deskPipExpanded = null else vm.collapsePip() },
            // 关掉Small画面:这个任务Until前只剩RightDown角的Small按钮;Notes一句还能去哪看
            onClose = {
                if (deskPip != null) {
                    deskPipClosed = deskPipClosed + deskPip.taskId
                    deskPipExpanded = null
                } else vm.closePip()
                Toast.makeText(context, context.getString(R.string.pip_closed_hint), Toast.LENGTH_SHORT).show()
            },
            onReopen = { if (deskPip != null) deskPipClosed = deskPipClosed - deskPip.taskId else vm.reopenPip() },
            onToggleSound = { if (deskPip != null) vm.togglePipSoundIn(deskPip.taskId) else vm.togglePipSound() },
            // Needs you时点Small窗:Collapse,滚到Needs you的那张卡片。Vexia Zovex On it的事滚到它的问题卡(None就Open它的过程Records);
            // 自己的任务的卡片在Last一问一答里,它后面只可能还有Files卡片和Set up那一行
            onAttention = {
                if (deskPip != null) {
                    deskPipExpanded = null
                    if (!jumpToTask(deskPip.taskId)) openDeskTask(deskPip.taskId)
                } else {
                    vm.attendPip()
                    val count = listState.layoutInfo.totalItemsCount
                    val after = (if (last?.files?.isNotEmpty() == true) 1 else 0) + (if (setupRow == ui.exchanges.lastIndex || setupRow == -1) 1 else 0)
                    val card = count - 1 - after
                    if (card >= 0) scope.launch { if (reduceMotion) listState.scrollToItem(card) else listState.animateScrollToItem(card) }
                }
            },
            label = pipLabel,
        )

        if (showAutoRead) {
            val current = remember(ui.conversationId) { vm.conversationSettings().autoRead }
            fun option(value: Boolean?, label: String) = SheetAction(label, icon = if (value == current) VexiaZovexIcons.Check else null) {
                vm.chooseAutoRead(value)
            }
            ActionSheet(
                stringResource(R.string.chat_auto_read),
                listOf(
                    option(null, stringResource(R.string.chat_auto_read_default)),
                    option(true, stringResource(R.string.chat_auto_read_on)),
                    option(false, stringResource(R.string.chat_auto_read_off)),
                ),
                onDismiss = { showAutoRead = false },
            )
        }

        queueActions?.let { item ->
            ActionSheet(
                ChatCopy.plainTitle(item.text),
                buildList {
                    if (editableSteer(item.text)) add(SheetAction(stringResource(R.string.follow_up_edit)) {
                        vm.editQueued(item.id)?.let { editRequest++ }
                    })
                    add(SheetAction(stringResource(R.string.follow_up_cancel), destructive = true) {
                        if (!vm.cancelQueued(item.id)) Toast.makeText(context, context.getString(R.string.follow_up_already_started), Toast.LENGTH_SHORT).show()
                    })
                },
                onDismiss = { queueActions = null },
            )
        }

        // Long-pressingMessages的Menu盖在最Up面:Copy纯Text;Quoted放到Input框Up方;Select text让那条Use回系统的Long-pressing选Medium;
        // 已经答完的一轮还能Branch from here
        menu?.let { m ->
            fun missingHistoryDetails() = vm.branchCopy.value?.missingHistoryFiles.orEmpty().map { name ->
                context.getString(R.string.chat_retry_missing, name)
            }
            val pending = withdrawableSteer(ui.exchanges, m.key)
            val canEdit = input.isBlank() && ui.quote == null && ui.attachments.isEmpty() && !ui.importing
            val branchTurn = vm.branchTurn(m.key)
            val retryTurn = vm.retryTurn(m.key)
            val editableUser = vm.editableTurn(m.key)
            MessageMenu(
                m, progress = { lift.value },
                onSaveTask = if (recommendationStore != null && m.from == QuoteMessage.From.You && m.text.isNotBlank()) ({
                    closeMenu { saveTaskPrompt = m.text }
                }) else null,
                onCopy = { closeMenu { copyMessage(context, m.text) } },
                onRead = if (canSpeak && m.text.isNotBlank() && readableReply(ui.exchanges, m.key)) ({
                    closeMenu { vm.speak(m.text) }
                }) else null,
                onQuote = { closeMenu { menuHost.quote(m.from, m.text) } },
                onSelect = {
                    closeMenu {
                        selecting = m.key
                        Toast.makeText(context, context.getString(R.string.chat_select_hint), Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { closeMenu() },
                onBranch = branchTurn?.let { turn -> {
                    closeMenu {
                        scope.launch {
                            val id = vm.branchFrom(turn)
                            val copy = vm.branchCopy.value
                            val missing = missingHistoryDetails()
                            if (id != null && missing.isNotEmpty() && vm.ui.value.conversationId == id) {
                                branchFileNotice = id to missing.joinToString("\n")
                            } else {
                                val message = when {
                                    id == null -> R.string.chat_branch_failed
                                    copy?.truncated == true || missing.isNotEmpty() -> R.string.chat_branch_attachments_skipped
                                    else -> R.string.chat_branch_done
                                }
                                Toast.makeText(context, context.getString(message), Toast.LENGTH_SHORT).show()
                            }
                            vm.clearBranchCopy()
                        }
                    }
                } },
                onBranchRetry = retryTurn?.let { turn -> {
                    closeMenu {
                        scope.launch {
                            val result = vm.branchBefore(turn)
                            val missing = missingHistoryDetails()
                            val message = when {
                                result == null -> R.string.chat_branch_failed
                                result.needsReattach -> R.string.chat_branch_attachments_readd
                                vm.branchCopy.value?.truncated == true -> R.string.chat_branch_attachments_skipped
                                else -> R.string.chat_branch_done
                            }
                            if (result != null && (result.failures.isNotEmpty() || missing.isNotEmpty()) && vm.ui.value.conversationId == result.conversationId) {
                                val details = result.failures.map { failure ->
                                    val reason = when (failure.status) {
                                        com.wangzan101.vexia_zovex.chat.RetryAttachmentStatus.MISSING -> R.string.chat_retry_missing
                                        com.wangzan101.vexia_zovex.chat.RetryAttachmentStatus.OVER_LIMIT -> R.string.chat_retry_limit
                                        else -> R.string.chat_retry_failed
                                    }
                                    context.getString(reason, failure.path.substringAfterLast('/'))
                                }
                                val screenHint = if (result.screenNeedsReattach) listOf(context.getString(R.string.chat_branch_attachments_readd)) else emptyList()
                                branchFileNotice = result.conversationId to (missing + details + screenHint).joinToString("\n")
                            } else if (result == null || vm.ui.value.conversationId == result.conversationId) {
                                Toast.makeText(context, context.getString(message), Toast.LENGTH_SHORT).show()
                            }
                            vm.clearBranchCopy()
                        }
                    }
                } },
                onEdit = when {
                    pending != null && canEdit && editableSteer(pending.text) -> ({ closeMenu {
                        vm.editSteer(pending.id)?.let { editRequest++ }
                    } })
                    pending == null && editableUser != null -> ({ closeMenu {
                        if (vm.startEditMessage(editableUser)) editRequest++
                    } })
                    else -> null
                },
                onWithdraw = pending?.let { n -> ({ closeMenu { vm.withdrawSteer(n.id) } }) },
            )
        }
    }

    branchFileNotice?.takeIf { it.first == ui.conversationId }?.let { (_, details) ->
        VexiaZovexDialog(
            onDismissRequest = { branchFileNotice = null },
            title = { Text(stringResource(R.string.chat_branch_attachments_skipped)) },
            text = { Text(details) },
            confirmButton = { TextButton({ branchFileNotice = null }) { Text(stringResource(R.string.ok_got_it)) } },
        )
    }

    if (confirmEditSave) ui.editing?.let { editing ->
        VexiaZovexDialog(
            onDismissRequest = { confirmEditSave = false },
            title = { Text(stringResource(R.string.chat_edit_save_title)) },
            text = {
                Text(
                    stringResource(
                        if (editing.hasLaterTurns) R.string.chat_edit_resend_warning_later
                        else R.string.chat_edit_resend_warning_reply,
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    confirmEditSave = false
                    vm.saveEditAndResend(check)
                }) { Text(stringResource(R.string.chat_edit_save_and_resend)) }
            },
            dismissButton = {
                TextButton({
                    confirmEditSave = false
                    vm.saveEditOnly()
                }) { Text(stringResource(R.string.chat_edit_save_only)) }
            },
        )
    }

    confirmResendTurn?.let { turnIndex ->
        val hasLater = turnIndex < ui.exchanges.lastIndex
        VexiaZovexDialog(
            onDismissRequest = { confirmResendTurn = null },
            title = { Text(stringResource(R.string.chat_resend_edited_title)) },
            text = {
                Text(
                    stringResource(
                        if (hasLater) R.string.chat_edit_resend_warning_later
                        else R.string.chat_edit_resend_warning_reply,
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    confirmResendTurn = null
                    vm.resendEditedTurn(turnIndex, check)
                }) { Text(stringResource(R.string.chat_edited_resend)) }
            },
            dismissButton = {
                TextButton({ confirmResendTurn = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    saveTaskPrompt?.let { prompt ->
        recommendationStore?.let { store ->
            RecommendedTaskDialog(store, initial = null, onDismiss = { saveTaskPrompt = null }, seedPrompt = prompt)
        }
    }

    fillTaskPrompt?.let { prompt ->
        TaskFillDialog(fillTaskTitle, prompt, onDismiss = { fillTaskPrompt = null }, onFill = { filled ->
            fillTaskPrompt = null
            fillDraft(filled)
        })
    }

    pendingExample?.let { example ->
        VexiaZovexDialog(
            onDismissRequest = { pendingExample = null },
            title = { Text(stringResource(R.string.chat_example_replace_title)) },
            text = { Text(stringResource(R.string.chat_example_replace_body)) },
            confirmButton = {
                TextButton(
                    onClick = { vm.input(example); pendingExample = null },
                    Modifier.testTag("confirm-replace-draft"),
                ) { Text(stringResource(R.string.chat_example_replace_action)) }
            },
            dismissButton = { TextButton({ pendingExample = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (ui.pendingSharedDraft != null) {
        VexiaZovexDialog(
            onDismissRequest = vm::cancelPendingSharedDraft,
            title = { Text(stringResource(R.string.chat_example_replace_title)) },
            text = { Text(stringResource(R.string.share_draft_replace_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!vm.confirmPendingSharedDraft()) {
                            Toast.makeText(context, R.string.share_draft_failed, Toast.LENGTH_SHORT).show()
                        }
                    },
                    Modifier.testTag("confirm-replace-shared-draft"),
                ) { Text(stringResource(R.string.chat_example_replace_action)) }
            },
            dismissButton = {
                TextButton(
                    onClick = vm::cancelPendingSharedDraft,
                    Modifier.testTag("cancel-replace-shared-draft"),
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** Send键与「Let go to send」共用入口。先填入转写，再按Submit时的EditStatus处理。 */
internal fun ChatViewModel.submitComposer(check: Prerequisites.Check, spoken: String? = null, confirmEdit: () -> Unit) {
    if (spoken != null) input(HoldToTalk.join(ui.value.input, spoken))
    val current = ui.value
    val editing = current.editing
    when {
        editing == null -> send(current.input, check)
        sending.editBlocked() -> return
        !hasPendingEditChanges() -> saveEditOnly()
        editing.hasReply || editing.hasLaterTurns -> confirmEdit()
        else -> saveEditAndResend(check)
    }
}

/** Last一项可能是一段很长的答复，仅仅看到它的开头不代表User正在看末尾。 */
private fun LazyListState.nearTail(thresholdPx: Int): Boolean {
    val layout = layoutInfo
    val end = layout.totalItemsCount - 1
    val tail = layout.visibleItemsInfo.firstOrNull { it.index == end } ?: return false
    return tail.offset + tail.size - layout.viewportEndOffset <= thresholdPx
}

// ---------- 空Conversations ----------

/** 跳到一张任务卡片后的短暂High亮:哪个Conversations", "哪一行;[at] 让连点同一张也重New计时。 */
private data class CardFlash(val conversationId: String?, val key: String, val at: Long)

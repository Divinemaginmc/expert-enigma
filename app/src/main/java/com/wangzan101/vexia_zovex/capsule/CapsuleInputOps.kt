package com.wangzan101.vexia_zovex.capsule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.UserScreenSend
import java.util.UUID
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.phone.a11y.MainScreenCapture
import com.wangzan101.vexia_zovex.cap.phone.a11y.awaitOverlaysGone
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.core.screen.user.CapturedScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.chat.ui.FollowUpMode
import com.wangzan101.vexia_zovex.chat.ui.ScreenCopy
import com.wangzan101.vexia_zovex.chat.ui.screenThumbnail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.IME_GONE_MS
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.IME_POLL_MS

// 胶囊:Input框", "Send与截屏附图
/** 点了Input框:这时才让浮层能接收键盘,Input法对着它弹出。 */
internal fun CapsuleController.openInput() {
    if (inputUi.open) return
    cardWindow?.setFocusable(true)
    inputUi = inputUi.copy(open = true)
}

/** CollapseInput框,立刻把焦点还给Down面的 App。 */
internal fun CapsuleController.closeInput() {
    if (!inputUi.open) return
    inputUi = inputUi.copy(open = false)
    cardWindow?.setFocusable(false)
}

/** Back键:先CollapseInput框,再关放Large的画面,LastCollapse卡片。在填Saved tasks的空([FillCard])时直接Collapse卡片,和点外面一样。 */
internal fun CapsuleController.back() {
    when {
        savedFill != null && expanded -> collapse()
        inputUi.open -> closeInput()
        zoomed -> zoom(false)
        expanded -> collapse()
    }
}

/** 放LargeorClose screen;放Large时卡片不能拖(NoneTitle栏)。 */
internal fun CapsuleController.zoom(on: Boolean) {
    zoomed = on
    applyDrag()
}

/**
 * SendInput框里的话,和在Conversations页里发的走同一条路(都记进那个Conversations):在跑", "等条件时插话给它,
 * Vexia Zovex 问You时作为Answer,办完后在同一个Conversations里接着Speak,空闲时接着Recent的Conversationsor开New chat;后两种之后卡片跟着那个Conversations的任务看Answer。
 */
internal fun CapsuleController.send() {
    // 在教 Vexia Zovex:Input框里的话原样留着,不清掉", "不发
    if (sendBlocked()) return
    val text = inputUi.draft.trim()
    val shot = inputUi.screen?.shot
    val c = card ?: return
    val kind = CapsuleCards.input(c)?.kind ?: return
    if (text.isEmpty() && shot == null) return
    val mode = inputUi.followUpMode
    inputUi = CardInputUi()
    cardWindow?.setFocusable(false)
    if (shot != null) deliver(c, kind, shot, text, mode) else submit(c, kind, text, CapsuleCards.conversationOf(c), mode)
    refresh()
}

/** 在教 Vexia Zovex 时不发:Notes一句,Back true。 */
internal fun CapsuleController.sendBlocked(): Boolean {
    val app = context.applicationContext as? com.wangzan101.vexia_zovex.VexiaZovexApp
    if (app != null && app.teachReady && app.teach.blocksTasks()) {
        android.widget.Toast.makeText(context, com.wangzan101.vexia_zovex.i18n.tr(com.wangzan101.vexia_zovex.R.string.teach_blocked_task), android.widget.Toast.LENGTH_LONG).show()
        return true
    }
    return false
}

/** 按Input框此刻交给谁([kind])Send [text];FromSpeak时进 [conversationId](为 null 时New开一个)。 */
internal fun CapsuleController.submit(c: CardView, kind: CardInputKind, text: String, conversationId: String?, mode: FollowUpMode = FollowUpMode.Steer) {
    val run = when (c) {
        is CardView.Detail -> c.run.run
        is CardView.Chat -> c.run?.run
        is CardView.Kept -> null
    }
    when (kind) {
        CardInputKind.Steer -> run?.let {
            if (mode == FollowUpMode.Queue) {
                TaskService.enqueueFollowUp(context, it.conversationId, UUID.randomUUID().toString(), text)
            } else {
                TaskService.start(context, text, it.conversationId, messageId = UUID.randomUUID().toString())
            }
        }
        CardInputKind.Answer -> run?.let { TaskService.answer(context, text, it.key) }
        CardInputKind.Continue -> run?.let { startIn(it.conversationId, text) }
        CardInputKind.Start -> {
            startIn(conversationId ?: ConversationStore.shared(context).newConversation(), text)
            // 扇形入口指定的那张用完了:卡片接着 [follow] 看Answer
            pinned = null
        }
    }
}

/**
 * 截Down的屏幕连同附言 [words] Send:先存进这句话要去的那个Conversations(New chat这时就定Down编号),
 * 再写成带屏幕的一句话([UserScreenMessage])照常Send;存不Down就不发。
 */
internal fun CapsuleController.deliver(c: CardView, kind: CardInputKind, shot: CapturedScreen, words: String, mode: FollowUpMode = FollowUpMode.Steer) =
    UserScreenSend.send(
        context, scope, shot, words,
        conversationId = { CapsuleCards.conversationOf(c) ?: ConversationStore.shared(context).newConversation() },
        onExpired = { inputUi = inputUi.copy(screen = null) },
    ) { text, conversationId ->
        submit(c, kind, text, conversationId, mode)
        refresh()
    }

/**
 * Reading the screen的「Send屏幕」Actions:Expand [expand] 会Open的那张卡片,把此刻的屏幕挂到现有Input框的PreviewUp。
 * 这里只截屏和填 [PendingScreen],不Save进Conversations", "不Submit;User检查Preview后按现有Send键,才由 [send] 调 [deliver]。
 * 那张卡片NoneInput框(要You接管", "Approve)时None地方Preview,就和 [expand] 一样只Expand。
 * 扇形的「Ask about this screen」给了 [into]:就是那张Chat卡片(有任务在进行时是New chat,见 [launchTarget]),不再按 [CapsuleCards.of] 挑。
 */
internal fun CapsuleController.previewScreen(into: CardView.Chat? = null) {
    val v = view ?: return
    if (capturing) return
    scope.launch {
        if (into == null && (v.kind == CapsuleKind.Idle || v.kind == CapsuleKind.Notice)) idle = loadIdle()
        val target = into ?: CapsuleCards.of(model.cardRuns(), follow, idle)
        val kind = target?.let(CapsuleCards::input)?.kind
        if (target == null || kind == null) {
            expand()
            return@launch
        }
        if (into != null) pinned = into else CapsuleCards.conversationOf(target)?.let { follow = it }
        open()
        refresh()
        val shot = captureScreen() ?: return@launch
        val thumb = withContext(Dispatchers.Default) { shot.jpeg?.let(::screenThumbnail) }
        if (expanded) inputUi = inputUi.copy(screen = PendingScreen(shot, thumb))
    }
}

/** 卡片里的截屏按钮:截Down来挂在Input框Up面,补不补一句都行。 */
internal fun CapsuleController.captureForCard() {
    if (capturing) return
    scope.launch {
        val shot = captureScreen() ?: return@launch
        val thumb = withContext(Dispatchers.Default) { shot.jpeg?.let(::screenThumbnail) }
        if (expanded) inputUi = inputUi.copy(screen = PendingScreen(shot, thumb))
    }
}

/**
 * 藏起 Vexia Zovex 自己的All浮层后截Down主屏。普通截屏截完就把浮层放回来;
 * Capture a region要拿着这一帧去框选,[keepHidden] 时由Back的 [FreshShot.conceal] 负责Restore。
 * 前台是 Vexia Zovex 自己", "没Grant", "截不到时为 null,浮层已经Restore。
 */
internal suspend fun CapsuleController.takeFreshShot(keepHidden: Boolean): FreshShot? {
    val service = windowOn ?: return null
    if (window == null || cardWindow == null) return null
    if (inputUi.open) {
        closeInput()
        withTimeoutOrNull(IME_GONE_MS) { while (imeTop != null) delay(IME_POLL_MS) }
    }
    val store = (context.applicationContext as VexiaZovexApp).appAccess
    val strict = store.current().blocked.isNotEmpty()
    val sources = MainScreenCapture.sourcePackages(service, strict) ?: return null
    if (context.packageName in sources) return null
    for (pkg in sources) {
        if (!store.current().canShare(pkg) && !com.wangzan101.vexia_zovex.cap.phone.a11y.requestScreenShare(service, store, pkg, appLabel(pkg))) return null
    }
    val conceal = service.overlays().conceal()
    var keep = false
    try {
        // 扇形刚Collapse时可能还在屏幕Up;conceal 把还Show的窗口藏起来后,等它们真的Down去再截
        awaitOverlaysGone(listOf(arcWindow, window, cardWindow, panelWindow))
        service.overlays().awaitFrames()
        // 禁用了 App 时,截之前", "截之后各核对一次窗口没Use", "仍然可以Share;没禁用就None核对
        fun changed() = strict && (MainScreenCapture.sourcePackages(service, true) != sources || sources.any { !store.current().canShare(it) })
        if (changed()) return null
        val (shot, read) = MainScreenCapture.shoot(service)
        if (changed()) {
            (shot as? ScreenAccessibility.MainShot.Ok)?.bitmap?.recycle()
            return null
        }
        val result = FreshShot(sources, service.overlays().area(), shot, read, if (keepHidden) conceal else null)
        keep = keepHidden
        return result
    } finally {
        if (!keep) conceal.restore()
    }
}

/**
 * 截DownUser此刻的屏幕:Input框开着先Collapse(等Input法Down去),浮层藏起来", "真的从屏幕UpDown去了再截,截完马Up出来", "一颗Up闪一Down;
 * 再在BackgroundEdit屏Up的字。前台是 Vexia Zovex 自己", "截不到时为 null。
 */
internal suspend fun CapsuleController.captureScreen(): CapturedScreen? {
    val service = windowOn ?: return null
    capturing = true
    try {
        val fresh = takeFreshShot(keepHidden = false) ?: return null
        flash++
        wake()
        val area = fresh.area
        val r = MainScreenCapture.build(service, fresh.shot, fresh.read, area.insetTop, area.insetBottom) { ConfirmationNotifier.appLabel(context, it) }
        val store = (context.applicationContext as VexiaZovexApp).appAccess
        if (store.current().blocked.isNotEmpty() &&
            (fresh.sources.any { !store.current().canShare(it) } || MainScreenCapture.sourcePackages(service, true) != fresh.sources)) return null
        val captured = (r as? MainScreenCapture.Result.Captured)?.shot ?: return null
        return CapturedScreen(captured.jpeg, captured.screen, fresh.sources)
    } finally {
        capturing = false
        syncWindowVisibility()
        syncPanelWindow()
    }
}

/** 一次静默截屏。[conceal] 非空时浮层还藏着,用完要Restore。 */
internal class FreshShot(
    val sources: Set<String>,
    val area: com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayArea,
    val shot: ScreenAccessibility.MainShot,
    val read: com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenRead?,
    val conceal: com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayConceal?,
)

/**
 * 在Conversations [conversationId] 里FromSpeak [text];别的任务在跑时排Up,不丢。卡片接着跟这个Conversations;
 * 空闲卡片也Change成接着这个Conversations(New开的ConversationsTitle就是这句话),并把它记为CurrentConversations,Down次Expand重读空闲卡片时还是它。
 */
internal fun CapsuleController.startIn(conversationId: String, text: String) {
    TaskService.start(context, text, conversationId)
    follow = conversationId
    CapsuleIdle.started(ConversationStore.shared(context), conversationId)
    idle = idle?.let { CardView.Chat(conversationId, title = if (it.target == conversationId) it.title else ScreenCopy.plain(text)) }
}

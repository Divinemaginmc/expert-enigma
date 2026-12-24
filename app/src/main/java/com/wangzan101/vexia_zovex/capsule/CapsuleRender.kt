package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.view.Gravity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayPlacement
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayWindow
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Snapshot
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.TAG

// 胶囊:按Status渲染窗口", "显隐同步与复位
internal fun CapsuleController.render(s: Snapshot) {
    last = s
    val service = s.service
    if (windowOn != null && windowOn !== service) {
        regionSession.end()
        talk.abort()
        window = null
        cardWindow = null
        panelWindow = null
        arcWindow = null
        arcOpen = false
        arcClosing = false
        arcFoot = null
        windowOn = null
    }
    val inputs = CapsuleInputs(
        s.runs, s.mode, s.vexia_zovexInForeground, screenInteractive = !s.locked,
        serviceAvailable = service != null && service !== failedOn, cardOpen = expanded, kept = s.kept, fullscreen = s.fullscreen,
        notices = s.notices, viewing = s.viewing,
    )
    val shown = model.update(inputs, System.currentTimeMillis()) as? CapsuleView.Shown
    schedule(model.nextChangeAt)
    if (shown == null || service == null) {
        val suppressed = s.mode == CapsuleMode.Off || service == null || service === failedOn ||
            s.fullscreen || s.vexia_zovexInForeground || s.locked
        hide(clearLastLook = s.mode == CapsuleMode.Off || !suppressed)
        return
    }
    // App 已交到You手Up:顶部那一条代替卡片
    if (shown.kind == CapsuleKind.HandedOver) resetCard()
    view = shown
    // 扇形开着时变成急事(or App 交到You手Up):扇形直接Collapse(不放动效),胶囊马Up照Now的Look出来
    if (CapsuleLauncher.closesOnChange(arcOpen, shown.kind)) closeArc(instant = true)
    // 变成急事:入口指定的那张让开,卡片照常挑出那件事(急事排在最前)
    if (shown.kind.needsYou) {
        pinned = null
        savedList = false
        savedFill = null
    }
    card = if (expanded) pinned ?: CapsuleCards.of(model.cardRuns(), follow, idle, s.kept) else null
    // 卡片里Expand着哪个Conversations(不是被Saved tasks列表", "填写框盖着),它办完的结果就算看过了,扇形里不再留「看结果」
    if (!savedList && savedFill == null) (card as? CardView.Chat)?.let(CapsuleCards::conversationOf)?.let(model::viewed)
    if (expanded && card == null) resetCard()
    updateThread(card as? CardView.Chat, s.runs)
    // Use成了NoneInput框的Content(例如变成Needed your OK):Input框Collapse,焦点还给Down面的 App
    if (inputUi.open && card?.let(CapsuleCards::input) == null) closeInput()
    val detail = card as? CardView.Detail
    val keptCard = card as? CardView.Kept
    if (keptCard != null) watchKept(keptCard.page.id)
    else watchPreview(detail?.takeIf { CapsuleCards.showsScreen(it.content) }?.run?.run?.key)
    val nowLook = CapsuleLook.of(shown)
    val previousLook = look
    val wakeOnShow = CapsuleEdge.shouldWake(
        hideAtEdge = s.hideAtEdge,
        visible = previousLook != null,
        previous = previousLook ?: lastLook,
        current = nowLook,
    )
    look = nowLook
    if (wakeOnShow) wake() else fade()
    val w = window ?: openWindows(service)
    if (w == null) {
        fadeJob?.cancel()
        look = null
        lastActive = 0L
        edgeHidden = false
        view = null
        card = null
        _showing.value = false
        return
    }
    lastLook = nowLook
    applyDrag()
    place()
    // 扇形开着:按New的Look重拼(进度变了", "办完了),按钮数变了Location跟着重摆;正在Collapse时不动,让它缩完
    if (arcOpen && !arcClosing) layoutArc()
    _showing.value = true
}

/** 加Up几个窗口(先一颗的,再卡片的,扇形在最Up面);有一个加不Up就都不要,退回Notifications。 */
internal fun CapsuleController.openWindows(service: ScreenAccessibility): OverlayWindow? {
    val overlays = service.overlays()
    // 面板先加,在一颗Down面:按着Talk时压暗的那层不盖住胶囊
    val panel = overlays.open(OverlayPlacement(Gravity.TOP or Gravity.LEFT), touchable = false) { VoicePanelOverlay() }
    // WorksShow的一颗:点在它外面Collapse贴边(半圆Status", "卡片/扇形开着时由 [CapsuleEdge.shouldTuckOnOutside] 挡掉)
    val ball = overlays.open(OverlayPlacement(Gravity.TOP or Gravity.RIGHT), onOutside = ::outside, allowOffscreen = true) { CapsuleOverlay() }
    val cardW = ball?.let { overlays.open(OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL), ::outside) { CardOverlay() } }
    // 扇形一块窗口:点在它外面Collapse扇形(没开时什么都不做)
    val arcW = cardW?.let { overlays.open(OverlayPlacement(Gravity.TOP or Gravity.LEFT), ::closeArc) { ArcOverlay() } }
    if (ball == null || cardW == null || arcW == null) {
        ball?.close()
        cardW?.close()
        panel?.close()
        failedOn = service
        VexiaZovexLog.w(TAG, "capsule overlay unavailable, falling back to notifications")
        return null
    }
    window = ball
    cardWindow = cardW
    arcWindow = arcW
    panelWindow = panel
    windowOn = service
    syncWindowVisibility()
    // New加的面板窗口先藏起来:没在Talk时它不该在屏幕Up留任何东西
    syncPanelWindow()
    for (it in listOf(ball, cardW)) it.onResize(::place)
    ball.onTouch {
        // Replacing the half-circle on ACTION_DOWN would turn the same touch into a full-ball click.
        if (!edgeHidden) wake()
    }
    cardW.onTouch { wake() }
    cardW.onBack(::back)
    watchIme(service)
    return ball
}

internal fun CapsuleController.refresh() {
    last?.let(::render)
}

/**
 * Conversations [id] 删掉了:它刚Until的任务马Up从胶囊和卡片Up拿掉,卡片不再接着它(刚在卡片里发了话的;空闲卡片接着的,
 * Expand着时Use成开New chat的那张),Expand着的卡片按 [CapsuleCards.of] 重挑(什么都None就Collapse)。删Conversations先停掉它的任务", "
 * 等它收尾(最多 15 秒)再删Records,所以这时它的任务一般已经Until;等不到收尾的,or者收尾以后", "删Records之前又在卡片里接着Speak的
 * (会在这个Conversations里开一件New任务),之后存进的那一轮会把Conversations重New起来,胶囊照常Show它。
 */
internal fun CapsuleController.forget(id: String) {
    model.forget(id)
    if (follow == id) follow = null
    if (idle?.conversationId == id) idle = if (expanded) CardView.Chat(null) else null
    if (pinned?.conversationId == id) pinned = CardView.Chat(null)
    refresh()
}

internal fun CapsuleController.hide(clearLastLook: Boolean = false) {
    // 框选的冻结帧不归胶囊的窗口管,胶囊Down去时一起关掉,否则会盖在锁屏", "IncomingUp,capturing 也复不了位
    regionSession.end()
    snap?.cancel()
    fadeJob?.cancel()
    look = null
    if (clearLastLook) lastLook = null
    lastActive = 0L
    imeJob?.cancel()
    imeJob = null
    imeTop = null
    cardImeTop = null
    dragging = false
    tucking = false
    tuckJob?.cancel()
    tuckPending = false
    revealInstant = false
    edgeHidden = false
    talk.abort()
    talkIdle = null
    talkInto = null
    noteJob?.cancel()
    note = null
    window?.close()
    window = null
    cardWindow?.close()
    cardWindow = null
    panelWindow?.close()
    panelWindow = null
    arcWindow?.close()
    arcWindow = null
    launchJob?.cancel()
    launchJob = null
    arcOpen = false
    arcClosing = false
    arcFoot = null
    windowOn = null
    view = null
    resetCard()
    card = null
    _showing.value = false
}

internal fun CapsuleController.resetCard() {
    expanded = false
    closing = false
    cardOut = false
    launching = false
    syncWindowVisibility()
    follow = null
    pinned = null
    savedList = false
    savedFill = null
    zoomed = false
    cardHandle = null
    closeInput()
    inputUi = inputUi.collapsed()
    watchPreview(null)
    updateThread(null, emptyList())
}

/** 几个窗口交替时显式显隐;空Content只负责排版,不承担把系统窗口旧帧撤Down屏幕的职责。扇形窗口在扇形开着", "Collapse动效放完前Show。 */
internal fun CapsuleController.syncWindowVisibility() {
    val visible = capsuleWindowVisibility(expanded, cardOut, closing, arcOpen, arcClosing, launching)
    window?.setVisible(visible.capsule)
    cardWindow?.setVisible(visible.card)
    arcWindow?.setVisible(arcOpen)
}

/**
 * Talk面板窗口:在Speak时铺满整屏(压暗背后)", "才显出来;Collapse时先显式设为不可见再缩回NoneLargeSmall。
 * 和一颗", "卡片一样,不能拿空Content和零尺寸当作已经不可见:Compose ContentClear后可能不再出New帧,
 * 系统画布Up会留着Last一帧「Converting…」,面板看Up去就卡在屏幕Up了。
 */
internal fun CapsuleController.syncPanelWindow() {
    val w = panelWindow ?: return
    // 扇形「Talk」None手指按着,面板Up的「Cancel」要点得到:这时面板接触摸(压暗的那层也接住,不传给Down面的 App);
    // Long-pressingTalk时手指那一串在一颗Up,面板仍不接
    w.setTouchable(talkCancellable())
    if (talk.active) {
        w.setFullScreen(true)
        w.setVisible(true)
    } else {
        w.setVisible(false)
        w.setFullScreen(false)
    }
}

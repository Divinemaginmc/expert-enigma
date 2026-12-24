package com.wangzan101.vexia_zovex.capsule

import android.animation.ValueAnimator
import android.view.Gravity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.graphics.Rect
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayPlacement
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.EDGE_MARGIN_DP
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.TOP_GAP_DP
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.PILL_DP
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.BALL_DP
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.SLIVER_DP
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.BAR_DP
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.SNAP_MS

// 胶囊:Location计算", "拖动与贴边
/** 能摆的范围;[ime] 为 true 时让开Input法([at],Default是此刻的Input法Up边)。 */
internal fun CapsuleController.area(ime: Boolean = true, at: Int? = imeTop): DockArea? = windowOn?.overlays()?.area()?.let {
    val room = room()
    DockArea.of(it, margin = dp(EDGE_MARGIN_DP), gap = dp(TOP_GAP_DP), room = room)
        .let { a -> if (ime) a.above(at, dp(TOP_GAP_DP), room) else a }
}

/** 卡片用的范围:让开这一轮Input法Maximum的Look;拼音候选行出来", "收回去时卡片不跟着变High矮", "UpDown挪。 */
internal fun CapsuleController.cardArea(): DockArea? = area(at = cardImeTop)

internal fun CapsuleController.room() = dp(CapsuleShadowRoom.value.toInt())

internal fun CapsuleController.isBar() = view?.kind == CapsuleKind.HandedOver

/**
 * 按Remember的Location摆窗口:胶囊贴在Remember的那一边,「Your turn」那一条在顶部正Medium,卡片LeftRight居Medium", "Up边按Remember的比例摆;
 * 放不DownorInput法盖到时往Up挪(卡片MaximumHigh度同时变矮)。卡片Use了High度(Use卡片", "Content变了)窗口跟着变,再摆一次,Up边不动。
 */
internal fun CapsuleController.place() {
    val w = window ?: return
    if (dragging || snap?.isRunning == true) return
    val a = area() ?: return
    placeCard()
    val h = w.height.coerceAtLeast(dp(PILL_DP))
    if (isBar()) {
        placedY = CapsuleDocking.fitY(CapsuleDocking.y(barFraction, a, dp(BAR_DP)), a, h)
        w.place(OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, placedY))
        return
    }
    // 卡片Expand着时这个窗口是空的,照样停在边Up:Collapse时一颗就在原处出来
    val d = dock
    // Input法盖到原来的Location:胶囊和卡片都挪到它Up面,Collapse后回原处
    val base = area(ime = false) ?: a
    val natural = CapsuleDocking.fitY(CapsuleDocking.y(d.fraction, base, dp(PILL_DP)), base, h)
    placedY = CapsuleDocking.fitY(natural, a, h)
    val side = if (d.side == DockSide.Left) Gravity.LEFT else Gravity.RIGHT
    // 藏起来时窗口还是一颗那么Large,整块挪到屏幕外只留半圆(见 [CapsuleEdge.tuckedOffset]):UseStatus时窗口尺寸不变。
    // [tuckPending]:Collapse动效刚放完", "Content还是淡没了的一颗,窗口已经先挪过去,Down一帧才Use半圆
    val offset = if (edgeHidden || tuckPending) CapsuleEdge.tuckedOffset(d.side, a, room(), dp(BALL_DP - SLIVER_DP))
        else CapsuleDocking.edgeOffset(d.side, a)
    w.place(OverlayPlacement(Gravity.TOP or side, offset, placedY))
}

/**
 * 摆卡片窗口:LeftRight居Medium", "Up边按Remember的比例。卡片MaximumHigh度按屏幕和Input法定,变了Content跟着重排,窗口变了尺寸再摆一次。
 * Input法按这一轮Maximum的Look算([cardArea]):Type时拼音候选行多出来一行", "收回去,卡片不跟着变High矮也不UpDown挪。
 * 刚Expand", "窗口还空着时按卡片会有的High度先摆OK(Conversations卡片固定High;任务卡片按ContentHigh,先按最矮的算),Content出来时None再挪。
 */
internal fun CapsuleController.placeCard() {
    val w = cardWindow ?: return
    val c = card ?: return
    val a = cardArea() ?: return
    windowOn?.overlays()?.area()?.let { cardHeight = CardDocking.maxHeight(it.height, a, room()) }
    val base = area(ime = false) ?: a
    val expected = if (c is CardView.Chat) cardHeight + 2 * room() else dp(PILL_DP)
    cardY = CardDocking.y(cardFraction, base, a, cardFull(base), maxOf(w.height, expected))
    cardTop = cardY
    w.place(OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, cardY))
}

/** Maximum的卡片(Conversations卡片)在没让Input法的范围 [base] 里的窗口High(含阴影边):卡片Up边的比例按它算。 */
internal fun CapsuleController.cardFull(base: DockArea): Int =
    CardDocking.maxHeight(windowOn?.overlays()?.area()?.height ?: 0, base, room()) + 2 * room()

/**
 * 能拖哪里:胶囊和那一条整个能拖;卡片只有按着Title栏能拖(Medium间UpDown滑是Scroll),Larger preview时不能拖。
 * 一颗和胶囊还能Long-pressingTalk(那一条不能;Voice input设成None时也不能,Long-pressing照旧是点按)。
 * 关了「Hold capsule to talk」时Long-pressing什么都不做:Long-pressing照样截Down来(不当成点了一DownExpand扇形),交给 [ignoreHold] 吞掉。
 */
internal fun CapsuleController.applyDrag() {
    window?.draggable(drag)
    val talkable = canTalk()
    // Speak着Speak着不能Speak了(例如这时 App 交到You手Up", "胶囊Use成那一条):这一段丢掉,不发——User没机会松开选落点
    if (!talkable && talk.active) talk.abort()
    val hold = when (CapsuleLauncher.longPress(talkable, flags.capsuleHoldToTalk())) {
        CapsuleLongPress.Talk -> talkHold
        CapsuleLongPress.Ignore -> ignoreHold
        CapsuleLongPress.Tap -> null
    }
    window?.holdable(hold, CapsuleTalk.HOLD_MS)
    cardWindow?.draggable(cardDrag, cardHandle.takeIf { !zoomed } ?: Rect())
}

/** 卡片报来Title栏的Location。 */
internal fun CapsuleController.onHandle(r: Rect) {
    if (r == cardHandle) return
    cardHandle = r
    applyDrag()
}

/** 松手后滑到边Up;关了动画时直接摆过去。 */
internal fun CapsuleController.snapTo(fromX: Int, y: Int, toX: Int) {
    val w = window ?: return
    placedY = y
    if (animationsOff(context) || fromX == toX) {
        place()
        return
    }
    snap = ValueAnimator.ofInt(fromX, toX).setDuration(SNAP_MS).apply {
        addUpdateListener { w.place(OverlayPlacement(Gravity.TOP or Gravity.LEFT, it.animatedValue as Int, y)) }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                snap = null
                place()
            }
        })
        start()
    }
}

/** Reading the screen时代替拖动:Use到另一边。 */
internal fun CapsuleController.swapSide() {
    dock = dock.copy(side = if (dock.side == DockSide.Left) DockSide.Right else DockSide.Left)
    flags.setCapsuleDock(dock)
    place()
}

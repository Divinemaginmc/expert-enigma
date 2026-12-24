package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import com.wangzan101.vexia_zovex.task.TaskRun
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.TAG

// 胶囊:点按", "ExpandCollapse与卡片动作
/**
 * 点一颗or胶囊(真实触摸和Reading the screen的点按一样,不等双击):闪着一句时只处理那句(Speak要Open Vexia Zovex 就Open,否则收掉);
 * 从扇形「Talk」From", "还Listening时马UpSend;扇形开着时Collapse;能出扇形时马UpExpand扇形,有急事", "App 已交到You手Up时照旧直接Expand卡片。
 */
internal fun CapsuleController.tapCapsule() {
    val n = note
    clearNote()
    if (n != null) {
        if (n.opensVexiaZovex) open(null)
        return
    }
    // 正在截屏;点了扇形里去卡片的入口", "卡片还没出来(胶囊让开着,Reading the screen之类的途径才点得到):这一Down不算
    if (capturing || launching) return
    val v = view ?: return
    // None手指按着的那种Talk(扇形「Talk」", "Reading the screen的「Talk」):点胶囊就是「Send」,不等它自己Listen完
    if (talk.active && !talk.byTouch && !talk.released) {
        toggleTalk()
        return
    }
    when {
        // 防御性的:扇形开着时一颗的窗口藏着", "扇形窗口盖住它那块(见 [ArcFrame.cover]),真实触摸点不到这里;
        // 别的途径(Reading the screen)走到这里时照样Collapse。正在Collapse时一颗已经回来", "点它就是重NewExpand
        arcOpen && !arcClosing -> closeArc()
        CapsuleLauncher.opensArc(v.kind) -> openArc()
        else -> expand()
    }
}

/**
 * Expand卡片(空闲图标是空闲卡片)。每次Expand都按User此刻在哪个Conversations重读一次空闲卡片,不拿Up次那份。
 * 要先读盘才Expand的(提醒", "空闲)Back那一Down的 [Job],做完时卡片已经Expand;马UpExpand的Back null。
 */
internal fun CapsuleController.expand(): Job? {
    val v = view ?: return null
    // Expand的是此刻该看的那件(进度", "结果", "急事),不是扇形入口Up次指定的那张
    pinned = null
    savedList = false
    savedFill = null
    // Worth a look:点开时把挑出来的几条Notifications写进Today的提醒Conversations(Vexia Zovex 的一条Messages,不调Model),那个Conversations成为CurrentConversations;
    // 再和空闲时一样Expand卡片,卡片接着的就是它。没写成(出了错)也照常Expand。Send屏幕", "Long-pressingTalk和空闲时一样
    if (v.kind == CapsuleKind.Notice) {
        return scope.launch {
            com.wangzan101.vexia_zovex.proactive.NoticeHintList.openTalk(context)
            idle = loadIdle()
            open()
            refresh()
        }
    }
    if (v.kind == CapsuleKind.Idle) return openIdle()
    open()
    refresh()
    scope.launch {
        val fresh = loadIdle()
        if (fresh != idle) {
            idle = fresh
            refresh()
        }
    }
    return null
}

/**
 * Expand卡片:先Remember此刻那一颗的方位,卡片从那边长出来。扇形和卡片不同时开着:扇形还在(Package括正在Collapse)时直接Collapse,
 * 不留Collapse动效那 180ms 的扇形窗口压在卡片Up", "吞掉点在重叠处的那一Down。
 */
internal fun CapsuleController.open() {
    if (arcOpen) closeArc(instant = true)
    if (!expanded) anchorY = placedY + (window?.height ?: 0) / 2
    expanded = true
    closing = false
    syncWindowVisibility()
}

/** 回到 Vexia Zovex 的那个Conversations(和点Notifications同一个入口)。 */
internal fun CapsuleController.open(conversationId: String?) {
    runCatching { context.startActivity(TaskService.openAppIntent(context, conversationId)) }
        .onFailure { VexiaZovexLog.w(TAG, "could not open Vexia Zovex from capsule", it) }
}

/** Open Vexia Zovex 的「教 Vexia Zovex」;[hint] 是带过去的目标(卡片Input框里没Send的字),None时Don’t send。 */
internal fun CapsuleController.openTeach(hint: String? = null) {
    val intent = TaskService.openAppIntent(context).putExtra(com.wangzan101.vexia_zovex.ui.MainActivity.EXTRA_OPEN_TEACH, true)
    if (hint != null) intent.putExtra(com.wangzan101.vexia_zovex.ui.MainActivity.EXTRA_TEACH_GOAL, hint)
    runCatching { context.startActivity(intent) }.onFailure { VexiaZovexLog.w(TAG, "could not open teaching from capsule", it) }
}

/** 点在窗口外面:先关掉放Large的画面,再Collapse卡片;WorksShow的一颗Collapse贴边(和空闲到时同一条路)。 */
internal fun CapsuleController.outside() {
    val v = view
    when {
        zoomed -> zoom(false)
        expanded -> collapse()
        v != null && CapsuleEdge.shouldTuckOnOutside(
            hideAtEdge = last?.hideAtEdge == true,
            edgeHidden = edgeHidden,
            kind = v.kind,
            pill = v.pill,
            needs = v.needCount,
            expanded = expanded,
            arcOpen = arcOpen,
            dragging = dragging,
            talking = talk.active,
            note = note != null,
        ) -> tuckAtEdge()
    }
}

/**
 * 把WorksShow的一颗贴边Collapse:和空闲到时走同一条路,先把Up次活动的时刻清零再 [fade] 起Collapse动效,
 * 播完由 [finishTuck] 挪窗口", "[commitTuck] Use半圆;不另造动画。
 */
internal fun CapsuleController.tuckAtEdge() {
    lastActive = 0L
    fade()
}

internal fun CapsuleController.freshChat(fresh: Boolean) {
    idle = idle?.copy(fresh = fresh)
    // 扇形入口指定的那张(接着User此刻的Conversations)也能Use成New chat", "再Use回来
    pinned = pinned?.copy(fresh = fresh)
    refresh()
}

/** Collapse卡片:Input框马UpCollapse(焦点还给Down面的 App),卡片缩回那一颗的方位后([closed])才真的Collapse;关了动画时直接Collapse。 */
internal fun CapsuleController.collapse() {
    if (capturing || !expanded) return
    closeInput()
    if (closing) return
    if (animationsOff(context) || card == null) {
        resetCard()
        refresh()
        return
    }
    closing = true
    syncWindowVisibility()
}

internal fun CapsuleController.closed() {
    if (!closing) return
    resetCard()
    refresh()
}

/** 卡片缩放的原点:那一颗停靠的那一边,High度是那一颗的Medium心在卡片Up的Location(超出卡片时取UpDown边)。 */
internal fun CapsuleController.cardOrigin(size: Size): TransformOrigin {
    val y = if (size.height > 0f) ((anchorY - cardTop) / size.height).coerceIn(0f, 1f) else 0f
    return TransformOrigin(if (dock.side == DockSide.Right) 1f else 0f, y)
}

internal fun CapsuleController.runFor(key: String): TaskRun? = tasks.runs.value.firstOrNull { it.key == key }

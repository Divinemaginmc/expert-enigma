package com.wangzan101.vexia_zovex.capsule

import android.view.Choreographer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.wangzan101.vexia_zovex.chat.ConversationStore
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.task.TaskService.Companion.isActive
import com.wangzan101.vexia_zovex.chat.ui.ScreenCopy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.IME_SHRINK_JUMP_DP

// 胶囊:空闲Conversations的加载", "翻历史与Scheduled淡出
/** 点开空闲图标:先读User此刻在哪个Conversations([loadIdle]),再Expand(来回由 [updateThread] 读)。 */
internal fun CapsuleController.openIdle(): Job =
    scope.launch {
        idle = loadIdle()
        open()
        refresh()
    }

/**
 * 空闲卡片接着的那段Conversations:User在 App 里所在的那个,NoneRecords时接着Recent那个(见 [CapsuleIdle]);一个都None时开New chat。
 * 不按ConversationsFiles的Time猜:New开的ConversationsNo files yet,猜到的是Previous match。
 */
internal suspend fun CapsuleController.loadIdle(): CardView.Chat = withContext(Dispatchers.IO) {
    runCatching {
        val store = ConversationStore.shared(context)
        val recent = store.list().firstOrNull()?.let { CardView.Chat(it.id, title = it.title?.let(ScreenCopy::plain)) }
        CapsuleIdle.chat(store.currentChat(), recent) { id ->
            // 和Sidebar一样:User起的Nameor第一句话
            (store.title(id) ?: store.turns(id).firstOrNull()?.userText)?.let(ScreenCopy::plain)
        }
    }.getOrElse { CardView.Chat(null) }
}

/**
 * Conversations卡片要的来回:Use了Conversations从头读(先读Recent [CapsuleThreads.PAGE] 轮);这个Conversations里的任务出现", "Until", "拿掉时重读Remember的轮次
 * (任务Until后那一轮才记进Conversations);其余时候只按此刻的任务重排(在Answer的字跟着长)。不是Conversations卡片时清掉。
 */
internal fun CapsuleController.updateThread(chat: CardView.Chat?, runs: List<CapsuleRun>) {
    val id = chat?.target
    if (id == null) {
        threadJob?.cancel()
        threadOf = null
        past = null
        threadMark = null
        shownTurns = CapsuleThreads.PAGE
        // 空闲卡片的New chat:来回是空的
        thread = if (chat != null) ChatThread(emptyList()) else null
        return
    }
    val mark = runs.filter { it.conversationId == id }.map { it.key to it.state.isActive() }
    if (id != threadOf) {
        threadOf = id
        past = null
        shownTurns = CapsuleThreads.PAGE
        thread = null
    }
    if (mark != threadMark) {
        threadMark = mark
        loadPast(id)
    }
    rebuildThread()
}

/** 按Remember的轮次和卡片里此刻的任务排出来回;Remember的还没读到时先空着。 */
internal fun CapsuleController.rebuildThread() {
    val id = threadOf ?: return
    val p = past ?: return
    val live = CapsuleThreads.liveTail(model.cardRuns(), id, p.mapNotNull { it.turn.runId }.toSet())
    val built = CapsuleThreads.build(p, shownTurns, live, tasks.summarizing.value) { CapsuleThreads.places(it.run.exchange?.activities.orEmpty(), ::appLabel) }
    thread = pastTitle?.let { built.copy(title = it) } ?: built
}

/** Background读Conversations [id] Remember的轮次,连同要排出来的那几轮Actions过的 App 和网站(从Run records里读,读过的记着),读到后重排。 */
internal fun CapsuleController.loadPast(id: String) {
    threadJob?.cancel()
    val known = HashMap(placesOf)
    val n = shownTurns
    threadJob = scope.launch {
        val (turns, found) = withContext(Dispatchers.IO) {
            val turns = runCatching { ConversationStore.shared(context).turns(id) }.getOrDefault(emptyList())
            turns to turns.takeLast(n).mapNotNull { it.runId }.filter { it !in known }.associateWith(::placesIn)
        }
        val title = withContext(Dispatchers.IO) { ConversationStore.shared(context).title(id) }
        placesOf += found
        if (threadOf != id) return@launch
        pastTitle = title
        past = turns.map { PastTurn(it, it.runId?.let(placesOf::get).orEmpty()) }
        rebuildThread()
    }
}

/** 那次运行Actions过的 App 和网站;Records已清掉or读不了时为空(当作纯Chat)。在Background线程调。 */
internal fun CapsuleController.placesIn(runId: String): List<String> = runCatching {
    CapsuleThreads.places(runRecords.events(runId).filterIsInstance<RunEvent.Activity>()) { ConfirmationNotifier.appLabel(context, it) }
}.getOrDefault(emptyList())

/** 滚到了顶:往前多排 [CapsuleThreads.PAGE] 轮(先读出它们Actions过的 App)。 */
internal fun CapsuleController.loadEarlier() {
    val id = threadOf ?: return
    val p = past ?: return
    if (p.size <= shownTurns) return
    shownTurns += CapsuleThreads.PAGE
    loadPast(id)
}

/** 跟着User屏幕Up的Input法:弹出", "Collapse", "变High时重New摆。卡片只按这一轮Maximum的Look摆,Type时不跟着候选行反复变(见 [cardImeTop])。 */
internal fun CapsuleController.watchIme(service: ScreenAccessibility) {
    imeJob?.cancel()
    imeJob = scope.launch {
        service.overlays().imeTop().collect {
            imeTop = it
            cardImeTop = CapsuleDocking.tallestImeTop(cardImeTop, it, dp(IME_SHRINK_JUMP_DP))
            place()
        }
    }
}

/** 到了ModelSpeak的时刻再算一次(Use句", "办完后缩Small", "消失)。 */
internal fun CapsuleController.schedule(at: Long?) {
    tick?.cancel()
    tick = at?.let { t ->
        scope.launch {
            delay((t - System.currentTimeMillis()).coerceAtLeast(0L))
            ticks.value++
        }
    }
}

/** 碰到了:马UpRestore,从Now起重New计时。 */
internal fun CapsuleController.wake() {
    lastActive = System.currentTimeMillis()
    fade()
}

internal fun CapsuleController.fade() {
    fadeJob?.cancel()
    val v = view ?: return
    val idleFor = if (lastActive == 0L) CapsuleFade.IDLE_MS else (System.currentTimeMillis() - lastActive).coerceAtLeast(0L)
    val wantHidden = CapsuleEdge.hidden(last?.hideAtEdge == true, v.kind, v.pill, v.needCount,
        expanded || arcOpen || capturing, dragging, talk.active, note != null, idleFor)
    // Collapse:先让一颗放一遍Collapse动效([OverlayMotion] 的 open=false),播完由 [finishTuck] 挪窗口", "Down一帧Use半圆;
    // Collapse过程Medium又醒了(点它", "拖它", "来了New事项)就把动效放回去
    if (tucking && !wantHidden) tucking = false
    if (tuckPending && !wantHidden) {
        // 刚OK在Use半圆之前那一帧醒了:窗口挪回停靠位,不Use半圆
        tuckJob?.cancel()
        tuckPending = false
        place()
    }
    val before = edgeHidden
    if (!wantHidden && edgeHidden) edgeHidden = false
    if (wantHidden && !edgeHidden && !tucking && !tuckPending) tucking = true
    alpha = if (expanded || dragging) 1f else CapsuleFade.alpha(v.kind, v.needCount, v.pill, idleFor, last?.opacity?.alpha ?: CapsuleIdleOpacity.DEFAULT.alpha)
    if (before != edgeHidden) {
        applyDrag()
        place()
    }
    if (!expanded && idleFor < CapsuleFade.IDLE_MS) fadeJob = scope.launch {
        delay(CapsuleFade.IDLE_MS - idleFor)
        fade()
    }
}

/**
 * Collapse动效播完:一颗已经淡到看不见了。先把窗口挪到屏幕外(这一帧画面Up什么都None),
 * **Down一帧**才Use成半圆([commitTuck]):半圆一出来就在实边Up,不会先在停靠位闪一Down。
 * 窗口尺寸不变(半圆和一颗共用一块窗口,见 [CapsuleEdge.tuckedOffset])。
 */
internal fun CapsuleController.finishTuck() {
    if (!tucking) return
    tucking = false
    tuckPending = true
    place()
    tuckJob?.cancel()
    // 浮层收不到Down一帧时也Change过去:不能一直停在"一颗已经淡没了", "半圆还没出来"
    tuckJob = scope.launch {
        delay(CapsuleController.TUCK_COMMIT_MS)
        commitTuck()
    }
    Choreographer.getInstance().postFrameCallback { commitTuck() }
}

/** [finishTuck] 之后的那一帧:窗口已经在屏幕外了,Use成贴边半圆。 */
internal fun CapsuleController.commitTuck() {
    if (!tuckPending) return
    tuckJob?.cancel()
    if (dragging || view == null) {
        tuckPending = false
        place()
        return
    }
    tuckPending = false
    edgeHidden = true
    applyDrag()
    place()
}

/** 只给Expand的那件事收画面;Use了一件orCollapse就停。 */
internal fun CapsuleController.watchPreview(key: String?) {
    if (key == previewKey) return
    previewKey = key
    previewJob?.cancel()
    previewJob = null
    preview = null
    zoomed = false
    val run = key?.let(::runFor) ?: return
    previewJob = scope.launch {
        launch { run.frames.collect { if (it == null) preview = null } }
        run.frames.filterNotNull().previewFrames(same = ::sameFrame).flowOn(Dispatchers.Default).collect {
            preview = it.takeIf { run.frames.value != null }
        }
    }
}

/** 留在Background运行的那一页的卡片:收它那块Show的画面(和任务卡片的Small画面同一个节流)。 */
internal fun CapsuleController.watchKept(id: Long) {
    val key = "kept:$id"
    if (key == previewKey) return
    previewKey = key
    previewJob?.cancel()
    preview = null
    zoomed = false
    previewJob = scope.launch {
        keeper.frames().filterNotNull().previewFrames(same = ::sameFrame).flowOn(Dispatchers.Default).collect { preview = it }
    }
}

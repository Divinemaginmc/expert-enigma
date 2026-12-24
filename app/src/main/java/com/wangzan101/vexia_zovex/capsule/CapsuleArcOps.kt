package com.wangzan101.vexia_zovex.capsule

import android.view.Gravity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.miniapp.MiniAppActivity
import com.wangzan101.vexia_zovex.miniapp.MiniApps
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.settings.RecommendedTask
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayPlacement
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.BALL_DP
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.EDGE_MARGIN_DP
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.NOTE_SENT_MS
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// 胶囊:扇形入口的开", "关", "摆窗口

/**
 * 扇形那一块窗口里按钮摆在哪(像素):[spots] 是各按钮的Medium心,x 是离窗口**外侧**(靠胶囊停的那条边;停Right边是窗口Right边)的距离,
 * y 是离窗口Up边的距离;[from] 是胶囊Medium心(同样的量法),Expand动效从那里长出来。[reach] 是窗口最多多宽:
 * 标签朝屏幕里伸,放不Down时截断,不出屏幕。[cover] 是窗口至少多宽", "多High(同样的量法):胶囊让开后留Down的那块也在窗口里,
 * 再点胶囊那儿由扇形接住", "Collapse,不漏给Down面的 App。窗口本身按 [placement] 摆:外侧那条边固定,标签量出多宽窗口就朝里长多宽。
 */
internal data class ArcFrame(
    val side: DockSide,
    val spots: List<ArcSpot>,
    val from: ArcSpot,
    val reach: Int,
    val cover: ArcSpot,
    val placement: OverlayPlacement,
) {
    companion object {
        /**
         * 把 [ArcLayout.spots] 给的屏幕坐标 [screen] Use成窗口里的:窗口外侧", "Up边离最外", "最Up的按钮or胶囊那块 [keep] 各留 [pad](阴影边)。
         * 胶囊Medium心在 ([cx], [cy]),[keep] 是它让开前那个窗口占的地方(屏幕坐标);[half] 是按钮半径;
         * 标签最多伸到屏幕横坐标 [inner](停Right边时是Left边那条线,停Left边时是Right边那条线);[screenWidth] 是屏幕宽(停Right边时窗口按离Right边的距离摆)。
         */
        fun of(
            screen: List<ArcSpot>, side: DockSide, cx: Int, cy: Int, screenWidth: Int, inner: Int, half: Int, pad: Int, keep: IntRect,
        ): ArcFrame? {
            if (screen.isEmpty()) return null
            val top = minOf(screen.minOf { it.y } - half, keep.top) - pad
            val bottom = keep.bottom - top
            return if (side == DockSide.Right) {
                val outer = maxOf(screen.maxOf { it.x } + half, keep.right) + pad
                ArcFrame(
                    side, screen.map { ArcSpot(outer - it.x, it.y - top) }, ArcSpot(outer - cx, cy - top),
                    reach = outer - inner, cover = ArcSpot(outer - keep.left, bottom),
                    placement = OverlayPlacement(Gravity.TOP or Gravity.RIGHT, screenWidth - outer, top),
                )
            } else {
                val outer = minOf(screen.minOf { it.x } - half, keep.left) - pad
                ArcFrame(
                    side, screen.map { ArcSpot(it.x - outer, it.y - top) }, ArcSpot(cx - outer, cy - top),
                    reach = inner - outer, cover = ArcSpot(keep.right - outer, bottom),
                    placement = OverlayPlacement(Gravity.TOP or Gravity.LEFT, outer, top),
                )
            }
        }
    }
}

/**
 * 点胶囊Expand扇形:按胶囊此刻的Look拼按钮(Status入口用胶囊此刻Speak的那件事的Title),沿胶囊停的那条边摆OK那一块窗口再Show;
 * 胶囊同时让开,它占的那块Remember来([arcFoot]),扇形窗口把它也盖住。摆不出来(还没排版", "Server刚断开)时照旧Expand卡片,这一Down不落空。
 * Collapse动效还没放完([arcClosing])时再Expand:None重New拼,按钮从此刻的LargeSmall长回去。
 * 扇形和卡片不同时开着:卡片开着时不Expand(真实触摸点不到这里,Reading the screen走到这里不算);卡片正在缩回时点胶囊,卡片直接Collapse再Expand扇形。
 */
internal fun CapsuleController.openArc() {
    if (view == null) return
    if (expanded) {
        if (!closing) return
        resetCard()
        refresh()
        if (view == null) return
    }
    if (arcOpen && arcClosing) {
        arcClosing = false
        syncWindowVisibility()
        wake()
        return
    }
    arcFoot = window?.let { IntSize(it.width, it.height) }?.takeIf { it.width > 0 && it.height > 0 }
    if (!layoutArc()) {
        expand()
        return
    }
    arcOpen = true
    arcClosing = false
    wake()
    syncWindowVisibility()
    // 钉着的Mini apps可能Change了名", "删了:Background重读一次,读完扇形还开着就按New的重拼
    refreshMiniApps()
}

/**
 * Collapse扇形(点外面", "点空白处", "再点胶囊", "选了一个入口):胶囊马Up回来,按钮缩回胶囊里,放完([arcClosed])窗口才显式藏起来", "里面Clear。
 * [instant] or关了动画时直接Collapse:变成急事(胶囊得马Up照急事的Look出来)", "转屏(按旧Location摆的已经不对)时用。没开时什么都不做。
 */
internal fun CapsuleController.closeArc(instant: Boolean = false) {
    if (!arcOpen) return
    if (instant || animationsOff(context)) {
        arcClosing = true
        arcClosed()
        return
    }
    if (arcClosing) return
    arcClosing = true
    syncWindowVisibility()
    wake()
}

/** 扇形的Collapse动效放完了(or直接Collapse):窗口藏起来", "里面Clear,胶囊回来。不在Collapse时(收到一半又Expand了)什么都不做。 */
internal fun CapsuleController.arcClosed() {
    if (!arcOpen || !arcClosing) return
    arcOpen = false
    arcClosing = false
    arcFoot = null
    syncWindowVisibility()
    wake()
}

/**
 * 按此刻的胶囊重拼扇形的按钮", "重摆窗口(Open时", "开着时Status变了,见 [render]):胶囊Medium心按它停的Location算(和 [place] 摆一颗同一套),
 * UpDown按胶囊可摆范围看得见的边(让开Status栏", "底部手势条和Input法)。胶囊让开前占的那块([arcFoot],没Remember时按一颗算)也盖在窗口里。
 * 摆不出来Back false。
 */
internal fun CapsuleController.layoutArc(): Boolean {
    val v = view ?: return false
    val w = arcWindow ?: return false
    val screen = windowOn?.overlays()?.area() ?: return false
    val a = area() ?: return false
    val items = CapsuleLauncher.items(
        v, statusTitle(v), flags.capsuleSlots(), savedTasks(), canTalk = canTalk(), miniApps = miniAppNames, unseen = model.unseen(),
    )
    val room = room()
    val density = context.resources.displayMetrics.density
    val side = dock.side
    // 一颗的窗口连阴影边 [BALL_DP] 见方,看得见的一颗在正Medium;Expand成胶囊时图标仍贴着停靠的那条边,Medium心不变
    val ball = dp(BALL_DP) / 2
    val cx = if (side == DockSide.Right) a.right - ball else a.left + ball
    val cy = placedY + ball
    // 胶囊那个窗口外侧贴着 a.right(停Left边时是 a.left),Up边在 placedY
    val foot = arcFoot ?: IntSize(dp(BALL_DP), dp(BALL_DP))
    val keep = if (side == DockSide.Right) IntRect(a.right - foot.width, placedY, a.right, placedY + foot.height)
        else IntRect(a.left, placedY, a.left + foot.width, placedY + foot.height)
    // Down边也让开系统手势区:最Down面的Hide按钮不落在Up滑回桌面的那一带(点它容易变成回桌面)
    val bottom = minOf(a.bottom - room, screen.height - screen.gestureBottom)
    val spots = ArcLayout.spots(items.size, side, cx, cy, top = a.top + room, bottom = bottom, density = density)
    val margin = dp(EDGE_MARGIN_DP)
    val inner = if (side == DockSide.Right) screen.insetLeft + margin else screen.width - screen.insetRight - margin
    val half = ceil(ArcLayout.BUTTON_DP * density / 2).toInt()
    val frame = ArcFrame.of(spots, side, cx, cy, screen.width, inner, half, room, keep) ?: return false
    arcItems = items
    arcFrame = frame
    w.place(frame.placement)
    return true
}

/** Status入口带的Title:胶囊此刻Speak的那件事(按 [CapsuleView.Shown.runKey] 对Up)的目标,压成一行;None那件事时为 null。 */
internal fun CapsuleController.statusTitle(v: CapsuleView.Shown): String? {
    val goal = statusRun(v)?.run?.goal ?: return null
    return CapsuleLauncher.oneLineTitle(goal)
}

/** Status入口Speak的那件事:胶囊此刻Speak的那件(按 [CapsuleView.Shown.runKey] 对Up);None时为 null。 */
private fun CapsuleController.statusRun(v: CapsuleView.Shown): CardRun? {
    val key = v.runKey ?: return null
    return model.cardRuns().firstOrNull { it.run.key == key }
}

/**
 * Saved tasks(和Conversations页同一份):还没读过时先读一次,FilesNone yet时和Conversations页一样用Built in示例初始化。进程刚被拉起", "还没开过 Vexia Zovex 时,
 * Use进固定四格的那条", "Saved tasks的列表也拿得到。读过以后直接Back。
 */
internal fun CapsuleController.savedTasks(): List<RecommendedTask> {
    val app = context.applicationContext as VexiaZovexApp
    val store = app.recommendedTasks
    store.ensureLoaded(seed = { ChatCopy.recommendationSeeds() }, retired = { ChatCopy.retiredRecommendationSeeds(app) })
    return store.tasks.value
}

/**
 * 固定四格发给哪个Conversations([CapsuleLauncher.target]):有任务在进行时是New chat,None等读盘,点了马Up开;
 * 否则先按User此刻在哪个Conversations重读空闲卡片。读盘那一Down胶囊没了", "变成了急事([CapsuleLauncher.keepsLaunch]):这一Down不算了,为 null。
 */
internal suspend fun CapsuleController.launchTarget(): CardView.Chat? {
    CapsuleLauncher.busyTarget(model.cardRuns())?.let { return it }
    val chat = loadIdle()
    idle = chat
    if (!CapsuleLauncher.keepsLaunch(view?.kind)) return null
    return CapsuleLauncher.target(model.cardRuns(), chat)
}

/**
 * 点了扇形里的一个入口:先Collapse扇形(Collapse动效放着时点的不算),再去那个入口该去的地方。固定四格发给 [launchTarget] 挑的那个Conversations:
 * 有任务在进行时另开New chat,不插进", "不打断那件事,那件事只从Status入口进。
 * 去卡片的(Status入口", "Ask about this screen", "Type", "New chat", "Saved tasks", "要先填的那条)直接Collapse不放动效:Collapse那 180ms 扇形窗口还压在卡片Up面,
 * 会吞掉点在重叠处的那一Down;Ask about this screen截屏前扇形也得已经不在屏幕Up。这几个从点Down到卡片出来,胶囊一直让开([launchCard])。
 * 去别处的(Talk", "Send now的那条", "Voice call", "教 Vexia Zovex", "Open Vexia Zovex", "Hide)照常放Collapse动效。
 */
internal fun CapsuleController.onArcItem(item: ArcItem) {
    if (!arcOpen || arcClosing) return
    val slot = (item as? ArcItem.Slot)?.slot
    // Use进固定四格的那条Saved tasks;拼按钮之后又删掉了的,点了只Collapse
    val saved = slot?.takeIf { it.entry == LaunchEntry.Saved }?.let { s -> savedTasks().firstOrNull { it.id == s.taskId } }
    val toCard = when (slot?.entry) {
        null -> item is ArcItem.Status || item is ArcItem.Result
        LaunchEntry.AskScreen, LaunchEntry.Type, LaunchEntry.NewChat, LaunchEntry.Favorites -> true
        LaunchEntry.Saved -> saved != null && CapsuleLauncher.savedAction(saved) == SavedAction.Fill
        LaunchEntry.Talk, LaunchEntry.VoiceCall, LaunchEntry.Teach, LaunchEntry.OpenVexiaZovex, LaunchEntry.MiniApp -> false
    }
    // 先立起 launching:扇形一Collapse胶囊就要回来,这一Down它得接着让开
    if (toCard) launching = true
    closeArc(instant = toCard)
    when (item) {
        // Status入口:就是Now点胶囊会Expand的那张卡片(进度", "结果", "Background page", "提醒),开在标签Speak的那件事所在的ConversationsUp:
        // 在扇形里另发过一件(卡片跟着的Use成了New chat)时,看的仍是标签Up那件
        is ArcItem.Status -> launchCard {
            view?.let(::statusRun)?.run?.conversationId?.let { follow = it }
            expand()?.join()
        }
        // 还没看的结果:胶囊已不在Speak它,直接开那件事所在Conversations的卡片(Answer已记在Conversations里)
        is ArcItem.Result -> launchCard { showResult(item.conversationId) }
        ArcItem.Hide -> actions.hideCapsule()
        is ArcItem.Slot -> when (item.slot.entry) {
            // 截屏放进卡片Preview,等YouSpeak要问什么(截之前浮层照旧藏起来)
            LaunchEntry.AskScreen -> launchCard { launchTarget()?.let { previewScreen(into = it) } }
            // TappingFromListen,Speak完AutomaticSend
            LaunchEntry.Talk -> scope.launch { launchTarget()?.let { beginTalk(byTouch = false, into = it) } }
            LaunchEntry.Type -> launchCard { launchTarget()?.let(::typeInto) }
            LaunchEntry.NewChat -> launchCard { typeInto(CardView.Chat(null, fresh = true)) }
            LaunchEntry.Favorites -> launchCard { launchTarget()?.let(::showSaved) }
            LaunchEntry.Saved -> saved?.let { task ->
                if (toCard) launchCard { launchTarget()?.let { pickSaved(task, it) } }
                else scope.launch { launchTarget()?.let { pickSaved(task, it) } }
            }
            LaunchEntry.VoiceCall -> actions.voiceChat()
            LaunchEntry.Teach -> openTeach()
            LaunchEntry.OpenVexiaZovex -> open(null)
            LaunchEntry.MiniApp -> openMiniApp(item.slot.taskId)
        }
    }
}

/**
 * Long-pressing扇形「Ask about this screen」:先立刻Collapse扇形并让胶囊接着让开,再走和CameraLong-pressing同一套框选。
 * Done才Open [launchTarget] 那张卡片并挂Up选区,不AutomaticSend;Cancel不Open卡片", "不重开扇形。
 * 先立 [capturing],避免 [launchCard] 在框选From前就把胶囊放回来。
 */
internal fun CapsuleController.onArcItemLong(item: ArcItem) {
    if (!item.isAskScreen()) return
    startAskScreenRegionCapture()
}

internal fun CapsuleController.startAskScreenRegionCapture() {
    if (!arcOpen || arcClosing || capturing) return
    // 先让开再收扇形:Collapse时同步窗口可见性不会把胶囊放回来;随后立 capturing,框选期间胶囊的点按不算
    launching = true
    closeArc(instant = true)
    capturing = true
    launchCard {
        try {
            val target = launchTarget() ?: return@launchCard
            runRegionCapture(inputUi, into = target)
        } finally {
            // launchTarget ErrororMedium途Cancel时,不要把 capturing 留在 true", "点不了胶囊
            if (capturing) {
                capturing = false
                syncWindowVisibility()
                syncPanelWindow()
            }
        }
    }
}

/**
 * 钉在四格里的Mini apps:Open它的界面(另起一个任务,和 Vexia Zovex 主界面分开)。
 * Mini apps已经删了时由界面自己Notes「不在了」并关掉。
 */
private fun CapsuleController.openMiniApp(id: String?) {
    if (id == null) return
    MiniAppActivity.open(context, id)
}

/**
 * Background重读钉在四格里的Mini apps的Name([CapsuleController.miniAppNames]);四格里NoneMini apps时不读盘。
 * 读到的和原来不一样", "扇形还开着(不在Collapse)时按New的重拼。读不出时保留原来的。
 */
internal fun CapsuleController.refreshMiniApps() {
    if (flags.capsuleSlots().none { it.entry == LaunchEntry.MiniApp }) return
    scope.launch {
        val names = withContext(Dispatchers.IO) {
            runCatching { MiniApps.get(context).store.list().associate { it.id to it.name } }.getOrNull()
        } ?: return@launch
        if (names == miniAppNames) return@launch
        miniAppNames = names
        if (arcOpen && !arcClosing) layoutArc()
    }
}

/**
 * 去卡片的入口:从点Down到卡片出来([CardOverlay] 里 cardOut),胶囊一直让开([launching],见 [capsuleWindowVisibility]),
 * 不先回来放一遍出现动效", "再被卡片顶走;这时点胶囊也不算([tapCapsule])。[block] 做完(要读盘的等完)还没Expand卡片
 * (这一Down被丢掉", "没地方开)时胶囊马Up回来。又点了一个入口时,前一个不要了。
 */
private fun CapsuleController.launchCard(block: suspend () -> Unit) {
    launchJob?.cancel()
    launching = true
    syncWindowVisibility()
    val job = scope.launch(start = CoroutineStart.LAZY) {
        try {
            block()
        } finally {
            // 被后一个顶掉的不动 launching,由后一个收尾
            if (launchJob === coroutineContext[Job]) {
                launchJob = null
                if (!expanded) endLaunch()
            }
        }
    }
    launchJob = job
    job.start()
}

/** 去卡片的这一DownUntil了(卡片出来了", "被丢掉", "卡片Collapse):胶囊照常Show。 */
internal fun CapsuleController.endLaunch() {
    if (!launching) return
    launching = false
    syncWindowVisibility()
}

/** 「Type」「New chat」:Expand [chat] 那张Chat卡片(从不是Background page那张),Input框直接拿到焦点。 */
internal fun CapsuleController.typeInto(chat: CardView.Chat) {
    if (view == null) return
    pinned = chat
    open()
    refresh()
    // 这一Down变成了急事", "卡片Use成了那件事(NoneInput框):不抢Down面 App 的键盘
    if (card?.let(CapsuleCards::input) != null) openInput()
}

/** 扇形里还没看的结果:Expand [conversationId] 那个Conversations的卡片,看它办完回的话;Expand着它就算看过(见 [render])。 */
internal fun CapsuleController.showResult(conversationId: String) {
    if (view == null) return
    pinned = CardView.Chat(conversationId)
    open()
    refresh()
}

/** 「Saved tasks」:Expand卡片,里面是Saved tasks的Small列表([SavedCard]);点一行发进 [chat] or在 [chat] 那张卡片里先填。 */
internal fun CapsuleController.showSaved(chat: CardView.Chat) {
    if (view == null) return
    savedTasks()
    pinned = chat
    savedList = true
    open()
    refresh()
}

/**
 * 点了一条Saved tasks(列表里的一行,orUse进固定四格的那一条):没待填的Send now进 [chat],胶囊Up闪「已Send:…」,列表开着就Collapse;
 * 有待填的卡片Use成 [FillCard]:每个待填项一个Input框,第一个拿到焦点", "键盘弹出,每项都填了才能发([sendFill])。
 * Pause了 Vexia Zovex", "在教 Vexia Zovex 时不发,Notes一句。
 */
internal fun CapsuleController.pickSaved(task: RecommendedTask, chat: CardView.Chat) {
    if (view == null) return
    when (CapsuleLauncher.savedAction(task)) {
        SavedAction.Send -> sendSaved(chat, task.prompt, task.title)
        SavedAction.Fill -> {
            savedList = false
            pinned = chat
            savedFill = SavedFill(task)
            open()
            refresh()
            // 卡片窗口能拿焦点,Input框里才打得进字(和卡片Input框Open时一样);这一Down变成了急事", "填写框让开了时不抢Down面 App 的键盘
            if (expanded && savedFill != null) openInput()
        }
    }
}

/** [FillCard] 的Send键:每项都填了([SavedFill.text] 不为 null)才发,发的是填OKNotes词。 */
internal fun CapsuleController.sendFill() {
    val fill = savedFill ?: return
    val chat = pinned ?: return
    val text = fill.text ?: return
    sendSaved(chat, text, fill.task.title)
}

/** 把一条Saved tasks([text] 是要发的Notes词)作为New的一件发进 [chat];卡片开着就Collapse,Collapse时还是列表or填写框,不Use成刚Send的那件。 */
private fun CapsuleController.sendSaved(chat: CardView.Chat, text: String, title: String) {
    if (sendBlocked()) return
    collapse()
    submit(chat, CardInputKind.Start, text, chat.target)
    showNote(CapsuleVoice.sent(CardInputKind.Start, title), CapsuleKind.Done, opensVexiaZovex = false, NOTE_SENT_MS)
    refresh()
}

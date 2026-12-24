package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupPrompt
import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.task.SteerState

/**
 * 「Set up」那行跟在哪一轮后面:对得Up运行编号的跟在那轮;对不Up(编号还没同步进Conversations", "or那次没开出
 * Run records)Back -1,照旧挂在Last。不归CurrentConversations", "None触发", "orNone轮次可挂时Back null,不Show。
 */
internal fun phoneSetupRow(need: PhoneSetupPrompt.Need?, conversationId: String?, exchanges: List<Exchange>): Int? {
    if (need == null || exchanges.isEmpty()) return null
    if (need.conversationId != null && need.conversationId != conversationId) return null
    val match = need.runId?.let { rid -> exchanges.indexOfFirst { it.runId == rid } } ?: -1
    return if (match >= 0) match else -1
}

/**
 * Current UI Status会Generate的行 key,按 LazyColumn 里的顺序。Automatic滚到末尾和“跳到某一轮的Messages”都用这一份,
 * 不再各自数一遍。条件和 ChatScreen.exchange 及其附属行一一对应;末尾Status行即使暂时None可见Content也占一个 LazyList item。
 */
internal fun chatItemKeys(
    exchanges: List<Exchange>,
    kept: KeptPage?,
    phoneSetupRow: Int?,
    hasBlocked: Boolean,
    calls: CallMarks = CallMarks.None,
    needs: List<String> = emptyList(),
    desk: DeskCards = DeskCards.None,
): List<String> = buildList {
    if (exchanges.isEmpty() && !hasBlocked && calls.isEmpty()) add("empty")
    exchanges.forEachIndexed { index, ex ->
        calls.before(index).forEach { add(it.key) }
        if (timeMarkAt(exchanges, index, calls) != null) add(timeMarkKey(index))
        // 前台的一行:User气泡", "前台的话(没话时也占一行)
        if (ex.deskReply != null) {
            if (ex.goal.isNotEmpty()) add("u$index")
            add("r$index")
            desk.at(index).forEach { add(deskCardKey(it.taskId)) }
            if (ex.audios.isNotEmpty()) add("au$index")
            if (ex.deskPhotos.isNotEmpty()) add("p$index")
            if (ex.deskVideos.isNotEmpty()) add("vi$index")
            if (ex.miniapps.isNotEmpty()) add("ma$index")
            if (ex.files.isNotEmpty()) add("f$index")
            return@forEachIndexed
        }
        // 没经前台直接开跑的一轮(见 [directTurnHead]):气泡", "插话Small字", "任务卡片
        if (ex.goal.isNotEmpty()) add("u$index")
        ex.steers.filterNot { it.state == SteerState.Withdrawn }.forEach { note -> add("m$index-${note.id}") }
        if (directCardShown(ex)) add("s$index")
        if (!ex.draft.isNullOrBlank()) add("d$index")
        add("r$index")
        if (KeptRow.of(ex, kept) != null) add("k$index")
        if (ex.audios.isNotEmpty()) add("au$index")
        if (ex.photos.isNotEmpty()) add("p$index")
        if (ex.videos.isNotEmpty()) add("vi$index")
        if (ex.miniapps.isNotEmpty()) add("ma$index")
        if (ex.files.isNotEmpty()) add("f$index")
        if (ex.runId != null && (ex.memoryNotes.isNotEmpty() || ex.skillNotes.isNotEmpty())) add("m$index")
        if (phoneSetupRow == index) add("ps$index")
    }
    calls.tail.forEach { add(it.key) }
    needs.forEach { add(needCardKey(it)) }
    if (phoneSetupRow == -1 && exchanges.isNotEmpty()) add("phone-setup")
    if (hasBlocked) add("blocked")
}

/**
 * Current UI Status会在 LazyColumn 里Generate多少行。Automatic滚到末尾必须用这份CurrentStatus算目标,不能读Up一帧的
 * LazyListLayoutInfo.totalItemsCount:Send后的副作用可能先于New行测量执行,旧行数会把New轮次留在视口外。
 */
internal fun chatItemCount(
    exchanges: List<Exchange>,
    kept: KeptPage?,
    phoneSetupRow: Int?,
    hasBlocked: Boolean,
    calls: CallMarks = CallMarks.None,
    needs: List<String> = emptyList(),
    desk: DeskCards = DeskCards.None,
): Int = chatItemKeys(exchanges, kept, phoneSetupRow, hasBlocked, calls, needs, desk).size

/**
 * 前台派出的每件事的卡片挂在哪一轮Down面:挂在第一次派出它的那一轮([Exchange.deskCards]),前台名单Up还有它([views])才画。
 * 同一件只挂一次(行 key 不能重复)。
 */
internal class DeskCards private constructor(private val byTurn: Map<Int, List<DeskTaskView>>) {
    fun at(turn: Int): List<DeskTaskView> = byTurn[turn].orEmpty()

    /** 有卡片的那几件的编号。 */
    val carded: Set<String> = byTurn.values.flatten().mapTo(HashSet()) { it.taskId }

    companion object {
        val None = DeskCards(emptyMap())

        fun of(exchanges: List<Exchange>, views: List<DeskTaskView>): DeskCards {
            if (views.isEmpty()) return None
            val byId = views.associateBy { it.taskId }
            val seen = HashSet<String>()
            val byTurn = HashMap<Int, List<DeskTaskView>>()
            exchanges.forEachIndexed { i, ex ->
                if (ex.deskReply == null) return@forEachIndexed
                val cards = ex.deskCards.mapNotNull { id -> byId[id]?.takeIf { seen.add(id) } }
                if (cards.isNotEmpty()) byTurn[i] = cards
            }
            return DeskCards(byTurn)
        }
    }
}

/** 前台派出的任务 [taskId] 在发起它那一轮Down面的卡片的行 key。 */
internal fun deskCardKey(taskId: String) = "dt-$taskId"

/** 前台派出的任务 [taskId] Needs you", "又找不到发起它的那一轮时,Conversations末尾那张问题卡的行 key。 */
internal fun needCardKey(taskId: String) = "need-$taskId"

/** 相邻两轮隔了这么久以Up,Medium间画一行Time。 */
internal const val TIME_MARK_GAP_MS = 5 * 60_000L

/** 第 [index] 轮Up面那行Time的 key。 */
internal fun timeMarkKey(index: Int) = "t$index"

/** 这一轮的时刻:Restore出来的轮用存Down的时刻,这次New开的用From的时刻;都None为 null。 */
internal val Exchange.timeMs: Long? get() = atMs ?: startedAt.takeIf { it > 0L }

/**
 * 第 [index] 轮Up面那行Time的时刻:第一轮有时刻就画,之后离Previous match有时刻的轮隔了 [TIME_MARK_GAP_MS] 以Up才画;
 * 这一轮前面紧挨着通话行(通话行自己带Time)", "or这一轮None时刻时为 null。
 */
internal fun timeMarkAt(exchanges: List<Exchange>, index: Int, calls: CallMarks): Long? {
    if (calls.before(index).isNotEmpty()) return null
    val at = exchanges.getOrNull(index)?.timeMs ?: return null
    val previous = (index - 1 downTo 0).firstNotNullOfOrNull { exchanges[it].timeMs }
    return at.takeIf { previous == null || at - previous > TIME_MARK_GAP_MS }
}

/** 目标Messages在 [chatItemKeys] 里的 key;轮次orMessages已经不在了时Back null。 */
internal fun chatTargetKey(exchanges: List<Exchange>, target: ChatTarget): String? {
    if (target is ChatTarget.Call) return callStartKey(target.callId)
    val runId = (target as? ChatTarget.Status)?.runId
    val turn = if (runId == null) target.turnIndex else exchanges.indexOfFirst { it.runId == runId }
    val ex = exchanges.getOrNull(turn) ?: return null
    return when (target) {
        is ChatTarget.Message -> {
            val note = target.steerIndex?.let { visibleSteer(ex, it) }
            val showSteps = ex.status.isActive() && !(ex.status == ExchangeStatus.Working && !ex.draft.isNullOrBlank())
            // 插话在工作时是步骤里的一步(None独立行),收成Small字后(Until/写总结)才有独立行可跳
            if (target.steerIndex != null && note != null && !showSteps) "m$turn-${note.id}" else turnStartKey(turn, ex)
        }
        is ChatTarget.Reply -> turnStartKey(turn, ex)
        is ChatTarget.Files -> if (ex.files.isNotEmpty()) "f$turn" else turnStartKey(turn, ex)
        is ChatTarget.Status -> "r$turn"
        is ChatTarget.Call -> callStartKey(target.callId)
    }
}

/** 撤回的插话不在Chat页里Show,按Location找时要Skipped。 */
private fun visibleSteer(ex: Exchange, index: Int): SteerNote? =
    ex.steers.filterNot { it.state == SteerState.Withdrawn }.getOrNull(index)

/** 这一轮的开头:有User气泡就跳到气泡,否则退回结果卡。 */
private fun turnStartKey(turnIndex: Int, ex: Exchange): String =
    if (ex.goal.isNotEmpty()) "u$turnIndex" else "r$turnIndex"

private val ChatTarget.turnIndex: Int
    get() = when (this) {
        is ChatTarget.Message -> this.turnIndex
        is ChatTarget.Reply -> this.turnIndex
        is ChatTarget.Files -> this.turnIndex
        is ChatTarget.Status -> this.turnIndex
        is ChatTarget.Call -> -1
    }

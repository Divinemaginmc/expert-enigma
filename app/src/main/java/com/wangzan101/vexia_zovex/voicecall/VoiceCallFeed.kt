package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPhase
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 通话页Conversations流里的一条:一句话(You/Vexia Zovex,Speak到一半的是 partial),or一张办事步骤卡。
 * 通话页只放这一通里的;整条Conversations在Chat页,之前的通话在「通话Records」里。
 */
sealed interface VoiceCallFeedItem {
    val id: Long

    data class Said(
        override val id: Long,
        val speaker: Speaker,
        val text: String,
        val partial: Boolean,
    ) : VoiceCallFeedItem

    /** 前台派出的一件任务:步骤按出现顺序排,Last一条是Current这步;[phase] 是任务此刻所处的阶段。 */
    data class Task(
        override val id: Long,
        val taskId: String,
        val title: String,
        val steps: List<String>,
        val phase: DeskTaskPhase,
    ) : VoiceCallFeedItem {
        /** 还没收尾(在做", "Queue", "Needs you)。 */
        val running: Boolean get() = phase == DeskTaskPhase.Running || phase == DeskTaskPhase.Queued || phase == DeskTaskPhase.NeedsYou
    }

    enum class Speaker { User, Vexia Zovex }
}

/**
 * 通话页的Conversations流:把会话的转写(含Speak到一半的)和前台派出的任务排成一列,给页面直接画气泡。
 * 只管Show,不写存储(写回Chat是 [VoiceCallTranscript] 的事)。各回调可能From不同线程,内部加锁。
 *
 * - YouSpeak的:partial 段落替Use同一条,final 落定。
 * - Vexia Zovex Speak的:草稿逐段替Use同一条,final(or被打断时的 non-final)落定。
 * - 办事:前台派出的每件任务一张卡,见 [onTasks]。
 */
class VoiceCallFeed(private val maxItems: Int = MAX_ITEMS) {
    private val _items = MutableStateFlow<List<VoiceCallFeedItem>>(emptyList())
    val items: StateFlow<List<VoiceCallFeedItem>> = _items

    private val lock = Any()
    private var nextId = 0L
    /** 第一次收到任务板时已收尾的任务编号(之前派的,不Up卡);还没收到过时为 null。 */
    private var ignored: Set<String>? = null
    // recent 只有 3 条,收集方合并丢Medium间Fast照时会滚过Medium间步骤;Fast照自带的全程 steps 才是完整账目。
    private fun steps(view: DeskTaskView) =
        (view.steps.map { it.text } + listOfNotNull(view.line)).distinct()

    fun onUser(text: String, isFinal: Boolean) = said(VoiceCallFeedItem.Speaker.User, text, partial = !isFinal)

    fun onAssistantDraft(text: String) = said(VoiceCallFeedItem.Speaker.Vexia Zovex, text, partial = true)

    /** 助手一段话落定;被打断的也落定,Speak到哪算哪。 */
    fun onAssistant(text: String) = said(VoiceCallFeedItem.Speaker.Vexia Zovex, text, partial = false)

    /**
     * 前台这次Conversations的任务板:每件任务一张卡(按任务编号),第一次出现时排到Conversations流末尾,
     * 之后每出现一句New进展加一步", "阶段跟着变。第一次收到时已经收尾的是之前派的旧任务,不Up卡。
     */
    fun onTasks(views: List<DeskTaskView>) {
        synchronized(lock) {
            val baseline = ignored ?: views.filter { it.state in ENDED }.map { it.taskId }.toSet().also { ignored = it }
            var current = _items.value
            // 这通里Up过卡的照样跟着变;没卡又已收尾的是Earlier的,不Up卡
            for (view in views.filter { it.taskId !in baseline || hasCard(current, it.taskId) }) current = withTask(current, view)
            if (current !== _items.value) publish(current)
        }
    }

    private fun hasCard(current: List<VoiceCallFeedItem>, taskId: String) =
        current.any { it is VoiceCallFeedItem.Task && it.taskId == taskId }

    private fun withTask(current: List<VoiceCallFeedItem>, view: DeskTaskView): List<VoiceCallFeedItem> {
        val seen = steps(view)
        val index = current.indexOfFirst { it is VoiceCallFeedItem.Task && it.taskId == view.taskId }
        if (index < 0) return current + VoiceCallFeedItem.Task(nextId++, view.taskId, view.title, seen, view.state)
        val card = current[index] as VoiceCallFeedItem.Task
        val steps = card.steps + seen.filter { it !in card.steps }
        if (steps == card.steps && view.state == card.phase) return current
        return current.toMutableList().also { it[index] = card.copy(steps = steps, phase = view.state) }
    }

    private fun said(speaker: VoiceCallFeedItem.Speaker, text: String, partial: Boolean) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        synchronized(lock) {
            val current = _items.value
            val index = current.indexOfLast { it is VoiceCallFeedItem.Said && it.speaker == speaker && it.partial }
            publish(
                if (index >= 0) {
                    val item = current[index] as VoiceCallFeedItem.Said
                    current.toMutableList().also { it[index] = item.copy(text = clean, partial = partial) }
                } else {
                    current + VoiceCallFeedItem.Said(nextId++, speaker, clean, partial)
                },
            )
        }
    }

    /** 超过 [maxItems] 条时只留最New的(整段都在Chat页里)。 */
    private fun publish(items: List<VoiceCallFeedItem>) {
        _items.value = if (items.size > maxItems) items.takeLast(maxItems) else items
    }

    companion object {
        const val MAX_ITEMS = 80

        private val ENDED = setOf(DeskTaskPhase.Done, DeskTaskPhase.Failed, DeskTaskPhase.Cancelled)
    }
}

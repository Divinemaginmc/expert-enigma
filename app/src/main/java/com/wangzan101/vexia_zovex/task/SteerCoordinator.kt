package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.InputReceipt
import com.wangzan101.vexia_zovex.core.run.RunInbox
import java.util.UUID

/**
 * 一个任务Running插的话的收发", "去向与撤回。原 TaskRun 里的插话逻辑整体搬到这里。
 * 需要读的 TaskRun 瞬时字段([loop]/[stopPressed]/[mcpExternalId])经 lambda 注入,读CurrentValue。
 */
internal class SteerCoordinator(
    private val service: TaskService,
    private val conversationId: String,
    private val state: TaskRunState,
    private val inbox: RunInbox,
    private val loop: () -> AgentLoop?,
    private val stopPressed: () -> Boolean,
    private val mcpExternalId: () -> String?,
) {
    /** 插话撤掉的那段Reply,等这一批插话里第一句交给Model时挂到它Up面。 */
    private val steerJoin = SteerJoin()

    /**
     * 同一Conversations在任务Running的New原话，交给Down一次Model步；准备阶段也会先排在 Inbox。
     * [messageId] 是界面给这句话的编号,界面据此标出它的去向(见 [SteerNote])。
     */
    fun steer(text: String, messageId: String = UUID.randomUUID().toString()) {
        synchronized(service.taskState.shownLock) {
            state._steers.value = state._steers.value + SteerNote(messageId, text, SteerState.Pending)
            // 收件箱收Down了就马Up告诉User:Model此刻的请求已撤掉,Next就带着这句话Think(交给Model时再Change成已加入)
            if (inbox.steer(messageId, text) == InputReceipt.Accepted) markSteers(setOf(messageId), SteerState.Received, from = SteerState.Pending)
            else {
                if (stopPressed()) markSteers(setOf(messageId), SteerState.Cancelled)
                else {
                    markSteers(setOf(messageId), SteerState.Next)
                    service.deferMessage(conversationId, text, messageId)
                }
            }
        }
    }

    /** Remote追加只归Current任务;与Status发布互斥,收件箱再原子核对是否已经Until/Cancel。 */
    fun steerRemote(text: String): String? = synchronized(state.publishLock) delivery@{
        if (state.ended || stopPressed() || mcpExternalId() == null || state._state.value !is TaskState.Running) return@delivery null
        if (loop()?.state?.value?.let { it !is TaskState.Running } == true) return@delivery null
        val id = UUID.randomUUID().toString()
        synchronized(service.taskState.shownLock) {
            // 先记Messages,再唤醒Model;消费事件可能紧跟着发生,不能把 Joined Change回 Received。
            state._steers.value = state._steers.value + SteerNote(id, text, SteerState.Received, remote = true)
            if (inbox.steerCurrent(id, text) != InputReceipt.Accepted) {
                state._steers.value = state._steers.value.filterNot { it.id == id }
                return@delivery null
            }
            id
        }
    }

    /** 撤回PhoneUp插的", "Model还没取走的那句;已取走", "已收尾or是Computer追加的(收件箱Refuse)Back false,去向不变。 */
    fun withdrawSteer(messageId: String): Boolean = synchronized(service.taskState.shownLock) {
        if (!inbox.withdrawSteer(messageId)) return@synchronized false
        markSteers(setOf(messageId), SteerState.Withdrawn)
        true
    }

    /** Phone插话可转Down一任务;Remote插话只能用于Current任务,未消费的一律作废,不Change变Source和Permissions。 */
    fun handoffUnconsumed(cancelled: Boolean = stopPressed()) {
        val left = inbox.handoffUnconsumed()
        val (discard, next) = left.partition { cancelled || it.currentTaskOnly }
        markSteers(discard.map { it.messageId }.toSet(), SteerState.Cancelled)
        markSteers(next.map { it.messageId }.toSet(), SteerState.Next)
        next.forEach { service.deferMessage(conversationId, it.text, it.messageId) }
    }

    fun joinedSteers(): List<String> = joined().map { it.text }

    /** 和 [joinedSteers] 一一对应:每句插话打断的那段Reply,没打断的是空串。 */
    fun joinedInterrupted(): List<String> = joined().map { it.interrupted.orEmpty() }

    /** 和 [joinedSteers] 一一对应:每句插话交给Model之前已经Speak完的那段Reply,None的是空串。 */
    fun joinedFinished(): List<String> = joined().map { it.finished.orEmpty() }

    private fun joined() = state._steers.value.filter { it.state == SteerState.Joined }

    private fun joinSteer(id: String) {
        synchronized(service.taskState.shownLock) { state._steers.value = steerJoin.joined(state._steers.value, id) }
    }

    /** 把 [ids] 这几句Change成 [to];给了 [from] 时只Change还在那个Status的(收Down和交给Model可能先后颠倒,不往回Change)。 */
    private fun markSteers(ids: Set<String>, to: SteerState, from: SteerState? = null) {
        if (ids.isEmpty()) return
        synchronized(service.taskState.shownLock) {
            state._steers.value = state._steers.value.map { if (it.id in ids && (from == null || it.state == from)) it.copy(state = to) else it }
        }
    }

    // 供 TaskRun 的 liveEvents 委托(插话相关事件)
    fun onInterrupted(detail: String) { steerJoin.interrupted(detail) }
    fun onFinished(detail: String) { steerJoin.finished(detail) }
    fun onSteerReceived(detail: String) { joinSteer(detail) }
}

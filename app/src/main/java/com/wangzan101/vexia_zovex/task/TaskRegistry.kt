package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.MemoryRunStore
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunPhase
import com.wangzan101.vexia_zovex.core.run.RunStore
import com.wangzan101.vexia_zovex.core.run.StoredRun
import com.wangzan101.vexia_zovex.core.screen.uistate.AppWait

sealed interface StartResult<out R> {
    data class Started<R>(val run: R) : StartResult<R>
    /** 超出任务总数Up限,排在队里第 [position] 个。 */
    data class Queued<R>(val run: R, val position: Int) : StartResult<R>
    /** 已登记过的渠道Messages不再次执行，Package括进程重启后Server端重投的Messages。 */
    data object DuplicateChannelMessage : StartResult<Nothing>
    /** 这个Queue项已经登记过运行；None论运行后来是Interrupt", "Cancel还是Until，都不能再次执行。 */
    data object DuplicateFollowUp : StartResult<Nothing>
    /** 这个Conversations已经有任务(在跑or在Queue):照 M1 规则不收,由Conversations自己Queue。 */
    data object AlreadyRunningInConversation : StartResult<Nothing>
}

/**
 * 按Conversations索引的运行Medium任务", "任务总数Up限", "Phone座位([seats])与跨任务的全局锁。
 * [limit] 只是总数Up限(宽的常量,见 [TaskCapacity]),同时ActionsPhone的任务数由座位限制,Chat不受它影响。
 * [create] 在登记时建任务对象;R 在产品里是 [TaskRun],Test里Use成普通对象。
 */
class TaskCenter<R : Any>(
    private val limit: () -> ParallelLimit,
    private val conversationOf: (R) -> String,
    /** 任务的唯一编号(Notifications按钮带着它);同一Conversations前后两个任务的编号不同。 */
    private val keyOf: (R) -> String,
    val store: RunStore = MemoryRunStore(),
    val resources: ResourceScheduler = ResourceScheduler(),
    /** 同ConversationsDown一件任务的持久队列;Test里Use成内存实现。 */
    val followUps: FollowUpQueue = FollowUpQueue(),
    /** 同Workspace串行化Use的键;Default按Conversations各自隔离,传入Workspace解析器后同ProjectConversations会Queue串行。 */
    private val workspaceOf: (R) -> String = conversationOf,
    private val resolveWorkspace: (String) -> String = { it },
    /** Phone座位数,每次现读;在 [PhoneSeats] 的锁里Calls,必须便宜", "不拿别的锁。 */
    seatCount: () -> Int = { 1 },
    private val create: (conversationId: String, goal: String) -> R,
) {
    private val running = mutableListOf<R>()
    private val queued = mutableListOf<R>()
    /** 同时ActionsPhone的名额,按任务编号([keyOf])占;任务收尾时在 [onEnded] 里放掉。 */
    val seats = PhoneSeats(seatCount)
    /** 迁移Medium的Calls方Resume从这里拿资源，实际所有权归 [resources]。 */
    val clipLock get() = resources.clipboard
    val takeoverQueue get() = resources.takeoverQueue

    /**
     * [epoch] 是创建/入队这一刻Conversations的持久代次(由Calls方从 ConversationStore 取),随运行账本一起存Down;
     * Conversations随后被删时它的代次加一,这次运行的收尾写回就成了过期的,不会再写回来。
     */
    @Synchronized
    fun tryStart(conversationId: String, goal: String, queueInConversation: Boolean = false,
        channelPeer: ChannelPeer? = null, channelMessageId: String? = null,
        followUp: QueuedFollowUp? = null, epoch: Long = 0,
        triggerWindowKey: String? = null, triggerCondition: String? = null): StartResult<R> {
        if (channelMessageId != null) {
            val source = channelPeer?.withoutReplyReference()
            if (store.all().any {
                it.channelMessageId == channelMessageId && it.channelPeer?.withoutReplyReference() == source
            }) return StartResult.DuplicateChannelMessage
        }
        if (followUp != null && store.all().any { it.followUpId == followUp.id }) {
            followUps.remove(followUp.id)
            return StartResult.DuplicateFollowUp
        }
        val workspace = resolveWorkspace(conversationId)
        val sameConversation = byConversation(conversationId) != null
        if (sameConversation && !queueInConversation) {
            // 点Send和任务收尾撞在一起:在同一个锁里放回队列,Calls方据此知道Down一件还排着
            followUp?.let { followUps.add(it) }
            return StartResult.AlreadyRunningInConversation
        }
        val sameWorkspaceActive = runs().any { workspaceOf(it) == workspace }
        val run = create(conversationId, goal)
        val record = StoredRun(RunId(keyOf(run)), conversationId, goal, RunPhase.Preparing,
            triggerWindowKey = triggerWindowKey, channelPeer = channelPeer, channelMessageId = channelMessageId,
            userText = triggerCondition, followUpId = followUp?.id, epoch = epoch)
        return if (!sameConversation && !sameWorkspaceActive && running.size < limit().max) {
            store.save(record)
            running += run
            StartResult.Started(run)
        } else {
            // 容量队列也保留持久Queue项，真正 markRunning 时才Remove；进程死亡不会留DownNone法Restore的空档。
            store.save(record.copy(phase = RunPhase.Queued))
            queued += run
            StartResult.Queued(run, queued.size)
        }
    }

    @Synchronized fun runs(): List<R> = running + queued
    @Synchronized fun running(): List<R> = running.toList()
    @Synchronized fun queued(): List<R> = queued.toList()
    @Synchronized fun isQueued(run: R): Boolean = queued.any { it === run }
    @Synchronized fun byConversation(id: String): R? = runs().firstOrNull { conversationOf(it) == id }
    @Synchronized fun byKey(key: String): R? = runs().firstOrNull { keyOf(it) == key }

    /**
     * 占着or等着Phone座位的任务(不含 [ignore]);只Chat", "没碰Phone的不算。
     * 锁序是 TaskCenter → [PhoneSeats],座位那边不回调这里。
     */
    @Synchronized fun phoneUsers(ignore: R? = null): List<R> {
        val keys = seats.holders().toSet() + seats.waiting()
        return runs().filter { it !== ignore && keyOf(it) in keys }
    }

    /**
     * 任务 [owner] 要在自己的屏Up开 [pkg]:没人占", "自己占着", "or占着的任务已经不In use它([stillUsed] 为假,
     * 比如 App 自己关掉了)时占Down并Back true;否则另一个任务正In use,Back false。查与占在同一把锁里,两个任务同时开同一个 App 只有一个能成。
     */
    @Synchronized
    fun reserve(pkg: String, owner: String, stillUsed: () -> Boolean): Boolean {
        return resources.reserveApp(pkg, owner, { byKey(it) != null }, stillUsed)
    }

    /** 任务 [owner] 此刻能不能占 [pkg](只查不占,规则同 [reserve])。 */
    @Synchronized
    fun appFree(pkg: String, owner: String, stillUsed: () -> Boolean): Boolean =
        resources.appFree(pkg, owner, { byKey(it) != null }, stillUsed)

    /**
     * 任务 [owner] 等别的任务放开 [pkg],最多 [timeoutMs](见 [ResourceScheduler.awaitApp]:互相等的不等)。
     * Suspend着等,不拿这里的锁;在不在跑按From等那一刻的任务名单认。
     */
    suspend fun awaitApp(pkg: String, owner: String, timeoutMs: Long, free: suspend () -> Boolean): AppWait {
        val active = synchronized(this) { runs().map(keyOf).toSet() }
        return resources.awaitApp(pkg, owner, timeoutMs, { it in active }, free)
    }

    /** 还在Queue就移出队伍并Back true(Calls方记为Cancelled);已经开跑Back false,由任务自己Cancel。 */
    @Synchronized
    fun cancelIfQueued(run: R): Boolean {
        if (queued.none { it === run }) return false
        val record = store.get(RunId(keyOf(run)))
        record?.let { store.save(it.copy(phase = RunPhase.Ended)) }
        record?.followUpId?.let(followUps::remove)
        return queued.removeAll { it === run }
    }

    /** 任务Until(orQueue时被Cancel);Back因此从队里放出来", "该From跑的任务。 */
    @Synchronized
    fun onEnded(run: R): List<R> {
        if (queued.removeAll { it === run }) return emptyList()
        running.removeAll { it === run }
        resources.releaseOwner(keyOf(run))
        seats.release(keyOf(run))
        val started = mutableListOf<R>()
        while (queued.isNotEmpty() && running.size < limit().max) {
            val index = queued.indexOfFirst { candidate ->
                val conv = conversationOf(candidate)
                val ws = workspaceOf(candidate)
                running.none { conversationOf(it) == conv || workspaceOf(it) == ws } &&
                    queued.takeWhile { it !== candidate }.none {
                        conversationOf(it) == conv || workspaceOf(it) == ws
                    }
            }
            if (index < 0) break
            val next = queued.removeAt(index)
            running += next
            store.get(RunId(keyOf(next)))?.let { store.save(it.copy(phase = RunPhase.Preparing)) }
            started += next
        }
        return started
    }

    @Synchronized fun markRunning(run: R) {
        val record = store.get(RunId(keyOf(run)))
        record?.let { store.save(it.copy(phase = RunPhase.Running, roundInProgress = true)) }
        // 到这一步才UntilQueue项的持久生命周期；此前崩溃由运行账本去重并ReportInterrupt。
        record?.followUpId?.let(followUps::remove)
    }

    /** DetailedRecords已经开出:账本只存它的编号,进程重启后可以Read事件Generate交代。 */
    @Synchronized fun markRecord(run: R, recordId: String) {
        store.get(RunId(keyOf(run)))?.let { store.save(it.copy(recordId = recordId)) }
    }

    @Synchronized fun markResult(run: R, reply: String?, deliveryId: String? = null, successful: Boolean? = null) {
        store.get(RunId(keyOf(run)))?.let { store.save(it.copy(phase = RunPhase.Aftercare, reply = reply,
            deliveryId = deliveryId, runSucceeded = successful)) }
    }

    @Synchronized fun markDelivered(run: R) {
        store.get(RunId(keyOf(run)))?.let { store.save(it.copy(phase = RunPhase.Ended, roundInProgress = false)) }
    }

    /**
     * 收尾边界收到", "已经不能注入原 Run 的User原话:这个Conversations此刻None任务就Back true(Calls方尝试From);
     * 还有就先写持久队列,写OKBack false,写Error也Back true 让Calls方走带并发保护的持久化Retry。
     * 查与留在同一把锁里,和 [onEnded] 不会错开。
     */
    @Synchronized fun deferOrStart(threadId: String, text: String, id: String, source: QueuedSource = QueuedSource.Fallback): Boolean {
        if (byConversation(threadId) == null) return true
        // 写Error也交给 startFollowUp Try again;tryStart 会在同一把锁里Block并发,绝不把未落盘项Report成已Queue。
        return !followUps.add(QueuedFollowUp(id, threadId, text, System.currentTimeMillis(), source))
    }

    /** From之前先确认Queue项已持久化；已经在账本里的 claimed 项不需要重写。 */
    @Synchronized fun persistFollowUp(item: QueuedFollowUp): Boolean {
        if (store.all().any { it.followUpId == item.id }) {
            followUps.remove(item.id)
            return true
        }
        return followUps.containsId(item.id) || followUps.add(item)
    }

    /** 这个Conversations的Down一件;只取一件,所在ConversationsNone任务时才取。 */
    @Synchronized fun takeReady(conversationId: String? = null): List<QueuedFollowUp> {
        val started = store.all().mapNotNull { it.followUpId }.toSet()
        started.forEach(followUps::remove)
        return followUps.claimNext({ byConversation(it) == null }, conversationId) { it.id in started }
    }

    @Synchronized fun cancelFollowUp(id: String): Boolean = followUps.cancel(id) != null

}

/** 迁移期旧Name，现有Calls方和Test仍可逐步转到 TaskCenter。 */
typealias TaskRegistry<R> = TaskCenter<R>

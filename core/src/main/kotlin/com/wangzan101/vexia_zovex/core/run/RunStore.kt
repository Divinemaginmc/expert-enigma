package com.wangzan101.vexia_zovex.core.run

/** 运行Status的最Small持久化Records。运行Interrupt后只告知并Allow重跑，不从屏幕Medium途续跑。 */
data class StoredRun(
    val id: RunId,
    val threadId: String,
    val goal: String,
    val phase: RunPhase,
    val reply: String? = null,
    val deliveryId: String? = null,
    val roundInProgress: Boolean = false,
    val triggerWindowKey: String? = null,
    val runSucceeded: Boolean? = null,
    /** 非本机任务的ReplyAddress与入站编号；旧Records缺省时仍按本机任务Restore。 */
    val channelPeer: ChannelPeer? = null,
    val channelMessageId: String? = null,
    /** 给人看", "记进Conversations的原话;条件检查运行的 [goal] 是Generate的检查目标,这里存User写的条件原文。 */
    val userText: String? = null,
    /** 持久Queue项的编号;Restore时据此防止已登记的运行被再次入队执行。 */
    val followUpId: String? = null,
    /** DetailedRun records的编号;进程Interrupt后Read only它Generate交代,不据此重放Tool calling。 */
    val recordId: String? = null,
    /**
     * 运行创建(入队)时这个Conversations的持久代次(见 app 模块 ConversationStore 的 epoch)。
     * Conversations被删一次代次加一,收尾和Restore写回时核对:过期运行写的那一轮不再把已删的Conversations写回来。
     * 旧RecordsNone这一项,当作 0(从没删过的Conversations也是 0)。
     */
    val epoch: Long = 0,
)

interface RunStore {
    /**
     * 存一条Records。所有实现都守「接手」约定(写法统一用 [putTakingOver]):New登记的Scheduled运行(账本里None yet这个编号", "带 triggerWindowKey)
     * 在同一次写入里替Down同一时段Not started yet过的Records([neverStartedScheduled]),即派发前留Down的交接Records", "重启前排着队的旧运行。
     * 两件事一起落盘:Medium途被杀,账本里要么还是旧的那条(Restore时按Queue重派),要么已是New运行,不会一条都None。
     */
    fun save(record: StoredRun)
    fun get(id: RunId): StoredRun?
    fun all(): List<StoredRun>

    /**
     * 进程重启or任务Server销毁时逐个MarkInterrupt，不能静默把Tool calling再跑一遍。[live] 里是此刻还在跑的运行,不动它们。
     * Not started yet执行的Scheduled运行([neverStartedScheduled])也不动:它什么都没做过,交给Scheduled一侧按原时段重New派发or交代「未能启动」。
     * 两个时机(重启善后", "任务Server销毁)都经这里,规则只写这一处。
     */
    fun interruptUnfinished(live: Set<RunId> = emptySet()): List<StoredRun> {
        val interrupted = all().filter {
            it.phase != RunPhase.Ended && it.phase != RunPhase.Interrupted && it.id !in live && !it.neverStartedScheduled
        }
        interrupted.forEach { save(it.copy(phase = RunPhase.Interrupted)) }
        return interrupted
    }
}

/**
 * Scheduled task这一次只是排Up了队", "还一次都没From执行,进程就在它From之前被回收or重启了。
 * 它什么都没做过:重启时不算「Interrupt」,不NotesResult needs checking,由Scheduled一侧按原来的时段重New派发。
 */
val StoredRun.neverStartedScheduled: Boolean
    get() = phase == RunPhase.Queued && triggerWindowKey != null

/**
 * [RunStore.save] 的接手约定:[record] 是New登记的Scheduled运行时,先去掉同一时段Not started yet过的Records,再放进 [record]。
 * 被替Down的Records什么都没做过", "也NoneReply,留着只占账本,所以直接去掉。各实Now自己的一次写入里Calls它。
 */
fun MutableMap<RunId, StoredRun>.putTakingOver(record: StoredRun) {
    val key = record.triggerWindowKey
    if (key != null && record.id !in this) values.removeAll { it.triggerWindowKey == key && it.neverStartedScheduled }
    this[record.id] = record
}

class MemoryRunStore : RunStore {
    private val records = linkedMapOf<RunId, StoredRun>()
    @Synchronized override fun save(record: StoredRun) { records.putTakingOver(record) }
    @Synchronized override fun get(id: RunId): StoredRun? = records[id]
    @Synchronized override fun all(): List<StoredRun> = records.values.toList()
}

package com.wangzan101.vexia_zovex.core.proactive

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 同一条Notifications(同一个键)先后Show过的一段Text;[atMs] 是那次的SendTime。 */
data class NoticeLine(val title: String, val text: String, val atMs: Long)

/**
 * 收件箱:只在内存里,最多 [capacity] 条,满了丢最旧的;同一个Notifications键的Update只留最New一条(挪到最New的Location)。
 * 有些 App(比如WeChat)每来一句就把同一条NotificationsResend一遍", "只Use正文,Don’t send会话样式的Messages列表:
 * 这种Notifications另Press keyRemember先后见过的不同Text(由旧到New,最多 [historyLimit] 段,和Up一段一样的不记),免得前面的话被盖掉。
 * 带Messages列表的Notifications自己就带着前面的Messages,不另记。
 * 另记当天的两个计数:收到(过了白名单的)和筛后(过了筛选和去重", "进了收件箱的);Use了一天从零算。
 */
class NoticeInbox(
    private val capacity: Int = DEFAULT_CAPACITY,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val historyLimit: Int = HISTORY_LIMIT,
) {
    /**
     * [records] 由旧到New,每条是这个键的最NewStatus;[day] 是计数所在那天(本地Date的纪元日)。
     * [history] Press key给出NoneMessages列表的Notifications先后见过的Text(由旧到New,Last一段就是RecordsNow的Text)。
     */
    data class Snapshot(
        val records: List<NoticeRecord>,
        val day: Long,
        val received: Int,
        val kept: Int,
        val history: Map<String, List<NoticeLine>> = emptyMap(),
    )

    private val records = LinkedHashMap<String, NoticeRecord>()
    private val history = HashMap<String, List<NoticeLine>>()
    private var day = today()
    private var received = 0
    private var kept = 0
    private val mutable = MutableStateFlow(Snapshot(emptyList(), day, 0, 0))
    val state: StateFlow<Snapshot> = mutable.asStateFlow()

    /** 一条过了白名单的Notifications到了(不管后面留不留)。 */
    @Synchronized fun noteReceived() {
        rollDay()
        received++
        publish()
    }

    /** 放进一条已筛过", "去过重的Records。 */
    @Synchronized fun add(record: NoticeRecord) {
        rollDay()
        kept++
        records.remove(record.key)
        records[record.key] = record
        remember(record)
        while (records.size > capacity) records.remove(records.keys.first())
        dropOrphanHistory()
        publish()
    }

    /** User已经看过(点开or划掉)的Notifications。 */
    @Synchronized fun remove(key: String) {
        history.remove(key)
        if (records.remove(key) != null) publish()
    }

    /**
     * 和Notifications栏对一遍:[active] 是Notifications栏里Now有的AllNotifications的键,不在里面的Records去掉(锁屏期间被User处理了", "被 App 撤回了", "
     * 超时了——那一阵监Listen是解绑的,没收到Remove的回调)。Back去掉了几条。只能拿一次读成了的Notifications栏来对:读不出来不是「空的」。
     */
    @Synchronized fun retainKeys(active: Set<String>): Int {
        val gone = records.keys.filter { it !in active }
        if (gone.isEmpty()) return 0
        gone.forEach { records.remove(it); history.remove(it) }
        publish()
        return gone.size
    }

    /** 某个 App 不再勾选时,它的Records一并去掉。 */
    @Synchronized fun removePackages(keep: (String) -> Boolean) {
        if (records.values.removeAll { !keep(it.packageName) }) {
            dropOrphanHistory()
            publish()
        }
    }

    @Synchronized fun clear() {
        records.clear()
        history.clear()
        publish()
    }

    @Synchronized fun snapshot(): Snapshot {
        rollDay()
        publish()
        return mutable.value
    }

    /** 带Messages列表的不另记(并丢掉以前记的);和Up一段Text一样的不记;只留Recent [historyLimit] 段。 */
    private fun remember(record: NoticeRecord) {
        if (record.messages.isNotEmpty()) {
            history.remove(record.key)
            return
        }
        val before = history[record.key].orEmpty()
        val last = before.lastOrNull()
        // 群里的每一段带Up是谁Speak的(见 [NoticeRecord.said])
        if (last != null && last.title == record.title && last.text == record.said) return
        history[record.key] = (before + NoticeLine(record.title, record.said, record.postedAtMs)).takeLast(historyLimit)
    }

    /** Records没了(满了被挤掉", "按Package名去掉)的键,它的TextRecords也不留。 */
    private fun dropOrphanHistory() {
        history.keys.retainAll(records.keys)
    }

    private fun today(): Long = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate().toEpochDay()

    private fun rollDay() {
        val now = today()
        if (now != day) { day = now; received = 0; kept = 0 }
    }

    private fun publish() {
        mutable.value = Snapshot(records.values.toList(), day, received, kept, HashMap(history))
    }

    companion object {
        const val DEFAULT_CAPACITY = 200
        const val HISTORY_LIMIT = 10
    }
}

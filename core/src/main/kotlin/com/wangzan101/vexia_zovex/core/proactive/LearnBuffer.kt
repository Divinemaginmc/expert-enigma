package com.wangzan101.vexia_zovex.core.proactive

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User拿这条系统Notifications做了什么:是我们自己从系统看到的(监Listen的Remove原因),不是Notifications里写的。 */
enum class LearnOutcome {
    /** 还在Notifications栏里,or被「AllClear」一并清掉(不Speak明什么)。 */
    None,
    /** 点开了。 */
    Opened,
    /** 单独划掉了。 */
    Dismissed,
}

/**
 * 留着待归纳的一条Notifications。[title]", "[text] 是清洗过的NotificationsText(第三方写的,不可信),归纳完([state] 为 Done)就Clear,
 * 只留Down它被归到了哪些话题([topics]),OK让之后才到的点开/划掉也能算到那些话题Up。
 * [sig] 是这个键当时Text的指纹(SHA-256 的前 8 个字节;Text归纳完就清掉了,只能靠它比),同一个键同样的Text
 * 在 [LearnTuning.REPEAT_WINDOW_MS] 之内只记一次。
 */
data class LearnEvent(
    val seq: Long,
    val key: String,
    val packageName: String,
    val postedAtMs: Long,
    val title: String,
    val text: String,
    val outcome: LearnOutcome = LearnOutcome.None,
    val state: State = State.Pending,
    val topics: Set<String> = emptySet(),
    val sig: Long = 0,
    /** 这条NotificationsFrom群聊(true)还是私聊(false);看不出来为 null(见 [NoticeRecord.group])。是我们按Notifications的写法拆出来的,不是ModelSpeak的。 */
    val group: Boolean? = null,
    /** 这段TextRecent一次出现(原样Resend也算)的Time:离它够久再出现才算New的一次(见 [LearnTuning.REPEAT_WINDOW_MS])。 */
    val seenAtMs: Long = postedAtMs,
    /** [title] 是发言人", "不是会话的Name(见 [NoticeRecord.titleIsSpeaker]):不拿它认联系人。 */
    val titleIsSpeaker: Boolean = false,
) {
    enum class State { Pending, Sending, Done }
}

/**
 * 归纳用的事件缓冲:只在内存里(进程没了就没了,可以接受:归纳本来就是攒统计),和收件箱各管各的——
 * 收件箱里的Records被点开", "划掉后,这里的事件还在。最多 [capacity] 条,满了先丢已归纳过的最旧的,再丢待归纳的最旧的(在发的不丢)。
 * 不是线程安全的:都在 ProactiveRuntime 那条串行协程Up调;界面Read only [state]。
 */
class LearnBuffer(private val capacity: Int = LearnTuning.BUFFER_CAP) {
    /** 给界面的数:总共留着几条,其Medium几条待归纳。 */
    data class Summary(val total: Int = 0, val pending: Int = 0)

    private val events = ArrayList<LearnEvent>()
    /** 刚被认成StatusShow", "事件已经去掉的键(见 [forgetKey]):它被点开", "划掉时不往回找。 */
    private val withdrawn = HashSet<String>()
    private var seq = 0L
    private val mutable = MutableStateFlow(Summary())
    val state: StateFlow<Summary> = mutable.asStateFlow()

    /**
     * 收件箱收Down了一条(已清洗)。同一个键同样的Title和正文在 [LearnTuning.REPEAT_WINDOW_MS] 之内只记一次
     * (隔得更久的是New的一次,比如第二天又发来的同一句话);都是空的不记。Remember了Back true。
     *
     * [newMessages] 是这条Notifications的Messages列表里这回才见到的几条(会话样式的Notifications;见 [NoticeDedup.admit]):有的话,
     * 归纳用的那句话就是它们(由旧到New,放不Down时留New的),不是Notifications的正文——正文常常是空的,or只有Last一句,
     * 只看正文的话锁屏期间攒Down的前几句就归纳不到了。判定和Notifications原文也是看Messages列表的。
     */
    fun capture(record: NoticeRecord, newMessages: List<NoticeMessage> = emptyList()): Boolean {
        val title = NoticeFilter.clean(record.title, LearnTuning.TITLE_MAX)
        val text = NoticeFilter.clean(if (newMessages.isEmpty()) record.said else lines(newMessages), LearnTuning.TEXT_MAX)
        if (title.isEmpty() && text.isEmpty()) return false
        val sig = fingerprint(title + "\u0000" + text)
        // 同样的Text:离它Up一次出现不久的只是Resend(一条没人管的Notifications被 App 反复Resend,不能每半天算一次),Remember「刚又出现过」就行;
        // 安静了够久再出现的才是New的一次
        val i = events.indexOfLast { it.key == record.key && it.sig == sig }
        if (i >= 0 && kotlin.math.abs(record.postedAtMs - events[i].seenAtMs) < LearnTuning.REPEAT_WINDOW_MS) {
            events[i] = events[i].copy(seenAtMs = maxOf(events[i].seenAtMs, record.postedAtMs))
            return false
        }
        withdrawn.remove(record.key)
        events += LearnEvent(
            ++seq, record.key, record.packageName, record.postedAtMs, title, text, sig = sig, group = record.group,
            titleIsSpeaker = record.titleIsSpeaker,
        )
        evict()
        publish()
        return true
    }

    /** 几条Messages并成一句(带着谁Speak的,由旧到New):最多 [LearnTuning.NEW_LINES_MAX] 条", "总共不超过 [LearnTuning.TEXT_MAX] 个字,放不Down时留New的。 */
    private fun lines(messages: List<NoticeMessage>): String {
        val picked = ArrayList<String>()
        var chars = 0
        for (m in messages.asReversed()) {
            if (picked.size >= LearnTuning.NEW_LINES_MAX) break
            val line = NoticeFilter.clean(listOfNotNull(m.sender, m.text).joinToString(": "), LearnTuning.TEXT_MAX)
            if (line.isEmpty()) continue
            val cost = line.length + if (picked.isEmpty()) 0 else LINE_BREAK.length
            if (picked.isNotEmpty() && chars + cost > LearnTuning.TEXT_MAX) break
            picked += line
            chars += cost
        }
        return picked.asReversed().joinToString(LINE_BREAK)
    }

    /**
     * 系统Speak这条Notifications被点开/划掉了:记到这个键最New的那条事件Up(User点的是Notifications栏里Now那段Text),只记一次。
     * 那条已经归纳过了的,Back它归到的话题(由Calls方补到话题池Up);否则Back空。
     */
    fun outcome(key: String, outcome: LearnOutcome): Set<String> {
        // 被处理掉的是一条StatusShow:它的事件已经去掉了,往回找只会找到同一个键UpEarlier的", "不相干的Notifications,把这次点开/划掉算到那个话题头Up
        if (withdrawn.remove(key)) return emptySet()
        if (outcome == LearnOutcome.None) return emptySet()
        val i = events.indexOfLast { it.key == key }
        if (i < 0) return emptySet()
        val e = events[i]
        if (e.outcome != LearnOutcome.None) return emptySet()
        events[i] = e.copy(outcome = outcome)
        return if (e.state == LearnEvent.State.Done) e.topics else emptySet()
    }

    /**
     * Now该发哪个 App:只看 [eligible] 认的 App 里待归纳的;攒够 [LearnTuning.DUE_COUNT] 条,or最旧的一条已过了
     * [LearnTuning.DUE_AGE_MS],就算到期。几个都到期时先发最旧的那个。None到期的为 null。
     */
    fun due(nowMs: Long, eligible: (String) -> Boolean): String? = events
        .filter { it.state == LearnEvent.State.Pending && eligible(it.packageName) }
        .groupBy { it.packageName }
        .filter { (_, list) -> list.size >= LearnTuning.DUE_COUNT || nowMs - list.minOf { it.postedAtMs } >= LearnTuning.DUE_AGE_MS }
        .minByOrNull { (_, list) -> list.minOf { it.postedAtMs } }
        ?.key

    val pendingCount: Int get() = events.count { it.state == LearnEvent.State.Pending }

    /**
     * 这个键其实是一条被反复Resend的StatusShow(见 [LiveUpdates]):它从 [sinceMs] 起收进来", "还没Send去归纳的那几条去掉。
     * Earlier的", "正在发的那一批不动(在发的由Calls方先Cancel)。有去掉的Back true。
     * 这条Notifications之后被点开", "划掉不算对哪个话题的反馈(见 [outcome]),直到这个键Up又收DownNew的一条。
     */
    fun forgetKey(key: String, sinceMs: Long): Boolean {
        withdrawn += key
        // 只去掉这一阵Resend收进来的:很多 App 所有推送共用一个Notifications键,同一个键UpEarlier的那条WorksNotifications不能跟着丢
        val gone = events.removeAll { it.key == key && it.state == LearnEvent.State.Pending && it.postedAtMs >= sinceMs }
        if (gone) publish()
        return gone
    }

    /** 开一批:这个 App 最旧的待归纳的最多 [LearnTuning.BATCH_MAX] 条,标成在发。 */
    fun begin(packageName: String): List<LearnEvent> {
        check(events.none { it.state == LearnEvent.State.Sending }) { "a batch is already in flight" }
        val picked = events.filter { it.state == LearnEvent.State.Pending && it.packageName == packageName }
            .sortedWith(compareBy({ it.postedAtMs }, { it.seq }))
            .take(LearnTuning.BATCH_MAX)
            .map { it.seq }.toSet()
        events.replaceAll { if (it.seq in picked) it.copy(state = LearnEvent.State.Sending) else it }
        publish()
        return sending()
    }

    /** 在发的这批Now的Look(点开/划掉可能是Send之后才到的),按Send时的顺序。 */
    fun sending(): List<LearnEvent> = events.filter { it.state == LearnEvent.State.Sending }
        .sortedWith(compareBy({ it.postedAtMs }, { it.seq }))

    /** 这批没发成(锁屏Cancel", "预算用完", "开关变了):照旧待归纳。 */
    fun abort() {
        events.replaceAll { if (it.state == LearnEvent.State.Sending) it.copy(state = LearnEvent.State.Pending) else it }
        publish()
    }

    /** 这批Error了(超时", "ModelError", "Reply读不懂):丢掉,不Retry。Back丢了几条。 */
    fun fail(): Int {
        val before = events.size
        events.removeAll { it.state == LearnEvent.State.Sending }
        publish()
        return before - events.size
    }

    /** 这批归纳完了:按 seq Remember各条归到的话题,Text清掉。 */
    fun finish(topicsBySeq: Map<Long, Set<String>>) {
        events.replaceAll {
            if (it.state != LearnEvent.State.Sending) it
            else it.copy(state = LearnEvent.State.Done, title = " ", text = " ", topics = topicsBySeq[it.seq].orEmpty())
        }
        publish()
    }

    /** 话题 [from] 被User并进了 [into]:事件Up指着它的Change指那一个(之后才到的点开/划掉算到那一个Up)。 */
    fun remapTopic(from: String, into: String) {
        events.replaceAll { if (from in it.topics) it.copy(topics = it.topics - from + into) else it }
    }

    /** 话题被删了:事件Up不再指着它。 */
    fun forgetTopics(ids: Set<String>) {
        if (ids.isEmpty()) return
        events.replaceAll { if (it.topics.any(ids::contains)) it.copy(topics = it.topics - ids) else it }
    }

    /** 不再收的 App(Cancel勾选", "不从它归纳)的事件一并去掉;在发的那批不动(由Calls方先Cancel)。 */
    fun purge(keep: (String) -> Boolean) {
        if (events.removeAll { it.state != LearnEvent.State.Sending && !keep(it.packageName) }) publish()
    }

    fun clear() {
        events.clear()
        publish()
    }

    private fun evict() {
        while (events.size > capacity) {
            val i = events.indexOfFirst { it.state == LearnEvent.State.Done }
                .takeIf { it >= 0 } ?: events.indexOfFirst { it.state == LearnEvent.State.Pending }
            if (i < 0) break
            events.removeAt(i)
        }
    }

    private fun publish() {
        mutable.value = Summary(events.size, pendingCount)
    }

    private companion object {
        /** 并成一句时两条Messages之间的分隔(清洗会把Use行并成空格,所以NoneUse行)。 */
        const val LINE_BREAK = " / "

        /** Text的指纹:SHA-256 的前 8 个字节(用 32 位的 hashCode 的话,「Aa」和「BB」这样不同的两句会撞Up)。只在内存里用。 */
        fun fingerprint(s: String): Long {
            val d = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            var out = 0L
            for (i in 0 until 8) out = (out shl 8) or (d[i].toLong() and 0xff)
            return out
        }
    }
}

package com.wangzan101.vexia_zovex.core.proactive

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 一条「Worth a look」:判定为 [TriageDecision.Surface] 时那条Records的Look和Model写的理由。Text都FromNotifications(和Model),只当普通TextShow。
 * [seen] 是User点开过提醒", "它已经写进了提醒Conversations。
 */
data class NoticeHint(
    val key: String,
    val packageName: String,
    val postedAtMs: Long,
    val title: String,
    val text: String,
    val reason: String,
    val seen: Boolean = false,
)

/** User对提醒的反应,按 App 计(只在内存里,暂时只Show,不影响任何行为)。 */
data class HintFeedback(
    /** 提醒还在时点开了(看到了)。 */
    val seen: Int = 0,
    /** 还没点开提醒,User就在Notifications栏里点开or划掉了那条Notifications。 */
    val dismissedUnseen: Int = 0,
)

/**
 * 「Worth a look", "还没看」的那几条:纯逻辑,只在内存里,不碰Notifications以外的东西。
 *
 * 由 [sync] 喂收件箱的Records和判定结果(SendTime对Up", "判为Worth a look的才算);[list] 是还在收件箱里的提醒(New的在前,最多 [limit] 条),
 * [unseen] 是其Medium还没看过的条数(胶囊Up的数)。
 * - 点开提醒([markSeen]):写进提醒Conversations的那几条记为看过,条数归零;它们还留在 [list] 里(主动Capabilities页Up的计数用)。
 * - Records从收件箱里没了(User点开or划掉了Notifications", "App 不再勾选", "功能关掉),它的提醒随之没了;User点开or划掉的先经 [dismissed] 记一笔。
 * - 判定关掉([sync] 的 triageOn 为 false):列表Clear;看过到哪条的Records留着,再Open时看过的不再冒出来。
 * - 反馈计数([State.feedback])跟着进程,功能关掉也不清(暂时只在主动Capabilities页UpShow两个数)。
 * - 同一个键又被判为Worth a look:看过之后,只有Notifications的SendTime比看过的那次New才算New的。
 * - NotificationsUpdate了", "New的这次还没判完(orTriage failed):先留着原来那条;判完不是Worth a look的就拿掉。
 * - 超过 [limit] 条时最旧的挤掉,不计数,之后也不再冒出来(除非那条Notifications又Update", "又判为Worth a look)。
 */
class NoticeHints(private val limit: Int = LIMIT) {
    data class State(val list: List<NoticeHint> = emptyList(), val feedback: Map<String, HintFeedback> = emptyMap()) {
        val unseen: Int get() = list.count { !it.seen }
        val seenTotal: Int get() = feedback.values.sumOf { it.seen }
        val dismissedUnseenTotal: Int get() = feedback.values.sumOf { it.dismissedUnseen }
    }

    private val items = HashMap<String, NoticeHint>()
    /** 各键看过的那次SendTime:不比它New的同一键不再算New提醒。 */
    private val acked = HashMap<String, Long>()
    private val feedback = HashMap<String, HintFeedback>()
    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()

    /** 收件箱和判定结果变了:[marks] 按Notifications键,SendTime和Records对Up才算数。 */
    @Synchronized fun sync(records: List<NoticeRecord>, marks: Map<String, TriageMark>, triageOn: Boolean) {
        val byKey = records.associateBy { it.key }
        items.keys.retainAll(byKey.keys)
        acked.keys.retainAll(byKey.keys)
        if (!triageOn) {
            items.clear()
            publish()
            return
        }
        for (r in records) {
            val mark = marks[r.key]?.takeIf { it.postedAtMs == r.postedAtMs }
            val verdict = (mark as? TriageMark.Done)?.verdict
            val old = items[r.key]
            if (verdict == null) continue // 还没判完orError:原来那条(如果有)先留着
            if (verdict.decision != TriageDecision.Surface) {
                items.remove(r.key)
                continue
            }
            if (old != null && old.postedAtMs >= r.postedAtMs) continue
            if ((acked[r.key] ?: Long.MIN_VALUE) >= r.postedAtMs) continue
            items[r.key] = NoticeHint(r.key, r.packageName, r.postedAtMs, r.title, r.said, verdict.reason)
        }
        trim()
        publish()
    }

    /** User在Notifications栏里点开or划掉了这条Notifications(收件箱随后拿掉它):还没看过的记一笔「没看就处理了」。 */
    @Synchronized fun dismissed(key: String) {
        val h = items.remove(key) ?: return
        if (!h.seen) bump(h.packageName) { it.copy(dismissedUnseen = it.dismissedUnseen + 1) }
        acked.remove(key)
        publish()
    }

    /** 这条Notifications其实不该收(认出来是一条被反复Resend的StatusShow,见 [LiveUpdates]):提醒拿掉。不是User处理掉的,不记「没看就处理了」。 */
    @Synchronized fun withdraw(key: String) {
        if (items.remove(key) == null) return
        acked.remove(key)
        publish()
    }

    /**
     * User点开了提醒,[shown] 这几条已经写进了提醒Conversations:记为看过。只认键和SendTime都对得Up的——
     * 写的过程Medium同一条Notifications又Update了", "又来了New的提醒,那些还没给User看过,照样算没看。
     */
    @Synchronized fun markSeen(shown: List<NoticeHint>) {
        var changed = false
        for (s in shown) {
            val h = items[s.key] ?: continue
            if (h.seen || h.postedAtMs != s.postedAtMs) continue
            items[s.key] = h.copy(seen = true)
            acked[s.key] = maxOf(acked[s.key] ?: Long.MIN_VALUE, h.postedAtMs)
            bump(h.packageName) { it.copy(seen = it.seen + 1) }
            changed = true
        }
        if (changed) publish()
    }

    /** 只留最New的 [limit] 条(按SendTime);挤掉的当作过期,记为处理过(不再冒出来,除非那条Notifications又Update了)。 */
    private fun trim() {
        if (items.size <= limit) return
        items.values.sortedByDescending { it.postedAtMs }.drop(limit).forEach {
            items.remove(it.key)
            acked[it.key] = maxOf(acked[it.key] ?: Long.MIN_VALUE, it.postedAtMs)
        }
    }

    private inline fun bump(pkg: String, f: (HintFeedback) -> HintFeedback) {
        feedback[pkg] = f(feedback[pkg] ?: HintFeedback())
    }

    private fun publish() {
        mutable.value = State(items.values.sortedByDescending { it.postedAtMs }, HashMap(feedback))
    }

    companion object {
        const val LIMIT = 50
    }
}

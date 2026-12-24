package com.wangzan101.vexia_zovex.core.proactive

/**
 * 认出「StatusShow」:同一条Notifications被 App 一遍遍Resend,每次Use几个字——导航的「300 米后Right转」", "配送还有几站", "比分", "倒计时。
 * 它们不是一件件的事,每Use一次字就收一条的话,几分钟就是Up百条没用的东西,判定", "归纳和Notifications原文里全是它。
 *
 * 常驻的", "前台Server的", "不可Clear的", "类别写着导航or进度的,[NoticeFilter] 已经不收了。这里管的是那些什么都没标的:
 * 真机Up看到的一个Maps App 的导航播报就是一条普通的可ClearNotifications,None类别,不出声,每两三秒Resend一次。
 * 能认它的只剩「Resend得有多密」这一样,所以只看这个,不看是哪个 App", "Title里写了什么:
 * - 不出声的Notifications([NoticeRecord.silent]):一分钟里Resend到第 [SILENT_POSTS] 次;
 * - 会出声的Notifications:一分钟里Resend到第 [LOUD_POSTS] 次(人发Messages到不了这么密)。
 * 认出来之后这个键的都不收,一直到它安静了 [QUIET_MS]。
 *
 * Chat不算:一个会话的Notifications本来就是来一句Update一次。带会话样式的", "类别是Messages/邮件/社交的", "已经按Chat的写法拆开了的
 * ([NoticeRecord.group] 不为空)都不看。None这些Mark", "又没测过的Chat App,要一个键Up一分钟来 [LOUD_POSTS] 条才会被当成StatusShow
 * (它的Notifications被User设成了不出声时是 [SILENT_POSTS] 条)。
 *
 * 只在内存里,不落盘;按Notifications键认,最多记 [capacity] 个键。不是线程安全的:在 ProactiveRuntime 那条串行协程Up用。
 */
class LiveUpdates(private val capacity: Int = 200) {
    enum class Verdict {
        /** 照常收。 */
        Normal,
        /** 这一次Resend让它被认成了StatusShow:这一条不收,它前面刚收进来的那几条也该去掉。 */
        BecameLive,
        /** 已经认成StatusShow了:不收。 */
        Live,
    }

    private class Track(var lastPostedAtMs: Long = Long.MIN_VALUE, val posts: ArrayDeque<Long> = ArrayDeque(), var liveUntilMs: Long = Long.MIN_VALUE)

    private val tracks = object : LinkedHashMap<String, Track>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Track>) = size > capacity
    }

    /** [record] 是清洗", "拆OK。同一次Send(SendTime一样)再看一遍不多算一次。 */
    fun observe(record: NoticeRecord): Verdict {
        if (conversation(record)) return Verdict.Normal
        val at = record.postedAtMs
        val t = tracks.getOrPut(record.key) { Track() }
        // 钟被往回拨了很多:以前记的没法比,重来
        if (at < t.lastPostedAtMs - WINDOW_MS) { t.posts.clear(); t.liveUntilMs = Long.MIN_VALUE; t.lastPostedAtMs = Long.MIN_VALUE }
        val live = at <= t.liveUntilMs
        if (at != t.lastPostedAtMs) {
            t.lastPostedAtMs = maxOf(t.lastPostedAtMs, at)
            t.posts.addLast(at)
            while (t.posts.isNotEmpty() && t.posts.first() < at - WINDOW_MS) t.posts.removeFirst()
            while (t.posts.size > LOUD_POSTS) t.posts.removeFirst()
        }
        if (live) {
            t.liveUntilMs = maxOf(t.liveUntilMs, at + QUIET_MS)
            return Verdict.Live
        }
        if (t.posts.size >= if (record.silent) SILENT_POSTS else LOUD_POSTS) {
            t.liveUntilMs = at + QUIET_MS
            return Verdict.BecameLive
        }
        return Verdict.Normal
    }

    /**
     * User点开", "划掉了这个键Up的Notifications:这一条到此为止,同一个键的Down一条从头数(原来被认成StatusShow的,也重New认)。
     * 不这样的话:很多 App 所有推送共用一个Notifications键,User一条条处理掉的几条各不相干的Notifications,也会被数成「同一条在Resend」。
     * App 自己撤回再发的不算(那多半就是在Resend),只有User动的手才调这里。真的StatusShow被划掉后接着Resend的,数到第几次照样再认出来。
     */
    fun ended(key: String) {
        tracks.remove(key)
    }

    fun clear() = tracks.clear()

    companion object {
        /** 数Resend次数的窗口。 */
        const val WINDOW_MS = 60_000L
        /** 不出声的Notifications:窗口里Resend到第几次就算StatusShow。 */
        const val SILENT_POSTS = 4
        /** 会出声的Notifications:窗口里Resend到第几次才算。 */
        const val LOUD_POSTS = 12
        /** 认成StatusShow之后,安静这么久才重New照常收。 */
        const val QUIET_MS = 5 * 60_000L

        private val CONVERSATION_CATEGORIES = setOf("msg", "email", "social")

        /** 这是一条会话的Notifications(来一句Update一次是它本来的Look)。 */
        internal fun conversation(r: NoticeRecord): Boolean =
            r.conversation || r.messages.isNotEmpty() || r.group != null || r.category in CONVERSATION_CATEGORIES
    }
}

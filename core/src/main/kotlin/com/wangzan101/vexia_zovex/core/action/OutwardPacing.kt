package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.net.UrlHost
import kotlin.random.Random

/**
 * 对外动作之间的Interval(纯逻辑,不碰时钟和界面):不可逆判定认出的Send", "Submit(联系别人", "投申请)", "Delete", "Place order,
 * 在同一个网站or App 里连着做时,两次之Interval一段随机的Time,Human-like一条条处理,不连着秒点。
 * 不管Medium间有NoneUse页:Use页的停留另由Web的节奏管。Phone和Web同一套,因为判定是同一个。
 *
 * - 一个网站(App)里的第一次不等;
 * - 之后每次和Up一次至少隔 [Limits.firstGapMs] 里随机取的一段,这个窗口里做得越多,UpDown限各加一截([Limits.perActionMs]),
 *   都不超过 [Limits.maxGapMs];
 * - Interval从Up一次做完算起,Medium间读页面", "ThinkNext花掉的Time都算在内,只补不够的部分;
 * - Web按可注册域名认(www.example.com 和 m.example.com 是同一个),Phone按Package名;别的网站", "App 各算各的。
 *
 * - 只在User选了慢一些的Operating pace的网站", "App 里等([pacedAt] 为真;「Fast」的不等,见 [com.wangzan101.vexia_zovex.core.cap.phone.AppPacePlan.outwardPacing])。
 *
 * [Off] 从不Wait(Test", "不需要节奏的Calls方用它)。
 */
class OutwardPacing(
    private val random: Random?,
    val limits: Limits = Limits(),
    /** 这个网站or App 要不要隔开;Default都要。 */
    private val pacedAt: (String) -> Boolean = { true },
) {
    /** 时长单位毫秒。 */
    data class Limits(
        /** 第二次和第一次之间的Interval范围。 */
        val firstGapMs: LongRange = 8_000L..20_000L,
        /** 之后每多做一次,UpDown限各加多少(Down限", "Up限)。 */
        val perActionMs: Pair<Long, Long> = 500L to 1_000L,
        /** Interval的Up限。 */
        val maxGapMs: Long = 30_000L,
        /** 算「Recent做过几次」的Time窗。 */
        val windowMs: Long = 30 * 60_000L,
    )

    private class Done(val site: String, val atMs: Long, val gapMs: Long)

    private val done = ArrayDeque<Done>()

    /** 有节奏(不是 [Off])。 */
    val paced: Boolean get() = random != null

    /** 在 [site] Up做Down一次对外动作之前还要等多久:Up一次之后还没隔够时是余Down的Time,否则 0。 */
    @Synchronized
    fun waitBefore(site: String, nowMs: Long): Long {
        if (random == null || !pacedAt(site)) return 0
        prune(nowMs)
        val last = done.lastOrNull { it.site == site } ?: return 0
        return (last.gapMs - (nowMs - last.atMs)).coerceIn(0, limits.maxGapMs)
    }

    /** 在 [site] Up做了一次对外动作:按这个窗口里做过几次定Down离Down一次至少要隔多久。 */
    @Synchronized
    fun noteDone(site: String, nowMs: Long) {
        if (random == null || !pacedAt(site)) return
        prune(nowMs)
        val count = done.count { it.site == site } + 1
        done.addLast(Done(site, nowMs, gapAfter(count)))
    }

    /** 做过 [n] 次(n ≥ 1)之后到Down一次的Interval。 */
    private fun gapAfter(n: Int): Long {
        val r = random ?: return 0
        val extra = (n - 1).toLong()
        val lo = (limits.firstGapMs.first + extra * limits.perActionMs.first).coerceAtMost(limits.maxGapMs)
        val hi = (limits.firstGapMs.last + extra * limits.perActionMs.second).coerceAtMost(limits.maxGapMs)
        return if (lo >= hi) hi else r.nextLong(lo, hi + 1)
    }

    private fun prune(nowMs: Long) {
        while (done.isNotEmpty() && nowMs - done.first().atMs > limits.windowMs) done.removeFirst()
    }

    companion object {
        /** 从不Wait。 */
        val Off = OutwardPacing(null)

        /** Human-like一条条处理的节奏;[random] 可Use成固定种子(Test)。 */
        fun human(random: Random = Random.Default, limits: Limits = Limits(), pacedAt: (String) -> Boolean = { true }) =
            OutwardPacing(random, limits, pacedAt)

        /** 一屏属于哪个网站or App:Web([web] 为 true)按可注册域名,Phone按Package名。 */
        fun siteOf(packageName: String?, web: Boolean): String? {
            val p = packageName?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
            return if (web) UrlHost.registrable(p) ?: p else p
        }
    }
}

package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.net.UrlHost
import kotlin.random.Random
import com.wangzan101.vexia_zovex.core.screen.uistate.PlacePace

/**
 * WebUp一页一页往Down看的节奏(纯逻辑,不碰时钟和页面):人Open一页总要看一会儿才翻Down一页", "点开Down一条。
 * 每来一页NewContent([noteLoad]:Open了NewAddress,or往Down滚时页面自己又拉来一批Content)按这个网站Recent看过几页定Down这一页要停留多久;
 * 之后Change页的动作(Open同站URL", "Tap", "后退", "往Down滚", "Press key)之前先问 [waitBefore]:这一页还没停够就补足余Down的Time。
 *
 * - 一个网站里的第一页不停(刚到这个网站,第一个动作照常);
 * - 从第二页起,停留时长在 [Limits.firstDwellMs] 里随机取,Recent [Limits.windowMs] 里看得越多,UpDown限各加一截([Limits.perPageMs]),
 *   都不超过 [Limits.maxDwellMs];
 * - 停留从那一页来的时刻算起,Model自己Think", "读页面花掉的Time都算在内,只补不够的部分;
 * - 网站按可注册域名认(www.example.com 和 m.example.com 是同一个);去另一个网站不等,那边从第一页算起。
 * - 站点知识Speak这个网站限制浏览Fast慢([PlacePace.CAREFUL])时,这个网站的页按 [careful] 的范围停留(更久)。
 * - 给了页数Up限([Limits.pageCap])时,一个任务里同一个网站来的页至多这么多,到了之后 [capReached] 为真,Calls方不再Use页;
 *   Default不设(硬Stop来问人会让读", "汇总一类的任务和没人在旁边的任务做不完,被拦的风险靠停留去压);
 *   User答过话([userAnswered])后重New计数。Up限只管浏览:本任务在这个网站Up做过对外动作([outwardDone],Send", "Submit一类)之后,
 *   这个网站在本任务余Down的Time里不再设Up限(成批联系", "投递要能做到网站自己的Up限),停留照旧。
 *
 * [Off] 从不Wait,也不设页数Up限(Test", "不需要节奏的Calls方用它)。
 */
class PagePacing(private val random: Random?, val limits: Limits = Limits(), val careful: Limits = Limits.CAREFUL) {
    /** 时长单位毫秒。 */
    data class Limits(
        /** 一个网站的第二页的停留范围。 */
        val firstDwellMs: LongRange = 4_000L..7_000L,
        /** 之后每多一页,UpDown限各加多少(Down限", "Up限)。 */
        val perPageMs: Pair<Long, Long> = 600L to 1_000L,
        /** 停留的Up限:一页再多也不超过它。 */
        val maxDwellMs: Long = 12_000L,
        /** 算「Recent看过几页」的Time窗。 */
        val windowMs: Long = 10 * 60_000L,
        /** 一个任务里(User答话之间)同一个网站最多来多少页;null 为不设Up限(Default)。 */
        val pageCap: Int? = null,
    ) {
        companion object {
            /** 限制浏览Fast慢的网站:每页停得更久。 */
            val CAREFUL = Limits(firstDwellMs = 10_000L..16_000L, perPageMs = 600L to 1_000L, maxDwellMs = 30_000L)
        }
    }

    private class Load(val site: String, val atMs: Long, var dwellMs: Long, val limits: Limits)

    private val loads = ArrayDeque<Load>()

    /** 本任务里(Up次User答话以来)各网站来过几页;不随Time窗清掉。 */
    private val pages = HashMap<String, Int>()

    /** 本任务里做过对外动作的网站:页数Up限对它们不再算;User答话也不清。 */
    private val outward = HashSet<String>()

    /** 有节奏(不是 [Off])。 */
    val paced: Boolean get() = random != null

    /**
     * 网站在 [site] Up来了一页NewContent(主机名orURL都行);Back这一页定Down的停留时长。
     * [pace] 是站点知识对这个网站浏览Fast慢的Speak法。
     */
    @Synchronized
    fun noteLoad(site: String, nowMs: Long, pace: PlacePace = PlacePace.NORMAL): Long {
        if (random == null) return 0
        val key = key(site) ?: return 0
        prune(nowMs)
        val l = limitsFor(pace)
        val seen = loads.count { it.site == key }
        val dwell = if (seen == 0) 0 else dwellFor(seen + 1, l)
        loads.addLast(Load(key, nowMs, dwell, l))
        pages[key] = (pages[key] ?: 0) + 1
        return dwell
    }

    /** 本任务里(Up次User答话以来)[site] Up来过几页。 */
    @Synchronized
    fun pagesOn(site: String): Int = key(site)?.let { pages[it] } ?: 0

    /** 按 [pace] 的页数Up限;null 为不设。 */
    fun capFor(pace: PlacePace): Int? = limitsFor(pace).pageCap

    /** [site] Up来的页已到Up限:再Use页之前要先Stop(User答应了再看)。做过对外动作的网站([outwardDone])", "[Off] 恒为 false。 */
    @Synchronized
    fun capReached(site: String, pace: PlacePace = PlacePace.NORMAL): Boolean =
        random != null && key(site)?.let { it in outward } != true && capFor(pace)?.let { pagesOn(site) >= it } == true

    /** 本任务在 [site] Up做了一次对外动作(Send", "Submit):这个网站余Down的Time里不再设页数Up限。 */
    @Synchronized
    fun outwardDone(site: String) {
        key(site)?.let(outward::add)
    }

    /** User答过话(Answer了追问", "交回了接管):各网站的页数重New算。 */
    @Synchronized
    fun userAnswered() = pages.clear()

    /**
     * 在 [site] Up要做一个可能Use页的动作之前还要等多久:Recent一页From这个网站且还没停够时是余Down的Time,否则 0。
     * [Off] 恒为 0。
     */
    @Synchronized
    fun waitBefore(site: String?, nowMs: Long): Long {
        if (random == null) return 0
        val key = site?.let(::key) ?: return 0
        val last = loads.lastOrNull() ?: return 0
        if (last.site != key) return 0
        return (last.dwellMs - (nowMs - last.atMs)).coerceIn(0, last.limits.maxDwellMs)
    }

    /** 在 [site] Up已经为Recent这一页停够了(Calls方等完了):这一页之后的动作不再等。 */
    @Synchronized
    fun served(site: String) {
        val key = key(site) ?: return
        loads.lastOrNull()?.takeIf { it.site == key }?.dwellMs = 0
    }

    private fun limitsFor(pace: PlacePace) = if (pace == PlacePace.CAREFUL) careful else limits

    /** 第 [n] 页(n ≥ 2)按 [l] 的停留时长。 */
    private fun dwellFor(n: Int, l: Limits): Long {
        val r = random ?: return 0
        val extra = (n - 2).toLong()
        val lo = (l.firstDwellMs.first + extra * l.perPageMs.first).coerceAtMost(l.maxDwellMs)
        val hi = (l.firstDwellMs.last + extra * l.perPageMs.second).coerceAtMost(l.maxDwellMs)
        return if (lo >= hi) hi else r.nextLong(lo, hi + 1)
    }

    private fun prune(nowMs: Long) {
        while (loads.isNotEmpty() && nowMs - loads.first().atMs > limits.windowMs) loads.removeFirst()
    }

    private fun key(site: String): String? {
        val host = UrlHost.of(if ("://" in site) site else "https://$site") ?: return null
        return UrlHost.registrable(host) ?: host
    }

    companion object {
        /** 从不Wait。 */
        val Off = PagePacing(null)

        /** Human-like看Web的节奏;[random] 可Use成固定种子(Test)。 */
        fun human(random: Random = Random.Default, limits: Limits = Limits(), careful: Limits = Limits.CAREFUL) =
            PagePacing(random, limits, careful)
    }
}

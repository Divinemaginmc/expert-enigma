package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.i18n.ClockFormat
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural
import com.wangzan101.vexia_zovex.i18n.uiLocale
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 「Recently opened」的一行:Search写成「Search：<词>」(副Title是用的Search engine),Web是Title(读不到时用网站名)和网站名。
 * [host] 是Web的主机名(画图标用),Search为 null。
 */
data class RecentItem(val url: String, val title: String, val subtitle: String, val host: String?, val search: Boolean, val openedAtMs: Long)

/** Input时Down面的一条联Think:[search] 为真是用CurrentSearch engine搜Input的这句,否则Open [url]。 */
data class Suggestion(val title: String, val subtitle: String, val url: String, val search: Boolean, val host: String?)

/** Start pageUp的排法:Recently opened", "Input联Think", "相对Time。都是纯函数,Name由Calls方按主机名给(见 [SiteLooks.face])。 */
object StartPageModel {
    val RECENT_SOURCE: String get() = tr(R.string.browser_recent_source)
    /** 联Think里Recently opened的至多几条。 */
    const val MAX_RECENT_SUGGESTIONS = 5

    /** Recently opened排成行:同一URL(不计 # 后面)只留Recent的一条,Recent的在前。 */
    fun recentRows(
        pages: List<RecentPage>,
        nameOf: (String) -> String,
        engines: List<SearchEngineSpec> = SearchEngine.entries,
    ): List<RecentItem> {
        val seen = HashSet<String>()
        return pages.sortedByDescending { it.openedAtMs }.filter { seen.add(it.url.trim().substringBefore('#')) }.map { p ->
            val match = SearchEngineSpec.match(p.url, engines)
            if (match != null) {
                RecentItem(p.url, tr(R.string.browser_search_colon, match.second), match.first.displayName, null, true, p.openedAtMs)
            } else {
                val host = WebUrlPolicy.host(p.url)
                val site = host?.let(nameOf) ?: p.url
                RecentItem(p.url, p.title.ifBlank { site }, site, host, false, p.openedAtMs)
            }
        }
    }

    /**
     * Input时的联Think:第一条是这句话本身——像URL的Open它,其余用 [engine] 搜;后面是Recently opened里TitleorURLPackage含这句话的(不分LargeSmall写)。
     * 空InputNone联Think。
     */
    fun suggestions(input: String, recent: List<RecentItem>, engine: SearchEngineSpec = SearchEngine.Bing): List<Suggestion> {
        val q = input.trim()
        if (q.isEmpty()) return emptyList()
        val target = AddressInput.resolve(q, engine) ?: return emptyList()
        val first = if (engine.queryOf(target) != null) Suggestion(tr(R.string.browser_search_q, q), engine.displayName, target, true, null)
        else Suggestion(q, tr(R.string.browser_open_url), target, false, WebUrlPolicy.host(target))
        val hits = recent.filter { it.title.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true) }
            .filter { it.url != target }
            .take(MAX_RECENT_SUGGESTIONS)
            .map { Suggestion(it.title, RECENT_SOURCE, it.url, false, it.host) }
        return listOf(first) + hits
    }

    /** 相对Time:「just now」「10 分钟前」「Today 11:20」「Yesterday」「10 月 21 日」,不在今年的带年份。 */
    fun relativeTime(atMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val diff = nowMs - atMs
        if (diff in 0 until 60_000) return tr(R.string.browser_just_now)
        if (diff in 60_000 until 3_600_000) return trPlural(R.plurals.browser_minutes_ago, (diff / 60_000).toInt())
        val then = Instant.ofEpochMilli(atMs).atZone(zone)
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val days = ChronoUnit.DAYS.between(then.toLocalDate(), now.toLocalDate())
        return when {
            days == 0L -> tr(R.string.browser_today_at, ClockFormat.clock(atMs, zone))
            days == 1L -> tr(R.string.drawer_yesterday)
            then.year == now.year -> tr(R.string.date_month_day, then.monthValue, then.month.getDisplayName(java.time.format.TextStyle.SHORT, uiLocale()), then.dayOfMonth)
            else -> tr(R.string.date_year_month_day, then.year, then.monthValue, then.month.getDisplayName(java.time.format.TextStyle.SHORT, uiLocale()), then.dayOfMonth)
        }
    }
}

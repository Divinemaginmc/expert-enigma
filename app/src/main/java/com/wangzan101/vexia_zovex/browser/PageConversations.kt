package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.chat.ConversationSummary
import com.wangzan101.vexia_zovex.chat.PageOrigin
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy

/**
 * 在Browser页Up对着一页问 Vexia Zovex 时,接着哪个Conversations(纯逻辑)。规则:
 * 1. 同一页(URL相同,不计 `#` 后面)Up问过的,接着Recent那个Conversations,不论隔了多久;
 * 2. 否则同一个网站(主机名相同)Up [SAME_SITE_MS] 内问过的,接着Recent那个——在一个网站里一路点Down去(Search results → 商品页 → 购物车)
 *    还是同一件事;
 * 3. 都None就开New chat。User随时可以选「New chat」。
 * 隔了很久再来同一个网站的另一页,多半是另一件事,所以第 2 条有时限;同一页None时限,回到这一页就是接着这一页的事。
 */
object PageConversations {
    /** 同一个网站Up「接着问」的时限:Recent一次Change动在这之内。 */
    const val SAME_SITE_MS = 2 * 60 * 60 * 1000L

    /** [all] 是Conversations列表(RecentChange过的在前,见 [com.wangzan101.vexia_zovex.chat.ConversationStore.list]);[url] 是此刻看着的页面。 */
    fun pick(all: List<ConversationSummary>, url: String, now: Long): ConversationSummary? {
        val page = pageKey(url)
        val host = WebUrlPolicy.host(url)
        val fromPages = all.filter { it.page != null }.sortedByDescending { it.updatedAt }
        return fromPages.firstOrNull { pageKey(it.page!!.url) == page }
            ?: fromPages.firstOrNull { host != null && it.page!!.host == host && now - it.updatedAt in 0..SAME_SITE_MS }
    }

    /** 这一页记成Conversations的来处:URL", "主机名", "Title;不是WebAddress为 null。 */
    fun origin(url: String, title: String): PageOrigin? {
        val host = WebUrlPolicy.host(url)?.takeIf { url.startsWith("http", ignoreCase = true) } ?: return null
        return PageOrigin(url, host, title.trim())
    }

    /** 认「同一页」用的URL:去掉 `#` 后面和结尾的斜杠。 */
    fun pageKey(url: String): String = url.substringBefore('#').trimEnd('/')
}

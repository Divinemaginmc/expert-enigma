package com.wangzan101.vexia_zovex.cap.web

import android.content.Context
import android.webkit.WebView

/** 站点登记表和Web缓存;登记表是进程里那一份(App 给出,Browser和标签池共用)。 */
object WebSites {
    fun registry(context: Context): SiteRegistry = WebOwner.of(context).webSites

    /**
     * 清掉 vexia_zovex WebConfiguring的缓存。缓存是整个Configuring共用的,给一个视图就清掉All:[open] 里有开着的就用它,
     * None时临时开一个同Configuring的看不见的标签来清,用完即关。主线程Calls。
     */
    fun clearCache(context: Context, open: List<WebView> = emptyList()) {
        open.firstOrNull()?.let {
            runCatching { it.clearCache(true) }
            return
        }
        val tmp = WebTab(context.applicationContext, "clear", "settings")
        try {
            runCatching { tmp.view.clearCache(true) }
        } finally {
            tmp.destroy()
        }
    }
}

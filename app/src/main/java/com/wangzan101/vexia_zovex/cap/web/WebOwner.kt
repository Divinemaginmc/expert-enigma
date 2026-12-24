package com.wangzan101.vexia_zovex.cap.web

import android.content.Context
import com.wangzan101.vexia_zovex.cap.web.cdp.WebDevtools

/** Web在进程里的那一份 DevTools 会话入口", "站点登记表", "标签总数Up限与留在Background的那一页:由 App 给出,Settings页和各任务共用。 */
interface WebOwner {
    val webDevtools: WebDevtools
    val webSites: SiteRegistry
    /** 各任务的标签池共用的标签总数Up限。 */
    val tabBudget: TabBudget
    /** 任务Until后留在Background接着运行的那一页(全局至多一页)。 */
    val pageKeeper: PageKeeper

    companion object {
        fun of(context: Context): WebOwner = context.applicationContext as? WebOwner
            ?: error("the Application (${context.applicationContext.javaClass.name}) must implement WebOwner to give the browser's shared state")
    }
}

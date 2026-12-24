package com.wangzan101.vexia_zovex.cap.web

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.wangzan101.vexia_zovex.core.cap.web.KeptPageClose
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * 进程里那一份「任务Until后留Down的Web」:任务Until时([WebStack.close])把Model用 web_keep_open 标过的那一页从任务的标签池里拿出来,
 * 连同它挂着的那块Background pageShow一起交到这里——页面照旧挂在任务期间那块ShowUp,和任务期间一样看得见", "照常运行,不另做别的手脚。
 * 全局至多一页([KeptPageSlot]),[KEEP_OPEN_HOURS][com.wangzan101.vexia_zovex.core.cap.web.KEEP_OPEN_HOURS] Small时后Automatic关;
 * 内存紧张被系统要求释放", "渲染进程崩了or被系统收回", "User关掉", "留了另一页时也关。关的时候销毁标签", "放掉Show", "Cookie 写盘,
 * 并交给 [onClosed](在SourceConversations那一轮Remember原因)。
 * 留着的那一页不在任何任务的标签池里:之后的任务列不到", "关不到它;它算进各任务共用的标签总数(见 [TabBudget]),但不会被腾Location关掉。
 * 进程靠任务Server的前台Notifications撑着(见 TaskService)。会动到 WebView 的都在主线程;[close] 任意线程可调。
 */
class PageKeeper(
    private val context: Context,
    private val budget: TabBudget,
    clock: () -> Long = System::currentTimeMillis,
) : TabBudget.Member {
    /** 撑着页面的标签和它挂着的Show。 */
    class Held(val tab: WebTab, val host: WebHost)

    private val main = Handler(Looper.getMainLooper())

    /** 关掉一页之后(主线程外也可能调):SourceConversations那一轮Remember原因。由 App 接Up。 */
    @Volatile var onClosed: (KeptPage, KeptPageClose) -> Unit = { _, _ -> }

    private val slot: KeptPageSlot<Held> = KeptPageSlot(clock, release = ::release, onClosed = { p, r ->
        Log.i(TAG, "kept page ${p.id} closed: ${r.wire}")
        main.removeCallbacks(expiry)
        onClosed(p, r)
    })

    /** 此刻留着的那一页;None为 null。 */
    val page: StateFlow<KeptPage?> get() = slot.page

    private val expiry: Runnable = object : Runnable {
        override fun run() {
            if (slot.expireIfDue()) return
            // 系统深睡时这个计时会停:每隔一会儿按墙Up时钟核一次,醒来过了点就关
            slot.remainingMs()?.let { main.postDelayed(this, it.coerceIn(1_000L, CHECK_MS)) }
        }
    }

    private val memory = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            @Suppress("DEPRECATION")
            if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) close(KeptPageClose.Memory)
        }
        override fun onConfigurationChanged(newConfig: Configuration) {}
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }

    /** 留着的页面Up发生的事:只管崩溃;弹窗", "Download", "跳 App 一律不接(None任务在看它)。 */
    private inner class Listener(val id: Long) : WebTab.Listener {
        override fun onCrashed(tab: WebTab) {
            // 在 WebView 自己的回调之外关
            main.post { slot.closeIf(id, if (tab.reclaimed) KeptPageClose.Memory else KeptPageClose.Crashed) }
        }
    }

    init {
        context.applicationContext.registerComponentCallbacks(memory)
        budget.join(this)
    }

    /**
     * 收Down [tab](已从任务的标签池里拿出来)和它的Show [host],留在Background接着运行;此刻留着的另一页先关掉。
     * 标签已关", "崩了orShow已关时收不Down,Back null,Calls方自己销毁。主线程。
     */
    fun keep(tab: WebTab, host: WebHost, origin: KeptOrigin): KeptPage? {
        check(Looper.myLooper() == Looper.getMainLooper()) { "PageKeeper.keep must run on the main thread" }
        if (tab.destroyed || tab.crashed || host.closed) return null
        val url = tab.view.url
        val site = url?.let(WebUrlPolicy::host) ?: url.orEmpty()
        // 挂回它那块ShowUp(任务Until时它可能不是挂着的那一个);页面照旧认为自己可见
        host.attach(tab)
        runCatching { WebTab.cookieManager().flush() }
        val p = slot.keep(Held(tab, host), origin, site, url, tab.view.title)
        tab.listener = Listener(p.id)
        main.removeCallbacks(expiry)
        main.postDelayed(expiry, (p.closesAt - p.keptAt).coerceIn(1_000L, CHECK_MS))
        Log.i(TAG, "kept page ${p.id} on $site from conversation ${p.conversationId}")
        return p
    }

    /** 关掉留着的那一页(User点了Turn off", "NotificationsUp的按钮", "内存紧张等);None留着的Back false。任意线程。 */
    fun close(reason: KeptPageClose): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            if (slot.page.value == null) return false
            main.post { slot.close(reason) }
            return true
        }
        return slot.close(reason)
    }

    /** 还剩多久Automatic关(毫秒);None留着的为 null。 */
    fun remainingMs(): Long? = slot.remainingMs()

    /** 留着的那个标签(Test和真机验收看页面还在不在跑);None为 null。 */
    fun keptTab(): WebTab? = slot.handle()?.tab

    /** 运行 [runId] 那一轮要Remember的留页:(站点, 关掉的原因),见 [KeptPageSlot.recordFor]。 */
    fun recordFor(runId: String?): Pair<String, String?>? = slot.recordFor(runId)

    /** 留着的那一页的Live view,每 [FRAME_MS] 取一帧(和任务期间画Medium画同一个Source:它那块Show的最New一帧);None画面时发 null。 */
    fun frames(): Flow<Bitmap?> = flow {
        while (true) {
            emit(slot.handle()?.host?.takeIf { !it.closed }?.latestFrame())
            delay(FRAME_MS)
        }
    }.flowOn(Dispatchers.IO)

    // ---------- 全局Up限 ----------

    override fun tabCount(): Int = if (slot.page.value != null) 1 else 0

    /** 留着的那一页不给腾Location关掉:User要它接着开着。 */
    override fun oldestSpare(except: String?): Pair<String, Long>? = null

    override fun evictForBudget(tabId: String) = Unit

    private fun release(h: Held) {
        val run = Runnable {
            runCatching { WebTab.cookieManager().flush() }
            runCatching { h.tab.destroy() }
            runCatching { h.host.close() }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else main.post(run)
    }

    private companion object {
        const val TAG = "VexiaZovexPageKeeper"
        /** 多久按墙Up时钟核一次到没到点。 */
        const val CHECK_MS = 60_000L
        const val FRAME_MS = 500L
    }
}

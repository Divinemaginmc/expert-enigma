package com.wangzan101.vexia_zovex.cap.web

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewDatabase
import androidx.webkit.WebViewAssetLoader
import com.wangzan101.vexia_zovex.core.cap.web.TabInfo
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.Closeable
import com.wangzan101.vexia_zovex.core.cap.web.ExternalLink as Link
import com.wangzan101.vexia_zovex.cap.web.cdp.WebDevtools

/** 标签池里发生的事:New开", "关掉(原因)", "崩溃", "拦Down的跳 App 链接", "内存回收后切回时重New加载。 */
sealed interface PoolEvent {
    data class NewTab(val tabId: String, val taskId: String, val fromPopup: Boolean) : PoolEvent
    /**
     * [reason]:closed 主动关", "limit 超出Up限关掉最久没用的", "task_end 任务Until", "page_closed 页面自己关掉了窗口(window.close());
     * 借来的标签([WebTabPool.attachExternal])还回去时是 returned,任务Until时留在Background([WebTabPool.release])是 kept(这两种标签本身没关)。
     */
    data class Closed(val tabId: String, val reason: String) : PoolEvent
    data class Crashed(val tabId: String) : PoolEvent
    data class ExternalLink(val tabId: String, val link: Link) : PoolEvent
    data class Reloaded(val tabId: String) : PoolEvent
}

/**
 * Web标签池:每个任务至多 [perTask] 个标签;所有任务合起来至多 [budget] 的Up限(跨任务共用一份);
 * 超出时关掉本任务最久没用的那个,本任务None可关的才关别的任务里最久没用的。
 * 同一Time只有Recently openedor切到的那个标签挂在 [host] Up绘制,其余在Background照常运行(页面看到的是Background标签)。
 * 页面弹出的New窗口只在User点了(有手势)时才在池里开New标签并切过去,和普通标签一样能去任何网站;页面关掉自己的窗口时关掉那个标签。
 * 跳 App 的链接不跳,发 [PoolEvent.ExternalLink]。标签为什么关的记在 [closedReason],Web动作据此告诉Model。
 * 渲染进程崩溃:销毁该标签,发 [PoolEvent.Crashed],Down一次Open URL开New标签。
 * 系统内存紧张时关掉Background标签只RememberAddress,切回时重New加载;页面加载完", "任务Until", "App 进入Background时把 Cookie 写盘,Sign in不丢。
 * 借来的标签([attachExternal],User在Browser页Up看着的那一个):当成任务的Current标签用,但不归池管——不挂到 [host] Up(它在User的界面里),
 * 不算Up限", "不被腾Locationor内存回收关掉,池也不接它Up面的事(Download", "弹窗", "Sign in探查由它原来的主人管);关它", "任务Until时只是还回去([detachExternal]),不销毁。
 *
 * 会动到 WebView 的方法([open]", "[switchTo]", "[close]", "[closeAll]", "[list]", "[onTrimMemory])都在主线程Calls;
 * [current]", "[isLive]", "[crashedTab] 任意线程可调。
 */
class WebTabPool(
    private val context: Context,
    private val host: WebHost,
    private val perTask: Int = 4,
    /** 各任务共用的标签总数Up限;Default是进程里那一份。 */
    private val budget: TabBudget = WebOwner.of(context).tabBudget,
    private val assetLoaders: List<WebViewAssetLoader> = emptyList(),
    private val registry: SiteRegistry? = null,
    /** 池里标签的 DevTools 会话入口;Default是进程里那一份。 */
    private val devtools: WebDevtools = WebDevtools.of(context),
) : WebTab.Listener, Closeable, TabBudget.Member {
    /**
     * [background]:读页用的临时Background标签,不当Current标签", "不进标签列表", "不算Up限,读完即关(见 [openBackground])。
     * [external]:借来的标签(见 [attachExternal]),不算Up限,关的时候只还回去。
     */
    private class Entry(
        val id: String, val taskId: String, var tab: WebTab?, var url: String?, var title: String, var lastUsed: Long,
        val background: Boolean = false, val external: Boolean = false,
    ) {
        /** 算进每任务和全局Up限", "可以被腾Location关掉的普通标签。 */
        val counted: Boolean get() = !background && !external
    }

    private val entries = LinkedHashMap<String, Entry>()
    private val currentByTask = HashMap<String, String>()
    private val crashedByTask = HashMap<String, String>()
    /** 正交给User处理(接管Medium)的标签:任务不能Actions它,池也不关它", "不回收它。 */
    private val locked = HashSet<String>()
    private var counter = 0
    private val main = Handler(Looper.getMainLooper())
    /** Recent关掉的标签为什么关(Closed 的 reason,崩溃为 crashed),只留Recent的若干个。 */
    private val closedWhy = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > CLOSED_REASONS
    }
    /** 各标签等着跑的Sign inStatus探查(主线程动)。 */
    private val loginProbes = HashMap<String, Runnable>()

    private val _events = MutableSharedFlow<PoolEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<PoolEvent> = _events.asSharedFlow()

    private val memory = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) = this@WebTabPool.onTrimMemory(level)
        override fun onConfigurationChanged(newConfig: Configuration) {}
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = this@WebTabPool.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    init {
        context.applicationContext.registerComponentCallbacks(memory)
        budget.join(this)
    }

    /** 在任务里开一个New标签并切过去;[url] 不为空时From加载(不等加载完)。 */
    fun open(taskId: String, url: String?): WebTab {
        checkMain()
        makeRoom(taskId, keep = null)
        val tab = create(taskId)
        url?.let { u ->
            val refused = WebUrlPolicy.checkNavigable(u)
            if (refused == null) tab.view.loadUrl(u) else VexiaZovexLog.w(TAG, "refused to open a non-web address: $refused")
        }
        emit(PoolEvent.NewTab(tab.id, taskId, fromPopup = false))
        return tab
    }

    /**
     * 开一个临时Background标签给读页用:不切过去", "不挂到宿主Up(没人给它排版,按 [width]×[height] 量一次,页面才有视口),
     * 不出Now [list] 里,不算每任务和全局的标签Up限(同时有几个由Calls方限定),也不会被腾Locationor内存回收关掉。用完调 [close]。
     */
    fun openBackground(taskId: String, width: Int, height: Int): WebTab {
        checkMain()
        val id = synchronized(this) { "t${++counter}" }
        val tab = newTab(id, taskId)
        synchronized(this) { entries[id] = Entry(id, taskId, tab, null, " ", budget.tick(), background = true) }
        val w = View.MeasureSpec.makeMeasureSpec(width.coerceAtLeast(1), View.MeasureSpec.EXACTLY)
        val h = View.MeasureSpec.makeMeasureSpec(height.coerceAtLeast(1), View.MeasureSpec.EXACTLY)
        tab.view.measure(w, h)
        tab.view.layout(0, 0, width, height)
        return tab
    }

    @Synchronized
    fun current(taskId: String): WebTab? = currentByTask[taskId]?.let { entries[it]?.tab }

    /**
     * 把一个不归池管的标签(User在Browser页Up看着的那一个)借给任务 [taskId],当成它的Current标签:之后WebTools读它", "在它Up面Actions,
     * 和池里的标签一样。不挂到 [host] Up", "不算Up限", "不接管它的监Listen;同一个标签已经借进来了就只切过去。
     * 已关的", "崩了的", "编号和池里的标签撞了的借不进来,Back false。主线程。
     */
    fun attachExternal(taskId: String, tab: WebTab): Boolean {
        checkMain()
        if (tab.destroyed || tab.crashed) return false
        val entry = synchronized(this) {
            val existing = entries[tab.id]
            if (existing != null && (!existing.external || existing.tab !== tab || existing.taskId != taskId)) return false
            existing ?: Entry(tab.id, taskId, tab, tab.view.url, tab.view.title.orEmpty(), 0, external = true).also {
                entries[tab.id] = it
                crashedByTask.remove(taskId)
            }
        }
        makeCurrent(entry)
        emit(PoolEvent.NewTab(tab.id, taskId, fromPopup = false))
        return true
    }

    /**
     * 还回借来的标签 [tabId]:从池里拿掉,不销毁", "不动它的视图;是Current标签时Use成本任务Last used的另一个(None就NoneCurrent标签)。
     * 不是借来的Back false。主线程。
     */
    fun detachExternal(tabId: String): Boolean {
        checkMain()
        if (synchronized(this) { entries[tabId]?.external != true }) return false
        remove(tabId, PoolEvent.Closed(tabId, "returned"), force = true)
        return true
    }

    /**
     * 收Next match原来不归池管的标签 [tab] 当任务 [taskId] 的普通标签(借出页面的Browser页关掉了,页面交给任务接着用):
     * 接它Up面的事", "算Up限", "可被腾Location,任务Until时随别的一起关。[current] or任务None yetCurrent标签时切过去", "挂到宿主Up,否则在Background。
     * 已关", "崩了", "编号已在池里的收不Down,Back false。主线程。
     */
    fun adopt(taskId: String, tab: WebTab, current: Boolean): Boolean {
        checkMain()
        if (tab.destroyed || tab.crashed || synchronized(this) { entries.containsKey(tab.id) }) return false
        makeRoom(taskId, keep = null)
        (tab.view.parent as? android.view.ViewGroup)?.removeView(tab.view)
        tab.ownerTaskId = taskId
        tab.listener = this
        val entry = Entry(tab.id, taskId, tab, tab.view.url, tab.view.title.orEmpty(), budget.tick())
        val makeIt = synchronized(this) {
            entries[tab.id] = entry
            current || currentByTask[taskId] == null
        }
        if (makeIt) makeCurrent(entry)
        emit(PoolEvent.NewTab(tab.id, taskId, fromPopup = false))
        return true
    }

    /**
     * 任务Until时把要留Down的标签 [tabId] 交出去(见 [PageKeeper]):从池里拿掉,不销毁", "不从宿主Up摘Down来,也不把别的标签挂Up去
     * (它是Current标签时这个任务就NoneCurrent标签了);之后不再接它Up面的事", "不算Up限", "不随任务关。发 Closed(kept)。
     * 借来的", "临时Background的", "被内存回收过的", "崩了的", "不存在的交不出,Back null。主线程。
     */
    fun release(tabId: String): WebTab? {
        checkMain()
        val tab = synchronized(this) {
            val e = entries[tabId]?.takeIf { it.counted } ?: return null
            val t = e.tab?.takeIf { !it.destroyed && !it.crashed } ?: return null
            entries.remove(tabId)
            locked -= tabId
            if (currentByTask[e.taskId] == tabId) currentByTask.remove(e.taskId)
            t
        }
        loginProbes.remove(tabId)?.let(main::removeCallbacks)
        tab.listener = null
        emit(PoolEvent.Closed(tabId, "kept"))
        return tab
    }

    /** [tabId] 是借来的标签(见 [attachExternal])。 */
    @Synchronized
    fun isExternal(tabId: String): Boolean = entries[tabId]?.external == true

    /** 标签 [tabId] Recent一次为什么被关掉(见 [PoolEvent.Closed] 的 reason,崩溃为 crashed);没Records为 null。 */
    @Synchronized
    fun closedReason(tabId: String): String? = closedWhy[tabId]

    @Synchronized
    fun isLive(tabId: String): Boolean = entries[tabId]?.tab != null

    /** 接管From:锁住标签,直到 [unlock]。 */
    @Synchronized
    fun lock(tabId: String) {
        locked += tabId
    }

    @Synchronized
    fun unlock(tabId: String) {
        locked -= tabId
    }

    @Synchronized
    fun isLocked(tabId: String): Boolean = tabId in locked

    /** 这个任务Recent崩溃", "且之后还没开过New标签的那个标签;None为 null。 */
    @Synchronized
    fun crashedTab(taskId: String): String? = crashedByTask[taskId]

    /** 切到本任务的某个标签;不是本任务的", "or不存在的为 null。被内存回收过的标签重New加载并发 [PoolEvent.Reloaded]。 */
    fun switchTo(taskId: String, tabId: String): WebTab? {
        checkMain()
        val entry = synchronized(this) { entries[tabId]?.takeIf { it.taskId == taskId } } ?: return null
        var reloaded = false
        val tab = entry.tab ?: newTab(entry.id, taskId).also { t ->
            synchronized(this) { entry.tab = t }
            entry.url?.let { t.view.loadUrl(it) }
            reloaded = true
        }
        makeCurrent(entry)
        if (reloaded) emit(PoolEvent.Reloaded(tabId))
        return tab
    }

    /** 关掉一个标签(不论哪个任务的)。任务自己关标签用 close(taskId, tabId)。 */
    fun close(tabId: String) = remove(tabId, PoolEvent.Closed(tabId, "closed"))

    /** 任务关自己的标签;不是这个任务的", "不存在的", "or正交给User处理的Back false,不关。 */
    fun close(taskId: String, tabId: String): Boolean {
        checkMain()
        if (synchronized(this) { entries[tabId]?.taskId != taskId || tabId in locked }) return false
        close(tabId)
        return true
    }

    /** All退出并ClearWeb data。开着的标签不关,但已经NoneSign inStatus。 */
    fun clearAll() {
        checkMain()
        val views = synchronized(this) { entries.values.mapNotNull { it.tab?.view } }
        WebLogin(WebTab.cookieManager(), WebTab.webStorage(), registry).logoutAll(views, WebViewDatabase.getInstance(context))
    }

    /** 任务Until:关掉它开的All标签(借来的还回去),Cookie 写盘(Sign inStatus不随标签Turn off丢失)。 */
    fun closeAll(taskId: String) {
        checkMain()
        val ids = synchronized(this) { entries.values.filter { it.taskId == taskId }.map { it.id } }
        ids.forEach { remove(it, PoolEvent.Closed(it, if (isExternal(it)) "returned" else "task_end"), force = isExternal(it)) }
        synchronized(this) { crashedByTask.remove(taskId) }
        flushCookies()
    }

    /**
     * 任务 [taskId] Until", "要留Down [keep] 那一页:先把它交出来([release]),再关掉这个任务别的标签([closeAll])。
     * 交出来的标签由Calls方接着管;[keep] 为 null or交不出时为 null(照常全关)。主线程。
     */
    fun closeKeeping(taskId: String, keep: String?): WebTab? {
        checkMain()
        val tab = keep?.takeIf { synchronized(this) { entries[it]?.taskId == taskId } }?.let(::release)
        closeAll(taskId)
        return tab
    }

    /** 本任务的标签,按Open顺序。 */
    fun list(taskId: String): List<TabInfo> {
        checkMain()
        val (rows, cur) = synchronized(this) { entries.values.filter { it.taskId == taskId && !it.background } to currentByTask[taskId] }
        return rows.map { e ->
            val live = e.tab
            TabInfo(e.id, live?.view?.url ?: e.url.orEmpty(), live?.view?.title ?: e.title, e.id == cur)
        }
    }

    /**
     * 内存紧张(RUNNING_LOW 及以Up,or已在Background被要求释放)时关掉每个任务的非Current标签,只记Address;
     * App 进入Background(UI_HIDDEN)时把 Cookie 写盘。
     */
    fun onTrimMemory(level: Int) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { onTrimMemory(level) }
            return
        }
        @Suppress("DEPRECATION")
        val pressure = level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) flushCookies()
        if (!pressure) return
        val victims = synchronized(this) {
            entries.values.filter { it.tab != null && it.counted && currentByTask[it.taskId] != it.id && it.id !in locked }
        }
        for (e in victims) {
            val tab = e.tab ?: continue
            e.url = tab.view.url ?: e.url
            e.title = tab.view.title ?: e.title
            synchronized(this) { e.tab = null }
            tab.destroy()
            Log.i(TAG, "tab ${e.id} released under memory pressure (level $level)")
        }
    }

    /** 关掉所有任务的标签,不再接收系统内存回调。 */
    override fun close() {
        checkMain()
        val tasks = synchronized(this) { entries.values.map { it.taskId }.toSet() }
        tasks.forEach(::closeAll)
        budget.leave(this)
        context.applicationContext.unregisterComponentCallbacks(memory)
    }

    // ---------- 全局Up限 ----------

    @Synchronized
    override fun tabCount(): Int = entries.values.count { it.counted }

    @Synchronized
    override fun oldestSpare(except: String?): Pair<String, Long>? =
        entries.values.filter { it.id != except && it.counted && it.id !in locked }.minByOrNull { it.lastUsed }?.let { it.id to it.lastUsed }

    override fun evictForBudget(tabId: String) = remove(tabId, PoolEvent.Closed(tabId, "limit"))

    // ---------- 标签Up的事 ----------

    override fun onPageFinished(tab: WebTab) {
        val url = tab.view.url
        synchronized(this) {
            entries[tab.id]?.let {
                it.url = url
                it.title = tab.view.title.orEmpty()
            }
        }
        url?.let { u -> WebUrlPolicy.host(u)?.takeIf { u.startsWith("http") }?.let { registry?.visited(it) } }
        flushCookies()
        scheduleLoginProbe(tab, 0)
    }

    /**
     * 页面Script多在加载Done后才画出Account区:等页面Stop来再看Sign inStatus,登记表跟着页面的真实Status走。
     * 又加载了(跳转)就重New计时;只看任务正In use", "挂在宿主Up的标签;Address还在变or还在加载就再等,至多几次。主线程。
     */
    private fun scheduleLoginProbe(tab: WebTab, attempt: Int) {
        val r = registry ?: return
        loginProbes.remove(tab.id)?.let(main::removeCallbacks)
        val urlThen = tab.view.url
        val run = Runnable {
            loginProbes.remove(tab.id)
            if (tab.destroyed) return@Runnable
            val current = synchronized(this) { currentByTask[tab.ownerTaskId] == tab.id }
            if (!current || !tab.view.isAttachedToWindow) return@Runnable
            if (tab.loading || tab.view.url != urlThen) {
                if (attempt < LOGIN_PROBE_RETRIES) scheduleLoginProbe(tab, attempt + 1)
                return@Runnable
            }
            LoginProbe.probe(tab) { host, state -> r.loginObserved(host, state) }
        }
        loginProbes[tab.id] = run
        main.postDelayed(run, LOGIN_PROBE_DELAY_MS)
    }

    override fun onCrashed(tab: WebTab) {
        // 在回调之外销毁,别在 WebView 自己的回调栈里调 destroy
        main.post {
            // 临时Background标签崩了不算任务的标签崩了:读页那边自己报
            synchronized(this) { if (entries[tab.id]?.background != true) crashedByTask[tab.ownerTaskId] = tab.id }
            remove(tab.id, PoolEvent.Crashed(tab.id), force = true)
        }
    }

    /** 页面触发的Download交给它(任务把它接到Workspace);为空时Ignore。主线程回调:(标签, URL, UA, Content-Disposition, 类型)。 */
    var downloadHandler: ((WebTab, String, String, String?, String?) -> Unit)? = null

    override fun onDownload(tab: WebTab, url: String, userAgent: String, contentDisposition: String?, mime: String?) {
        val h = downloadHandler
        if (h == null) Log.i(TAG, "download ignored on tab ${tab.id}") else h(tab, url, userAgent, contentDisposition, mime)
    }

    override fun onExternalLink(tab: WebTab, link: Link) {
        emit(PoolEvent.ExternalLink(tab.id, link))
    }

    override fun onCreateWindow(tab: WebTab, isUserGesture: Boolean, resultMsg: Message): Boolean {
        // 不经UserActions的弹窗一律不开
        if (!isUserGesture) return false
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        makeRoom(tab.ownerTaskId, keep = tab.id)
        val popup = create(tab.ownerTaskId)
        transport.webView = popup.view
        resultMsg.sendToTarget()
        emit(PoolEvent.NewTab(popup.id, tab.ownerTaskId, fromPopup = true))
        return true
    }

    override fun onCloseWindow(tab: WebTab) {
        // 在回调之外关;借来的标签由它原来的主人管
        main.post { if (synchronized(this) { entries[tab.id]?.let { it.tab === tab && !it.external } == true }) remove(tab.id, PoolEvent.Closed(tab.id, "page_closed")) }
    }

    // ---------- 内部 ----------

    private fun create(taskId: String): WebTab {
        val id = synchronized(this) { "t${++counter}" }
        val tab = newTab(id, taskId)
        val entry = Entry(id, taskId, tab, null, " ", 0)
        synchronized(this) {
            entries[id] = entry
            crashedByTask.remove(taskId)
        }
        makeCurrent(entry)
        return tab
    }

    private fun newTab(id: String, taskId: String) = WebTab(context, id, taskId, assetLoaders, devtools).also { it.listener = this }

    private fun makeCurrent(entry: Entry) {
        synchronized(this) {
            currentByTask[entry.taskId] = entry.id
            entry.lastUsed = budget.tick()
        }
        // 借来的标签留在User的界面里;宿主Up原来挂着的那个照样留着(在Background照常运行)
        if (!entry.external) entry.tab?.let { host.attach(it) }
    }

    /**
     * 为本任务腾出一个Location:本任务满了关它最久没用的;所有任务合起来满了,先关本任务的,None再关别处最久没用的。
     * [keep] 和锁住(接管Medium)的不关,但照样算数。实在None可关的就不关(宁可略超,也不动User手Up的页面)。
     */
    private fun makeRoom(taskId: String, keep: String?) {
        while (true) {
            val (own, perTaskFull) = synchronized(this) {
                val all = entries.values.filter { it.taskId == taskId && it.counted }
                all.filter { it.id != keep && it.id !in locked }.minByOrNull { it.lastUsed } to (all.size >= perTask)
            }
            when {
                perTaskFull && own != null -> remove(own.id, PoolEvent.Closed(own.id, "limit"))
                budget.full() && own != null -> remove(own.id, PoolEvent.Closed(own.id, "limit"))
                budget.full() -> if (!budget.evictOldest(except = keep)) return
                else -> return
            }
        }
    }

    /** 关掉一个标签;接管Medium(锁住)的不关,除非 [force](渲染进程已经没了", "还回借来的标签)。借来的只拿掉,不销毁。 */
    private fun remove(tabId: String, event: PoolEvent, force: Boolean = false) {
        checkMain()
        val (entry, next) = synchronized(this) {
            if (tabId in locked && !force) {
                Log.i(TAG, "tab $tabId is with the user, not closed")
                return
            }
            locked -= tabId
            val e = entries.remove(tabId) ?: return
            when (event) {
                is PoolEvent.Closed -> closedWhy[tabId] = event.reason
                is PoolEvent.Crashed -> closedWhy[tabId] = "crashed"
                else -> {}
            }
            var nextEntry: Entry? = null
            if (currentByTask[e.taskId] == tabId) {
                nextEntry = entries.values.filter { it.taskId == e.taskId && !it.background }.maxByOrNull { it.lastUsed }
                if (nextEntry == null) currentByTask.remove(e.taskId) else currentByTask[e.taskId] = nextEntry.id
            }
            e to nextEntry
        }
        if (!entry.external) entry.tab?.let {
            host.detach(it.view)
            it.destroy()
        }
        next?.let { n ->
            // Next matchCurrent标签若被内存回收过,等任务切到它时再重New加载;借来的留在User那里
            if (!n.external) n.tab?.let { host.attach(it) }
        }
        emit(event)
    }

    private fun flushCookies() {
        runCatching { WebTab.cookieManager().flush() }
    }

    private fun emit(e: PoolEvent) {
        _events.tryEmit(e)
    }

    private fun checkMain() = check(Looper.myLooper() == Looper.getMainLooper()) { "WebTabPool must be used on the main thread" }

    private companion object {
        const val TAG = "VexiaZovexWebTabPool"
        const val LOGIN_PROBE_DELAY_MS = 1_500L
        const val LOGIN_PROBE_RETRIES = 3
        const val CLOSED_REASONS = 32
    }
}

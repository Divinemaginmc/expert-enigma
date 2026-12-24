package com.wangzan101.vexia_zovex.cap.web

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.core.tool.HandoverActivity
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import android.content.Context
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import android.os.SystemClock
import android.util.Log
import androidx.webkit.WebViewAssetLoader
import com.wangzan101.vexia_zovex.core.run.ResourceScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate
import com.wangzan101.vexia_zovex.core.net.NetProxy
import java.io.File
import com.wangzan101.vexia_zovex.core.workspace.SandboxTree

/**
 * 一个任务的Built-in browser:自己的一块Background pageShow", "一池标签", "WebPort与隔离Script引擎。
 * 每个任务一套(并行时各自的Current标签都挂在自己的ShowUp照常渲染)。在主线程Up建和关。
 */
class WebStack private constructor(
    private val context: Context,
    val taskId: String,
    val host: WebHost,
    val pool: WebTabPool,
    workspace: Workspace?,
    /** 任务Until后留Down一页时交给它;为 null 时不能留页(web_keep_open 报Unavailable)。 */
    private val keeper: PageKeeper?,
) {
    /**
     * 本Chat workspaces:[dir] 是宿主Directory(work/<Conversations>,不存在就建,不要求SandboxInstalled);
     * Download写进去", "Up传从里面读,都经 [gate](Open一次", "按句柄核实)。
     */
    class Workspace(val dir: File, val gate: WorkspaceFileGate, val tree: SandboxTree)

    // Download在Background进行;任务Until一并Cancel,没Down完的标 cancelled 并删掉半截Files
    private val transfers = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Download与Up传;NoneWorkspace时为空(两者都报Unavailable)。 */
    val files: WebFiles? = workspace?.let { w ->
        // 取 Cookie 要走主线程:Supported多Configuring时 WebTab.cookieManager() 会经 ProfileStore(标了只在主线程Calls),
        // 而Download在 IO 线程的拦截器里问;网络传输与落盘仍在 IO,只有这一次查询切到主线程。
        val cookies: (String) -> String? = { url -> runBlocking(Dispatchers.Main.immediate) { WebTab.cookieManager().getCookie(url) } }
        val downloads = WebDownloads(w.dir, w.gate, w.tree, NetProxy.shared.client(), cookies = cookies, scope = transfers)
        WebFiles(context, w.dir, downloads, w.gate, transfers)
    }

    val screen: WebScreen = WebScreen(pool, taskId, host, SystemClock::uptimeMillis, files, keptNow = keeper?.let { k -> { k.page.value } })

    /** 留Down的那一页记在谁名Down(Conversations", "Run records", "原话);任务Until时取。没给时不留页。 */
    @Volatile var keepOrigin: (() -> KeptOrigin)? = null

    init {
        files?.let { f -> pool.downloadHandler = { tab, url, ua, cd, mime -> onDownload(f, tab, url, ua, cd, mime) } }
    }

    // 页面触发的Download:http(s) 直接取,blob: 让页面Script读出来,data: 直接解;别的(如 intent:)不理。Files只Save,不Open。
    // 三种都先问页面链接Up给的Name(<a download>):Download监Listen只带响应头里的Name,blob:/data: 连响应头都None
    private fun onDownload(f: WebFiles, tab: WebTab, url: String, ua: String, cd: String?, mime: String?) {
        val d = f.downloads
        val pageName: suspend () -> String? = { screen.downloadName(tab, url) }
        when {
            url.startsWith("http://", true) || url.startsWith("https://", true) -> {
                val referer = tab.view.url
                // 自己因 TLS 连不Up时Change由页面用Browser的网络栈去取:只给和Current页面同源的Address
                val viaPage: (suspend (Long) -> Pair<ByteArray, String?>?)? = if (!sameOrigin(url, referer)) null else { max ->
                    (screen.readBlob(tab, url, max) as? PageScript.Blob.Ok)?.let { it.bytes to it.mime }
                }
                d.withPageName(pageName) { name -> d.start(url, ua, cd, mime, referer, name, viaPage) }
            }
            url.startsWith("blob:", true) -> d.withPageName(pageName) { name ->
                d.startFrom(url, cd, mime, name) { max ->
                    when (val b = screen.readBlob(tab, url, max)) {
                        is PageScript.Blob.Ok -> b.bytes to b.mime
                        is PageScript.Blob.Failed -> throw WebDownloads.BlobRefused(b.error)
                    }
                }
            }
            url.startsWith("data:", true) -> d.withPageName(pageName) { name -> d.dataUrl(url, cd, name) }
            else -> Log.i(TAG, "download with an unsupported address ignored")
        }
    }

    /** 两个URL同源(协议", "主机", "Port都一样);有一个None为 false。 */
    private fun sameOrigin(a: String, b: String?): Boolean {
        fun origin(u: String?) = u?.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}:${it.port}" }
        val x = origin(a) ?: return false
        return x == origin(b)
    }

    /** 正交给User的标签(接管Medium);None为 null。 */
    @Volatile private var handedTab: WebTab? = null

    /** 页面此刻在User手Up(接管Medium)。 */
    val handedOver: Boolean get() = handedTab != null

    /** 这个任务有NoneCurrent标签(Current标签挂在WebShowUp,看得见);只在Background临时标签里读过Web时None。 */
    val hasVisibleTab: Boolean get() = pool.current(taskId) != null

    /** Current标签是借来的", "User看着的那一页(见 [borrow]):它不在WebShowUp,画Medium画不放画面。 */
    val onBorrowedTab: Boolean get() = pool.current(taskId)?.let { pool.isExternal(it.id) } == true

    // ---------- 借来的标签 ----------

    /**
     * 借来User在Browser页Up看着的标签 [tab],当成这个任务的Current标签(见 [WebTabPool.attachExternal]);生死仍归原来的主人。
     * 借不进来(已关", "崩了)Back false。主线程。
     */
    fun borrow(tab: WebTab): Boolean = pool.attachExternal(taskId, tab).also { if (it) Log.i(TAG, "task $taskId borrowed tab ${tab.id}") }

    /** 还回借来的标签 [tab](任务Until", "User那边不再给了);不是借来的不动。主线程。 */
    fun giveBack(tab: WebTab) {
        if (pool.detachExternal(tab.id)) Log.i(TAG, "task $taskId returned tab ${tab.id}")
    }

    /**
     * 借来的标签Use成了 [next](User的页面开了or关了弹出的窗口,看得见的成了另一个):原来那个还回去,New的借进来;
     * 原来那个是Current标签时New的也是。主线程。
     */
    fun swapBorrowed(prev: WebTab, next: WebTab) {
        val wasCurrent = pool.current(taskId) === prev
        giveBack(prev)
        if (wasCurrent || pool.current(taskId) == null) borrow(next)
    }

    /**
     * User关掉了借出页面所在的Browser页,标签交给这个任务([adopt]):还回借的那一份,在池里收Down同一个 WebView 当普通标签,
     * 挂到WebShowUp照常运行,页面Status(Scroll", "表单", "单页Apply的Status)不丢;任务Until时随别的标签一起关。收不Down(已关", "崩了)Back false,
     * Calls方自己销毁。主线程。
     */
    fun adopt(tab: WebTab): Boolean {
        val wasCurrent = pool.current(taskId) === tab
        giveBack(tab)
        return pool.adopt(taskId, tab, current = wasCurrent).also { if (it) Log.i(TAG, "task $taskId adopted tab ${tab.id}") }
    }

    /**
     * 接管:把Current标签锁住,拿到主屏的接管界面里。NoneCurrent标签", "or界面打不开时Back false。
     * [actions] 把界面Up的按钮交给任务(Done", "I did it myself", "Cancel", "先放着);[currentKey] 是任务此刻的Wait编号。
     */
    fun showForTakeover(reason: String, message: String?, waitKey: Int, actions: (WebHandover.Action) -> Unit, currentKey: () -> Int?): Boolean {
        val tab = pool.current(taskId) ?: return false
        pool.lock(tab.id)
        // 借来的标签本来就在User眼前(Browser页):不挪,锁住等User在那里Done交回
        val shown = if (pool.isExternal(tab.id)) !tab.destroyed
            else WebHandover.show(context, tab, host, reason, message, waitKey, taskId, actions, currentKey)
        if (shown) handedTab = tab else pool.unlock(tab.id)
        // 人机Verifyor访问拦截真把任务拦住了(要交给User):把任务所在的网站记为碰到过拦截
        if (shown && reason in SiteRegistry.CHALLENGE_KINDS) {
            tab.view.url?.takeIf { it.startsWith("http") }?.let(WebUrlPolicy::host)?.let { WebSites.registry(context).challenged(it, reason) }
        }
        return shown
    }

    /** 交回:Until接管界面", "标签放回Background并解锁;[loggedIn] 时页面看得出Signed in就把网站记为Signed in。不在接管Medium为 null。 */
    fun returnFromTakeover(loggedIn: Boolean): HandoverActivity? {
        val tab = handedTab ?: return null
        handedTab = null
        if (pool.isExternal(tab.id)) {
            pool.unlock(tab.id)
            if (loggedIn && !tab.destroyed) LoginProbe.probe(tab) { host, state -> if (state == LoginState.SignedIn) WebSites.registry(context).markLoggedIn(host) }
            return HandoverActivity(borrowedTouches?.invoke(tab) ?: 0, tab.view.title?.takeIf { it.isNotBlank() })
        }
        val r = WebHandover.end(loggedIn, WebSites.registry(context), tab)
        pool.unlock(tab.id)
        return r
    }

    /** 借来的标签UpUser摸了几Down(接管交回时记进结果);由借出的一方给。 */
    @Volatile var borrowedTouches: ((WebTab) -> Int)? = null

    /**
     * 任务Until:还在接管就先收回,再关掉这个任务的标签和Show。Model用 web_keep_open 标过一页时,那一页连同这块Show交给 [keeper]
     * 留在Background接着运行(Show就不关了);交不出(那一页已关", "崩了)时照常全关。
     */
    fun close() {
        runCatching { returnFromTakeover(loggedIn = false) }.onFailure { VexiaZovexLog.w(TAG, "takeover not returned cleanly", it) }
        // 先从池里拿出要留的那一页,别的标签关掉时就不会把别的页挂到ShowUp顶掉它
        val kept = runCatching { pool.closeKeeping(taskId, screen.keepMark?.tabId) }.onFailure { VexiaZovexLog.w(TAG, "kept page not released", it) }.getOrNull()
        runCatching { pool.close() }
        val handed = kept != null && runCatching { handOff(kept) }.onFailure { VexiaZovexLog.w(TAG, "kept page not handed off", it) }.getOrDefault(false)
        if (kept != null && !handed) runCatching { kept.destroy() }
        if (!handed) runCatching { host.close() }
        runCatching { files?.close() }
        transfers.cancel()
    }

    /** 把留Down的那一页交给 [keeper];收Down了Back true。 */
    private fun handOff(tab: WebTab): Boolean {
        val k = keeper ?: return false
        val origin = keepOrigin?.invoke() ?: return false
        return k.keep(tab, host, origin) != null
    }

    companion object {
        private const val TAG = "VexiaZovexWebStack"

        /** 并行子任务各用一套BackgroundBrowser，第一次导航or读URL时才建，子任务Until即关。 */
        internal fun childPort(
            context: Context, childId: String, widthPx: Int, heightPx: Int, densityDpi: Int,
            resources: ResourceScope, assetLoaders: List<WebViewAssetLoader> = emptyList(),
        ): LazyWebPort = LazyWebPort {
            resources.acquire(Dispatchers.Main, WebStack::close) {
                create(context, childId, widthPx, heightPx, densityDpi, assetLoaders, keeper = null)
            }.screen
        }

        /** 建一套;系统 WebView Unavailable等原因建不起来时抛出,Calls方就只给Phone界面。主线程Calls。 */
        fun create(
            context: Context, taskId: String, widthPx: Int, heightPx: Int, densityDpi: Int,
            assetLoaders: List<WebViewAssetLoader> = emptyList(),
            workspace: Workspace? = null,
            keeper: PageKeeper? = WebOwner.of(context).pageKeeper,
        ): WebStack {
            val host = WebHost(context, widthPx, heightPx, densityDpi)
            return try {
                val pool = WebTabPool(context, host, assetLoaders = assetLoaders, registry = WebSites.registry(context))
                WebStack(context.applicationContext, taskId, host, pool, workspace, keeper)
            } catch (e: Exception) {
                host.close()
                throw e
            }
        }
    }
}

package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewDatabase
import com.wangzan101.vexia_zovex.cap.web.DataUrl
import com.wangzan101.vexia_zovex.cap.web.LoginProbe
import com.wangzan101.vexia_zovex.cap.web.LoginState
import com.wangzan101.vexia_zovex.cap.web.PageScript
import com.wangzan101.vexia_zovex.cap.web.SiteRegistry
import com.wangzan101.vexia_zovex.cap.web.WebSites
import com.wangzan101.vexia_zovex.cap.web.WebTab
import com.wangzan101.vexia_zovex.core.cap.web.ExternalLink
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import com.wangzan101.vexia_zovex.core.screen.uistate.PageDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.IdentityHashMap
import java.util.UUID

/**
 * Browser页此刻Open的Web。[desktop]:标签此刻用的是DesktopWeb;[loginFor]:这次是「给 Vexia Zovex Sign in」,为要Sign in的网站
 * (照 Vexia Zovex 办事时的身份Open,见 [BrowserIdentity]),平常浏览为 null。
 */
data class BrowserPage(
    val url: String,
    val title: String,
    val progress: Int,
    val loading: Boolean,
    val canBack: Boolean,
    val canForward: Boolean,
    val desktop: Boolean = false,
    val loginFor: String? = null,
)

/** UserBrowser里Web弹出的FilesChoose框，选OK URI 只交给发起请求的标签。 */
class FilePickRequest(val tab: WebTab, val callback: ValueCallback<Array<Uri>>, val params: WebChromeClient.FileChooserParams) {
    val id: String = UUID.randomUUID().toString()
    @Volatile var started = false
}

/** Tabs列表里的一项:[active] 是此刻看着的那一个。 */
data class BrowserTab(val id: String, val title: String, val url: String, val host: String?, val active: Boolean)

/** Full screenVideo:Web给的视图和它要求的回调。 */
class FullscreenVideo(val view: View, val callback: WebChromeClient.CustomViewCallback)

/** WebThinkOpen一个 App,等User点头:[appName] 为 null 时不止一个 App 能接;[store] 为要装的 App 没装", "去Apply商店。Answer时调 [UserBrowser.answerAppLink]。 */
class AppLinkAsk(val id: Long, val appName: String?, val store: Boolean, internal val intent: Intent)

/** 页内查找:是否开着", "搜的词", "共几处", "Now是第几处(都从 1 数)。 */
data class FindState(val active: Boolean = false, val query: String = " ", val matches: Int = 0, val index: Int = 0)

/** WebView 给的Current匹配序号从 0 数;界面Show从 1 数,None匹配时为 0。 */
internal fun findMatchIndex(active: Int, matches: Int): Int =
    if (matches > 0) (active + 1).coerceIn(1, matches) else 0

/**
 * User自己用的Browser(Sidebar「Browser」):一个看得见的 [WebTab],和 Agent 的标签同一个WebConfiguring(Cookie", "Web存储)。
 * 在这里Sign in了,Vexia Zovex 办事时也是Sign in的。用哪一版Web由 [BrowserIdentity] 定:平常DefaultMobile", "按网站可Switch to desktop version
 * (记在 [modes]),「给 Vexia Zovex Sign in」时照 Vexia Zovex 办事时的那一版;规则只装在这个标签Up(WebDevtools.setModePolicy),
 * Agent 的标签不受影响。
 *
 * 不进任何任务的标签池,也不走 [com.wangzan101.vexia_zovex.cap.web.WebHandover] 的那一次接管:Agent 的标签", "接管照常进行,互不影响。
 * 标签放在进程里:转屏", "页面重建", "LeaveBrowser页再回来都是同一批 WebView 接着用,只在User关掉时才关。界面不止一个实例时,
 * Browser页可能同时有几处:视图挂在哪一处", "哪一处走了才算Leave,见 [PageHosts]。
 * WebView 的环境是 [MutableContextWrapper]:挂到界面Up时Use成那个 Activity(Down拉框", "Long-pressingMenu要它),摘Down时Use回 App。
 * 页面Open前过一遍 [WebUrlPolicy.checkNavigable];访问过的页面记进 [recent];页面Stop来后看一眼Sign inStatus,记进站点登记表。
 * User在页面Up问 Vexia Zovex 时,看着的这一页借给那个Conversations的任务当CurrentWeb标签(见 [loans]):页面开关弹窗时借的跟着Use,
 * 关掉页面时交给任务接着用", "不销毁;User亲手摸页面([userTouched])时告诉借着它的任务。
 * 只在主线程Calls。
 */
class UserBrowser private constructor(private val app: Context) {
    val sites: SiteRegistry = WebSites.registry(app)
    private val dir = File(app.filesDir, "web")
    val recent = RecentPages(dir)
    val favorites = BrowserFavorites(dir)
    val bookmarks = PageBookmarks(dir)
    val looks = SiteLooks(dir)
    /** UserBrowser的Download:交给系统Download,列表也问系统要。 */
    val downloads = BrowserDownloads(app, dir)
    /** Start page和Address栏用的Search engine;User可以在Start pageUse,也可以自己加。 */
    val searchEngine = SearchEngineStore(dir)
    private val modes = UserSiteModes(dir)
    /** 看着的这一页借给任务(见 [PageLoans])。 */
    val loans = PageLoans<WebTab>()
    /** 标签编号:每个都不一样(页面和它弹出的窗口可能先后借给同一个任务)。 */
    private var tabCount = 0

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wrapper = MutableContextWrapper(app)
    /** 普通标签(弹出的窗口不在里面),按Open顺序。 */
    private val openTabs = ArrayList<WebTab>()
    private var tab: WebTab? = null
        set(value) {
            if (field !== value) denyPendingPermissions()
            field = value
        }
    /** 页面弹出的窗口(它也是 [openTabs] 里的一个标签) → Open它的那一页。弹窗关掉时回到那一页。 */
    private val openers = IdentityHashMap<WebTab, WebTab>()
    private val hosts = PageHosts<ViewGroup, Context>()
    /** 每个标签各自的「给 Vexia Zovex Sign in」网站;平常浏览为 null。 */
    private val loginFor = HashMap<WebTab, String?>()
    /** 每个标签各自的Sign in探测任务。 */
    private val probes = HashMap<WebTab, Runnable>()
    /** 每个标签此刻还没做完的本地(blob:", "data:)Download;标签关掉", "Use掉", "交给任务时一起Cancel。 */
    private val localDownloads = IdentityHashMap<WebTab, MutableSet<Job>>()
    /** 每个标签读 blob:", "取Download名用的页面Script(只装Download要用的部分);标签建OK时就注册,第一页起在。 */
    private val scripts = IdentityHashMap<WebTab, PageScript>()
    /** 同时在读的本地Download至多这么多个:每个最多在内存里过一遍 [PageDownloads.MAX_BYTES],不一起拉满。 */
    private val localSlots = Semaphore(LOCAL_DOWNLOAD_SLOTS)

    private val _page = MutableStateFlow<BrowserPage?>(null)
    /** 为 null 时NoneOpen的Web(ShowStart page)。 */
    val page: StateFlow<BrowserPage?> = _page.asStateFlow()

    private val _tabs = MutableStateFlow<List<BrowserTab>>(emptyList())
    /** Open的普通标签,按Open顺序;[BrowserTab.active] 是看着的那一个。 */
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _find = MutableStateFlow(FindState())
    /** 页内查找的Status;Turn off时为 [FindState.active] = false。 */
    val find: StateFlow<FindState> = _find.asStateFlow()

    private val _fullscreen = MutableStateFlow<FullscreenVideo?>(null)
    /** 正在Full screenPlay的Video;None为 null。 */
    val fullscreen: StateFlow<FullscreenVideo?> = _fullscreen.asStateFlow()

    private val _dialog = MutableStateFlow<PageDialog?>(null)
    /** 页面弹出", "等User回话的框。 */
    val dialog: StateFlow<PageDialog?> = _dialog.asStateFlow()

    private val _appLink = MutableStateFlow<AppLinkAsk?>(null)
    /** WebThinkOpen的 App,等UserAnswer;见 [AppLinks]。 */
    val appLink: StateFlow<AppLinkAsk?> = _appLink.asStateFlow()
    private var appLinkIds = 0L

    private val _notice = MutableStateFlow<String?>(null)
    /** 给User的一句Notes(拦Down了什么", "页面崩了);Show后调 [noticeShown]。 */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _filePick = MutableStateFlow<FilePickRequest?>(null)
    /** Web要Choose file,等界面弹系统Choose器;选OK后调 [answerFileChooser]。 */
    val filePick: StateFlow<FilePickRequest?> = _filePick.asStateFlow()

    private val mediaPermissions = BrowserPermissionRequests<PermissionRequest>()
    /** Web要Camera", "Microphone等,等界面问User;Answer时调 [answerPagePermission]。 */
    internal val pagePermission = mediaPermissions.pending

    private val locationPermissions = BrowserPermissionRequests<GeolocationPermissions.Callback>()
    /** Web要定位,等界面问User;Answer时调 [answerGeolocation]。 */
    internal val geoPermission = locationPermissions.pending

    /** 系统Choose器回来了:交回Web;Cancel(空)交 null。 */
    fun answerFileChooser(id: String, uris: List<Uri>?) {
        val r = _filePick.takeFileRequest(id, FilePickRequest::id) ?: return
        r.callback.onReceiveValue(uris?.takeIf { tab === r.tab && it.isNotEmpty() }?.toTypedArray())
    }

    /** UserApproveorRefuseWeb用Camera", "Microphone。 */
    fun answerPagePermission(id: String, grant: Boolean) {
        val request = mediaPermissions.take(id)?.value ?: return
        if (grant) {
            // 只授Camera and microphone,请求里夹带的 MIDI", "受保护媒体不放行
            val allowed = request.resources
                .filter { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE || it == PermissionRequest.RESOURCE_VIDEO_CAPTURE }
                .toTypedArray()
            request.grant(allowed)
        } else {
            request.deny()
        }
    }

    /** UserApproveorRefuseWeb用定位。 */
    fun answerGeolocation(id: String, grant: Boolean) {
        val r = locationPermissions.take(id) ?: return
        r.value.invoke(r.origin, grant, false)
    }

    private fun answerPendingRequests() {
        _filePick.value?.callback?.onReceiveValue(null)
        _filePick.value = null
        denyPendingPermissions()
    }

    private fun denyPendingPermissions() {
        pagePermission.value?.let { answerPagePermission(it.id, false) }
        geoPermission.value?.let { answerGeolocation(it.id, false) }
    }

    /**
     * OpenAddress栏orSearch框里的一句话(见 [AddressInput])。打不开时Back给User看的原因,不动Current页面。
     */
    fun submit(input: String): String? {
        val url = AddressInput.resolve(input, searchEngine.choices.value.selected) ?: return null
        return open(url)
    }

    /** 平常浏览Open URL;打不开时Back原因。跳 App 的链接(Address栏里输的 weixin:// 这类)和页面Up点的一样处理。 */
    fun open(url: String): String? {
        WebUrlPolicy.external(url)?.let { appLink(it); return null }
        return load(url, null)
    }

    /** 跳 App 的链接:有 App 接就问User,None就开网站给的备用URL,都None就告诉User(见 [AppLinks])。 */
    private fun appLink(link: ExternalLink) {
        when (val p = AppLinks.plan(app, link)) {
            is AppLinks.Plan.Ask -> _appLink.value = AppLinkAsk(++appLinkIds, p.appName, p.store, p.intent)
            is AppLinks.Plan.Fallback -> load(p.url, null)
            AppLinks.Plan.None -> _notice.value = tr(R.string.browser_app_link_none)
        }
    }

    /** Answer [appLink]:[open] 为 true 时交给系统Open。 */
    fun answerAppLink(id: Long, open: Boolean) {
        val ask = _appLink.value?.takeIf { it.id == id } ?: return
        _appLink.value = null
        if (!open) return
        try {
            wrapper.startActivity(Intent(ask.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            VexiaZovexLog.w(TAG, "app link failed", e)
            _notice.value = tr(R.string.browser_app_link_none)
        }
    }

    /** 在New标签Open一页;[select] 为 false 时留在Background,不切过去。[login] 同 [load]。打不开时Back原因。 */
    fun openInNewTab(url: String, select: Boolean, login: String? = null): String? {
        refusal(url)?.let { return it }
        val prev = tab
        newTab()
        val error = load(url, login)
        if (error != null) {
            tab?.let { closeTab(it.id) }
            prev?.let { selectTab(it.id) }
            return error
        }
        if (!select && prev != null) selectTab(prev.id)
        return null
    }

    /**
     * OpenFavorites:还没Sign in的走「给 Vexia Zovex Sign in」,照 Vexia Zovex 办事时的那一版Open。
     * 此刻看着Web时开在New标签里(Vexia Zovex 叫UserSign in时,不Use掉User正在看的页);在Start pageUp就用这个空标签。
     */
    fun openFavorite(site: FavoriteSite): String? {
        val url = "https://${site.host}/"
        val login = site.host.takeIf { BrowserIdentity.loginFlow(site) }
        return if (_page.value == null) load(url, login) else openInNewTab(url, select = true, login = login)
    }

    /**
     * Current网站Switch to desktop version([desktop])orSwitch to mobile version,记住,Down次也这样;不再算「给 Vexia Zovex Sign in」。
     * 按New的VersionsOpen againCurrent页。
     */
    fun setDesktop(desktop: Boolean) {
        val t = tab ?: return
        val url = currentUrl() ?: return
        val host = WebUrlPolicy.host(url) ?: return
        modes.set(host, desktop)
        loginFor[t] = null
        navigate(t, url)
    }

    /** 「给 Vexia Zovex Sign in」此刻要Sign in的网站;平常浏览为 null。只在主线程Calls。 */
    fun loginHost(): String? = tab?.let { loginFor[it] }

    /**
     * 「给 Vexia Zovex Sign in」里点了「Signed in」:看一眼页面。看出还没Sign in时Notes一句;看出Signed in", "or看不出来(信User的话)时
     * 把这个网站记成Signed in,回到Start page。页面还在加载等看不了时,等 [CONFIRM_WAIT_MS] 后按看不出来算。
     */
    fun confirmLogin() {
        val t = tab ?: return
        val site = loginFor[t] ?: return
        var done = false
        fun finish(state: LoginState) {
            if (done || t !== tab || t.destroyed) return
            done = true
            if (state == LoginState.SignedOut) {
                _notice.value = tr(R.string.browser_not_logged_in)
                return
            }
            sites.markLoggedIn(site)
            currentUrl()?.let(WebUrlPolicy::host)?.takeIf { it != site && BrowserFavorites.siteKey(it) == BrowserFavorites.siteKey(site) }?.let(sites::markLoggedIn)
            WebTab.cookieManager().flush()
            Log.i(TAG, "browser login confirmed for $site ($state)")
            _notice.value = LOGGED_IN_NOTICE
            closeActiveTab()
        }
        val timeout = Runnable { finish(LoginState.Unknown) }
        main.postDelayed(timeout, CONFIRM_WAIT_MS)
        LoginProbe.probe(t) { _, state ->
            main.post {
                main.removeCallbacks(timeout)
                finish(state)
            }
        }
    }

    private fun load(url: String, login: String?): String? {
        refusal(url)?.let { return it }
        stopFind()
        val t = tab ?: newTopTab()
        loginFor[t] = login
        _page.value = BrowserPage(url, " ", 0, true, false, false, desktop = !t.devtools.isMobile(t), loginFor = login)
        navigate(t, url)
        return null
    }

    private fun navigate(t: WebTab, url: String) {
        scope.launch {
            // 和 Agent 的标签一样:导航前按这个标签的规则把桌面版orMobile的Settings与仿真UseOK(至多等一Small会儿)
            t.devtools.beforeLoad(t, url)
            if (!t.destroyed) t.view.loadUrl(url)
        }
    }

    private fun currentUrl(): String? = tab?.view?.url?.takeIf { it.startsWith("http") } ?: _page.value?.url

    fun back() { tab?.view?.takeIf { it.canGoBack() }?.goBack() }
    fun forward() { tab?.view?.takeIf { it.canGoForward() }?.goForward() }
    fun reload() { tab?.view?.reload() }
    fun stop() {
        tab?.view?.stopLoading()
        refresh()
    }

    /**
     * 系统Back键:Web能后退就后退;不能时这一页是页面弹出的窗口", "Open它的那一页还在,就关掉它回到那一页。这两种Back true(Back键用掉了)。
     * 都不是时Back false,Calls方LeaveBrowser页,标签留着;[closeTab] 为真(这一页是从 App 里别处的链接Open的)or此刻是Start pageUp的空标签时,
     * Leave前先关掉Current标签。
     */
    fun systemBack(closeTab: Boolean): Boolean {
        val v = tab?.view ?: return false
        if (v.canGoBack()) {
            v.goBack()
            return true
        }
        val t = tab!!
        if (openers[t]?.let { it in openTabs } == true) {
            this.closeTab(t.id)
            return true
        }
        if (closeTab || _page.value == null) closeActiveTab()
        return false
    }

    /**
     * Last一处Browser页Leave了(不是转屏):标签都留着,回来接着看,视图先摘Down;等界面回话的请求(Choose file", "Permissions)作废,
     * 页内查找", "Full screenCollapse,留着的标签里在播的Video", "AudioPause。借给任务的那一页交给任务接着用(和User关掉它一样,任务要挂到自己的WebShowUp才能接着Actions),
     * 任务收Down了就从这里拿走;收不Down照旧留在这里。
     */
    private fun leave() {
        answerPendingRequests()
        stopFind()
        clearFullscreen()
        loans.current?.tab?.let { lent -> if (loans.closing(lent)) takeAway(lent) }
        loans.withdraw()
        // 标签留着,Web里的Sound不留:LeaveBrowser页后界面UpNone地方关它(#1251 之前是连标签一起销毁", "Sound跟着停)
        (listOfNotNull(tab) + openTabs).distinct().forEach { it.pauseMedia() }
        showActive()
        publishTabs()
    }

    /** 标签 [t] 已交给任务:从这里拿走(弹窗回到Open它的那一页,普通标签Use到旁边一个)。 */
    private fun takeAway(t: WebTab) {
        loginFor.remove(t)
        probes.remove(t)?.let(main::removeCallbacks)
        release(t)
        handedOff(t)
        val index = openTabs.indexOf(t)
        if (index < 0) return
        val next = unlink(t, index)
        if (t === tab) tab = next
    }

    /** 从标签列表里拿掉 [t](在 [index]),忘掉它和弹窗的关系;Back它是看着的那一页时该Use到的标签:Open它的那一页,None就旁边一个。 */
    private fun unlink(t: WebTab, index: Int): WebTab? {
        openTabs.removeAt(index)
        val back = openers.remove(t)?.takeIf { it in openTabs }
        openers.entries.removeAll { it.value === t }
        return back ?: openTabs.getOrNull(index) ?: openTabs.lastOrNull()
    }

    /** 开一个空标签并ShowStart page。 */
    fun newTab() {
        stopFind()
        clearFullscreen()
        newTopTab()
        _page.value = null
        _dialog.value = null
    }

    /** Use到标签 [id];找不到不动。 */
    fun selectTab(id: String) {
        val target = openTabs.firstOrNull { it.id == id } ?: return
        if (target === tab) return
        stopFind()
        exitFullscreen()
        val prev = tab
        if (prev != null && loans.closing(prev)) takeAway(prev)
        tab = target
        showActive()
        publishTabs()
    }

    /** 关掉标签 [id];关的是看着的,就Use到旁边一个,None就回Start page。 */
    fun closeTab(id: String) {
        val t = openTabs.firstOrNull { it.id == id } ?: return
        if (t === tab) denyPendingPermissions()
        // 关的是弹窗:回到Open它的那一页;关的是Open过弹窗的页面:弹窗留着,成了普通标签
        val next = unlink(t, openTabs.indexOf(t))
        loginFor.remove(t)
        probes.remove(t)?.let(main::removeCallbacks)
        release(t)
        // 只借出/看着的标签才走借出逻辑;关Background标签不该把Current页答应借出的那份作废
        val handed = if (t === tab || loans.current?.tab === t) loans.closing(t) else false
        if (!handed) t.destroy() else handedOff(t)
        if (t === tab) {
            stopFind()
            clearFullscreen()
            tab = next
            if (tab == null) {
                _page.value = null
                _dialog.value = null
                wrapper.baseContext = app
            } else {
                showActive()
            }
        }
        publishTabs()
    }

    /** 关掉看着的标签(是弹窗就回到Open它的那一页)。 */
    fun closeActiveTab() {
        tab?.let { closeTab(it.id) } ?: run {
            _page.value = null
            publishTabs()
        }
    }

    private fun newTopTab(): WebTab = createTab().also {
        openTabs += it
        tab = it
        loginFor[it] = null
        place()
        publishTabs()
    }

    private fun publishTabs() {
        val active = tab
        _tabs.value = openTabs.map { t ->
            val url = t.view.url?.takeIf { it.startsWith("http") }.orEmpty()
            val title = t.view.title?.takeIf { it.isNotBlank() && it != url } ?: url
            BrowserTab(t.id, title, url, WebUrlPolicy.host(url), t === active)
        }
    }

    /** 把看着的标签挂到界面Up;New开还没加载的标签回到Start page。 */
    private fun showActive() {
        val t = tab ?: run {
            _page.value = null
            return
        }
        place()
        val url = t.view.url
        if (url == null || url.isEmpty() || url == "about:blank") _page.value = null else refresh()
        _dialog.value = t.dialogs.current
    }

    // ---------- 页内查找 ----------

    /** Open页内查找条。 */
    fun startFind() {
        if (tab == null) return
        _find.value = FindState(active = true)
    }

    fun setFindQuery(query: String) {
        val v = tab?.view ?: return
        val q = query.trim()
        if (q.isEmpty()) {
            v.clearMatches()
            _find.value = FindState(active = true)
        } else {
            v.findAllAsync(q)
            _find.value = FindState(active = true, query = query, matches = 0, index = 0)
        }
    }

    fun findNext(forward: Boolean) {
        tab?.view?.findNext(forward)
    }

    fun stopFind() {
        tab?.view?.clearMatches()
        _find.value = FindState()
    }

    // ---------- Full screenVideo ----------

    /** Exit full screen,让WebRestore内嵌Play。 */
    fun exitFullscreen() {
        val f = _fullscreen.value ?: return
        _fullscreen.value = null
        f.callback.onCustomViewHidden()
    }

    private fun clearFullscreen() {
        val f = _fullscreen.value ?: return
        _fullscreen.value = null
        (f.view.parent as? ViewGroup)?.removeView(f.view)
    }

    // ---------- Clear browsing data ----------

    /** 清掉选Medium的浏览Data。网站Data会退出所有网站,Package括 Vexia Zovex 办事时用的那些。 */
    fun clearBrowsingData(history: Boolean, siteData: Boolean, cache: Boolean) {
        if (history) recent.clear()
        if (siteData) {
            runCatching {
                WebTab.cookieManager().removeAllCookies(null)
                WebTab.cookieManager().flush()
                WebTab.webStorage().deleteAllData()
                WebViewDatabase.getInstance(app).clearHttpAuthUsernamePassword()
                sites.clear()
            }
            loginFor.keys.forEach { loginFor[it] = null }
            refresh()
        }
        // 缓存整个WebConfiguring共用:有开着的标签就用它清,None(从Settings页清时)临时开一个
        if (cache) WebSites.clearCache(app, listOfNotNull(tab?.view) + openTabs.map { it.view })
    }

    // 交给任务的标签:不再是这里的(视图已由任务挂到它的WebShowUp),环境Use回 App(不留着界面)
    private fun handedOff(t: WebTab) {
        wrapper.baseContext = app
        Log.i(TAG, "browser page ${t.id} handed to the task that borrowed it")
    }

    // ---------- 在这一页Up问 Vexia Zovex ----------

    /** 此刻看着的这一页(给 Vexia Zovex 的Speak明用);NoneOpen的Web为 null。 */
    fun pageInfo(): com.wangzan101.vexia_zovex.core.agent.AttachedPage.Page? {
        val url = currentUrl()?.takeIf { it.startsWith("http") } ?: return null
        val title = tab?.view?.title?.takeIf { it != url }.orEmpty().ifEmpty { _page.value?.title.orEmpty() }
        return com.wangzan101.vexia_zovex.core.agent.AttachedPage.Page(url, title)
    }

    /** 读User在页面Up选Medium的字,交给 [onText](没选", "读不到为 null)。 */
    fun readSelection(onText: (String?) -> Unit) {
        val t = tab ?: return onText(null)
        t.view.evaluateJavascript(SELECTION_SCRIPT) { raw ->
            val text = runCatching { org.json.JSONArray("[$raw]").optString(0) }.getOrNull()
            onText(text?.takeIf { raw != "null" && it.isNotBlank() })
        }
    }

    /** User在这一页Up问了,页面借给Conversations [conversationId] 接Down来开跑的任务。 */
    fun lend(conversationId: String) = loans.offer(conversationId)

    /** Conversations [conversationId] 的任务 [runKey] 开跑时来取答应借给它的页面;没答应过", "页面没了", "已借出时为 null。 */
    fun claim(conversationId: String, runKey: String): PageLoans.Loan<WebTab>? =
        loans.claim(conversationId, runKey, tab?.takeIf { !it.destroyed && !it.crashed })

    /** User亲手摸了看着的页面(真实的触摸,不是 Vexia Zovex 自己发的Input)。 */
    fun userTouched() {
        tab?.let(loans::touched)
    }

    /** Answer页面弹框。 */
    fun answerDialog(accept: Boolean, text: String?) {
        tab?.dialogs?.answer(accept, text)
        _dialog.value = tab?.dialogs?.current
    }

    fun noticeShown() {
        _notice.value = null
    }

    /** 一处Browser页(界面的一个实例Up)要用的Location;交给 [openHost]", "[setContainer]", "[hostStarted]", "[closeHost]。 */
    fun newHost(activity: Context): PageHosts.Host<ViewGroup, Context> = PageHosts.Host(activity)

    /** 这一处进了Browser页。 */
    fun openHost(host: PageHosts.Host<ViewGroup, Context>) {
        hosts.open(host)
        place()
    }

    /** 这一处回到了前台:Web视图挂到它这里。 */
    fun hostStarted(host: PageHosts.Host<ViewGroup, Context>) {
        hosts.started(host)
        place()
    }

    /** 这一处给Web留的容器有了([container])or没了(null)。 */
    fun setContainer(host: PageHosts.Host<ViewGroup, Context>, container: ViewGroup?) {
        val old = host.container
        hosts.setContainer(host, container)
        if (old !== container) old?.removeAllViews()
        place()
    }

    /**
     * 这一处Leave了Browser页。是Last一处", "又不是转屏([keepPage] 为 false)时算Leave([leave]:标签留着,视图摘Down);
     * 不是Last一处时Web留给别处(视图Use到别处去)。
     */
    fun closeHost(host: PageHosts.Host<ViewGroup, Context>, keepPage: Boolean) {
        host.container?.removeAllViews()
        if (hosts.close(host) && !keepPage) leave() else place()
    }

    /**
     * 把Web视图挂到该挂的那一处([PageHosts.target]),环境Use成那一处的界面;None能挂的地方时摘Down,环境Use回 App
     * (不留着旧界面)。
     */
    private fun place() {
        val v = tab?.view
        val target = hosts.target()
        val container = target?.container
        if (v == null || container == null) {
            v?.let { (it.parent as? ViewGroup)?.removeView(it) }
            wrapper.baseContext = app
            return
        }
        if (v.parent === container) return
        (v.parent as? ViewGroup)?.removeView(v)
        wrapper.baseContext = target.activity
        container.addView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun refusal(url: String): String? {
        WebUrlPolicy.checkNavigable(url) ?: return null
        return if (WebUrlPolicy.external(url) != null) tr(R.string.browser_external_link) else tr(R.string.browser_bad_scheme)
    }

    private fun createTab(): WebTab = WebTab(wrapper, "browser${++tabCount}", OWNER).also { t ->
        t.view.settings.apply {
            builtInZoomControls = true
            displayZoomControls = false
        }
        // User亲手看", "亲手点:Desktop也不定死缩放,能双指放Large
        t.devtools.setHandOperated(t)
        t.devtools.setModePolicy(t) { host ->
            BrowserIdentity.mobile(loginForVexiaZovex = loginFor[t] != null, agentMobile = t.devtools.agentWantsMobile(host), userDesktop = modes.isDesktop(host))
        }
        t.view.setFindListener { active, matches, _ ->
            if (t === tab) {
                // activeMatchOrdinal 从 0 数;界面Show从 1 数,0 处时Show 0
                _find.value = _find.value.copy(
                    matches = matches.coerceAtLeast(0),
                    index = findMatchIndex(active, matches),
                )
            }
        }
        t.listener = listener
        scripts[t] = PageScript(t, downloadsOnly = true).also { it.registerDocumentStart() }
    }

    private fun refresh() {
        val t = tab ?: return
        val v = t.view
        val url = v.url?.takeIf { it.isNotEmpty() && it != "about:blank" } ?: _page.value?.url ?: return
        _page.value = BrowserPage(
            url, v.title.orEmpty().takeIf { it != url }.orEmpty(), t.progress, t.loading, v.canGoBack(), v.canGoForward(),
            desktop = !t.devtools.isMobile(t), loginFor = loginFor[t],
        )
    }

    private val listener = object : WebTab.Listener {
        override fun onPageChanged(tab: WebTab) {
            publishTabs()
            val url = tab.view.url
            if (url != null && url.startsWith("http")) tab.view.title?.let { recent.retitle(url, it) }
            if (tab === this@UserBrowser.tab) refresh()
        }

        /** 主文档FromUse页:这一页Up还没读完的 blob:/data: Download不必再接着读。 */
        override fun onNavigationStarted(tab: WebTab) {
            cancelLocalDownloads(tab)
        }
        override fun onPageFinished(tab: WebTab) {
            publishTabs()
            val url = tab.view.url ?: return
            if (!url.startsWith("http")) return
            recent.add(url, tab.view.title?.takeIf { it != url })
            bookmarks.retitle(url, tab.view.title.orEmpty())
            WebTab.cookieManager().flush()
            readName(tab, url)
            scheduleProbe(tab, 0)
            if (tab === this@UserBrowser.tab) refresh()
        }

        override fun onIcon(tab: WebTab, icon: Bitmap) {
            val host = tab.view.url?.takeIf { it.startsWith("http") }?.let(WebUrlPolicy::host) ?: return
            if (icon.width < MIN_ICON_PX || icon.height < MIN_ICON_PX) return
            val side = minOf(maxOf(icon.width, icon.height), MAX_ICON_PX)
            val scaled = runCatching { Bitmap.createScaledBitmap(icon, side, side, true) }.getOrNull() ?: return
            scope.launch {
                val targets = looks.iconTargets(host)
                val saved = withContext(Dispatchers.IO) {
                    targets.filter { h ->
                        runCatching {
                            val f = looks.iconFile(h)
                            f.parentFile?.mkdirs()
                            f.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        }.getOrDefault(false)
                    }
                }
                saved.forEach(looks::iconSaved)
            }
        }

        /** User自己看的这个标签要Choose file:交给界面弹系统Choose器。 */
        override fun onFileChooser(tab: WebTab, callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
            if (tab !== this@UserBrowser.tab) return false
            val previous = _filePick.value
            _filePick.value = FilePickRequest(tab, callback, params)
            previous?.callback?.onReceiveValue(null)
            return true
        }

        /** User自己看的这个标签要Camera", "Microphone等:交给界面问User。 */
        override fun onPermissionRequest(tab: WebTab, request: PermissionRequest): Boolean {
            if (tab !== this@UserBrowser.tab) return false
            // 只接Camera and microphone;MIDI", "受保护媒体这些照旧Refuse
            if (request.resources.none { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE || it == PermissionRequest.RESOURCE_VIDEO_CAPTURE }) return false
            mediaPermissions.replace(request.origin.toString(), request)?.value?.deny()
            return true
        }

        override fun onPermissionRequestCanceled(tab: WebTab, request: PermissionRequest) {
            pagePermission.value?.takeIf { it.value === request }?.let { mediaPermissions.take(it.id) }
        }

        /** User自己看的这个标签要定位:交给界面问User。 */
        override fun onGeolocationRequest(tab: WebTab, origin: String?, callback: GeolocationPermissions.Callback): Boolean {
            if (tab !== this@UserBrowser.tab || origin.isNullOrBlank()) return false
            geoPermission.value?.let { answerGeolocation(it.id, false) }
            locationPermissions.replace(origin, callback)
            return true
        }

        override fun onGeolocationPermissionsHidePrompt(tab: WebTab) {
            if (tab === this@UserBrowser.tab) geoPermission.value?.let { locationPermissions.take(it.id) }
        }

        override fun onDialog(tab: WebTab) {
            if (tab === this@UserBrowser.tab) _dialog.value = tab.dialogs.current
        }

        override fun onFullscreen(tab: WebTab, view: View, callback: WebChromeClient.CustomViewCallback): Boolean {
            if (tab !== this@UserBrowser.tab) return false
            clearFullscreen()
            _fullscreen.value = FullscreenVideo(view, callback)
            return true
        }

        override fun onExitFullscreen(tab: WebTab) {
            if (tab === this@UserBrowser.tab) clearFullscreen()
        }

        override fun onExternalLink(tab: WebTab, link: ExternalLink) {
            if (tab !== this@UserBrowser.tab) return
            // 借给 Vexia Zovex 的那一页照 Agent 的规矩:不跳(Vexia Zovex 从 lastExternalLink 知道)
            if (loans.current?.tab === tab) _notice.value = tr(R.string.browser_blocked_app_link) else appLink(link)
        }

        /** 页面自己触发的Download:http(s) 交给系统Download(or带 Cookie 由ApplyDownload);blob: 让页面读出;data: 直接解。 */
        override fun onDownload(tab: WebTab, url: String, userAgent: String, contentDisposition: String?, mime: String?) {
            // 协议名LargeSmall写统一后再分流:判类型", "判 Cookie", "交给系统Download用同一个Address
            val target = PageDownloads.normalized(url)
            val kind = PageDownloads.kind(target) ?: run {
                if (tab === this@UserBrowser.tab) _notice.value = tr(R.string.browser_download_failed_start)
                return
            }
            // 本地Read先挂Up再放协程跑,挂完才可能被Cancel:免得刚记Up就已经Until", "留Down一条没用的Records
            val job = if (kind == PageDownloads.Kind.WEB) null else {
                scope.launch(start = CoroutineStart.LAZY) {
                    localSlots.withPermit {
                        val saved = try {
                            localSave(tab, kind, target, contentDisposition, mime)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            VexiaZovexLog.w(TAG, "download failed", e)
                            PageDownloads.LocalSave(null)
                        }
                        noticeFor(tab, saved)
                    }
                }.also { localDownloads.getOrPut(tab) { mutableSetOf() }.add(it) }
            }
            if (job != null) {
                job.invokeOnCompletion {
                    main.post { settled(tab, job) }
                }
                job.start()
                return
            }
            scope.launch {
                val saved = try {
                    PageDownloads.LocalSave(withContext(Dispatchers.IO) { downloads.enqueue(target, userAgent, contentDisposition, mime) })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    VexiaZovexLog.w(TAG, "download failed", e)
                    PageDownloads.LocalSave(null)
                }
                noticeFor(tab, saved)
            }
        }

        override fun onCrashed(tab: WebTab) {
            // 在回调之外销毁
            main.post {
                closeTab(tab.id)
                _notice.value = tr(R.string.browser_crashed)
            }
        }

        /**
         * 页面要开New窗口(target=_blank", "window.open):只认User点出来的。New窗口是标签列表里紧挨着Current页的一个New标签,切过去;
         * 弹窗里还能再开弹窗。Open它的那一页留着([openers]):「用第三方AccountSign in」这类弹窗Sign in完要把结果交回Open它的页面,
         * 页面没了就停在白屏。弹窗关掉自己,or在弹窗里退None可退时,回到Open它的那一页。
         */
        override fun onCreateWindow(tab: WebTab, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture || tab !== this@UserBrowser.tab) return false
            val at = openTabs.indexOf(tab)
            if (at < 0) return false
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            stopFind()
            exitFullscreen()
            val popup = createTab()
            transport.webView = popup.view
            resultMsg.sendToTarget()
            (tab.view.parent as? ViewGroup)?.removeView(tab.view)
            openTabs.add(at + 1, popup)
            openers[popup] = tab
            loginFor[popup] = null
            this@UserBrowser.tab = popup
            place()
            // 借给任务的是看得见的那一个:跟着Use成弹出的窗口
            loans.swapped(tab, popup)
            publishTabs()
            return true
        }

        override fun onCloseWindow(tab: WebTab) {
            // 在回调之外关
            main.post { closeTab(tab.id) }
        }
    }

    /**
     * 读一个本地(blob:", "data:)Download并Save;标签在这期间关掉", "Use了主文档or交给任务时,
     * 等到读的这一步回来发现标签已作废,就不Save(Cancel已由 [cancelLocalDownloads] Send)。
     */
    private suspend fun localSave(
        tab: WebTab, kind: PageDownloads.Kind, url: String, contentDisposition: String?, mime: String?,
    ): PageDownloads.LocalSave = coroutineScope {
        val script = scripts[tab] ?: return@coroutineScope PageDownloads.LocalSave(null)
        // blob: 先From读", "同时取名:不为取名耽搁Read
        val read = if (kind == PageDownloads.Kind.BLOB) async { script.readBlob(url, PageDownloads.MAX_BYTES) } else null
        val pageName = script.downloadName(url)
        if (tab.destroyed || tab.crashed) return@coroutineScope PageDownloads.LocalSave(null).also { read?.cancel() }
        when (kind) {
            PageDownloads.Kind.DATA -> downloads.saveDataUrl(url, contentDisposition, pageName)
            PageDownloads.Kind.BLOB -> when (val r = read!!.await()) {
                is PageScript.Blob.Ok -> downloads.saveBytes(r.bytes, contentDisposition, pageName, r.mime ?: mime)
                is PageScript.Blob.Failed -> PageDownloads.LocalSave(null, tooLarge = r.error == DataUrl.TOO_LARGE)
            }
            PageDownloads.Kind.WEB -> PageDownloads.LocalSave(null)
        }
    }

    /** Notes只落在发起Download的那个标签还看着的时候,免得串到别的标签Up。 */
    private fun noticeFor(tab: WebTab, saved: PageDownloads.LocalSave) {
        if (tab !== this.tab) return
        _notice.value = when {
            saved.name != null -> tr(R.string.browser_download_started, saved.name)
            saved.tooLarge -> tr(R.string.browser_download_too_large)
            else -> tr(R.string.browser_download_failed_start)
        }
    }

    /** 本地DownloadUntil(Done", "Erroror被Cancel)后去掉它在 [tab] 名Down的Records。 */
    private fun settled(tab: WebTab, job: Job) {
        val jobs = localDownloads[tab] ?: return
        jobs -= job
        if (jobs.isEmpty()) localDownloads.remove(tab)
    }

    /** 标签关掉", "Use了主文档or交给任务时:Cancel它还没做完的本地Read,别在Background白读", "也别再Save。 */
    private fun cancelLocalDownloads(t: WebTab) {
        localDownloads.remove(t)?.forEach { it.cancel() }
    }

    /** 标签不再归这里(关掉", "交给任务):Cancel本地Download,丢掉它的页面Script。 */
    private fun release(t: WebTab) {
        cancelLocalDownloads(t)
        scripts.remove(t)
    }

    /**
     * 页面Script多在加载完后才画出Account区:停一会儿再看Sign inStatus;还在加载orAddress变了就再等,至多几次。
     * 登记表里有的网站按看到的记Upor去掉;None的只在看出Signed in时记Up(User在这里Sign in了New网站)。
     */
    private fun scheduleProbe(t: WebTab, attempt: Int) {
        probes.remove(t)?.let(main::removeCallbacks)
        val urlThen = t.view.url
        val run = Runnable {
            probes.remove(t)
            if (t.destroyed || (t !in openTabs && t !== tab)) return@Runnable
            if (t.loading || t.view.url != urlThen) {
                if (attempt < PROBE_RETRIES) scheduleProbe(t, attempt + 1)
                return@Runnable
            }
            LoginProbe.probe(t) { host, state ->
                val known = sites.list().any { it.host == host }
                val login = loginFor[t]
                val wasIn = login != null && BrowserFavorites.loggedIn(sites.list(), login)
                when {
                    known -> sites.loginObserved(host, state)
                    state == LoginState.SignedIn -> sites.markLoggedIn(host)
                    else -> Unit
                }
                // 「给 Vexia Zovex Sign in」时自己看出Signed in:告诉User一声(横幅随Sign inStatusCollapse)
                if (login != null && !wasIn && state == LoginState.SignedIn && BrowserFavorites.siteKey(host) == BrowserFavorites.siteKey(login)) {
                    _notice.value = LOGGED_IN_NOTICE
                }
                Log.i(TAG, "browser login probe $host: $state (known=$known)")
            }
        }
        probes[t] = run
        main.postDelayed(run, PROBE_DELAY_MS)
    }

    /** 页面加载完后读网站名(页面声明的网站名orTitle),记进 [looks]。 */
    private fun readName(t: WebTab, url: String) {
        val host = WebUrlPolicy.host(url) ?: return
        if (AddressInput.searchQuery(url, searchEngine.choices.value.all) != null) return
        t.view.evaluateJavascript(SiteNames.SCRIPT) { raw ->
            if (t.destroyed) return@evaluateJavascript
            val (declared, title) = SiteNames.parse(raw) ?: return@evaluateJavascript
            val (name, rank) = SiteNames.pick(declared, title, SiteNames.isHomePage(url)) ?: return@evaluateJavascript
            looks.named(host, name, rank)
        }
    }

    companion object {
        private const val TAG = "VexiaZovexUserBrowser"
        /** 这个标签不属于任何任务。 */
        const val OWNER = "user-browser"
        private const val PROBE_DELAY_MS = 1_500L
        private const val PROBE_RETRIES = 3
        private const val CONFIRM_WAIT_MS = 2_500L
        /** 同时读几个本地Download(见 [localSlots])。 */
        private const val LOCAL_DOWNLOAD_SLOTS = 2
        /** 收Down的网站图标至少这么Large,存的时候至多这么Large(像素)。 */
        private const val MIN_ICON_PX = 16
        private const val MAX_ICON_PX = 128
        val LOGGED_IN_NOTICE: String get() = tr(R.string.browser_logged_in)
        /** 页面Up选Medium的字(含Input框里选Medium的那段)。 */
        private const val SELECTION_SCRIPT = "(function(){var s=window.getSelection();var t=s?String(s):'';" +
            "var a=document.activeElement;if(!t&&a&&typeof a.selectionStart==='number'&&a.type!=='password')" +
            "t=String(a.value||'').substring(a.selectionStart,a.selectionEnd);return t;})()"

        /** 进程里已经有的那一份;还没Open过Browser页为 null(不为它建一份)。 */
        fun existing(): UserBrowser? = instance

        @Volatile private var instance: UserBrowser? = null

        fun of(context: Context): UserBrowser =
            instance ?: synchronized(this) { instance ?: UserBrowser(context.applicationContext).also { instance = it } }
    }
}

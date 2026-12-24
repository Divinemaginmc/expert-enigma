package com.wangzan101.vexia_zovex.cap.web

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Message
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.net.Uri
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.wangzan101.vexia_zovex.core.cap.web.DialogReply
import com.wangzan101.vexia_zovex.core.cap.web.ExternalLink
import com.wangzan101.vexia_zovex.core.cap.web.PageDialogs
import com.wangzan101.vexia_zovex.core.screen.uistate.PageDialog
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import com.wangzan101.vexia_zovex.cap.web.cdp.WebDevtools
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 一个Web标签:一个 WebView 加它的加载Status。DefaultOpen桌面版Web,按站点可Switch to mobile version(见 [WebDevtools])。
 * 必须在主线程创建;[assetLoaders] 只给本地夹具这类 App 自带的Web用(每个域名一个)。
 * 系统Supported多Configuring时用名为 vexia_zovex 的独立WebConfiguring(Cookie", "存储与系统里别的 WebView 分开)。
 * 页面的Permissions申请(定位", "Camera", "Microphone", "MIDI", "受保护媒体)Default静默Refuse;User自己看的标签由界面问User。
 * 跳 App 的链接不跳;Download暂不接收。
 * 页面弹框(alert/confirm/prompt", "Leave页面确认)不弹系统Conversations框,记进 [dialogs] 等 Agent(orUser自己用的Browser页)回话。
 */
@SuppressLint("SetJavaScriptEnabled")
class WebTab(
    context: Context,
    val id: String,
    ownerTaskId: String,
    private val assetLoaders: List<WebViewAssetLoader> = emptyList(),
    /** 这个标签的 DevTools 会话入口;Default是进程里那一份。 */
    val devtools: WebDevtools = WebDevtools.of(context),
) {
    /** 标签池接收标签Up发生的事。都在主线程回调。 */
    interface Listener {
        fun onPageFinished(tab: WebTab) {}
        fun onCrashed(tab: WebTab) {}
        fun onExternalLink(tab: WebTab, link: ExternalLink) {}
        /** 页面要开New窗口;Back true 表示AddedDown(把New标签的 WebView 交给 [resultMsg])。 */
        fun onCreateWindow(tab: WebTab, isUserGesture: Boolean, resultMsg: Message): Boolean = false
        /** 页面要关掉自己这个窗口(window.close())。 */
        fun onCloseWindow(tab: WebTab) {}
        /** 页面触发了Download(只Save,不Open", "不安装)。 */
        fun onDownload(tab: WebTab, url: String, userAgent: String, contentDisposition: String?, mime: String?) {}
        /** 页面Address", "Titleor加载进度变了(给看得见的标签RefreshAddress栏和进度条)。 */
        fun onPageChanged(tab: WebTab) {}
        /** 主文档FromUse到New的一页(不只是Address变化", "页内跳转)。 */
        fun onNavigationStarted(tab: WebTab) {}
        /** 页面弹了框,记在 [dialogs] 里等回话。 */
        fun onDialog(tab: WebTab) {}
        /** 收到了Current页面的网站图标。 */
        fun onIcon(tab: WebTab, icon: Bitmap) {}
        /** User自己看的标签要Choose file:由界面弹系统Choose器,[callback] 收到选OKFiles(Cancel为 null)。Back true 表示接Down。 */
        fun onFileChooser(tab: WebTab, callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean = false
        /** User自己看的标签要Camera", "Microphone等:由界面问User,[request] 由界面ApproveorRefuse。Back true 表示接Down。 */
        fun onPermissionRequest(tab: WebTab, request: PermissionRequest): Boolean = false
        fun onPermissionRequestCanceled(tab: WebTab, request: PermissionRequest) {}
        /** User自己看的标签要定位:由界面问User,[callback] 由界面回话。Back true 表示接Down。 */
        fun onGeolocationRequest(tab: WebTab, origin: String?, callback: GeolocationPermissions.Callback): Boolean = false
        fun onGeolocationPermissionsHidePrompt(tab: WebTab) {}
        /** Web要Full screenPlayVideo:由界面把 [view] 盖到整屏Up,并把回调留着,退出时交给Calls方。Back true 表示接Down。 */
        fun onFullscreen(tab: WebTab, view: View, callback: WebChromeClient.CustomViewCallback): Boolean = false
        /** Web要Exit full screen。 */
        fun onExitFullscreen(tab: WebTab) {}
    }

    /**
     * web_upload 先放在这里的", "要交给页面FilesChoose框的Files(WorkspaceFiles的 content:// Address);
     * Choose框弹出时取走一次。None待交的Files时Choose框直接Cancel。只在主线程读写。
     */
    var pendingUpload: List<Uri>? = null

    /** 页面弹了Choose框", "却None待交的Files(被Cancel)的次数。 */
    var choosersRefused: Int = 0
        private set

    /** 这个标签属于哪个任务(User自己的Browser页是它自己的编号);User关掉借给任务的页面", "任务收Down它时Change成那个任务。 */
    var ownerTaskId: String = ownerTaskId
        internal set

    val view: WebView = WebView(context)

    /** 这个标签Up等回话的页面弹框。 */
    val dialogs = PageDialogs()

    var listener: Listener? = null

    /** Current主文档的代理认证Retry额度(只在主线程Up动)。 */
    private val proxyAuth = WebProxyAuth()

    /** 主文档是否正在加载。只在主线程读写。 */
    var loading: Boolean = false
        private set

    /** 主文档的加载进度(0–100)。只在主线程读写。 */
    var progress: Int = 0
        private set

    /** Recent一次 [load] 是否等到了加载Done(含Error页面);超时为 false。 */
    var lastLoadFinished: Boolean = false
        private set

    /** Recent一次主文档的 HTTP 错误Status(4xx/5xx);拿不到or没Error为 null。 */
    var httpErrorStatus: Int? = null
        private set

    /** Recent一次主文档没Open时Browser给的错误码(如 net::ERR_NAME_NOT_RESOLVED);Open了or没Error为 null。 */
    var mainFrameError: String? = null
        private set

    /** Recent一次 [load] 期间页面变成了Download(主文档是个Files)。 */
    var loadBecameDownload: Boolean = false
        private set

    /** Recent一次被拦Down的跳 App 链接;[load] From时Clear。 */
    var lastExternalLink: ExternalLink? = null
        private set

    /** [destroy] 之后为 true。 */
    @Volatile var destroyed: Boolean = false
        private set

    /** 渲染进程崩溃or被系统回收后为 true,该标签不能再用,由Up层Open again。 */
    @Volatile var crashed: Boolean = false
        private set

    /** 渲染进程不是自己崩的,是系统为腾内存收回的([crashed] 同时为 true)。 */
    @Volatile var reclaimed: Boolean = false
        private set

    private var pending: CompletableDeferred<Boolean>? = null
    // 发起New加载后,要等到它自己的 onPageStarted 才认 onPageFinished,Up一次导航迟到的Done回调不算数
    private var armed = false
    private var mainFrameFailed = false
    private var mainUrl: String? = null

    init {
        // Configuring要在 WebView 做任何别的事之前设定
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            WebViewCompat.setProfile(view, PROFILE)
        }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            @Suppress("DEPRECATION")
            saveFormData = false
            setGeolocationEnabled(false)
            // New窗口经 onCreateWindow 交给标签池;Script不能不经UserActions就自己开窗口
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
        }
        devtools.prepare(this, context)
        // 第三方 Cookie Turn off(裁定);Later确有站点需要再单独定
        cookieManager().setAcceptThirdPartyCookies(view, false)
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? =
                assetLoaders.firstNotNullOfOrNull { it.shouldInterceptRequest(request.url) }

            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                // 跳 App 的链接(intent:", "Custom协议", "Apply商店)不跳;只有主文档的才告诉标签池(子框架里的静默拦Down)
                WebUrlPolicy.external(url)?.let { link ->
                    if (request.isForMainFrame) {
                        lastExternalLink = link
                        listener?.onExternalLink(this@WebTab, link)
                    }
                    return true
                }
                return false
            }

            override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) {
                proxyAuth.onPageStarted()
                loading = true
                armed = true
                mainFrameFailed = false
                mainFrameError = null
                httpErrorStatus = null
                mainUrl = url
                devtools.onPageStarted(this@WebTab, url)
                listener?.onNavigationStarted(this@WebTab)
                listener?.onPageChanged(this@WebTab)
            }

            override fun doUpdateVisitedHistory(v: WebView, url: String?, isReload: Boolean) {
                listener?.onPageChanged(this@WebTab)
            }

            override fun onPageFinished(v: WebView, url: String?) {
                if (!armed) return
                loading = false
                finish(!mainFrameFailed)
                listener?.onPageFinished(this@WebTab)
            }

            override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    mainFrameFailed = true
                    mainFrameError = error.description?.toString()?.takeIf { it.isNotBlank() } ?: "net::error ${error.errorCode}"
                }
            }

            override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) {
                    httpErrorStatus = response.statusCode
                    mainFrameFailed = true
                }
            }

            // Network proxy要AccountPassword:只AnswerSettings › Network proxy 里那个 HTTP 代理,答过几次还在问(AccountPassword不对)就不再答;
            // 网站自己的Sign in框不在这里填
            override fun onReceivedHttpAuthRequest(v: WebView, handler: HttpAuthHandler, host: String?, realm: String?) {
                val credentials = proxyAuth.credentialsFor(host)
                if (credentials == null) {
                    handler.cancel()
                    return
                }
                handler.proceed(credentials.first, credentials.second)
            }

            // 证书有问题一律不Resume
            override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                if (error.url == mainUrl) {
                    mainFrameFailed = true
                    mainFrameError = "certificate_error ${error.primaryError}"
                }
            }

            // Back true 才不会连带整个 App 被杀;标签作废,由标签池销毁
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                VexiaZovexLog.w(TAG, "renderer gone for tab $id crashed=${detail.didCrash()}")
                crashed = true
                reclaimed = !detail.didCrash()
                loading = false
                (view.parent as? ViewGroup)?.removeView(view)
                finish(false)
                listener?.onCrashed(this@WebTab)
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(v: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                if (resultMsg == null) return false
                return listener?.onCreateWindow(this@WebTab, isUserGesture, resultMsg) ?: false
            }

            override fun onCloseWindow(window: WebView) {
                listener?.onCloseWindow(this@WebTab)
            }

            override fun onProgressChanged(v: WebView, newProgress: Int) {
                progress = newProgress
                listener?.onPageChanged(this@WebTab)
            }

            override fun onReceivedTitle(v: WebView, title: String?) {
                listener?.onPageChanged(this@WebTab)
            }

            override fun onReceivedIcon(v: WebView, icon: Bitmap?) {
                if (icon != null) listener?.onIcon(this@WebTab, icon)
            }

            // 页面弹框:Remember就Back(Back true 表示自己处理,系统不弹框),不占界面线程;回话前页面Script停着
            override fun onJsAlert(v: WebView, url: String?, message: String?, result: JsResult): Boolean =
                held(PageDialog.ALERT, message, null, result)

            override fun onJsConfirm(v: WebView, url: String?, message: String?, result: JsResult): Boolean =
                held(PageDialog.CONFIRM, message, null, result)

            override fun onJsPrompt(v: WebView, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean =
                held(PageDialog.PROMPT, message, defaultValue, result)

            override fun onJsBeforeUnload(v: WebView, url: String?, message: String?, result: JsResult): Boolean =
                held(PageDialog.BEFORE_UNLOAD, message, null, result)

            // User可能看不见这个标签,不替User点Approve;User自己看的标签由界面问
            override fun onPermissionRequest(request: PermissionRequest) {
                if (listener?.onPermissionRequest(this@WebTab, request) == true) return
                request.deny()
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                listener?.onPermissionRequestCanceled(this@WebTab, request)
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                if (callback != null && listener?.onGeolocationRequest(this@WebTab, origin, callback) == true) return
                callback?.invoke(origin, false, false)
            }

            override fun onGeolocationPermissionsHidePrompt() {
                listener?.onGeolocationPermissionsHidePrompt(this@WebTab)
            }

            // FilesChoose框:agent 先用 web_upload 事先放OKWorkspaceFiles(取走即清);User自己看的标签交界面弹系统Choose器
            // Full screenVideo:交给看得见的标签那一侧盖到整屏;没人接就立刻退出
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (listener?.onFullscreen(this@WebTab, view, callback) == true) return
                callback.onCustomViewHidden()
            }

            override fun onHideCustomView() {
                listener?.onExitFullscreen(this@WebTab)
            }

            // FilesChoose框:只交 web_upload 事先放OKWorkspaceFiles,取走即清;None就Cancel,不弹系统Choose器
            override fun onShowFileChooser(v: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                val files = pendingUpload
                pendingUpload = null
                if (!files.isNullOrEmpty()) {
                    val picked = if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) files else files.take(1)
                    callback.onReceiveValue(picked.toTypedArray())
                    return true
                }
                if (listener?.onFileChooser(this@WebTab, callback, params) == true) return true
                choosersRefused++
                callback.onReceiveValue(null)
                return true
            }
        }
        // Download暂不接收,由Download模块接手
        // Download交给标签池(落到Workspace);Files不Open", "不安装
        view.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            val l = listener
            if (l == null) Log.i(TAG, "download ignored on tab $id: ${url.take(80)}")
            else l.onDownload(this, url, userAgent.orEmpty(), contentDisposition, mimetype)
            // 正在等加载的那次导航变成了Download:页面不会再加载,None等到超时
            if (pending != null) {
                loadBecameDownload = true
                loading = false
                finish(false)
            }
        }
    }

    /** Remember页面弹框;回话在主线程交给Browser(JsResult 只能回一次)。 */
    private fun held(kind: String, message: String?, defaultText: String?, result: JsResult): Boolean {
        val text = message.orEmpty().take(PageDialog.MAX_MESSAGE)
        dialogs.open(PageDialog(kind, text, defaultText?.take(PageDialog.MAX_MESSAGE)), object : DialogReply {
            override fun accept(text: String?) {
                view.post { if (result is JsPromptResult && text != null) result.confirm(text) else result.confirm() }
            }
            override fun dismiss() {
                view.post { result.cancel() }
            }
        })
        Log.i(TAG, "page dialog $kind held on tab $id")
        listener?.onDialog(this)
        // 加载Medium弹框:页面停在这里了,加载Wait不再等到超时
        if (pending != null) finish(true)
        return true
    }

    private fun finish(ok: Boolean) {
        pending?.complete(ok)
        pending = null
        armed = false
    }

    /** Open URL并等主文档加载完;超时", "主文档Erroror HTTP 4xx/5xx Back false。只接受 http/https URL。 */
    suspend fun load(url: String, timeoutMs: Long = 20_000): Boolean = withContext(Dispatchers.Main) {
        if (crashed) return@withContext false
        WebUrlPolicy.checkNavigable(url)?.let {
            VexiaZovexLog.w(TAG, "refused to load a non-web address on tab $id: $it")
            lastLoadFinished = false
            return@withContext false
        }
        // 第一次导航前把桌面版仿真设OK(连不Up时至多等一Small会儿,照常Open)
        devtools.beforeLoad(this@WebTab, url)
        if (crashed || destroyed) return@withContext false
        finish(false)
        lastExternalLink = null
        lastLoadFinished = false
        mainFrameError = null
        loadBecameDownload = false
        val done = CompletableDeferred<Boolean>()
        pending = done
        loading = true
        // Vexia Zovex Turn on一个URL,要的是这一刻的页面:主文档像Browser「Refresh」一样先问Server器(没Change过回 304,照用缓存),
        // 不把没写明Valid for的旧副本直接当New的;页面里的Images", "Script照常走缓存
        view.loadUrl(url, REVALIDATE)
        val ok = withTimeoutOrNull(timeoutMs) { done.await() }
        lastLoadFinished = ok != null
        if (ok == null) {
            if (pending === done) finish(false)
            view.stopLoading()
            loading = false
        }
        ok ?: false
    }

    /**
     * 让页面里的Video", "AudioPause:主文档和同源 iframe 里的都Pause(跨源的 iframe 进不去它的文档)。
     * 标签还留着", "界面Up却None地方关它的Sound时用(LeaveBrowser页);回来后不会自己接着播,要User再点。主线程Calls。
     */
    fun pauseMedia() {
        if (destroyed) return
        view.evaluateJavascript(PAUSE_MEDIA, null)
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        dialogs.close()
        devtools.release(this)
        listener = null
        finish(false)
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.destroy()
    }

    companion object {
        private const val TAG = "VexiaZovexWebTab"
        private const val PROFILE = "vexia_zovex"
        /** 让页面里的Video", "AudioPause:主文档和同源 iframe,至多往Down 4 层;跨源的读 document 会抛,接住就回来。 */
        private const val PAUSE_MEDIA = "(function(){function p(w,d){var m,i,f;try{m=w.document.querySelectorAll('video,audio')}catch(e){return}" +
            "for(i=0;i<m.length;i++){try{m[i].pause()}catch(e){}}if(d<=0)return;" +
            "f=w.document.querySelectorAll('iframe');for(i=0;i<f.length;i++){try{if(f[i].contentWindow)p(f[i].contentWindow,d-1)}catch(e){}}}" +
            "p(window,4)})()"
        private val REVALIDATE = mapOf("Cache-Control" to "max-age=0")

        /**
         * WebSign inData所在的 Cookie 库:Supported多Configuring时是 vexia_zovex Configuring的,否则是Default的。主线程Calls。
         * Not supported多Configuring时它和本 App 进程里任何别的 WebView 共用:App 里不得再有别的 WebView 处理网站Sign in,否则Sign in态会混在一起。
         */
        fun cookieManager(): CookieManager =
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().getOrCreateProfile(PROFILE).cookieManager
            } else {
                CookieManager.getInstance()
            }

        /** 和 [cookieManager] 同一个Configuring的Web存储(localStorage", "IndexedDB 等)。主线程Calls。 */
        fun webStorage(): WebStorage =
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().getOrCreateProfile(PROFILE).webStorage
            } else {
                WebStorage.getInstance()
            }
    }
}

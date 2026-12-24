package com.wangzan101.vexia_zovex.cap.web

import com.wangzan101.vexia_zovex.core.tool.HandoverActivity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Web接管:把**同一个** WebView 从Background宿主挪到主屏的 [WebTakeoverPage] 里给UserActions,用完放回。
 * 页面Status(表单", "Scroll", "Sign in流程里的一次性令牌)原样保留。进程里同一Time至多一次接管。
 *
 * 两种用法:
 * - 任务接管([show]):界面Up的按钮经 [Session.onAction] 交给任务Server(Done / I did it myself / Cancel task / Back键先放着);
 *   交回时由接管Status机Calls [end],拿到接管期间的Actions次数与页面Title,视图放回 [Session.home]。
 * - Settings页Sign in([showLogin]):New开一个看得见的标签,只有「Done」;Done时看一眼页面,没看出仍未Sign in就把该网站记为Signed in。
 * 任务接管交回时要页面Up看得出Signed in([LoginProbe])才记,看不出不记(User处理的可能只是CAPTCHA)。
 */
object WebHandover {
    enum class Action { HandBack, FinishedMyself, Cancel, PutAside, Done }

    /**
     * 一次接管。[home] 为 null 时NoneBackground宿主(Settings页Sign in),Until时销毁标签。[reason] 为 null 是Settings页Sign in模式。
     * [message] 是给User看的一句Speak明(含Pay信息时一并带Up)。
     */
    class Session internal constructor(
        val tab: WebTab,
        val home: WebHost?,
        val reason: String?,
        val message: String?,
        val waitKey: Int,
        val onAction: (Action) -> Unit,
    ) {
        /** User在接管界面里对页面的触摸与Press key次数。 */
        @Volatile var inputs: Int = 0
            internal set

        /** 接管界面在主线程Up随时Remember的页面Address与Title:Until时可能在别的线程Up,读不了 WebView。 */
        @Volatile var url: String? = null
            internal set
        @Volatile var title: String? = null
            internal set
        val loginMode: Boolean get() = reason == null
    }

    private val main = Handler(Looper.getMainLooper())
    /** Settings页Sign in点「Done」后等页面回话的Up限。 */
    private const val CONFIRM_WAIT_MS = 1_500L

    /** Settings页的网站Sign in正开着:任务的Web接管要等它关掉。 */
    val loginOpen: Boolean get() = _session.value?.loginMode == true
    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    /**
     * 任务接管:Open接管界面,标签挪过去。已有一次接管在进行", "标签不属于 [taskId] or已不能Time takenBack false。
     * [currentKey] 给出任务此刻的Wait编号:按钮按Down时它已经变了(这次Wait已过去)就不动作。
     */
    fun show(
        context: Context, tab: WebTab, home: WebHost, reason: String, message: String?, waitKey: Int, taskId: String,
        onAction: (Action) -> Unit,
        currentKey: (() -> Int?)? = null,
    ): Boolean {
        if (_session.value != null || tab.crashed || tab.destroyed || home.closed || tab.ownerTaskId != taskId) return false
        val guarded: (Action) -> Unit = { a ->
            val now = currentKey?.invoke()
            // 「Cancel task」不论哪一次Wait都作数
            if (a != Action.Cancel && currentKey != null && now != waitKey) android.util.Log.i("VexiaZovexWebHandover", "ignored $a for a past wait ($waitKey, now $now)")
            else onAction(a)
        }
        _session.value = Session(tab, home, reason, message, waitKey, guarded)
        context.startActivity(WebTakeoverPage.intent(context))
        return true
    }

    /** Settings页「OpenSign in」:在主屏Open一个看得见的标签,User自己Sign in,点「Done」Until。主线程Calls。 */
    fun showLogin(context: Context, host: String, onDone: (String) -> Unit = { WebSites.registry(context).markLoggedIn(it) }): Boolean {
        if (_session.value != null) return false
        val url = "https://${host.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')}/"
        if (WebUrlPolicy.checkNavigable(url) != null) return false
        val tab = WebTab(context.applicationContext, "login", "settings")
        tab.view.loadUrl(url)
        _session.value = Session(tab, null, null, null, -1) { action ->
            if (action != Action.Done) {
                end()
                return@Session
            }
            // 按钮在主线程Up按Down:UserSpeakDone,页面Up没看出仍未Sign in就Remember;读完再关标签
            val fallback = (tab.view.url ?: _session.value?.url)?.let(WebUrlPolicy::host)
            val decided = java.util.concurrent.atomic.AtomicBoolean(false)
            fun finish(host: String?, state: LoginState) {
                if (!decided.compareAndSet(false, true)) return
                if (host != null && state != LoginState.SignedOut) onDone(host)
                end()
            }
            LoginProbe.probe(tab) { host, state -> finish(host, state) }
            main.postDelayed({ finish(fallback, LoginState.Unknown) }, CONFIRM_WAIT_MS)
        }
        context.startActivity(WebTakeoverPage.intent(context))
        return true
    }

    /**
     * Until这次接管:界面关掉,视图放回Background宿主(Settings页Sign in则销毁标签)。Back接管期间的Actions次数和页面Title;
     * None接管在进行时为 null。[loggedIn](User交回了)时视图放回后看一眼页面,看得出Signed in才在 [registry] 里记Up。任意线程可调。
     */
    fun end(loggedIn: Boolean = false, registry: SiteRegistry? = null, tab: WebTab? = null): HandoverActivity? {
        val s = _session.value ?: return null
        // [tab] 给了就只Until这个标签的接管(并行时别的任务的不动);同一次只Until一回
        if (tab != null && s.tab !== tab) return null
        if (!_session.compareAndSet(s, null)) return null
        main.post {
            restore(s)
            if (loggedIn && registry != null) LoginProbe.probe(s.tab) { host, state ->
                if (state == LoginState.SignedIn) registry.markLoggedIn(host)
                else android.util.Log.i("VexiaZovexWebHandover", "takeover on $host handed back; sign-in not confirmed ($state), not recorded")
            }
        }
        return HandoverActivity(s.inputs, s.title?.takeIf { it.isNotBlank() }, s.url?.takeIf { it.isNotBlank() })
    }

    /** 视图放回Background宿主;None宿主(Settings页Sign in)就销毁。 */
    internal fun restore(s: Session) {
        if (s.tab.destroyed) return
        val home = s.home
        if (home == null) {
            s.tab.destroy()
            return
        }
        // 标签崩溃了or宿主已关(任务已Until):不往回挂,留给标签池去收拾
        if (s.tab.crashed || home.closed) {
            (s.tab.view.parent as? android.view.ViewGroup)?.removeView(s.tab.view)
            return
        }
        home.attach(s.tab)
    }
}

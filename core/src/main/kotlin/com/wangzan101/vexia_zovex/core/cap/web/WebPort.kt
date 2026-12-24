package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.screen.uistate.KeyCombo
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import kotlinx.serialization.json.JsonObject
import com.wangzan101.vexia_zovex.core.screen.uistate.PageDialog

data class TabInfo(val tabId: String, val url: String, val title: String, val current: Boolean)

/**
 * [externalLink]:页面要跳到 App(intent:/Custom协议/Apply商店),None跳。
 * [settled]:有 DevTools 时,加载后等到了网络空闲且页面安静为 true,等到Up限还没静Down来为 false;None DevTools 为 null。
 * [netError]:主文档没Open时Browser给的错误码(如 net::ERR_NAME_NOT_RESOLVED);Open了为 null。
 * [upgradedFrom]:明文 http 被拒后Switch https Retry时,原来的 http URL。
 * [download]:URL其实是个Files,这次Open变成了Download;它的DownloadRecords。
 */
data class NavResult(
    val tab: TabInfo,
    val loaded: Boolean,
    val httpStatus: Int?,
    val newTab: Boolean,
    val externalLink: ExternalLink?,
    val settled: Boolean? = null,
    val netError: String? = null,
    val upgradedFrom: String? = null,
    val download: DownloadInfo? = null,
    /** 加载Medium页面弹了框,还在等回话(加载Wait在它出现时就停了)。 */
    val dialog: PageDialog? = null,
)

/**
 * 整页正文的一段;[links]", "[images] 为 (TextorSpeak明, Address);[nextOffset] 为Down一段的起点,读完为 null。
 * [quality] 是读页的质量信号(按 [PageRead] 读时有);[netError] 是在Background标签里Open URLError时Browser给的错误码。
 */
data class PageText(
    val url: String,
    val title: String,
    val text: String,
    val links: List<Pair<String, String>>,
    val images: List<Pair<String, String>>,
    val truncated: Boolean,
    val nextOffset: Int?,
    val quality: ReadQuality? = null,
    val netError: String? = null,
)

/** [file] 为Sandbox路径 /workspace/downloads/<Name>;[status] 为 done|failed|running。 */
data class DownloadInfo(val file: String, val bytes: Long, val mime: String?, val status: String, val error: String?)

/**
 * web_keep_open 的结果:[keep] 为 true 时这一页([tabId]", "[url]", "[title]", "站点 [host])在任务Until后留在Background接着运行,
 * 至多 [hours] Small时;[replaces] 是此刻留着的另一页的站点(任务Until时它会被关掉),None为 null。[keep] 为 false 时Undo了这个任务里的留页。
 */
data class KeepOpenResult(
    val keep: Boolean,
    val tabId: String?,
    val url: String?,
    val title: String?,
    val host: String?,
    val hours: Int,
    val replaces: String? = null,
)

/** Current标签是User自己在 Vexia Zovex Browser里看着的那一页(借来的):它本来就不随任务关,用不着留。 */
class WebTabIsUsers(val tabId: String) : Exception("tab $tabId is the user's own page")

/** web_site_mode 的结果:[host] Current页面的站点,[mobile] 现In useMobile,[reloaded] Current页已按NewVersions重New加载。 */
data class SiteModeResult(val host: String, val mobile: Boolean, val reloaded: Boolean)

sealed interface EvalJs {
    /** [json] 是脱敏", "截断后的结果;[fresh]:这次New了标签的Read世界,之前存在 state 里的都没了。 */
    data class Ok(val json: String, val truncated: Boolean, val fresh: Boolean = false) : EvalJs

    /**
     * [error] 为 script_error|timeout|read_only(ScriptThinkChange页面)|invalid_selector|blocked_network|blocked_navigation|
     * limit_exceeded|network_error|too_large|navigated(页面Use了文档)|devtools_unavailable|no_tab_open。
     */
    data class Failed(val error: String, val message: String) : EvalJs
}

/** web_wait_for 的条件;[wire] 是Tools参数里的写法。 */
enum class WaitKind(val wire: String) {
    TEXT_PRESENT("text_present"), TEXT_ABSENT("text_absent"), NETWORK_IDLE("network_idle"), URL_CONTAINS("url_contains");

    companion object {
        fun of(wire: String): WaitKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** [met]:条件在时限内成立;[url] 为Until时的Address。 */
data class WaitOutcome(val met: Boolean, val waitedMs: Long, val url: String?)

/** Current标签None DevTools 会话(系统Not supported", "连不Up):要用网络Records的Tools结果是 devtools_unavailable。 */
class DevtoolsUnavailable : Exception("devtools unavailable")

/** Web标签:在PhoneReading the screen/Actions的同一套API typeUp,加Web独有的导航", "读页", "标签", "DownloadUp传。 */
interface WebPort : ScreenPort {
    suspend fun navigate(url: String, newTab: Boolean): NavResult
    /** [scrollLazy]:读之前把懒加载ContentScroll触发一遍(会动页面);Check取证时为 false,Read only不滚。 */
    suspend fun readPage(maxChars: Int, offset: Int, scrollLazy: Boolean = true): PageText

    /**
     * web_read_page 的读法:带质量信号", "折叠列表块;[PageRead.url] 给了时在临时Background标签里Open", "读完关掉,不动Current标签。
     * Not supportedBackground读时给了 url 抛 [UnsupportedOperationException]。
     */
    suspend fun read(req: PageRead): PageText =
        if (req.url == null) readPage(req.maxChars, req.offset, req.lazy) else throw UnsupportedOperationException("background reads are not available")
    /**
     * 读Script:在Current标签真实页面的Read世界里Read only地跑 [script](见 [ReadScriptProtocol]),Up限 [timeoutMs];
     * [args] 是站点命令的参数(Script里的 args)。同一标签同一文档Up的几次Calls共用 state。
     * DevTools 用不了时报 devtools_unavailable,不退回别的How-tos。
     */
    suspend fun evaluate(script: String, timeoutMs: Long, args: JsonObject? = null): EvalJs
    suspend fun tabs(): List<TabInfo>
    suspend fun switchTab(tabId: String): TabInfo?
    suspend fun closeTab(tabId: String): Boolean
    /** Download功能还没接入时抛 [UnsupportedOperationException],Tools结果是 downloads_unavailable。 */
    suspend fun downloads(): List<DownloadInfo>
    suspend fun upload(ref: String, snapshotId: String, paths: List<String>): ActionResult
    suspend fun historyBack(): ActionResult
    /**
     * Current标签的站点SwitchMobileor桌面版Web(Default桌面版),按站点记住,并重New加载Current页。
     * NoneOpen的Web为 null;Not supported时抛 [UnsupportedOperationException]。
     */
    suspend fun setSiteMode(mobile: Boolean): SiteModeResult? = throw UnsupportedOperationException("site mode is not available")

    /**
     * 任务Until后留DownCurrent标签接着运行([keep] 为 false 时Undo这个任务里的留页)。Default任务Until时关掉All标签;留Down的那一页至多留
     * [KeepOpenResult.hours] Small时,全局只留一页。NoneOpen的Web为 null;Current标签是User自己的页面时抛 [WebTabIsUsers];
     * Not supported时抛 [UnsupportedOperationException]。
     */
    suspend fun keepOpen(keep: Boolean, reason: String): KeepOpenResult? = throw UnsupportedOperationException("keeping a page open is not available")

    /** Current标签此刻用的Versions:`mobile` or `desktop`;NoneOpen的Webor不知道为 null。 */
    suspend fun siteMode(): String? = null

    /**
     * 在Current标签真实页面的隔离世界里跑 [code](async 函数体),`vexia_zovex.*` 的Calls经 [bridge] 回到 Vexia Zovex;Up限 [timeoutMs]。
     * DevTools 用不了时报 devtools_unavailable,不退回别的How-tos。
     */
    suspend fun runScript(code: String, timeoutMs: Long, bridge: ScriptBridge): ScriptRun =
        ScriptRun.Failed(DEVTOOLS_UNAVAILABLE, "Page scripts need the page's DevTools connection, which is not available here.")

    // web_interact:需要 DevTools 会话的动作;连不Up时Back devtools_unavailable,不假装做了
    suspend fun hover(at: WebPoint): ActionResult = ActionResult.Failed(DEVTOOLS_UNAVAILABLE)
    suspend fun drag(from: WebPoint, to: WebPoint, steps: Int): ActionResult = ActionResult.Failed(DEVTOOLS_UNAVAILABLE)
    /** 原生Down拉框选一项;[option] 是选项的ShowTextor value。 */
    suspend fun selectOption(ref: String, snapshotId: String, option: String): ActionResult = ActionResult.Failed(DEVTOOLS_UNAVAILABLE)
    /** AnswerCurrent标签Up等回话的页面弹框(见 [PageDialogs]);[text] 只给Input框弹框。None弹框报 no_dialog。 */
    suspend fun answerDialog(accept: Boolean, text: String?): ActionResult = ActionResult.Failed(NO_DIALOG)
    /** 对Current焦点按一次组合键。 */
    suspend fun pressCombo(combo: KeyCombo): ActionResult = ActionResult.Failed(DEVTOOLS_UNAVAILABLE)
    /** Current标签Remember的 XHR/fetch 响应(Don’t send正文),旧的在前。None DevTools 时抛 [DevtoolsUnavailable]。 */
    suspend fun captures(urlContains: String?, method: String?, sinceLastAction: Boolean): List<CapturedResponse> = throw DevtoolsUnavailable()

    /** 取一个响应,能取正文(JSON/文本", "不太Large)时带Up;不在Records里为 null。None DevTools 时抛 [DevtoolsUnavailable]。 */
    suspend fun capture(id: String): CapturedResponse? = throw DevtoolsUnavailable()

    /** 等 [kind] 成立,至多 [timeoutMs]。要看网络的条件在None DevTools 时抛 [DevtoolsUnavailable]。 */
    suspend fun waitFor(kind: WaitKind, value: String?, timeoutMs: Long): WaitOutcome = throw DevtoolsUnavailable()

}

/** web_interact 的落点:Reading the screen编号,or view 像素坐标。 */
sealed interface WebPoint {
    data class Ref(val ref: String, val snapshotId: String) : WebPoint
    data class Xy(val x: Int, val y: Int) : WebPoint
}

const val DEVTOOLS_UNAVAILABLE = "devtools_unavailable"
const val NO_DIALOG = "no_dialog"
/** 页面有弹框在等回话:别的动作都不做,先回话。 */
const val DIALOG_OPEN = "dialog_open"

/** Current标签正交给User处理(接管Medium);Back非 ActionResult 的方法用它报,Tools结果是 handed_over。 */
class WebTabHandedOver(val tabId: String) : Exception("tab $tabId is with the user")

/** Current标签Up页面弹框挂着(页面停着):要读页面", "开URL的方法用它报,Tools结果是 dialog_open。 */
class WebDialogOpen(val tabId: String) : Exception("tab $tabId has a page dialog open")

/** 标签的渲染进程崩溃(or被系统回收),标签已销毁;Back非 ActionResult 的方法用它报,Tools结果是 tab_crashed。 */
class WebTabCrashed(val tabId: String) : Exception("tab $tabId crashed")

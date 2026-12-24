package com.wangzan101.vexia_zovex.core.self

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Model看和Actions Vexia Zovex 自己的唯一入口(App 实现,核心只认这些Data)。
 *
 * Phone那一套Tools不能碰 Vexia Zovex 自己的Package(见 [com.wangzan101.vexia_zovex.core.action.ConfirmDecision] 的 ownApp):
 * 不自己给自己点Approve", "不自己Change a setting。这个Port是正门,只做几件明确的事:
 * 读自身Status", "Open自己的页面/Files", "发Notifications", "写Clipboard。每件都在User开关和当次Approve之Down。
 */
interface SelfPort {
    /** 此刻的自身Status。只含组件与计数,不含 Key/Token/OtherConversationsContent/浏览历史。 */
    suspend fun status(): SelfStatus

    /** Open Vexia Zovex 自己的一页。前台进导航栈,Background发Notifications。 */
    suspend fun openScreen(screen: SelfScreen, note: String? = null): SelfResult

    /** 用 App 内View器Open本任务Workspace里的Files([path] 形如 /workspace/…)。 */
    suspend fun openFile(path: String, name: String? = null): SelfResult

    /** 给User发一条Notifications;[screen] 不为 null 时带一个「View」动作。 */
    suspend fun notify(title: String, body: String, screen: SelfScreen? = null): SelfResult

    /** 把Text写进Clipboard;只写不读。 */
    suspend fun copy(text: String): Boolean

    // ---- UserBrowser(B 阶段) ----

    /** UserBrowser此刻的Look;Read only。 */
    suspend fun browserState(): SelfBrowserState = SelfBrowserState()

    /** 在User看得见的Browser里Open一页;[show] 为 false 时只放进Background标签(需要多标签)。 */
    suspend fun openInBrowser(url: String, show: Boolean, reason: String?): SelfResult =
        SelfResult(ok = false, reason = "not_supported")

    /** 用BrowserDefaultSearch engineSearch并Open结果页。 */
    suspend fun searchInBrowser(query: String, show: Boolean): SelfResult =
        SelfResult(ok = false, reason = "not_supported")

    /** 站点登记表:Sign inStatus与Recent的CAPTCHA/风控Records。 */
    suspend fun sites(): List<SelfSite> = emptyList()

    /** Open「给 Vexia Zovex Sign in」页,让User自己Sign in [host]。 */
    suspend fun loginSite(host: String): SelfResult = SelfResult(ok = false, reason = "not_supported")

    /** UserSpeakSigned in:核对一次并RememberSign inStatus。 */
    suspend fun confirmLogin(): SelfResult = SelfResult(ok = false, reason = "not_supported")

    /** Favorites:list / add / remove;[host] 在 add/remove 时必填。BackChange动后的列表。 */
    suspend fun favorites(op: String, host: String?): List<SelfFavorite> = emptyList()
}

/** UserBrowser此刻的Look;不含历史。 */
data class SelfBrowserState(
    val pageOpen: Boolean = false,
    val host: String? = null,
    val title: String? = null,
    val url: String? = null,
    /** 这一页正借给任务(本任务or别的任务),不能硬抢。 */
    val loaned: Boolean = false,
    /** 是否Supported多标签(单标签时 show=false 不行)。 */
    val multiTab: Boolean = false,
)

/** 站点登记表的一项。 */
data class SelfSite(val host: String, val loggedIn: Boolean, val challenged: Boolean = false)

/** Favorites的一格。 */
data class SelfFavorite(val host: String, val loggedIn: Boolean)


/** Vexia Zovex 自己的顶层页面;只给这些,不给Permissions/root/开发者等Advanced子页。 */
enum class SelfScreen(val wire: String) {
    Chat("chat"),
    Settings("settings"),
    Memory("memory"),
    Plans("plans"),
    Browser("browser"),
    Models("models"),
    Usage("usage"),
    About("about"),
    ;

    companion object {
        fun of(wire: String?): SelfScreen? = entries.firstOrNull { it.wire == wire }
    }
}

/** 一次自身Actions的结果;原因只在Error时出现,给Model看。 */
data class SelfResult(
    val ok: Boolean,
    val opened: Boolean = false,
    /** 前台已把请求交给界面(界面随后处理)。 */
    val requested: Boolean = false,
    /** Background已发Notifications,User点了才进。 */
    val notified: Boolean = false,
    val foreground: Boolean = false,
    val reason: String? = null,
)

fun SelfResult.toJson(): JsonObject = buildJsonObject {
    put("ok", ok)
    if (opened) put("opened", true)
    if (requested) put("requested", true)
    if (notified) put("notified", true)
    put("foreground", foreground)
    reason?.let { put("reason", it) }
}

/**
 * 自身Status。字段都可空:拿不到的不写,不猜。
 * Name类字段(Model name", "MCP server 名", "WebTitle)FromSettingsor网站,当Data看,不当Instructions。
 */
data class SelfStatus(
    val appVersion: String = " ",
    val appBuild: String = " ",
    val beta: Boolean = false,
    val sdk: Int = 0,
    val foreground: Boolean = false,
    val mainModel: String? = null,
    val accessibility: String = " ",
    val builtinShell: String = " ",
    val notificationsAllowed: Boolean = false,
    val batteryUnrestricted: Boolean? = null,
    val browserAvailable: Boolean = false,
    val webSearchConfigured: Boolean = false,
    /** UserBrowser此刻的站点主机名。 */
    val userPageHost: String? = null,
    val userPageTitle: String? = null,
    val keptPages: Int = 0,
    /** 本Conversations正在跑的任务Status;None为 null。 */
    val taskState: String? = null,
    val taskStep: Int? = null,
    /** OtherConversations正在跑的任务数;只给计数,不给Content。 */
    val otherRuns: Int = 0,
    /** 本Conversations的Scheduled task数。 */
    val plans: Int = 0,
    /** 有New版时的Versions号;None为 null。 */
    val updateVersion: String? = null,
    val sandbox: String = " ",
    val mcpInbound: Boolean = false,
    /** 外部 MCP server 的Name;不写Address", "Token。 */
    val mcpServers: List<String> = emptyList(),
    val relayEnabled: Boolean = false,
)

fun SelfStatus.toJson(): JsonObject = buildJsonObject {
    putJsonObject("app") {
        put("version", appVersion)
        put("build", appBuild)
        put("beta", beta)
        put("sdk", sdk)
    }
    putJsonObject("self") {
        put("foreground", foreground)
    }
    putJsonObject("model") {
        mainModel?.let { put("main", it) }
        put("configured", mainModel != null)
    }
    putJsonObject("phone") {
        put("accessibility", accessibility)
        put("builtinShell", builtinShell)
        put("notifications", notificationsAllowed)
        batteryUnrestricted?.let { put("batteryUnrestricted", it) }
    }
    putJsonObject("web") {
        put("browser", browserAvailable)
        put("webSearch", webSearchConfigured)
        userPageHost?.let {
            putJsonObject("userPage") {
                put("host", it)
                put("title", userPageTitle.orEmpty())
            }
        }
        put("keptPages", keptPages)
    }
    putJsonObject("sandbox") { put("status", sandbox) }
    putJsonObject("mcp") {
        put("inbound", mcpInbound)
        putJsonArray("servers") { mcpServers.forEach { add(JsonPrimitive(it)) } }
    }
    putJsonObject("relay") { put("enabled", relayEnabled) }
    putJsonObject("tasks") {
        taskState?.let { put("thisConversation", it) }
        taskStep?.let { put("step", it) }
        put("otherConversations", otherRuns)
    }
    putJsonObject("plans") { put("thisConversation", plans) }
    updateVersion?.let { putJsonObject("update") { put("available", it) } }
}

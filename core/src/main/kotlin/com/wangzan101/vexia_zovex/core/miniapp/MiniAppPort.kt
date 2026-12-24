package com.wangzan101.vexia_zovex.core.miniapp

import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * 开局索引里的一个Mini apps（设计稿 §10.2）：[tables] 是各表行数，[foreign] 为 true 时Speak明是别人写的（Import", "Directory）。
 */
data class IndexApp(
    val id: String,
    val name: String,
    val forVexiaZovex: String,
    val tables: Map<String, Int>,
    val usedMs: Long,
    val updatedMs: Long,
    val foreign: Boolean,
)

/**
 * Port自己办不了", "要宿主（App）办的事。核心只认这个API type，App 侧实现；Test里用假的。
 */
interface MiniAppHost {
    /** This phone能不能Run scripts动作（Sandbox装OK", "是 arm64）。 */
    fun scriptsAvailable(): Boolean

    /** 把 [goal] 派给 Vexia Zovex 当一个User在场的任务；Back「已派出」的Speak明。 */
    suspend fun askVexiaZovex(appId: String, goal: String): String

    /** 调一次Light model（没配Use main model）；BackModel原文。 */
    suspend fun ai(appId: String, prompt: String): String

    /**
     * [ai] 可以多久None任何进展（发请求", "收到Reply", "流里来Data）：这次要用的Model一次请求的读超时（User可为慢速本地Reasoning调Large）
     * 加 [AI_QUIET_MARGIN_MS]。Port只截一直没动静的Calls；在动的（Retry", "Use密钥", "组里转移", "流式出字）不截，所以以前能答完的照样答完。
     * DefaultBy model请求Default的读超时（120 秒）算。
     */
    fun aiQuietMs(appId: String): Long = DEFAULT_AI_QUIET_MS

    companion object {
        const val AI_QUIET_MARGIN_MS = 30_000L
        const val DEFAULT_AI_QUIET_MS = 120_000L + AI_QUIET_MARGIN_MS
    }

    /** 在这个Mini apps的SandboxWorkspace里跑 [file]，[input] 是Input JSON；BackStandardOutput全文，Error抛异常。 */
    suspend fun script(appId: String, file: File, input: String): String
}

/**
 * 页面经桥发起的Calls（设计稿 §8.3）。页面ScriptThink调就调：一Open就调", "循环调", "Scheduled调都行，
 * 所以交给Model的活由Port按这一条看User是不是真在场（§6：ask_vexia_zovex 是「User在场」的派活）。
 */
fun interface PageCaller {
    /**
     * User刚真的点过这个页面（原生收到的触摸", "Press key", "None障碍Tap，页面Script造不出来）：有就拿走这一次并Back true，
     * 同一Down点按只放行一次派活；NoneBack false。
     */
    fun takeTouch(): Boolean
}

/**
 * 所有Calls方（ModelTools", "界面的桥", "MCP", "Data source）Use mini app都经这里。
 * 找不到Mini apps时：读的Back null，动作Back `Rejected("no_app", …)`。
 */
interface MiniAppPort {
    /** AllMini apps，每个一项（开局索引", "列表）。 */
    fun list(): List<IndexApp>

    /** Mini apps的「名片」（[MiniAppCard]）；None这个Mini apps为 null。 */
    fun card(id: String): String?

    /** CurrentVersions里一个Files的全文（含 app.json）；None为 null。 */
    fun file(id: String, path: String): String?

    /**
     * 跑一个声明的 query/aggregate 动作（[action]），or一条Read only SQL（[sql]），二选一。
     * [forModel] 时最多 50 行，否则 1,000 行；[ActionResult.Rows.total] 是不截断时的行数。
     * 用 [sql] 时 [params] 只能是空的，or `{"args":[…]}` 依次填 SQL 里的 `?`。
     */
    fun query(id: String, action: String?, sql: String?, params: JsonObject, forModel: Boolean): ActionResult

    /**
     * 跑一个声明的动作；写入的Source记 [source]。ask_vexia_zovex", "ai", "script 也在这里办完；
     * [allowAsk] 为 false（Calls方就是 Vexia Zovex）时 ask_vexia_zovex 被拒。
     * [page] 不为 null 表示是页面发起的（界面的桥）：ask_vexia_zovex 要User刚点过页面（不然 `needs_gesture`），
     * ai 同一个Mini apps同时只跑一个（不然 `busy`）。别的Calls方给 null。
     */
    suspend fun run(id: String, action: String, params: JsonObject, source: String, allowAsk: Boolean, page: PageCaller? = null): ActionResult

    /** 按Undo编号Undo一批。 */
    fun undo(id: String, batch: Long, source: String): ActionResult

    /**
     * Insert了 [table] 里第 [row] 行的那一批（Change log里最New的一次Insert，Undo放回的也算）；
     * 界面Up按行「Undo this」靠它找Undo编号。Change log里None（超过 30 days被清掉", "行是迁移带来的）orNone这个Mini apps为 null。
     */
    fun batchOf(id: String, table: String, row: Long): Long?

    /** Newor存NewVersions（设计稿 §11）。 */
    suspend fun save(req: SaveRequest): SaveOutcome

    /** 绑定了这个Conversations的Mini apps；绑了几个时取Recent建立orRecent绑Up的。 */
    fun boundTo(conversationId: String): String?

    /** 一次任务里这个Mini apps出现的Change进信号（设计稿 §11.5），交给起草建议的一方。 */
    fun signals(id: String, signals: Set<String>)
}

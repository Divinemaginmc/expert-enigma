package com.wangzan101.vexia_zovex.core.miniapp

import com.wangzan101.vexia_zovex.core.capability.Capability
import com.wangzan101.vexia_zovex.core.capability.CapabilityKey
import com.wangzan101.vexia_zovex.core.capability.CapabilityStatus
import com.wangzan101.vexia_zovex.core.capability.PromptEnv
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.ToolContext

/** Mini appsCapabilities（设计稿 §10.1）：一组固定的Tools，不随Mini apps的数量变；NonePort时不装。 */
const val MINIAPP = "miniapp"

/**
 * 一个任务的Mini appsCapabilities。Tools只经 [port]；[spec] 给出运行编号", "Conversations", "Read only与 [RunSpec.miniappScope]。
 * [mentioned] 判断这次的话里有None提到某个Mini apps的Name（开局是否Expand这一组）。
 */
internal class MiniAppCapability(
    val port: MiniAppPort,
    val spec: RunSpec,
    private val mentioned: (String) -> Boolean,
) : Capability {
    // Mini apps id → 这次任务里出现的Change进信号（设计稿 §11.5），任务Until时交给Port
    private val signals = LinkedHashMap<String, MutableSet<String>>()

    /** Tools记Next matchChange进信号：`rejected_params`（参数被拒）", "`raw_sql`（用了Read only SQL）。 */
    @Synchronized fun note(id: String, signal: String) {
        signals.getOrPut(id) { linkedSetOf() } += signal
    }

    @Synchronized private fun drain(): Map<String, Set<String>> = signals.mapValues { it.value.toSet() }.also { signals.clear() }

    // 要删Data的Save被拒（miniapp_needs_confirm）之后User答过话None（设计稿 §11.3：Model用 ask_user 问过User，才带
    // confirmDestructive 重存）。拒过", "之后User答过，这一次 confirmDestructive 才算数；算过一次就清掉，Down一次删Data再问
    private var lossRefused = false
    private var answeredSinceRefusal = false

    /** 一次要删Data的Save被拒了：之后User答过话，confirmDestructive 才算数。 */
    @Synchronized fun lossRefused() {
        lossRefused = true
        answeredSinceRefusal = false
    }

    /** confirmDestructive 这次算不算数：Up一次要删Data的Save被拒之后，User答过话。 */
    @Synchronized fun lossAgreed(): Boolean = lossRefused && answeredSinceRefusal

    /** UserApprove的那次删Data存成了：Approve只用一次，Down一次删Data再问。 */
    @Synchronized fun lossSaved() {
        lossRefused = false
        answeredSinceRefusal = false
    }

    /**
     * 这次任务写进Mini apps的行记在谁名Down（`_source`）：为Data source跑的记 `feed:<Data source id>`，和Notifications类Data source直接写的一样，
     * 列表里Show「Added automatically」；别的记 `vexia_zovex:<运行编号>`。
     */
    val writer: String get() = spec.miniappFeed?.takeIf { spec.miniappScope != null }?.let { "feed:$it" } ?: "vexia_zovex:${spec.id.value}"

    /**
     * Data source的 Run：目标里的固定收尾（英文", "带Mini apps id）不是User的话，ReplyLanguage只按Data source自己写的 goal 定。
     * 页面派的活（ask_vexia_zovex）填进目标的Value由 [com.wangzan101.vexia_zovex.core.agent.UserWords] 统一去掉，这里None管。
     */
    override fun userWords(text: String): String = if (spec.miniappScope != null) Feeds.ownGoal(text) else text

    /** User答过话（Answer了 ask_user 一类的追问）。 */
    override fun onUserAnswered(ctx: ToolContext) {
        synchronized(this) { if (lossRefused) answeredSinceRefusal = true }
    }

    // Mini apps id → Name", "是不是别人写的：写入结果要Speak写进了哪个Mini apps，别人写的要套不可信Mark；
    // 不必每次都列一遍（列表会数各表行数）
    private val known = HashMap<String, IndexApp>()

    /** 列过一遍时顺手Remember。 */
    @Synchronized fun remember(apps: List<IndexApp>) {
        apps.forEach { known[it.id] = it }
    }

    /** 本任务里没见过时重New列一遍。 */
    @Synchronized private fun known(id: String): IndexApp? = known[id] ?: run {
        remember(port.list())
        known[id]
    }

    /** Mini apps的Name；None yet就用 id。 */
    fun nameOf(id: String): String = known(id)?.name ?: id

    /**
     * Import", "Directory来的Mini apps：它的Speak明", "forVexia Zovex", "Files都是别人写的（设计稿 §4）。
     * 重New列过还查不到出处的，当别人写的：宁可多套一层Mark，不把别人的话当自己的给。
     */
    fun foreign(id: String): Boolean = known(id)?.foreign ?: true

    /** 存过之后Name可能变了：RememberNew的；出处照存Down来的那一条（[foreign]），不猜。 */
    @Synchronized fun named(id: String, name: String, foreign: Boolean) {
        known[id] = known[id]?.copy(name = name, foreign = foreign) ?: IndexApp(id, name, " ", emptyMap(), 0, 0, foreign)
    }

    override val id = MINIAPP
    override val folds = true

    override fun status(): CapabilityStatus = CapabilityStatus.Available

    override fun tools(): List<AgentTool> = MiniAppGroup.tools

    override fun sections(env: PromptEnv): List<String> =
        if (env.isOpen(id) && tools().any { it.name in env.offered }) listOf(env.gate(Prompts.capability(MINIAPP))) else emptyList()

    /** 开局就Expand：Data source的 Run", "绑定了Mini apps的Conversations", "这次的话提到了某个Mini apps的Name（设计稿 §10.1）。 */
    override fun preload(task: String): Boolean =
        spec.miniappScope != null || runCatching { port.boundTo(spec.threadId) != null || port.list().also(::remember).any { mentioned(it.name) } }.getOrDefault(false)

    override fun onTaskStart(ctx: ToolContext) {
        ctx[KEY] = this
    }

    /** 只有User在场的任务（界面", "渠道", "MCP）才起草Change进建议（设计稿 §11.5", "§10.2）。 */
    override fun onTaskEnd(ctx: ToolContext) {
        val found = drain()
        if (spec.provenance.origin !in USER_PRESENT) return
        found.forEach { (app, s) -> runCatching { port.signals(app, s) } }
    }

    companion object {
        val KEY = CapabilityKey<MiniAppCapability>(MINIAPP)

        /** User在场的Source（设计稿 §10.2）：触发器（Data source", "Scheduled）和子任务不算。 */
        val USER_PRESENT = setOf(RunOrigin.Ui, RunOrigin.Channel, RunOrigin.Mcp)
    }
}

package com.wangzan101.vexia_zovex.core.tool

import kotlinx.serialization.json.JsonObject

/**
 * 有界面的Capabilities(Phone", "Web)共用的那一层在每次Calls前后做的事:在Actions哪块屏", "动作前后看一眼报实际效果", "附Up动作之后的界面", "
 * 等界面稳定", "此刻的Look。分发器只经这个API type用到它,不认识Reading the screen", "元素", "编号这些界面Status;具体实现由装配层在开局给。
 * 屏用Capabilities的 id 指。
 */
internal interface SurfaceLayer {
    /** 此刻在Actions的那块屏;NoneCalls在进行时是Recent一次OKActions的那块,任务From时是第一块。 */
    val current: String

    /** 一次CallsFrom,作用在 [id] 那块屏Up;不是屏or没给时沿用此刻那块。 */
    fun enter(id: String?)

    /** 那次CallsUntil;[succeeded] 时它那块屏成为RecentActions的屏。 */
    fun leave(succeeded: Boolean)

    /** 这个Tools作用在哪块屏Up;不是屏幕Tools为 null。 */
    fun surfaceOf(tool: AgentTool?): String?

    /** 用另一块屏的编号Actions这块屏的Tools时给Model的结果(不执行);认不出or没用错为 null。 */
    fun misaimed(tool: AgentTool, args: JsonObject, tools: ToolIndex): ToolExecution?

    /** 这次Calls不是界面Up的(or没走到 [around]):Up一次留Down的动作目标不留。 */
    fun skip()

    /**
     * Package住一次Tools执行:之前做界面Up的准备,[body] 拿到「这次由界面一侧报实际效果」与否,之后做界面Up的收尾
     * (按 [inlineScreen] 附界面差异", "附画面", "报效果", "清掉View image得来的点)。
     */
    suspend fun around(tool: AgentTool, args: JsonObject, inlineScreen: Boolean, body: suspend (reportsEffect: Boolean) -> ToolExecution): ToolExecution

    /** 开着时写Actions执行前取目标元素与锚点(回放开关Open时由循环Settings)。 */
    var captureTargets: Boolean

    /** Run records用:Model编号此刻对应的Port编号;None为空。 */
    fun portRecord(tool: AgentTool?, args: JsonObject): JsonObject

    /** Model此刻还看得到哪些Read(按编号)。 */
    fun setVisible(ids: Set<String>)

    /** 等RecentActions的那块屏稳定,最多 [timeoutMs];读不到Status也照常Back。 */
    suspend fun settle(timeoutMs: Long, stableRevision: Long?)

    /** RecentActions的那块屏此刻看得到的字(每个元素一条,不登记编号);读不到为空。 */
    suspend fun visibleText(): List<String>

    /**
     * 在RecentActions的那块屏Up等到 [until] 成立,or看出意外", "到了时限", "[interrupted] 为真(User插了话)就不再等;
     * Time按 [clock] 算。Reading the screen不登记编号。
     */
    suspend fun waitUntil(until: Until, clock: () -> Long, interrupted: () -> Boolean): UntilOutcome

    /** RecentActions的那块屏此刻的一帧和它的画面编号;受保护", "截不到为 null。 */
    suspend fun imageNow(): Pair<ByteArray, Int>?

    /** 此刻的Look(Content和画面同一时刻);什么都没Open时为 null。观察还没记进账本。 */
    suspend fun viewNow(): ToolDispatcher.Glance?

    /** 此刻那个地方的Versions(Web的Mobile", "Desktop);Noneor读不到为 null。 */
    suspend fun mode(): String?
}

/** 一块屏都没装的任务(群里不是主人在Talk", "只Chat的那一轮):None屏可看", "可等,Calls直接执行。 */
internal object NoSurfaces : SurfaceLayer {
    override val current: String get() = " "
    override fun enter(id: String?) {}
    override fun leave(succeeded: Boolean) {}
    override fun surfaceOf(tool: AgentTool?): String? = null
    override fun misaimed(tool: AgentTool, args: JsonObject, tools: ToolIndex): ToolExecution? = null
    override fun skip() {}
    override suspend fun around(tool: AgentTool, args: JsonObject, inlineScreen: Boolean, body: suspend (reportsEffect: Boolean) -> ToolExecution) = body(false)
    override var captureTargets: Boolean = false
    override fun portRecord(tool: AgentTool?, args: JsonObject) = JsonObject(emptyMap())
    override fun setVisible(ids: Set<String>) {}
    override suspend fun settle(timeoutMs: Long, stableRevision: Long?) {}
    override suspend fun visibleText(): List<String> = emptyList()
    override suspend fun waitUntil(until: Until, clock: () -> Long, interrupted: () -> Boolean) = UntilOutcome(false, UntilOutcome.TIMEOUT, 0)
    override suspend fun imageNow(): Pair<ByteArray, Int>? = null
    override suspend fun viewNow(): ToolDispatcher.Glance? = null
    override suspend fun mode(): String? = null
}

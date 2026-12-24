package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.learn.knowledge.Link
import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeEntry
import com.wangzan101.vexia_zovex.core.screen.observation.CORE_SOURCE
import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.memory.Change
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.safety.gate.GateTarget
import com.wangzan101.vexia_zovex.core.run.SKIPPED_FOR_NEW_MESSAGE
import com.wangzan101.vexia_zovex.core.run.waitOrSteer
import com.wangzan101.vexia_zovex.core.safety.verify.Evidence
import com.wangzan101.vexia_zovex.core.screen.vision.ImageOps
import com.wangzan101.vexia_zovex.core.screen.vision.ModelImage
import com.wangzan101.vexia_zovex.core.screen.vision.VisionService
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.wangzan101.vexia_zovex.core.screen.visual.Shots
import com.wangzan101.vexia_zovex.core.capability.Capability
import com.wangzan101.vexia_zovex.core.capability.Paced
import com.wangzan101.vexia_zovex.core.capability.PromptEnv
import com.wangzan101.vexia_zovex.core.capability.PromptSections
import com.wangzan101.vexia_zovex.core.safety.guard.OffScreenGuard

/**
 * Tool calling的入口:解析参数,按Name在 [ToolRegistry] 里找到Tools执行,再做所有Tools共用的收尾
 * (动作之后附屏幕", "清掉View image得来的点", "动作清单", "Check材料)。具体Tools都在各自的Capabilities里,这里不认识。
 * 由装配层按本任务的Capabilities造出来:[tools] 是AllTools(按发给Model的顺序),[sections] 是系统Notes词各组段落(按拼接顺序)。
 *
 * 有界面的Capabilities(Phone", "Web)的界面Status不在这里:装配层给一个 [SurfaceLayer],分发器每次Calls前后只经它做界面Up的事。
 * 每次Calls前按Tools所属的屏Remember在Actions哪块屏([aim]),用错了屏的编号时不交给Port,直接Speak明该用哪一套Tools。
 */
class ToolDispatcher internal constructor(
    private val capabilities: List<Capability>,
    tools: List<AgentTool>,
    private val sections: List<PromptSections>,
    config: ToolConfig,
    /** 有界面的Capabilities共用的那一层;按本任务的ToolsContext造(界面Status放进Context,Capabilities的Tools从那里取)。 */
    surfaceLayer: (ToolContext) -> SurfaceLayer,
    /** Rename chat前的Tools名怎么认(见 [LegacyNames])。 */
    formerPrefix: Map<String, String> = emptyMap(),
    renamed: Map<String, String> = emptyMap(),
    /** 去掉了", "None替代Tools的旧名 → Now该怎么做(见 [LegacyNames])。 */
    retired: Map<String, String> = emptyMap(),
    /** 整个Use了Name的旧名 → Now的Name(见 [LegacyNames])。 */
    moved: Map<String, List<String>> = emptyMap(),
    /** 外部Choose可Change变Ready性的Capabilities;只这些Tools在Directory和执行前重New检查。 */
    dynamicCapabilities: Set<String> = emptySet(),
) {
    private val evidenceLog = EvidenceLog()
    private val shots = Shots()
    internal val ctx = ToolContext(
        config, evidenceLog, ToolIndex(tools), capabilities.firstNotNullOfOrNull { it.scripts }, shots,
    )
    /** 有界面的Capabilities(Phone", "Web)共用的那一层;界面Up的事都经它。 */
    private val surfaces = surfaceLayer(ctx)

    init {
        capabilities.forEach { it.onTaskStart(ctx) }
    }

    /** 用到才Expand的组:收着的Capabilities各一组,有屏幕的Capabilities共用的通用Tools一组([ToolGroups.SCREENS];None收着的屏时它们一直都在)。 */
    private val folding: List<String> = capabilities.filter { it.folds }.map { it.id }
    private val screenGroups: Set<String> = capabilities.filter { it.folds && it.family != null }.map { it.id }.toSet()

    private fun groupOf(t: AgentTool): String? = when {
        t.capability in folding -> t.capability
        t.withScreens && screenGroups.isNotEmpty() -> ToolGroups.SCREENS
        else -> null
    }

    private val registry = ToolRegistry(ctx, tools, ::groupOf, dynamicCapabilities)

    /** 本任务已Expand的Capabilities组(按Expand的先后)。 */
    private val opened = linkedSetOf<String>()
    /** 本任务真的用过的Capabilities组(调过组里的Tools;单用就够的入口不算):Down一轮开局据此预先Expand。 */
    private val usedGroups = linkedSetOf<String>()

    /** 本任务给了Tools", "却一个入口都没给的组(Read only的任务里跑命令不给):不收,一From就Expand,免得整组看不见。 */
    private val entryless: Set<String> by lazy { folding.filter { registry.members(it).isNotEmpty() && !registry.hasEntry(it) }.toSet() }

    /** 已Expand的Capabilities组(不含 [ToolGroups.SCREENS])。 */
    val expanded: Set<String> get() = entryless + opened

    /** 本任务真的用过的Capabilities组。 */
    val used: Set<String> get() = usedGroups.toSet()

    /** Expand [group](本任务提供了它的Tools才Expand);NewExpand的Back true。 */
    fun expand(group: String): Boolean = group in folding && group !in entryless && registry.members(group).isNotEmpty() && opened.add(group)

    /**
     * 开局预先Expand:Up一轮用过的组([previous]),和Capabilities按这次的话认为一定用得Up的(带着Workspace里的Files时的Sandbox,见 [Capability.preload])。
     * BackExpand了的组。
     */
    fun preload(task: String, previous: Collection<String>): List<String> {
        val words = PageValues.plain(task)
        return capabilities.filter { it.folds && (it.id in previous || it.preload(words)) }.map { it.id }.filter(::expand)
    }

    /** User这句话去掉各Capabilities的Speak明(见 [Capability.userWords]);他这次打的字还要再Remove quote和Attachments行,见 [com.wangzan101.vexia_zovex.core.agent.UserWords.typed]。 */
    fun userWords(text: String): String = capabilities.fold(text) { t, c -> c.userWords(t) }

    private fun openSet(): Set<String> = expanded.let { e -> if (e.any { it in screenGroups }) e + ToolGroups.SCREENS else e }

    /**
     * 此刻发给Model的Tools:一直都在的", "Expand了的组(全文),收着的组只给入口(短Speak明),顺序固定(见 [ToolGroups])。
     * [screenExtra] 是循环自己另给的", "随有屏幕的组一起出现的定义(一次多步)。[all] 时当每组都Expand了。
     */
    fun offeredNow(screenExtra: List<ToolSpec> = emptyList(), all: Boolean = false): List<ToolSpec> =
        registry.layered(if (all) folding.toSet() + ToolGroups.SCREENS else openSet(), if (screenGroups.isEmpty()) emptyMap() else mapOf(ToolGroups.SCREENS to screenExtra)).let {
            if (screenGroups.isEmpty()) it + screenExtra else it
        }

    /** Rename chat前的Tools名 → Now的Name;读旧的个人Skills", "How-tos时用,Calls旧名时NotesNew名。 */
    val legacy = LegacyNames(ctx.tools, formerPrefix, renamed, retired, moved)

    /** Vision model;为空(Settings里NoneCan see images的Model)时不提供视觉类Tools。 */
    val vision: VisionService? get() = ctx.config.vision
    /** Main model自己看得到图。 */
    val seesImages: Boolean get() = ctx.config.visionEnabled
    /** 写ActionsOK后等界面稳定再读一屏,把与Up一屏的差异放进结果的 screen 字段。 */
    val inlineScreen: Boolean get() = ctx.config.inlineScreen
    /** User本次Speak过的话,memory_save / memory_edit 的引文据此校验;AgentLoop 往里加。 */
    val utterances: UserUtterances? get() = ctx.config.utterances
    private val imageOps: ImageOps? get() = ctx.config.imageOps

    /** 给循环拼「Ready渠道」行用(看Skills有NoneWebHow-tos)。 */
    internal val skillCatalog: GuideCatalog? get() = ctx.config.skills
    /** RecentIn use的那个有界面的Capabilities的 id;任务From时是第一个(Phone)。 */
    val surface: String get() = surfaces.current

    /** 运行Status里写的此刻那个地方的Versions(Web的Mobile", "Desktop);Noneor读不到为 null。 */
    suspend fun placeMode(): String? = surfaces.mode()

    /** 本任务提供跑SkillsScript的Tools(参考资料的附注按它写)。 */
    fun scriptsOffered(): Boolean = ctx.scripts?.offered() == true

    /**
     * 系统Notes词里各Capabilities与核心的段落,按发给Model的同一份Tools列表 [specs] 判断有None;收着的Capabilities组只在Expand后才有自己的段落。
     * [all] 时当每组都Expand了(Notes词Versions按All的Look算)。
     */
    fun promptSections(specs: List<ToolSpec>, all: Boolean = false): List<String> {
        val offered = specs.map { it.name }.toSet()
        val screens = capabilities.filter { it.family != null }.count { c -> offered.any { n -> ctx.tools[n]?.capability == c.id } }
        val open = if (all) null else capabilities.filter { !it.folds || it.id in expanded }.map { it.id }.toSet()
        val openScreens = capabilities.filter { it.family != null && (open == null || it.id in open) }
            .count { c -> offered.any { n -> ctx.tools[n]?.capability == c.id } }
        val env = PromptEnv(offered, inlineScreen, screens, open, openScreens)
        return sections.flatMap { it.sections(env) }
    }

    /** 不动屏幕的Tools的守卫(本任务一份);None为 null。 */
    fun offScreenGuard(): OffScreenGuard? = capabilities.firstNotNullOfOrNull { it.guard() }

    fun definitions(): List<ToolSpec> = registry.definitions()

    /** 只有显式标为可并行", "又Don’t useCurrent屏幕和审批流程的读Tools才可同批执行。 */
    internal fun parallelSafe(name: String, args: JsonObject = JsonObject(emptyMap())): Boolean {
        val tool = registry[name] ?: return false
        return tool.concurrency == Concurrency.ParallelSafe && tool.risk == Risk.Read && !tool.composite &&
            (tool.offScreen || tool.readOnly(args)) && tool.approvalRisk(args) == null && surfaces.surfaceOf(tool) == null &&
            !tool.routable && !tool.showsScreenAfter && !tool.reportsEffect
    }

    /** 会Change变屏幕", "页面Status(要过锁屏/Pause关卡):由Tools声明的风险推出。 */
    fun writesScreen(name: String): Boolean = registry.declared(name)?.writesScreen == true

    /** 不动屏幕的Tools(Sandbox一类):不进屏幕守卫,由各自的守卫另管;结果里的图是Files。 */
    fun offScreen(name: String): Boolean = registry.declared(name)?.offScreen == true

    /** Model给这次Calls写的用意(附加的 reason 参数);Tools自己有叫 reason 的字段", "没写or写空时为 null。 */
    fun callReason(name: String, args: JsonObject): String? {
        if (registry.declared(name)?.def?.ownReason == true) return null
        return (args["reason"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }
    }

    /** 按Name查Tools的声明(动作", "能否批量", "界面Up的Speak法……)。 */
    val index: ToolIndex get() = ctx.tools

    /** 能放进 do_steps 的Tools名,按定义里列出的顺序。 */
    fun batchable(): List<String> = registry.batchable()

    /** 这个Tools做的动作;不认识的Name为 null。 */
    fun verb(name: String?): Verb? = ctx.tools.verb(name)

    /** 这个Tools作用在哪块屏Up(屏幕Tools的Capabilities id);不是屏幕Tools为 null。 */
    fun surfaceOf(name: String): String? = surfaces.surfaceOf(registry.declared(name))

    /** 自己不动界面", "里面的动作一个个经执行入口回来(页面Script)。 */
    fun composite(name: String): Boolean = registry.declared(name)?.composite == true

    /** 见 [AgentTool.boundedInside]。 */
    fun boundedInside(name: String): Boolean = registry.declared(name)?.boundedInside == true

    /** 不可逆判定按什么看这个Tools的目标;只有声明为 External 的Tools有。 */
    fun gateTarget(name: String): GateTarget? = registry.declared(name)?.takeIf { it.risk == Risk.External }?.gateTarget

    /** 循环每次裁剪", "压缩历史后告诉分发器Model还看得到哪些Read(按编号);差异的 base 不在其Medium时发全量。 */
    fun setVisibleObservations(readIds: Set<String>) = surfaces.setVisible(readIds)

    /**
     * 一次CallsFrom:Remember它在Actions哪块屏(屏幕Tools是它自己那块,带 surface 参数的通用Tools按参数;其余沿用此刻那块),
     * 直到对应的 [release]。执行入口在判定之Forward一次,分发时再进一次。
     */
    fun aim(name: String, args: JsonObject) {
        surfaces.enter(registry.declared(name)?.aimAt(args))
    }

    /** 那次CallsUntil;OK了它那块屏才算RecentActions的屏(Error的Calls不ChangeDefaultValue)。 */
    fun release(succeeded: Boolean) = surfaces.leave(succeeded)

    /**
     * 用另一块屏的编号Actions这块屏的Tools:不交给Port,结果是 wrong_surface,Speak明编号属于哪块屏", "该用哪个Tools。
     * 认不出编号是哪块屏的(过期太久", "拼错)时为 null,照常交给Tools(按过期处理)。
     */
    fun misaimed(name: String, args: JsonObject): ToolExecution? = registry.declared(name)?.let { surfaces.misaimed(it, args, ctx.tools) }

    /** Read only的Calls(Reading the screen", "报Error一类):Tools声明会Change变屏幕", "页面orSandbox的一律Refuse,那些只能经执行入口做。 */
    suspend fun executeRead(call: Part.ToolCall, step: Int? = null): ToolExecution {
        val tool = registry.declared(call.name)
        if (tool != null && (!tool.readOnly || !tool.readOnly(parseArgs(call.argsJson)))) {
            return fail("not_a_read", Feedback.format("not_a_read", "tool" to call.name), recoverable = false)
        }
        return dispatch(call, step, null)
    }

    /**
     * [pass] 只有执行入口给得出(守卫", "关卡", "不可逆判定", "Records都在那里)。
     * [step]:循环的轮次编号,和折叠摘要的「第 N 步」一致;不给时按已执行的Calls数。
     * [sub]:web_script 里的动作经它回到循环(守卫", "关卡", "Records照常);不给时Script里的动作一律不做。
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun execute(call: Part.ToolCall, pass: ActionPass, step: Int? = null, sub: SubActions? = null): ToolExecution = dispatch(call, step, sub)

    private var executed = 0

    /** 宿主可提供运行级人工控制；核心不依赖界面orDeviceInput实现。 */
    var manualControl: com.wangzan101.vexia_zovex.core.run.ManualControl? = null
    private val manualObserver = com.wangzan101.vexia_zovex.core.run.ManualControl.Observer()

    private suspend fun dispatch(call: Part.ToolCall, step: Int?, sub: SubActions?): ToolExecution {
        return try { withScreenControl(call.name, successful = { it: ToolExecution -> it.content["ok"] != JsonPrimitive(false) }) {
            dispatchAutomatic(call, step, sub)
        } } catch (e: com.wangzan101.vexia_zovex.core.run.ManualControl.Interrupted) {
            fail(com.wangzan101.vexia_zovex.core.run.ManualControl.CHANGED, e.message.orEmpty(), recoverable = true)
        }
    }

    /** 只锁单个屏幕Actions；组合Script的子步各自经过此入口，非屏幕Tools不占用触控权。 */
    internal suspend fun <T> withScreenControl(name: String, successful: (T) -> Boolean, block: suspend () -> T): T {
        val control = manualControl ?: return block()
        if (offScreen(name) || composite(name)) return block()
        val verb = verb(name)
        val observation = verb in setOf(Verb.Observe, Verb.ListElements, Verb.Screenshot, Verb.ReadPage)
        // Background page正文不能证明已看过Current画面；每个分发器分别Records自己的观察代次。
        return control.automatic(observation, refresh = observation && verb != Verb.ReadPage,
            refreshed = successful, observer = manualObserver, block = block)
    }

    private suspend fun dispatchAutomatic(call: Part.ToolCall, step: Int?, sub: SubActions?): ToolExecution {
        surfaces.skip()
        val tool = registry[call.name] ?: return unknown(call.name, parseArgs(call.argsJson))
        return withGroup(tool) { dispatchTool(tool, call, step, sub) }
    }

    private suspend inline fun withGroup(tool: AgentTool, execute: suspend () -> ToolExecution): ToolExecution {
        // 收着的组里的Tools(入口,orModel凭Memory调了没给它看的)照常执行;它那一组就此Expand,结果里Speak一句,Down一次Calls起看得到整组
        val group = groupOf(tool)
        if (group != null && group != ToolGroups.SCREENS && tool.entry != Entry.Alone) usedGroups += group
        val opening = when {
            group == null || tool.entry == Entry.Alone -> null
            group == ToolGroups.SCREENS -> surfaces.current.takeIf { it in screenGroups }
            else -> group
        }?.takeIf(::expand)
        val result = execute()
        val nextGroups = result.followUpTools.mapNotNull { verb ->
            ctx.tools.nameOf(verb)?.let { registry[it] }?.let(::groupOf)
        }.distinct().filter(::expand)
        val openings = listOfNotNull(opening) + nextGroups
        return if (openings.isEmpty()) result else result.with(content = JsonObject(result.content + (MORE_TOOLS to JsonPrimitive(openings.joinToString("\n") { opened ->
            Feedback.format("group_opened", "group" to opened,
                "examples" to registry.members(opened).filter { registry[it]?.entry == null }.take(4).joinToString())
        }))))
    }

    private suspend fun dispatchTool(tool: AgentTool, call: Part.ToolCall, step: Int?, sub: SubActions?): ToolExecution {
        return validated(tool, call) { args ->
            aim(call.name, args.o)
            var ok = false
            try {
                run(tool, args, call, step, sub).also { ok = it.content["ok"] == JsonPrimitive(true) }
            } finally {
                release(ok)
            }
        }
    }

    private suspend inline fun validated(tool: AgentTool, call: Part.ToolCall, execute: suspend (Args) -> ToolExecution): ToolExecution {
        val args = try {
            val el = if (call.argsJson.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(call.argsJson)
            Args(tool.def(ctx), el as? JsonObject ?: throw ArgError("arguments", "must be a JSON object"))
        } catch (e: ArgError) {
            return invalid(e)
        } catch (e: kotlinx.serialization.SerializationException) {
            return invalid(ArgError("arguments", "not valid JSON"))
        }
        shots.idAsSnapshot(args.o)?.let { return it }
        misaimed(call.name, args.o)?.let { return it }
        return execute(args)
    }

    /** 只并发执行Read本身。Tools组和证据账本由Calls方By model顺序逐一收尾。 */
    internal inner class ParallelRead internal constructor(private val call: Part.ToolCall) {
        private val local = ctx.forRead(call.id)
        private var args: Args? = null
        private var tool: AgentTool? = null

        suspend fun execute(): ToolExecution = try {
            withScreenControl(call.name, successful = { it: ToolExecution -> it.content["ok"] != JsonPrimitive(false) }) {
                val current = registry[call.name] ?: return@withScreenControl unknown(call.name, parseArgs(call.argsJson))
                tool = current
                validated(current, call) { a ->
                    args = a
                    invokeTool(current, a, local)
                }
            }
        } catch (e: com.wangzan101.vexia_zovex.core.run.ManualControl.Interrupted) {
            fail(com.wangzan101.vexia_zovex.core.run.ManualControl.CHANGED, e.message.orEmpty(), recoverable = true)
        }

        suspend fun finish(result: ToolExecution): ToolExecution {
            val current = tool ?: return result
            return withGroup(current) {
                val a = args ?: return@withGroup result
                executed++
                local.memorySearchCandidates()?.let(ctx::noteMemorySearch)
                finishTool(current, a, result, local.pacedWaitMs, local.idleScrolls, local.mcpConnector)
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    internal fun prepareRead(call: Part.ToolCall, pass: ActionPass, step: Int): ParallelRead {
        require(parallelSafe(call.name, parseArgs(call.argsJson)))
        surfaces.skip()
        ctx.currentStep = step
        evidenceLog.step = step
        return ParallelRead(call)
    }

    private suspend fun run(tool: AgentTool, args: Args, call: Part.ToolCall, step: Int?, sub: SubActions?): ToolExecution {
        executed++
        ctx.currentStep = step ?: executed
        evidenceLog.step = ctx.currentStep
        ctx.callId = call.id
        ctx.sub = sub
        // 页面Script里的动作也经这里:各自记自己的停留,外层的照样含着里面的
        val outerWait = ctx.pacedWaitMs
        val outerIdle = ctx.idleScrolls
        ctx.pacedWaitMs = 0
        ctx.idleScrolls = 0
        var mcpConnector: String? = null
        // 界面Up的准备(路线要的目标", "Change变界面的动作前先看一眼)与收尾都在界面一侧
        val result = surfaces.around(tool, args.o, inlineScreen) { reportsEffect ->
            // 嵌套Calls(页面Script里的动作):里层走过的Connection器归里层这次Calls,外层Restore自己那份
            val outerMcpConnector = ctx.mcpConnector
            ctx.mcpConnector = null
            ctx.reportsEffect = reportsEffect
            try {
                invokeTool(tool, args, ctx)
            } finally {
                ctx.reportsEffect = false
                mcpConnector = ctx.mcpConnector
                ctx.mcpConnector = outerMcpConnector
            }
        }
        val waited = ctx.pacedWaitMs
        ctx.pacedWaitMs = outerWait + waited
        val idled = ctx.idleScrolls
        ctx.idleScrolls = outerIdle + idled
        return finishTool(tool, args, result, waited, idled, mcpConnector)
    }

    private suspend fun invokeTool(tool: AgentTool, args: Args, ctx: ToolContext): ToolExecution = try {
        if (!tool.yieldsToSteer) tool.execute(args, ctx)
        else waitOrSteer { tool.execute(args, ctx) } ?: failCode(SKIPPED_FOR_NEW_MESSAGE)
    } catch (e: com.wangzan101.vexia_zovex.core.device.access.AppAccessDenied) {
        throw e
    } catch (e: ArgError) {
        invalid(e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        fail("operation_failed", Feedback.format("operation_failed", "tool" to tool.name, "error" to (e.message ?: e::class.simpleName)))
    }

    private fun finishTool(tool: AgentTool, args: Args, result: ToolExecution, waited: Long, idled: Int, mcpConnector: String?): ToolExecution {
        val ok = result.content["ok"] == JsonPrimitive(true)
        if (tool.logged) evidenceLog.logAction(stepLabel(), tool.name, tool.logTarget(args.o, result, ctx), tool.logTyped(args.o, result), result, tool.wideTarget)
        // 读到的(结果里Capabilities给的,和Tools按结果另给的)记进账本,结果里Use成账本里那几条
        val seen = remember(result.observations + tool.observations(args.o, result, evidenceLog), tool.capability)
        // 打进Input框的字(Port明确Speak不是Password框):之后Reading the screen里的Input框回显不给Answer作证
        if (tool.verb == Verb.TypeText && ok && result.content["secret"] == JsonPrimitive(false)) args.o.argStr("text")?.let(evidenceLog::noteTyped)
        // 停留里轻轻滚过页面:只记进Run records,不给Model;走过的 MCP Connection器也一样只进Records
        val record = if (idled == 0 && mcpConnector == null) result.record else JsonObject(buildMap {
            putAll(result.record)
            if (idled > 0) put("idleScrolls", JsonPrimitive(idled))
            mcpConnector?.let { put("mcpConnector", JsonPrimitive(it)) }
        })
        return result.with(observations = seen, place = placeAfter(tool.verb, result.content), waitMs = waited, record = record)
    }

    /** 记进账本;没写出处的按 [capability](核心的Tools为 core)。Back账本里Remember的那几条,每条也交给 [observer]。 */
    private fun remember(observations: List<Observation>, capability: String?): List<Observation> =
        observations.mapNotNull { o -> evidenceLog.observe(if (o.source != null) o else o.copy(source = capability ?: CORE_SOURCE))?.also { observer?.invoke(it) } }

    /** 每条记进证据账本的观察(Run records据此原样Remember,评测能照样重建账本);由循环Settings。 */
    var observer: ((Observation) -> Unit)? = null

    /** MCP CallsFrom/Until的Notifications(循环把任务Status标成正在Calls哪个Connection器)。 */
    fun observeMcpCalls(onStarted: (String) -> (() -> Unit)) {
        ctx.onMcpCallStarted = onStarted
    }

    /** 不认识的Tools;是Rename chat前的Name时Speak清Now叫什么(不替ModelUse成New名执行)。 */
    private fun unknown(name: String, args: JsonObject) = ToolExecution(buildJsonObject {
        put("ok", false); put("error", "unknown_tool"); put("tool", name)
        val now = legacy.replacements(name, args).filter { registry[it] != null }
        val instead = legacy.retiredAs(name)
        put("message", if (instead != null) Feedback.format("unknown_tool_retired", "name" to name, "instead" to instead)
            else if (now.isNotEmpty()) Feedback.format("unknown_tool_renamed", "name" to name, "tools" to now.joinToString(" or "))
            else Feedback.format("unknown_tool", "name" to name, "tools" to (registry.listedNames().joinToString())))
        put("recoverable", true)
    })

    /** 证据账本此刻的Location(见 [EvidenceLedger.lastId]);动作之前Remember,之后用 [readSince] 看动作之后有None重New读过。 */
    fun ledgerMark(): Int = evidenceLog.ledger.lastId

    fun readSince(mark: Int): Boolean = evidenceLog.ledger.readSince(mark)

    /** 按Name找本任务登记的Tools;不认识为 null。 */
    internal fun declared(name: String): AgentTool? = registry.declared(name)

    /** Tools声明的风险;不认识的Name为 null。 */
    fun declaredRisk(name: String): Risk? = registry.declared(name)?.risk
    /** Tools按这次的参数声明的审批风险(不在屏Up的Tools才有);没声明为 null。 */
    fun approvalRisk(name: String, args: JsonObject = JsonObject(emptyMap())): com.wangzan101.vexia_zovex.core.action.Risk? =
        registry.declared(name)?.approvalRisk(args)

    /** ask_user 拿到的UserAnswer;Check器按User给的事实对照。 */
    /** User发来的一屏(屏Up的字)也是依据:Answer里Speak的屏UpContent从这里来。 */
    fun noteUserScreen(screen: com.wangzan101.vexia_zovex.core.screen.user.UserScreen) {
        if (screen.blocked || screen.lines.isEmpty()) return
        evidenceLog.observe(Observation(ObsKind.Read, screen.lines.joinToString("\n") { it.text }, source = CORE_SOURCE,
            place = screen.packageName?.let(com.wangzan101.vexia_zovex.core.screen.observation.Place::app),
            trust = com.wangzan101.vexia_zovex.core.screen.observation.Trust.Untrusted))
    }

    /** 任务Until:各Capabilities放掉任务期间起的东西。 */
    fun taskEnded() = capabilities.forEach { it.onTaskEnd(ctx) }

    fun noteUserAnswer(prompt: String, answer: String) {
        evidenceLog.observe(Observation(ObsKind.UserSaid, "问User「${prompt.take(200)}」,User答:$answer", source = CORE_SOURCE))
        capabilities.forEach { it.onUserAnswered(ctx) }
    }

    /**
     * 给Check器的证据:RecentIn use的那个Capabilities再看一眼([Capability.freshLook],不影响Model手里的东西),加Up本次任务的证据账本和动作清单。
     * [withImage] 时连同一帧画面;防截屏页面不截。[fresh] 为 false 时不再看(只要账本做字面核对时)。
     */
    suspend fun evidence(withImage: Boolean = false, fresh: Boolean = true): Evidence {
        val e = evidenceLog
        // 看不到此刻的Look也照样交出之前读到的,由Check器判断
        val look = if (fresh) capabilities.firstOrNull { it.id == surface }?.freshLook(ctx, withImage) else null
        return Evidence(look?.observations.orEmpty(), look?.image, e.ledger.copy(), e.actionLog.toList(), look?.protected == true, ctx.appOpened,
            e.takeovers.toList(), userFacts = e.userFacts.toList())
    }

    /** 开着时写Actions执行前取目标元素与锚点(回放开关Open时由循环Settings)。 */
    var captureTargets: Boolean
        get() = surfaces.captureTargets
        set(v) { surfaces.captureTargets = v }

    /** Run records用:Model编号此刻对应的Port编号(界面一侧给的;None为空)。 */
    fun portRecord(tool: String, args: JsonObject): JsonObject = surfaces.portRecord(registry.declared(tool), args)

    /** 等此刻In use的那个地方稳定Down来,最多 [timeoutMs];读不到Status也照常Back。 */
    suspend fun settle(timeoutMs: Long, stableRevision: Long? = null) = surfaces.settle(timeoutMs, stableRevision)

    /** 此刻In use的那个地方看得到的字(每个元素一条,不登记编号", "不ChangeModel手里的东西);读不到为空。 */
    suspend fun visibleText(): List<String> = surfaces.visibleText()

    /** 在此刻In use的那个地方等到 [until] 成立(or看出意外", "到时限", "[interrupted]);见 [SurfaceLayer.waitUntil]。 */
    suspend fun waitUntil(until: Until, clock: () -> Long, interrupted: () -> Boolean): UntilOutcome = surfaces.waitUntil(until, clock, interrupted)

    /** 此刻这块屏Up要做一次对外动作(Send", "Submit)了:交给这块屏的Capabilities([Capability.onOutwardStart]),做完一定接着 [outwardEnd]。 */
    fun outwardStart(site: String) {
        capabilities.firstOrNull { it.id == surface }?.onOutwardStart(ctx, site)
    }

    /** 对外动作做完([done]:做成了)。 */
    fun outwardEnd(site: String, done: Boolean) {
        capabilities.firstOrNull { it.id == surface }?.onOutwardEnd(ctx, site, done)
    }

    /** 此刻这块屏Up要做一个Change动屏幕的动作了:按这块屏的Capabilities的节奏先停一会儿([Capability.beforeWrite])。 */
    internal suspend fun beforeWrite(tool: String, outward: Boolean): Paced {
        suspend fun prepare() = capabilities.firstOrNull { it.id == surface }?.beforeWrite(ctx, verb(tool), outward) ?: Paced.NONE
        return manualControl?.automatic(observer = manualObserver) { prepare() } ?: prepare()
    }

    /** 那个动作Done:交给这块屏的Capabilities([Capability.afterWrite])。 */
    internal fun afterWrite(tool: String, result: JsonObject) {
        capabilities.firstOrNull { it.id == surface }?.afterWrite(ctx, verb(tool), result)
    }

    /** 接管的结局交回后才知道,由循环补记进动作清单(Check器据此知道接管有None真的发生)。 */
    fun noteTakeover(reason: String, back: HandBack) {
        val effect = when (back.outcome) {
            HandBackOutcome.complete -> if (back.userFinished) "UserSpeak已自己办完(未核实)" else "User已交回(未核实)"
            HandBackOutcome.skipped -> "接管被Skipped"
            HandBackOutcome.timeout -> "接管超时,None人处理"
            HandBackOutcome.aborted -> "任务被Cancel"
        }
        evidenceLog.noteTakeover("${stepLabel()} ${ctx.tools.nameOf(Verb.HandToUser)}($reason) $effect")
        if (back.outcome == HandBackOutcome.complete) capabilities.forEach { it.onUserAnswered(ctx) }
    }

    /** Current运行None法交给User接管(None人Value守", "子任务or通道送达Error):不MarkUser接手过,但留给Check器以免误信那一步已办成。 */
    fun noteTakeoverUnavailable(reason: String) {
        val tool = ctx.tools.nameOf(Verb.HandToUser) ?: "hand_to_user"
        evidenceLog.noteTakeover("${stepLabel()} $tool($reason) None法接管,None人处理", handedOver = false)
    }

    /** 动作清单里的「第 N 步」和循环的轮次一致(批里的几步同属一轮);回放None轮次。 */
    private fun stepLabel() = if (ctx.currentStep > 0) "第${ctx.currentStep}步" else "回放"

    /** 发给Main model的一张图,按 [ModelImage] 统一编码;[screenshotId] 是屏幕画面的回看编号。 */
    fun modelImage(img: ByteArray, screenshotId: Int?): Part = ModelImage.part(img, imageOps, screenshotId)

    /**
     * Main modelCan see images时此刻In use的那个地方的一帧画面和它的编号(可回看);受保护页面", "Pay页不给,还什么都没Open", "拿不到时为 null。
     * 回放Hand back时用它。
     */
    suspend fun imageNow(): Pair<ByteArray, Int>? = surfaces.imageNow()

    /** 此刻的Look:给Model的Content([content],和Read一样登记编号)连同同一时刻的画面([image],None为 null)。 */
    class Glance(val content: JsonObject, val image: ByteArray?, val imageId: Int, val observations: List<Observation> = emptyList())

    /** Main modelCan see images时动作之后再看一眼:Content和画面是同一时刻的;什么都没Open时为 null。读到的记进账本。 */
    suspend fun lookNow(): Glance? = surfaces.viewNow()?.let { v -> Glance(v.content, v.image, v.imageId, remember(v.observations, surface)) }

    /** Open link的Tools此刻会不会放行这组参数(只看链接规则与参考资料,不执行)。 */
    fun linkAllowed(action: String?, uri: String?, pkg: String?): Boolean =
        LinkPolicy.check(action, uri, pkg) == null && (action != null || ctx.linkListed(uri, pkg))

    /** 循环把带链接的参考资料交给Model时登记这些链接。 */
    fun allowLinks(links: List<Link>) {
        links.forEach { ctx.allowedLinks += it.uri to it.packageName }
    }

    /** 同Up,一整份参考资料:逐字列出的链接,加Up这个 App 自家站点Up的Web链接(由它的PackageOpen)。 */
    fun allowLinks(e: KnowledgeEntry) {
        allowLinks(e.links)
        e.packages.forEach { p -> e.webDomains.forEach { d -> ctx.linkSites += p to d } }
    }

    /** 本次任务里 memory_save / memory_edit 写Down的(结果卡片Show变更并可Undo)。 */
    val savedChanges: List<Change> get() = ctx.savedChanges

    private companion object {
        /** Expand了一组时结果里Speak明的那个字段。 */
        const val MORE_TOOLS = "moreTools"
    }

    /** Test用:回看Records里有None留着图。 */
    internal fun keepsRecallImages(): Boolean = shots.recalls.any { it.png != null }
}

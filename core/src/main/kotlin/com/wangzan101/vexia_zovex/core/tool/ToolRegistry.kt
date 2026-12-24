package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.prompt.Prompts

/**
 * 本任务的Tools:[all] 是各Capabilities与核心可能提供的AllTools(按发给Model的顺序),本任务能Calls的按Configuring筛过。
 * 每次Calls按Name找到Tools再执行,分发器不认识具体Tools。[groupOf] 给出Tools所属的组(见 [ToolGroups];一直都在为 null)。
 */
internal class ToolRegistry(
    private val ctx: ToolContext,
    private val all: List<AgentTool>,
    private val groupOf: (AgentTool) -> String? = { null },
    private val dynamicCapabilities: Set<String> = emptySet(),
) {
    private val declared: Map<String, AgentTool> = all.associateBy { it.name }
    private fun dynamic(tool: AgentTool) = tool.capability in dynamicCapabilities
    private val tools: Map<String, AgentTool> = all.filter { !dynamic(it) && it.available(ctx) }.associateBy { it.name }

    init {
        check(declared.size == all.size) { "duplicate tool names" }
    }

    operator fun get(name: String): AgentTool? = declared[name]?.let { tool ->
        if (dynamic(tool)) tool.takeIf { it.available(ctx) } else tools[name]
    }

    /** 按Name查Tools的声明(风险", "判定目标……),本任务没提供的也查得到;不认识的为 null。 */
    fun declared(name: String): AgentTool? = declared[name]

    private data class RegisteredSlot(val tool: AgentTool, val slot: ToolGroups.Slot)

    /**
     * 普通Tools第一次取Directory时冻结定义;动态Capabilities也冻结不可变的定义文本,但每次按CurrentPort过滤。
     * 入口的短Speak明在 prompts/entries/<Tools名>.md,参数和全文一样。
     */
    private val frozen: List<RegisteredSlot> by lazy {
        all.filter { dynamic(it) || tools.containsKey(it.name) }
            .filter { dynamic(it) || it.offered(ctx) }
            .map { t ->
                val d = t.def(ctx)
                RegisteredSlot(t, ToolGroups.Slot(
                    d.spec(),
                    t.entry?.let { ToolDef(d.name, Prompts.entry(d.name), d.props, d.required).spec() },
                    groupOf(t),
                ))
            }
    }

    private fun currentSlots(): List<ToolGroups.Slot> = frozen.filter { registered ->
        !dynamic(registered.tool) || registered.tool.available(ctx) && registered.tool.offered(ctx)
    }.map { it.slot }

    /** 本任务此刻提供的AllTools(每组都Expand", "全文)。 */
    fun definitions(): List<ToolSpec> = currentSlots().map { it.full }

    /** 此刻发给Model的Tools:只Expand [expanded] 里的组(见 [ToolGroups.layout])。 */
    fun layered(expanded: Set<String>, extra: Map<String, List<ToolSpec>>): List<ToolSpec> =
        ToolGroups.layout(currentSlots(), expanded, extra)

    /** 组 [group] 里此刻有发给Model的入口Tools。 */
    fun hasEntry(group: String): Boolean = currentSlots().any { it.group == group && it.entry != null }

    /** 组 [group] 里此刻发给Model的Tools名(按登记的顺序)。 */
    fun members(group: String): List<String> = currentSlots().filter { it.group == group }.map { it.full.name }

    /** 能放进 do_steps 的Tools名(本任务没提供的也列),按登记的顺序。 */
    fun batchable(): List<String> = declared.values.filter { it.batchable }.map { it.name }

    /** 「UnknownTools」的Speak明里列出的Name:此刻Ready的那些(不动屏幕的一组看Runtime就绪,不列)。 */
    fun listedNames(): List<String> = all.filter { tool ->
        !tool.offScreen && if (dynamic(tool)) tool.available(ctx) else tools.containsKey(tool.name)
    }.map { it.name }
}

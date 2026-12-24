package com.wangzan101.vexia_zovex.core.capability

import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenFamily
import com.wangzan101.vexia_zovex.core.screen.uistate.Surface
import com.wangzan101.vexia_zovex.core.safety.guard.OffScreenGuard
import com.wangzan101.vexia_zovex.core.learn.knowledge.BundledScripts
import com.wangzan101.vexia_zovex.core.screen.observation.Look
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import kotlinx.serialization.json.JsonObject

/** Capabilities此刻能不能用。 */
sealed interface CapabilityStatus {
    data object Available : CapabilityStatus
    /** 能用,但还缺点什么(Runtime在准备", "一部分功能None)。 */
    data class Degraded(val reason: String) : CapabilityStatus
    data class Unavailable(val reason: String) : CapabilityStatus
}

/**
 * 拼系统Notes词时各组段落看得到的:本任务发给Model的Tools名与开关;
 * [screens] 是本任务发给Model的Tools里有几种屏幕(Phone", "Web……,收着的只给了入口也算)。
 */
class PromptEnv(
    val offered: Set<String>, val inlineScreen: Boolean, val screens: Int = 1,
    /** Expand了的Capabilities(不收的也在内);null 是当全都Expand了。收着的Capabilities不给自己的段落。 */
    val open: Set<String>? = null,
    /** [screens] 里已Expand的那几块屏。 */
    val openScreens: Int = screens,
) {
    /** Capabilities [id] 已Expand(or不收)。 */
    fun isOpen(id: String): Boolean = open == null || id in open

    /**
     * 段落里只在某些Tools提供时才成立的一行,Line start写 `<!-- needs: Tools名, … -->`:那些Tools都在本任务的Tools列表里才留Down(去掉Mark),
     * 否则整行不要。NoneMark的行原样留着。
     */
    fun gate(text: String): String = text.lines().mapNotNull { line ->
        val m = NEEDS.find(line) ?: return@mapNotNull line
        val tools = m.groupValues[2].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (tools.all { it in offered }) m.groupValues[1] + m.groupValues[3] else null
    }.joinToString("\n")

    private companion object {
        val NEEDS = Regex("^(\\s*)<!-- needs: ([a-z0-9_, ]+) -->\\s?(.*)$")
    }
}

/** 系统Notes词里的一组段落;Capabilities各给一组,核心自己也有。 */
internal fun interface PromptSections {
    fun sections(env: PromptEnv): List<String>
}

/**
 * 一种Capabilities(Phone", "Web", "Sandbox……):自己的Tools", "系统Notes词里的段落", "屏幕与守卫。
 * 核心只经这个API type认识Capabilities;一个任务一份实例,Port在构造时给。
 */
internal interface Capability : PromptSections {
    val id: String

    fun status(): CapabilityStatus

    /** 这一组Tools用到才Expand(见 [com.wangzan101.vexia_zovex.core.tool.ToolGroups]):开局只有入口Tools;不收的一直全在。 */
    val folds: Boolean get() = false

    /** PortReady性会随外部Choose变化时,Directory与执行每次都重New检查;普通Capabilities仍冻结开局Directory。 */
    val dynamicAvailability: Boolean get() = false

    /** 按这次的话([task])开局就Expand这一组(一定用得Up时);Default不Expand。 */
    fun preload(task: String): Boolean = false

    /** User的一句话([text])去掉和本Capabilities有关的Speak明(Browser页的页面Speak明这类)后,User自己打的字;None这类Speak明的原样Back。 */
    fun userWords(text: String): String = text

    /** 本Capabilities可能提供的AllTools;本任务能不能用由各Tools自己看Context。 */
    fun tools(): List<AgentTool>

    /** 有屏幕的Capabilities给出它的一套屏幕Tools的Look(没接Port时也给)。 */
    val family: ScreenFamily? get() = null

    /** 接Up了Port的屏幕;None为 null。本Capabilities那一套屏幕Tools只作用在它Up面。 */
    val surface: Surface? get() = null

    /** 能跑SkillsScript时给出。 */
    val scripts: BundledScripts? get() = null

    /** 本任务From:把Tools要用的Port与Status放进ToolsContext。 */
    fun onTaskStart(ctx: ToolContext) {}

    /** 本任务Until(办完", "Error", "Cancel都算):放掉任务期间起的东西(Background命令等)。 */
    fun onTaskEnd(ctx: ToolContext) {}

    /** 任务里User答过话(Answer了追问", "交回了接管)。 */
    fun onUserAnswered(ctx: ToolContext) {}

    /**
     * 在本Capabilities的屏Up要做一次对外动作(Send", "Submit,见 [com.wangzan101.vexia_zovex.core.action.OutwardPacing])了;[site] 是它所在的网站or App。
     * 做完后一定接着 [onOutwardEnd]([done]:做成了)。
     */
    fun onOutwardStart(ctx: ToolContext, site: String) {}

    fun onOutwardEnd(ctx: ToolContext, site: String, done: Boolean) {}

    /**
     * 本Capabilities的屏Up要做一个Change动屏幕的动作([verb])了:按本Capabilities的节奏先停一会儿(见 [com.wangzan101.vexia_zovex.core.action.ActionExecutor],
     * 单步", "一批里的每一步都经这里)。[outward]:这一步是对外动作(Send", "Submit)。Default不停。
     */
    suspend fun beforeWrite(ctx: ToolContext, verb: Verb?, outward: Boolean): Paced = Paced.NONE

    /** 那个动作Done([result] 是它的结果);[beforeWrite] Stop没做的不调。 */
    fun afterWrite(ctx: ToolContext, verb: Verb?, result: JsonObject) {}

    /** 不动屏幕的Tools的守卫,每个任务一份;None为 null。 */
    fun guard(): OffScreenGuard? = null

    /**
     * Check前再看一眼这个Capabilities此刻的Look(不ChangeModel手里的任何东西);[withImage] 时连同一帧画面。None可看的为 null。
     */
    suspend fun freshLook(ctx: ToolContext, withImage: Boolean): Look? = null
}

/**
 * Change动屏幕的动作之前按Capabilities的节奏停的结果:停了 [waitMs](算进这次Calls的Wait),停留里轻轻滚了 [idleScrolls] Down(只进Run records);
 * [stop] 不为 null 时这个动作不做,它就是这次Calls的结果(到了屏数Up限", "停留MediumUser插了话)。
 */
internal class Paced(val waitMs: Long = 0, val idleScrolls: Int = 0, val stop: ToolExecution? = null) {
    companion object {
        val NONE = Paced()
    }
}

/** Capabilities放进ToolsContext的东西的键;核心不认识里面是什么。 */
class CapabilityKey<T : Any>(val name: String)

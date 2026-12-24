package com.wangzan101.vexia_zovex.core.learn.replay

import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.wangzan101.vexia_zovex.core.tool.LegacyNames
import com.wangzan101.vexia_zovex.core.tool.ToolIndex
import com.wangzan101.vexia_zovex.core.tool.Verb

/**
 * 路线里认元素的办法:编号只在一次Reading the screen内有效,Use成角色", "Name", "资源 ID", "Location(0–999)和同类Medium的序号。
 * [name] 为空表示不按Name认;形如 `{1}` 表示Name取自本次原话的槽。
 * [uniqueAtRecord]:Records时按这些特征在那一屏里只找到它一个。
 */
@Serializable
data class Selector(
    val role: String,
    val name: String,
    val resourceId: String?,
    val bounds: List<Int>,
    val ordinal: Int,
    val uniqueAtRecord: Boolean = false,
)

/** 一屏的锚点:前台Package名 + 最多 [RouteAnchors.MAX] 段稳定Text。 */
@Serializable
data class Anchors(val packageName: String?, val texts: List<String>)

/** [argsJson] 已去掉编号,Type text里的槽写成 `{1}`。 */
@Serializable
data class RouteStep(val tool: String, val argsJson: String, val target: Selector?, val before: Anchors, val after: Anchors)

/** 一条办成过的How-tos。[template] 是把原话里的槽ValueUse成 `{n}` 之后的句子。 */
@Serializable
data class Route(
    val id: String,
    val template: String,
    val slots: Int,
    val packages: List<String>,
    val appVersions: Map<String, String>,
    val steps: List<RouteStep>,
    val successes: Int = 0,
    val consecutiveMisses: Int = 0,
    val missStep: Int? = null,
    /** 同一步连续因为环境原因没能执行or判断([ReplayOutcome.Diverged.blocked])的次数和那一步;太多也停用(长期卡住的路线不再每次白跑)。 */
    val consecutiveBlocked: Int = 0,
    val blockedStep: Int? = null,
    val disabled: Boolean = false,
    val lastUsedMs: Long,
    /** 给人看的Name:Import时取Share里的Title(另存副本时带编号);自己学会的None,界面Show模板原字。不进指纹。 */
    val title: String? = null,
)

/** 路线的LargeSmallUp限:Steps和落盘字节数。 */
const val MAX_ROUTE_STEPS = 60
const val MAX_ROUTE_BYTES = 64 * 1024

/**
 * Rename chat前Remember的路线:步骤里的旧Tools名Use成Now能记进路线的那个Tools(几块屏都有的动词,取能回放的那一套)。
 * Now的Name不动;认不出的留着,回放时按「不是可回放的动作」Stop。
 */
fun Route.withCurrentToolNames(legacy: LegacyNames, tools: ToolIndex): Route {
    if (steps.all { tools[it.tool] != null }) return this
    return copy(steps = steps.map { st ->
        if (tools[st.tool] != null) st else legacy.resolve(st.tool) { tools[it]?.routable == true }?.let { st.copy(tool = it) } ?: st
    })
}

object RouteCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(r: Route): String = json.encodeToString(Route.serializer(), r)
    fun decode(s: String): Route = json.decodeFromString(Route.serializer(), s)
}

/** 从Reading the screen里取Choose器和锚点。 */
object RouteAnchors {
    const val MAX = 3
    private const val MAX_LEN = 12
    /** 数字", "Time", "金额一类每次都可能变,不当锚点。 */
    private val VOLATILE = Regex("[0-9０-９¥￥$€£%]")
    private val LIST_ROLES = setOf("list", "grid", "recycler", "scroll")

    fun stable(text: String): Boolean {
        val t = text.trim()
        return t.length in 1..MAX_LEN && !VOLATILE.containsMatchIn(t)
    }

    private fun container(e: UiElement) = e.scrollable || e.role.lowercase() in LIST_ROLES

    private fun inside(e: UiElement, c: UiElement) = e !== c && e.bounds.size == 4 && c.bounds.size == 4 &&
        e.bounds[0] >= c.bounds[0] && e.bounds[1] >= c.bounds[1] && e.bounds[2] <= c.bounds[2] && e.bounds[3] <= c.bounds[3]

    /**
     * 可当锚点的Text,按屏Up顺序去重,有资源 ID 的排前面。列表", "可Scroll区里的条目是Content(联系人", "Messages", "商品),
     * Input框里的字是User写的,都不算——只取页面的固定框架(Title栏", "标签", "按钮)。
     */
    fun texts(s: ScreenSnapshot): List<String> {
        val boxes = s.elements.filter(::container)
        return s.elements
            .filter { e -> !e.editable && !container(e) && boxes.none { inside(e, it) } && stable(e.name) }
            .sortedBy { it.resourceId == null }
            .map { it.name.trim() }.distinct()
    }

    fun before(s: ScreenSnapshot?, target: UiElement?): Anchors {
        if (s == null) return Anchors(null, emptyList())
        val self = target?.name?.trim()
        return Anchors(s.packageName, texts(s).filter { it != self }.take(MAX))
    }

    /** 动作后New出现的Text(动作前那一屏None的)。 */
    fun after(before: ScreenSnapshot?, after: ScreenSnapshot): Anchors {
        val old = before?.let(::texts)?.toSet().orEmpty()
        return Anchors(after.packageName, texts(after).filter { it !in old }.take(MAX))
    }

    /**
     * Choose器里的Name:Input框只留Notes语(None就空),那是界面不是User写的字;
     * 其余元素的Name要像锚点一样稳定(短", "None数字),否则不存Name,只靠角色", "资源 ID 和序号认。
     */
    fun storedName(e: UiElement): String = when {
        e.editable -> if (e.hint && stable(e.name)) e.name.trim() else " "
        stable(e.name) -> e.name.trim()
        else -> " "
    }

    fun selector(s: ScreenSnapshot, e: UiElement): Selector {
        val name = storedName(e)
        // 按存Down来的特征认:Name没存就只比角色和资源 ID
        fun same(x: UiElement) = x.role == e.role && x.resourceId == e.resourceId && (name.isEmpty() || x.name.trim() == e.name.trim())
        val ordinal = s.elements.takeWhile { it !== e }.count(::same)
        return Selector(e.role, name, e.resourceId, e.bounds, ordinal, uniqueAtRecord = s.elements.count(::same) == 1)
    }

    /** Package含该点(0–999)的最Small元素;同样Small时先取能点的。 */
    fun elementAt(s: ScreenSnapshot, x: Int, y: Int): UiElement? = s.elements
        .filter { it.bounds.size == 4 && x in it.bounds[0]..it.bounds[2] && y in it.bounds[1]..it.bounds[3] }
        .minWithOrNull(compareBy<UiElement> { (it.bounds[2] - it.bounds[0]).toLong() * (it.bounds[3] - it.bounds[1]) }.thenBy { !it.clickable })
}

/** Worked的写Actions:ok 且界面变了,orInput回读一致;启动 App", "Open linkOK即算(Port已等到目标在前台)。 */
fun effectiveWrite(verb: Verb?, result: JsonObject): Boolean {
    if (result["ok"] != JsonPrimitive(true)) return false
    return result["changed"] == JsonPrimitive(true) || result["verification"] == JsonPrimitive("match") ||
        (verb in OPENS && result["changed"] != JsonPrimitive(false))
}

/** Open app", "Open link:OK就是到了目标那里。 */
internal val OPENS = setOf(Verb.LaunchApp, Verb.OpenLink)

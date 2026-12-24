package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.TokenEstimate
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.screen.observation.ObsForm
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.wangzan101.vexia_zovex.core.tool.ToolIndex
import com.wangzan101.vexia_zovex.core.tool.Verb

/**
 * 压缩时裁掉过时的Content:旧的界面早已不是现状,旧的Large结果可以按Location重读,留着只会撑LargeContext。
 * 只在 [ContextCompressor] 压缩的那一次Calls(平常发过的Messages原样再发);只Back副本,Calls方Save的完整历史不变;
 * Calls与结果的 id Pairing", "OtherMessages都原样保留。
 *
 * 按一条裁剪线([Cut]):线之后的往返原样,线之前的按结果里读到的观察是什么样的东西([ObsForm],见 [BY_FORM])缩短:
 * 界面Status(读界面", "动作带回的界面", "回看的元素Text)一律Use成 [OMITTED];页面Content", "命令Output", "Files", "Reply只在结果很Large
 * (超过 [BIG_RESULT_TOKENS] 个 token)时把长字段Use成 [OMITTED_READ];UserSpeak的(Memory)和参考资料不裁。None观察的结果按动作认。
 * 缩短后的结果留着结局(ok", "错误与原因)。线之前Recent的一次全量界面不裁:之后的动作", "差异要靠它才看得懂。
 * 线之前的图Use成占位(界面画面是可回看的 [olderImage],读到的ImagesFiles是 [OMITTED_IMAGE]);User的话连同Photo不裁。
 *
 * Providers有明确的ImagesUp限时([limitImages]),超出才从最早的助手ImagesFromUse占位。
 */
object HistoryPruner {
    const val OMITTED = "(screen read earlier, omitted; read it again if needed)"
    const val OMITTED_IMAGE = "(old image omitted)"

    /** Earlier的界面画面的占位。 */
    fun olderImage(imageId: Int) = "(earlier screen image omitted; to see it again use view_past_screens with ids [$imageId])"
    const val OMITTED_READ = "(content read earlier, omitted; read it again with nextOffset, path and so on if needed)"
    /**
     * 超过这么多 token 的Tools结果算「Large结果」。Tools结果多是英文和 JSON(约 4 个字符一个 token),
     * 取原来 4000 字符那条线对应的 token 数,英文结果的裁法不变;Chinese结果按真实占用算,比原来Earlier算Large。
     */
    const val BIG_RESULT_TOKENS = 1_000

    /** 线之前各种观察怎么缩短。 */
    private enum class Shrink { Interface, IfBig, Never }

    /** 按观察的形态定缩短方式:界面Status一律缩短,页面", "命令Output", "Files", "Reply", "事实只在Large时缩短,UserSpeak的不缩。 */
    private val BY_FORM = mapOf(
        ObsForm.Interface to Shrink.Interface,
        ObsForm.Page to Shrink.IfBig, ObsForm.Command to Shrink.IfBig, ObsForm.File to Shrink.IfBig,
        ObsForm.Reply to Shrink.IfBig, ObsForm.Fact to Shrink.IfBig, ObsForm.Image to Shrink.IfBig,
        ObsForm.UserSaid to Shrink.Never,
    )

    /** Model照着做的参考资料:不按LargeSmall裁。 */
    private val REFERENCE_VERBS = setOf(Verb.KnowledgeSearch, Verb.KnowledgeRead, Verb.SkillSearch, Verb.SkillRead, Verb.MemorySearch)
    /** 没带观察的结果:读界面的动作照样按界面Status缩短。 */
    private val INTERFACE_VERBS = setOf(Verb.Observe, Verb.ListElements, Verb.Diagnose)
    private const val LONG_TEXT = 300
    /** 全量的界面Read(回看结果里的元素Text同样会过时;回看本身不算一次Read)。 */
    private val FULL_VERBS = setOf(Verb.Observe, Verb.ListElements)
    private const val SCREEN = "screen"
    /** 缩短时一定留着的结局字段。 */
    private val OUTCOME = setOf("ok", "error", "message", "recoverable", "exitCode")

    /** 裁剪线:Recent [window] 次Tools往返原样,之前的缩短。 */
    data class Cut(val window: Int) {
        init { require(window >= 1) { "need window >= 1" } }

        /** 共 [rounds] 次往返时线之前有几次。 */
        fun before(rounds: Int): Int = (rounds - window).coerceAtLeast(0)
    }

    /** 压缩后仍超:只留Recent一次往返原样。 */
    val LAST = Cut(1)

    /** [tools]:按Calls的Tools名查它做的动作。 */
    fun prune(input: List<Message>, tools: ToolIndex, cut: Cut): List<Message> {
        val starts = input.indices.filter { i -> input[i].role == Role.Assistant && input[i].parts.any { it is Part.ToolCall } }
        val k = cut.before(starts.size)
        if (k == 0) return input
        val line = starts[k]
        val names = callVerbs(input, tools)
        val screens = screenResults(input)
        // 线之前Recent的全量界面
        val anchor = (0 until line).lastOrNull { i ->
            input[i].parts.any { it is Part.ToolResult && (names[it.callId] in FULL_VERBS || screens[it.callId] == true) }
        }
        // User的话(连同Photo)不裁
        return input.mapIndexed { i, m -> if (i >= line || i == anchor || m.author == Author.User) m else shrinkMessage(m, names, screens) }
    }

    /**
     * 压到最重仍放不Down时的兜底:从最New的From,把超过 [BIG_RESULT_TOKENS] 个 token 的Tools结果(不论哪种)的长字段Use成 [OMITTED_READ],
     * 结局字段留着,直到 [fits]。User的话不动。
     */
    fun shrinkOversized(messages: List<Message>, fits: (List<Message>) -> Boolean): List<Message> {
        val out = messages.toMutableList()
        for (i in out.indices.reversed()) {
            if (fits(out)) break
            val m = out[i]
            if (m.author == Author.User || m.parts.none { it is Part.ToolResult && TokenEstimate.of(it.content) > BIG_RESULT_TOKENS }) continue
            out[i] = m.copy(parts = m.parts.map { p ->
                if (p is Part.ToolResult && TokenEstimate.of(p.content) > BIG_RESULT_TOKENS) p.copy(content = shrinkRead(p.content)) else p
            })
        }
        return out
    }

    /** [maxImages]:Providers确知的一次请求ImagesUp限;超出时从最早的助手画面FromUse占位,User原话与Attachments保持原样。 */
    fun limitImages(messages: List<Message>, maxImages: Int): List<Message> {
        require(maxImages >= 0)
        var excess = messages.sumOf { m -> m.parts.count { it is Part.Image } } - maxImages
        if (excess <= 0) return messages
        return messages.map { m ->
            if (m.author == Author.User || excess <= 0) m else {
                val parts = m.parts.map { p ->
                    if (p is Part.Image && excess > 0) {
                        excess--
                        Part.Text(p.screenshotId?.let(::olderImage) ?: OMITTED_IMAGE)
                    } else p
                }
                if (parts == m.parts) m else m.copy(parts = parts)
            }
        }
    }

    private fun shrinkMessage(m: Message, names: Map<String, Verb?>, screens: Map<String, Boolean>): Message {
        val parts = m.parts.map { p ->
            when (p) {
                is Part.Image -> Part.Text(p.screenshotId?.let(::olderImage) ?: OMITTED_IMAGE)
                is Part.ToolResult -> shrinkResult(p, names[p.callId], screens)
                else -> p
            }
        }
        return if (parts == m.parts) m else m.copy(parts = parts)
    }

    private fun shrinkResult(p: Part.ToolResult, verb: Verb?, screens: Map<String, Boolean>): Part.ToolResult {
        val ways = p.reads.mapNotNull { BY_FORM[it.form] }.toSet()
        val content = when {
            Shrink.Never in ways || verb in REFERENCE_VERBS -> p.content
            p.callId in screens -> shrinkScreen(p.content)
            Shrink.Interface in ways || verb in INTERFACE_VERBS -> shrinkInterface(p.content)
            verb == Verb.ViewPastScreens -> shrinkRecall(p.content)
            TokenEstimate.of(p.content) > BIG_RESULT_TOKENS -> shrinkRead(p.content)
            else -> p.content
        }
        return if (content == p.content) p else p.copy(content = content)
    }

    /** 长字段(长字符串", "Large数组/对象)Use成 [OMITTED_READ],结局字段留着;不是 JSON 的整段Use掉。 */
    private fun shrinkRead(content: String): String {
        val obj = parse(content) ?: return OMITTED_READ
        return JsonObject(obj.mapValues { (k, v) ->
            val long = if (v is JsonPrimitive) v.isString && v.content.length > LONG_TEXT else v.toString().length > LONG_TEXT
            if (long && k !in OUTCOME) JsonPrimitive(OMITTED_READ) else v
        }).toString()
    }

    private fun callVerbs(messages: List<Message>, tools: ToolIndex): Map<String, Verb?> {
        val verbs = HashMap<String, Verb?>()
        messages.forEach { m -> m.parts.filterIsInstance<Part.ToolCall>().forEach { verbs[it.id] = tools.verb(it.name) } }
        return verbs
    }

    /** 带 screen 对象的Tools结果:callId → screen 是不是全量。 */
    private fun screenResults(messages: List<Message>): Map<String, Boolean> {
        val out = HashMap<String, Boolean>()
        messages.forEach { m ->
            m.parts.filterIsInstance<Part.ToolResult>().filter { "\"$SCREEN\":{" in it.content }.forEach { r ->
                (parse(r.content)?.get(SCREEN) as? JsonObject)?.let { out[r.callId] = it["full"] == JsonPrimitive(true) }
            }
        }
        return out
    }

    private fun shrinkRecall(content: String): String {
        val obj = parse(content) ?: return content
        val shots = obj["screenshots"] as? JsonArray ?: return content
        val small = JsonArray(shots.map { e ->
            val o = e as? JsonObject
            if (o == null || "elementsText" !in o) e else JsonObject(o + ("elementsText" to JsonPrimitive(OMITTED)))
        })
        return JsonObject(obj + ("screenshots" to small)).toString()
    }

    private fun shrinkScreen(content: String): String {
        val obj = parse(content) ?: return content
        return JsonObject(obj + (SCREEN to JsonPrimitive(OMITTED))).toString()
    }

    private fun parse(content: String): JsonObject? = try {
        Json.parseToJsonElement(content) as? JsonObject
    } catch (e: SerializationException) {
        null
    }

    /** 界面Status:元素表", "窗口树和长字段Use成 [OMITTED],结局字段留着。 */
    private fun shrinkInterface(content: String): String {
        val obj = parse(content) ?: return content
        val small = obj.mapValues { (k, v) ->
            val long = if (v is JsonPrimitive) v.isString && v.content.length > LONG_TEXT else v.toString().length > LONG_TEXT
            if (k == "elements" || k == ScreenElementTable.KEY || k == "tree" || (long && k !in OUTCOME)) JsonPrimitive(OMITTED) else v
        }
        return JsonObject(small).toString()
    }
}

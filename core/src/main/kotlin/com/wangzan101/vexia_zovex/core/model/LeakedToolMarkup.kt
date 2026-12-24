package com.wangzan101.vexia_zovex.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 有的Model会把本该走 `tool_calls` 通道的Tool callingMark直接吐进正文:
 * DeepSeek V3.2 / V4 的 DSML(`<｜DSML｜invoke name="…">…`),以及 Qwen 一类的 `<tool_call>{…}</tool_call>`。
 * 原样交给界面Up就是一堆 `<｜｜DSML｜｜ calls>` 乱码,而且会被当成正文记进历史。
 *
 * 这里做两件事,顺序是先还原", "再剥离:
 * 1. 能还原成Tool calling的就还原(参数按 `string` 标志转成字符串or JSON Value),交给Tools引擎照常执行;
 * 2. 还原不出来的 DSML 只把Mark剥掉,留DownMark之外的正文;还原不出来的 `<tool_call>` 块原样留着,
 *    由 AgentLoop 的漏Calls检查(LeakedToolCall)退回一次,不当成Answer交出。
 *
 * 只在正文里真的出现Mark时才动,WorksAnswer一个字符都不Change(见 [repair] 的 changed 判断)。
 * Answer里成对写出", "里面是合法Calls JSON 的 `<tool_call>` 块会被当成Calls,这是有意的取舍:
 * 把乱码Show给User的代价更Large;调了不存在的Tools时,Tools引擎照常回报错误。
 */
object LeakedToolMarkup {
    data class Invocation(val name: String, val argsJson: String)

    /** [text] 是剥掉Mark后剩Down的正文;[calls] 是从Mark里还原出来的Tool calling(可能为空)。 */
    data class Scan(val text: String, val calls: List<Invocation>)

    /** 竖线有两种写法:全角 `｜` 和半角 `|`,泄漏时还会写成一到两根。 */
    private const val B = "[｜|]"

    private fun bars(prefix: String) = prefix + B + "{1,2}\\s*DSML\\s*" + B + "{1,2}"

    private val INVOKE = Regex(
        bars("<") + "\\s*invoke\\s+name\\s*=\\s*\"([^\"]*)\"\\s*>(.*?)</" + B + "{1,2}\\s*DSML\\s*" + B + "{1,2}\\s*invoke\\s*>",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val PARAM = Regex(
        bars("<") + "\\s*parameter\\s+name\\s*=\\s*\"([^\"]*)\"(?:\\s+string\\s*=\\s*\"(true|false)\")?\\s*>(.*?)</" +
            B + "{1,2}\\s*DSML\\s*" + B + "{1,2}\\s*parameter\\s*>",
        RegexOption.DOT_MATCHES_ALL,
    )

    /** 剩Down的成对/落单Mark(外层 `calls`", "`function_calls` 之类)一律去掉。 */
    private val TAG = Regex("</?" + B + "{1,2}\\s*DSML\\s*" + B + "{1,2}[^>]*>")

    /** Qwen 一类:`<tool_call>{"name":…,"arguments":…}</tool_call>`。 */
    private val TOOL_CALL_BLOCK = Regex(
        "<tool_call>\\s*(.*?)\\s*</tool_call>",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val PIPE_TOOL_CALL_BLOCK = Regex(
        "<" + B + "{1,2}tool_call" + B + "{1,2}\\s*>(.*?)</" + B + "{1,2}tool_call" + B + "{1,2}\\s*>",
        RegexOption.DOT_MATCHES_ALL,
    )

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 流式里常见:Mark刚开了个头(`<｜`", "`<｜｜DSML`", "`<｜｜DSML｜｜ invoke name="pho`)。
     * 只认竖线开头", "接着是 DSML 前几个字母的半个Mark,不匹配WorksText(`a<b 这段讲 DSML` 不算)。
     */
    private val PARTIAL_TAIL = Regex("^/?" + B + "{1,2}\\s*(?:D(?:S(?:M(?:L.*)?)?)?)?$", RegexOption.DOT_MATCHES_ALL)

    /** 流式Preview用:每来一帧就把已经收到的那部分Mark剥掉,别让User看着乱码闪过去。 */
    fun stripMarkup(text: String): String = scan(text).text

    /** 扫一段正文:剥Mark", "还原Calls。NoneMark时原样Back,Calls为空。 */
    fun scan(text: String): Scan {
        if (text.isEmpty()) return Scan(text, emptyList())
        var rest = text
        val calls = mutableListOf<Invocation>()

        // 1. DSML:先按 invoke 整块抽出来,参数按 parameter 抽
        if (rest.contains("DSML", ignoreCase = true)) {
            for (m in INVOKE.findAll(rest)) {
                val name = m.groupValues[1].trim()
                if (name.isEmpty()) continue
                calls += Invocation(name, paramsJson(m.groupValues[2]))
            }
            if (calls.isNotEmpty()) rest = rest.replace(INVOKE, " ")
            rest = TAG.replace(rest, " ")
        }

        // 2. <tool_call>{…}</tool_call>(里面是 JSON,可能是一个对象or一组)
        rest = extractJsonBlocks(rest, TOOL_CALL_BLOCK, calls)
        rest = extractJsonBlocks(rest, PIPE_TOOL_CALL_BLOCK, calls)

        // 流式Preview:末尾还没收全的半个Mark(<｜｜DSML｜", "<｜…)也别Show出来
        val lt = rest.lastIndexOf('<')
        if (lt >= 0) {
            val tail = rest.substring(lt + 1)
            if (!tail.contains('>') && PARTIAL_TAIL.matches(tail)) {
                rest = rest.substring(0, lt)
            }
        }
        if (calls.isEmpty() && rest == text) return Scan(text, emptyList())
        // Mark剥掉后留Down的空行收拾干净;正文内部的Use行不动
        rest = rest.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()
        return Scan(rest, calls)
    }

    /** 把一个Reply里的正文清洗掉;还原出调Time taken补Up [Part.ToolCall],Until时标成 ToolUse。 */
    fun repair(reply: ModelReply): ModelReply {
        if (reply.parts.none { it is Part.Text || it is Part.Thinking }) return reply
        val out = mutableListOf<Part>()
        val calls = mutableListOf<Part.ToolCall>()
        var changed = false
        for (p in reply.parts) {
            if (p is Part.Thinking) {
                // 思考Content里漏出来的Mark只剥掉", "不当成Calls:Calls只能从正文里认
                val cleaned = stripMarkup(p.text)
                if (cleaned != p.text) changed = true
                if (cleaned.isNotEmpty()) out += Part.Thinking(cleaned)
                continue
            }
            if (p !is Part.Text) {
                out += p
                continue
            }
            val scan = scan(p.text)
            if (scan.text != p.text || scan.calls.isNotEmpty()) changed = true
            if (scan.text.isNotEmpty()) out += Part.Text(scan.text)
            scan.calls.forEach { c -> calls += Part.ToolCall(callId(c, calls.size), c.name, c.argsJson) }
        }
        if (!changed) return reply
        out += calls
        return ModelReply(out, if (calls.isEmpty()) reply.stopReason else StopReason.ToolUse, reply.usage)
    }

    /** 参数块 → Tools参数 JSON。`string="false"` 的按 JSON Value收,其余按字符串。 */
    private fun paramsJson(block: String): String {
        if (PARAM.find(block) == null) return "{}"
        return buildJsonObject {
            for (m in PARAM.findAll(block)) {
                val name = m.groupValues[1].trim()
                if (name.isEmpty()) continue
                val raw = m.groupValues[3]
                val isString = m.groupValues[2] != "false"
                put(name, if (isString) JsonPrimitive(raw) else jsonValue(raw))
            }
        }.toString()
    }

    private fun jsonValue(raw: String) = try {
        json.parseToJsonElement(raw)
    } catch (e: Exception) {
        JsonPrimitive(raw)
    }

    /** Name+参数做稳定的Calls编号(同一条Messages里再按序号区分),不引随机数,便于单测。 */
    private fun callId(c: Invocation, index: Int): String =
        "leaked_" + Integer.toHexString((c.name + "\u0000" + c.argsJson).hashCode()) + "_" + index

    private fun extractJsonBlocks(text: String, block: Regex, calls: MutableList<Invocation>): String {
        // 只剥能还原出Calls的块;还原不了的原样留着,交给 AgentLoop 的漏Calls检查(LeakedToolCall)退回重来,
        // 免得剥掉之后只剩前面一句「我查一Down」,被当成最终Answer交出去
        return block.replace(text) { m ->
            val found = invocationsOf(m.groupValues[1])
            if (found.isEmpty()) m.value else " ".also { calls += found }
        }
    }

    private fun invocationsOf(body: String): List<Invocation> {
        val element = try {
            json.parseToJsonElement(body)
        } catch (e: Exception) {
            return emptyList()
        }
        val items = when (element) {
            is JsonArray -> element.toList()
            is JsonObject -> listOf(element)
            else -> return emptyList()
        }
        return items.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val args = obj["arguments"] ?: obj["parameters"]
            Invocation(name, when (args) {
                null -> "{}"
                is JsonPrimitive -> (args as JsonPrimitive).contentOrNull ?: "{}"
                else -> args.toString()
            })
        }
    }
}

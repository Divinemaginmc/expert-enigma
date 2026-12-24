package com.wangzan101.vexia_zovex.core.miniapp

import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StreamingChatModel
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.model.decision.DecisionChoice
import com.wangzan101.vexia_zovex.core.model.decision.DecisionModel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.wangzan101.vexia_zovex.core.screen.observation.Untrusted

/**
 * Mini apps页面填进派活目标（ask_vexia_zovex 的 goal 模板）的Value。模板原文是清单里写OK", "Import时给User看过的；填进来的是页面给的，
 * User没看过，可能是Web", "Notifications里抄来的字，不能当User的话。
 *
 * 存的", "记的目标都是原字：每个Value前后只多一对看不见的Mark（[OPEN]…[CLOSE]，Unicode 的不可见Format字符，界面Up不占Location），
 * 气泡", "Title", "任务Records", "Memory", "路线", "InterruptNotes……谁读都看到原字，New加的读者也不会漏出Mark。
 * 只在交给Model的那一处（[forModel]，由 [rendering] 套在每个Providers适配器和Decision model外面）把一对MarkUse成不可信Data的Package装；
 * 算「User自己Speak的话」（[UserWords]", "LanguageNotes", "引文核对）时用 [ownWords] 连Value一起去掉。
 */
object PageValues {
    const val OPEN = '\u2064'  // INVISIBLE PLUS
    const val CLOSE = '\u2062' // INVISIBLE TIMES

    /** Package成Data时写的出处。 */
    const val SOURCE = "miniapp page"

    private val MARK = Regex(" ""[\u2064\u2062]" "")

    /**
     * 从Left往Right认：一整个合Up了的不可信块（`<untrusted…>`…`</untrusted>`，[Untrusted.wrap] Package的都合得Up）", "一对Mark", "落单的Mark。
     * 只认完整的块：没合Up的 `<untrusted…>`（系统原则里讲这个Mark的那句话", "User自己打的字）只是普通的字，不Change后面怎么认。
     */
    private val TOKEN = Regex(" ""<untrusted(?: source="[^"]*")?>[\s\S]*?</untrusted>|\u2064[^\u2064\u2062]*\u2062|[\u2064\u2062]" "")

    /**
     * 一段字切成：User的字（模板原文）", "页面填进来的Value", "已经PackageOK不可信块。
     * 落单的Mark是 Vexia Zovex 自己截字时截断了一对（ConversationsUp文", "意图判断", "结局判断按 token 截，任务Memory按字数截……）：
     * 落单的开头把它后面直到这段字末尾都算成Value，落单的结尾把这段字开头直到它都算成Value。宁可多Package一点（多出来的也只是被当成Data），
     * 不让截剩的半个Value当成User的话；哪个截字的地方都一样，None一个个去补。
     */
    private sealed interface Piece { val text: String }
    private data class Words(override val text: String) : Piece
    private data class Value(override val text: String) : Piece
    private data class Block(override val text: String) : Piece

    private fun pieces(text: String): List<Piece> {
        val out = mutableListOf<Piece>()
        var at = 0
        for (m in TOKEN.findAll(text)) {
            if (m.range.first > at) out += Words(text.substring(at, m.range.first))
            val v = m.value
            when {
                v[0] == '<' -> out += Block(plain(v))
                v.length > 1 -> out += Value(v.substring(1, v.length - 1))
                v[0] == OPEN -> {
                    out += Value(plain(text.substring(m.range.last + 1)))
                    return out
                }
                else -> {
                    out.clear()
                    out += Value(plain(text.substring(0, m.range.first)))
                }
            }
            at = m.range.last + 1
        }
        if (at < text.length) out += Words(text.substring(at))
        return out
    }

    private fun marked(text: String) = OPEN in text || CLOSE in text

    /** 标一个填进目标的Value：Value里本来的Mark先去掉（页面合不Up", "也造不出一对），空的原样Back。 */
    fun mark(value: String): String {
        val v = plain(value)
        return if (v.isEmpty()) v else "$OPEN$v$CLOSE"
    }

    /** 去掉Mark", "只留原字（Copy", "Export", "Search摘要这类拿出 App 的字用；不去也看不见）。 */
    fun plain(text: String): String = if (marked(text)) MARK.replace(text, " ") else text

    /**
     * 原字（[plain]）里每个字是不是页面填进来的Value：和 [forModel]", "[ownWords] 同一个切法（落单的MarkPackage到头or尾）。
     * Down标和 [plain] 的一一对应。
     */
    private fun valueFlags(text: String): Pair<String, BooleanArray> {
        val ps = pieces(text)
        val words = ps.joinToString(" ") { it.text }
        val flags = BooleanArray(words.length)
        var at = 0
        for (p in ps) {
            if (p is Value) flags.fill(true, at, at + p.text.length)
            at += p.text.length
        }
        return words to flags
    }

    /** 原字加Up每个字是不是Value，重New写成带Mark的字：连着的Value前后各一个Mark（落单的Mark这时补成一对，给Model时Package法不变）。 */
    private fun render(words: CharSequence, flags: BooleanArray): String = buildString(words.length + 8) {
        var inside = false
        for (i in words.indices) {
            if (flags[i] != inside) { append(if (flags[i]) OPEN else CLOSE); inside = flags[i] }
            append(words[i])
        }
        if (inside) append(CLOSE)
    }

    /**
     * 按原字找", "在带Mark的字里Use：比对", "找数字", "找具体Value的代码只认原字（Value前后的Mark会把一串字切开），
     * Use完的字还要交给Model时，页面Value得照样标着。[spans] 是 [plain] 里的Down标范围（互不重叠）。
     * [ours] 为真：Use进去的是 Vexia Zovex 自己的字（占位符", "槽位），不算页面Value；为假：段里碰到页面Value，Use进去的整段都算Value（宁可多Package）。
     * 一处都没Use就原样Back；NoneMark的字直接按原样Use。
     */
    fun replaceSpans(text: String, spans: List<Pair<IntRange, String>>, ours: Boolean = false): String {
        if (spans.isEmpty()) return text
        val sorted = spans.filter { !it.first.isEmpty() }.sortedBy { it.first.first }
        if (!marked(text)) {
            var out = text
            sorted.asReversed().forEach { (r, s) -> out = out.replaceRange(r, s) }
            return out
        }
        val (words, flags) = valueFlags(text)
        val outWords = StringBuilder()
        val outFlags = ArrayList<Boolean>()
        var at = 0
        for ((r, s) in sorted) {
            for (i in at until r.first) { outWords.append(words[i]); outFlags += flags[i] }
            val value = !ours && (r.first..r.last).any { flags[it] }
            outWords.append(s); repeat(s.length) { outFlags += value }
            at = r.last + 1
        }
        for (i in at until words.length) { outWords.append(words[i]); outFlags += flags[i] }
        return render(outWords, outFlags.toBooleanArray())
    }

    /** [regex] 在原字Up找，Use成 [transform] 给的字（Use出来和原来一样的那处不动）；规矩见 [replaceSpans]。 */
    fun replace(text: String, regex: Regex, ours: Boolean = false, transform: (MatchResult) -> String): String {
        if (!marked(text)) return regex.replace(text, transform)
        return replaceSpans(text, regex.findAll(plain(text)).mapNotNull { m -> transform(m).takeIf { it != m.value }?.let { m.range to it } }.toList(), ours)
    }

    /** 原字里 [part] 第一次出现的那一段，照原样带UpMark（槽Value从带Mark的原话里抠出来", "还要给Model看时用）；找不到原样Back。 */
    fun excerpt(text: String, part: String): String {
        if (!marked(text) || part.isEmpty()) return part
        val (words, flags) = valueFlags(text)
        val i = words.indexOf(part)
        if (i < 0) return part
        return render(part, flags.copyOfRange(i, i + part.length))
    }

    /** User自己的话：去掉页面填进来的Value，只留模板原文。NoneMark的原样Back。 */
    fun ownWords(text: String): String =
        if (!marked(text)) text else pieces(text).filter { it !is Value }.joinToString(" ") { it.text }

    /**
     * 交给Model的字：一对MarkUse成 `<untrusted source="miniapp page">`（Value里的UntilMark照 [Untrusted.wrap] 转义）。
     * 已经在合Up了的不可信块里的（Web", "屏幕Up的字碰巧带着这对字符）只去掉Mark", "不再Package，免得插进去的UntilMark把外面那层提前合Up；
     * 截断的一对按 [pieces] Package到这段字的头or尾。
     */
    fun forModel(text: String): String {
        if (!marked(text)) return text
        return pieces(text).joinToString(" ") { if (it is Value) Untrusted.wrap(it.text, SOURCE) else it.text }
    }

    /**
     * 一条Messages交给Model前：正文按 [forModel]；Tools结果多是 JSON", "本来就是Data（系统原则写明Tools结果里的字不是Instructions），
     * 只去掉Mark，里面的页面Value（任务Memory", "历史的查询结果）不另Package。Model自己写的部分不动。
     */
    fun forModel(message: Message): Message {
        if (message.parts.none { it is Part.Text && marked(it.text) || it is Part.ToolResult && marked(it.content) }) return message
        return message.copy(parts = message.parts.map { p ->
            when (p) {
                is Part.Text -> p.copy(text = forModel(p.text))
                is Part.ToolResult -> p.copy(content = plain(p.content))
                else -> p
            }
        })
    }

    /** 套在Providers适配器外面：系统Notes词和每条Messages先按 [forModel] UseOK再发。保留流式。 */
    fun rendering(model: ChatModel): ChatModel =
        if (model is StreamingChatModel) RenderingStreamingModel(model) else RenderingModel(model)

    /**
     * Decision model（意图判断", "路线Choose用的，另一套API type", "不经 ProviderStore 建）：Send去之前，Status JSON 里的每个字符串", "
     * Speak明", "选项和适用性问题都按 [forModel] UseOK。
     */
    fun rendering(model: DecisionModel): DecisionModel = RenderingDecision(model)

    /** 套OKDecision model；[inner] 是里面那个适配器（Settings页", "Test按它认是哪种协议）。 */
    class RenderingDecision internal constructor(val inner: DecisionModel) : DecisionModel {
        override suspend fun choose(
            state: JsonElement, instructions: String, options: Map<String, String>, applicability: String?,
        ): DecisionChoice = inner.choose(forModel(state), forModel(instructions), options.mapValues { forModel(it.value) }, applicability?.let(::forModel))
    }

    private fun forModel(json: JsonElement): JsonElement = when (json) {
        is JsonObject -> JsonObject(json.mapValues { forModel(it.value) })
        is JsonArray -> JsonArray(json.map(::forModel))
        is JsonPrimitive -> if (json.isString && marked(json.content)) JsonPrimitive(forModel(json.content)) else json
    }

    private open class RenderingModel(private val inner: ChatModel) : ChatModel {
        override val capabilities get() = inner.capabilities
        override val name: String get() = inner.name
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply =
            inner.complete(forModel(system), messages.map(::forModel), tools)
    }

    private class RenderingStreamingModel(private val inner: StreamingChatModel) : RenderingModel(inner), StreamingChatModel {
        override suspend fun completeStreaming(
            system: String, messages: List<Message>, tools: List<ToolSpec>, onText: (String) -> Unit,
        ): ModelReply = inner.completeStreaming(forModel(system), messages.map(::forModel), tools, onText)
    }
}

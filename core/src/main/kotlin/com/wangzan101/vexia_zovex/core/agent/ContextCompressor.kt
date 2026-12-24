package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.model.TokenEstimate
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import com.wangzan101.vexia_zovex.core.tool.ToolIndex
import com.wangzan101.vexia_zovex.core.tool.Verb

/** [estimate]:[messages] 的 token 粗估(未校准),Send后和真实用量比对用。[rewritten]:这次是否Change写了请求前缀。 */
data class Compressed(
    val messages: List<Message>,
    val foldedSteps: Int,
    val estimate: Int = TokenEstimate.of(messages),
    val rewritten: Boolean = false,
)

/**
 * 请求按缓存分区:区 0 系统Notes词与Tools(任务内不变)→ 区 1 开局Context(只写一次)→ 区 2 历史(只追加)→ 区 3 尾部
 * (这一步的结果", "画面", "运行时Status)。Providers按前缀缓存,所以发过的Messages平常一律原样再发。
 *
 * 只在整份请求的LargeSmall([UsageMeter]:Recent一次真实用量 + 之后的估算)越过触发点([ContextLimits.trigger])时压缩一次:
 * 先把Recent [keepRecent] 次Tools往返之前的旧结果", "旧图缩短
 * ([HistoryPruner.prune]),还超就把这些往返折成一条Confirm性的「之前的步骤」摘要(不调Model);任务原话", "插话", "参考资料", "
 * 交回与追问的往返不折。压缩要压到 [ContextLimits.target] 以Down(压不到就用能压到的最Small一级),
 * 之后的请求 = 这次压缩的结果 + 其后追加的Messages,只追加,直到再次越过触发点(压完至少再长一个 [ContextLimits.margin])。
 * 往返整段Delete,Calls与结果的Pairing始终完整。
 * 只Back副本,Calls方的完整历史不变。一个任务一个实例;Status按ContextLargeSmall分开记。
 *
 * 摘要里每折一步写一行「动作 → 结局」,Down面跟着这一步ModelSpeak的话和读到的要点(Tools结果里的Text摘录),
 * 要点合起来不超过按ContextLargeSmall定的总预算([noteBudget]),逐页收集", "比价这类长任务折叠后仍看得到读过的Content。
 * [diffScreens]:动作结果带差异屏幕(inlineScreen)。
 */
class ContextCompressor(
    /** 按Calls的Tools名查它做的动作。 */
    private val tools: ToolIndex,
    private val keepRecent: Int = 12,
    private val diffScreens: Boolean = false,
    private val triggerOverride: Int? = null,
    /** 按轮数触发:活着的Tools往返超过 [keepRecent] + [foldEvery] 时把最早的折进摘要(null=不按轮数,只按LargeSmall,即现状)。 */
    private val foldEvery: Int? = null,
    /** Model资料写明的ReplyUp限([Capabilities.maxOutputTokens]);Context给Output的预留按它算,见 [ContextLimits.of]。 */
    private val maxOutput: Int? = null,
) {
    /** 「真实 / 粗估」比Value:每次用量回来就平滑Update([TokenEstimate.calibrated]);只决定什么时候压缩", "压到哪一级,不Change发过的Content。 */
    private var observed: Double? = null
    /**
     * 估算乘的比Value。真实用量只用来提High这个保守Down限,不把后面的增量往Down估:
     * 普通Notes词的用量偏Low,不代表随后追加的标点密集 JSON 也有同样的字符/token 比。
     */
    internal val scale: Double get() = observed?.coerceAtLeast(UNCALIBRATED_SCALE) ?: UNCALIBRATED_SCALE

    /** Up一次压缩:它覆盖的完整历史开头 [covered],压成的 [base](粗估 [estimate]);[aggressive]:By model报超长那一档压的。 */
    private class View(val covered: List<Message>, val base: List<Message>, val folded: Int, val aggressive: Boolean) {
        val estimate = TokenEstimate.of(base)
    }
    private val views = HashMap<Int, View>()

    /** 一次请求Send后:[estimated] 是这次请求的粗估(含固定开销),[actual] 是Providers报的Input token。 */
    fun calibrate(estimated: Int, actual: Int) {
        observed = TokenEstimate.calibrated(observed, estimated, actual)
    }

    /** New任务:压缩StatusClear(校准比Value留着,同一个Model)。 */
    fun forget() = views.clear()

    private fun tokens(ms: List<Message>) = TokenEstimate.of(ms) * scale

    /** Up一次压缩之后实际会Send的Messages(None压缩过就是完整历史);Calls方据此算CurrentContextLargeSmall。 */
    fun current(history: List<Message>, contextTokens: Int): List<Message> =
        sent(valid(views[contextTokens], history), history)

    /**
     * [currentTokens]:整份请求的LargeSmall(含固定开销,见 [UsageMeter]);null 时按 [current] 加 [fixedOverhead] 全量估算。越过触发点才压缩。
     * [aggressive]:Model已报Context超长,不看估算,按只留Recent [AGGRESSIVE_KEEP] 次往返压一次(之后照样只追加)。
     * [fixedOverhead]:每次都要发", "但不在 [history] 里的部分(基础Notes词", "Tools定义)的估算(未乘比Value);
     * 只在估算整份请求", "以及算Messages能占多少时用,触发点本身不扣它。
     * [maxImages]:Providers一次请求最多收几张图(发过的图平常不Use成占位,超过它才从最早的Use)。
     */
    fun compress(
        history: List<Message>,
        contextTokens: Int,
        currentTokens: Int? = null,
        aggressive: Boolean = false,
        fixedOverhead: Int = 0,
        maxImages: Int = Int.MAX_VALUE,
    ): Compressed {
        val limits = ContextLimits.of(contextTokens, triggerOverride, maxOutput)
        val last = views[contextTokens]
        val view = valid(last, history)
        val sent = sent(view, history)
        val size = currentTokens ?: UsageMeter.of(sent, fixedOverhead, scale)
        // 回差:压缩之后至少再长一个 margin 才再压,压不到触发点以Down的历史也不会每步都压;但不越过Ready窗口,越过了每步都得压
        val trigger = view?.let {
            maxOf(limits.trigger, UsageMeter.estimate(it.estimate + fixedOverhead, scale) + limits.margin).coerceAtMost(limits.usable)
        } ?: limits.trigger
        val compact = (last != null && view == null) || (aggressive && view?.aggressive != true) || size > trigger
        // 轮数触发:只为控历史长度。LargeSmall还没超", "Model没报超长时,只把最早超出的往返折进摘要(见 [foldEvery]);
        // LargeSmall/超长照旧走Down面的阶梯。压缩后历史回到 keepRecent 轮,之后只追加,直到又攒够 foldEvery 轮才再折(锯齿,不每步都压)。
        val roundOver = foldEvery != null && toolRounds(sent) > keepRecent + foldEvery
        if (!compact && !roundOver) return Compressed(HistoryPruner.limitImages(sent, maxImages), view?.folded ?: 0)
        val next = if (compact) compact(history, limits, fixedOverhead, aggressive) else foldToRecent(history, limits)
        views[contextTokens] = next
        return Compressed(HistoryPruner.limitImages(next.base, maxImages), next.folded, rewritten = true)
    }

    /**
     * Model报了Context超长:从完整历史重New按狠的一档压一次(Up次狠压之后历史又长了也重压)。
     * 压出来的比刚Send的Small才UseUp并Back true(Calls方据此Resend一次);一样LargeSpeak明压不动了,Back false。
     */
    fun overflow(history: List<Message>, contextTokens: Int, fixedOverhead: Int = 0): Boolean {
        val current = sent(valid(views[contextTokens], history), history)
        val next = compact(history, ContextLimits.of(contextTokens, triggerOverride, maxOutput), fixedOverhead, aggressive = true)
        if (next.estimate >= TokenEstimate.of(current)) return false
        views[contextTokens] = next
        return true
    }

    /** 压缩覆盖的那段历史没被Change过才接着用;否则(不会发生在Works流程里)重New压。 */
    private fun valid(v: View?, history: List<Message>) = v?.takeIf { it.covered.size <= history.size && history.subList(0, it.covered.size) == it.covered }

    /** 总是副本:Calls方的历史随后还会追加。 */
    private fun sent(view: View?, history: List<Message>) =
        if (view == null) history.toList() else view.base + history.subList(view.covered.size, history.size)

    /**
     * 一次压缩,从轻到重,取第一个让整份请求压到 [ContextLimits.target] 以Down的(都压不到取最重的):
     * 只缩短Recent [keepRecent] 次往返之前的旧结果 → 再把它们折进摘要 → 只留Recent一次往返原样", "其余缩短后再折,
     * 原样留的往返依次为 [keepRecent]", "[AGGRESSIVE_KEEP]", "1 次。Model报过超长时从 [AGGRESSIVE_KEEP] 起。
     * 最重的一级整份请求仍超过 [ContextLimits.usable](Recent的结果本身太Large)时,从最New的From缩短Large结果,直到放得Down。
     * 比较的是Messages的估算:目标和Ready窗口先扣掉固定开销(同一个比Value),固定开销只算这一次。
     */
    private fun compact(history: List<Message>, limits: ContextLimits, fixedOverhead: Int, aggressive: Boolean): View {
        val overhead = UsageMeter.estimate(fixedOverhead, scale)
        val target = limits.target - overhead
        val window = limits.usable - overhead
        val notes = noteBudget(limits)
        val ladder = sequence {
            if (!aggressive) {
                val pruned = HistoryPruner.prune(history, tools, HistoryPruner.Cut(keepRecent))
                yield(Compressed(pruned, 0))
                yield(fold(pruned, history, keepRecent, false, notes))
            }
            val last = HistoryPruner.prune(history, tools, HistoryPruner.LAST)
            for (keep in listOfNotNull(keepRecent.takeUnless { aggressive }, AGGRESSIVE_KEEP, 1).distinct()) yield(fold(last, history, keep, aggressive, notes))
        }
        var chosen = Compressed(history, 0)
        for (c in ladder) {
            chosen = c
            if (tokens(c.messages) <= target) break
        }
        if (tokens(chosen.messages) > window) chosen = chosen.copy(messages = HistoryPruner.shrinkOversized(chosen.messages) { tokens(it) <= window })
        // 副本:什么都没裁时 chosen 可能就是Calls方那份还会追加的历史
        return View(history.toList(), chosen.messages.toList(), chosen.foldedSteps, aggressive)
    }

    /** 只为控轮数:LargeSmall没超", "Model没报超长,把最早超出的往返折进摘要,留Recent [keepRecent] 个原样(不做按目标的整段缩短,也不Use更狠的档)。 */
    private fun foldToRecent(history: List<Message>, limits: ContextLimits): View {
        val pruned = HistoryPruner.prune(history, tools, HistoryPruner.Cut(keepRecent))
        val folded = fold(pruned, history, keepRecent, aggressive = false, noteBudget(limits))
        return View(history.toList(), folded.messages.toList(), folded.foldedSteps, aggressive = false)
    }

    /** 一段Messages里Model发起Tool calling的往返数(折叠摘要NoneTool calling,不计)。 */
    private fun toolRounds(ms: List<Message>) = ms.count { it.role == Role.Assistant && it.parts.any { p -> p is Part.ToolCall } }

    /** 折叠摘要里「读到的要点」的总字符预算:随压缩目标走(只占它的一Small部分,压缩照样压得Down来),Large窗口也有Up限。 */
    private fun noteBudget(limits: ContextLimits) = (limits.target / NOTE_TARGET_SHARE).coerceIn(0, NOTE_BUDGET_MAX)

    /** [full]:未缩短的完整历史(与 [pruned] 逐条对应),要点从这里取;[notes]:要点的总字符预算。 */
    private fun fold(pruned: List<Message>, full: List<Message>, keep: Int, aggressive: Boolean, notes: Int): Compressed {
        // 一个往返 = 一条助手Messages及其后到Down一条助手Messages之前的Messages;之前的是开头(任务原话", "Standard等)
        val starts = pruned.indices.filter { pruned[it].role == Role.Assistant }
        if (starts.isEmpty()) return Compressed(pruned, 0)
        val toolStarts = starts.filter { i -> pruned[i].parts.any { it is Part.ToolCall } }
        if (toolStarts.size <= keep) return Compressed(pruned, 0)
        val cut = toolStarts[toolStarts.size - keep]
        // 动作自带屏幕:折叠边界前Recent一次全量Reading the screen不折,留Down的差异多半接在它后面(之间的差异Read已在缩短时Use成占位;狠压缩时照折,分发器随后发全量);
        val rounds = starts.mapIndexed { k, start -> pruned.subList(start, starts.getOrElse(k + 1) { pruned.size }) }
        val screenRounds = rounds.map(::screenKind)
        val before = starts.count { it < cut }
        // 留Down的往返里的屏幕自己看得懂(见 selfContained)时,边界前那份全量用不Up
        val anchor = if (aggressive || !diffScreens || selfContained(pruned.subList(cut, pruned.size))) -1
            else (0 until before).lastOrNull { screenRounds[it] == ScreenKind.FULL } ?: -1

        val out = ArrayList<Message>(pruned.subList(0, starts.first()))
        // 要点预算平分给折叠的各步;Steps多到每步分不到 [NOTE_STEP_MIN] 时,只给Recent的那些步写要点
        val calls = (0 until before).count { rounds[it].first().parts.actionCalls().isNotEmpty() }
        val perStep = if (calls == 0) 0 else (notes / calls).coerceIn(NOTE_STEP_MIN, NOTE_STEP_MAX)
        val noted = if (calls == 0) 0 else minOf(calls, notes / perStep)
        var ordinal = 0
        // Recent一次 phone_collect 那一轮折叠时原样保留(从未缩短的完整历史取):它读完的整张列表压缩后还在,Model不必重读;
        // 只留Recent一次;Model报超长的狠压缩照旧折
        val lastCollect = if (aggressive || full.size != pruned.size) -1 else (0 until before).lastOrNull { k ->
            tools.verb(rounds[k].first().parts.actionCalls().firstOrNull()?.name) == Verb.Collect
        } ?: -1
        // 每段连续折叠的往返各得一条摘要,放在这一段原来的Location;Medium间保留的往返把段隔开
        var block: MutableList<String>? = null
        var blockAt = 0
        var folded = 0
        fun closeBlock() {
            block?.takeIf { it.isNotEmpty() }?.let { out.add(blockAt, summary(it)) }
            block = null
        }
        starts.takeWhile { it < cut }.forEachIndexed { k, start ->
            val end = starts.getOrElse(k + 1) { pruned.size }
            val round = pruned.subList(start, end)
            // 进度可能在动作之前,混合Reply里首个动作以外的Calls会被Skipped。
            val actions = round.first().parts.actionCalls()
            val call = actions.firstOrNull()
            val withNote = call != null && ordinal++ >= calls - noted
            if (k == lastCollect) {
                closeBlock()
                out += full.subList(start, end)
                return@forEachIndexed
            }
            if (tools.verb(call?.name) in PINNED_VERBS || (anchor >= 0 && k >= anchor && screenRounds[k] != ScreenKind.NONE)) {
                closeBlock()
                out += round
                return@forEachIndexed
            }
            val lines = block ?: mutableListOf<String>().also { block = it; blockAt = out.size }
            out += round.filter { isPinnedContext(it) || it.author == Author.User }.map(ContextBuilder::withoutRuntimeState)
            if (call != null) {
                val skipped = round.flatMap { it.parts }.filterIsInstance<Part.ToolResult>()
                    .filter { it.isError && parse(it.content)?.get("error") == JsonPrimitive("parallel_tool_call_skipped") }
                    .map { it.callId }.toSet()
                for (action in actions) if (action.id !in skipped) lines += line(k + 1, action, round)
                if (withNote) lines += note(full.subList(start, end), perStep)
                folded++
            }
        }
        closeBlock()
        out += pruned.subList(cut, pruned.size)
        return Compressed(out, folded)
    }

    private enum class ScreenKind { NONE, FULL, DIFF }

    /** 这一轮的结果里有None屏幕:observe/list_elements 的完整元素列表or screen.full 为真算全量,其余 screen 算差异。 */
    private fun screenKind(round: List<Message>): ScreenKind {
        val verbs = round.flatMap { it.parts }.filterIsInstance<Part.ToolCall>().associate { it.id to tools.verb(it.name) }
        var kind = ScreenKind.NONE
        for (r in round.flatMap { it.parts }.filterIsInstance<Part.ToolResult>()) {
            val obj = (if ("\"elements\":[" in r.content || "\"${ScreenElementTable.KEY}\":[" in r.content || "\"screen\":{" in r.content) parse(r.content) else null) ?: continue
            val screen = obj["screen"] as? JsonObject
            when {
                verbs[r.callId] in OBSERVATIONS && ScreenElementTable.hasRows(obj) -> return ScreenKind.FULL
                screen != null && screen["full"] == JsonPrimitive(true) -> return ScreenKind.FULL
                screen != null -> kind = ScreenKind.DIFF
            }
        }
        return kind
    }

    /**
     * [kept] 里的屏幕不靠Earlier的Reading the screen也看得懂:至少有一份没被缩短的屏幕,每份差异的基准(`base`)也在其Medium。
     * 按 base 对,Phone和Web各自的差异链都算得对;缩短成占位的屏幕不算(Model看不到它的Content)。
     */
    private fun selfContained(kept: List<Message>): Boolean {
        val ids = HashSet<String>()
        val bases = HashSet<String>()
        for (r in kept.flatMap { it.parts }.filterIsInstance<Part.ToolResult>()) {
            val obj = (if ("\"snapshotId\" " in r.content) parse(r.content) else null) ?: continue
            val screens = listOfNotNull(obj.takeIf(ScreenElementTable::hasRows), obj["screen"] as? JsonObject)
            for (s in screens) {
                (s["snapshotId"] as? JsonPrimitive)?.contentOrNull?.let(ids::add)
                (s["base"] as? JsonPrimitive)?.contentOrNull?.let(bases::add)
            }
        }
        return ids.isNotEmpty() && ids.containsAll(bases)
    }

    private fun summary(lines: List<String>) = notice((listOf(HEADER, SUMMARY_REMINDER) + lines).joinToString("\n"))

    private fun notice(text: String) = Message(Role.User, listOf(Part.Text(ContextBuilder.envelope(ContextKind.Notice, SUMMARY_SOURCE, text))), Author.Vexia Zovex)

    /** Model这一轮Speak的话。 */
    private fun said(round: List<Message>): String? =
        round.first().parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }.replace('\n', ' ').trim().takeIf { it.isNotEmpty() }

    /**
     * 一步折叠后留Down的要点(不超过 [budget] 个字符):Model这一步Speak的话,和这一步OK的Tools结果里读到的Text
     * (页面正文", "屏幕Up的Text", "命令Output……;编号", "坐标这类定位字段不算)。都None时为空。
     */
    private fun note(round: List<Message>, budget: Int): List<String> {
        val out = ArrayList<String>(2)
        var left = budget
        said(round)?.let { s ->
            val t = cut(s, minOf(SAID_LIMIT, budget / 2))
            out += "  said: $t"
            left -= t.length
        }
        val read = LinkedHashSet<String>()
        for (r in round.flatMap { it.parts }.filterIsInstance<Part.ToolResult>()) {
            if (r.isError) continue
            val obj = parse(r.content)
            if (obj == null) r.content.replace('\n', ' ').trim().takeIf { it.isNotEmpty() }?.let(read::add)
            else if ((obj["ok"] as? JsonPrimitive)?.booleanOrNull != false) collectText(obj, null, read)
        }
        if (read.isNotEmpty() && left > 0) out += "  read: " + cut(read.joinToString(" | "), left)
        return out
    }

    private fun collectText(e: JsonElement, key: String?, out: MutableSet<String>) {
        if (key in NOTE_SKIP_KEYS) return
        when (e) {
            is JsonPrimitive -> if (e.isString) e.content.replace('\n', ' ').trim().takeIf { t -> t.length >= 2 && t.any(Char::isLetterOrDigit) }?.let(out::add)
            is JsonArray -> e.forEach { collectText(it, key, out) }
            is JsonObject -> {
                // 屏幕的元素表([ScreenElementTable]):按列名认字段
                val columns = (e["columns"] as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull }
                val rows = e["rows"] as? JsonArray
                if (columns != null && rows != null) rows.forEach { row -> (row as? JsonArray)?.forEachIndexed { i, v -> collectText(v, columns.getOrNull(i), out) } }
                else e.forEach { (k, v) -> collectText(v, k, out) }
            }
        }
    }

    private fun cut(s: String, limit: Int) = if (s.length <= limit) s else s.takeWhole(limit) + "…"

    /** 折叠时随轮次保留的Context(参考资料", "Skills等,见 [ContextKind.pinned])。 */
    private fun isPinnedContext(m: Message) = ContextBuilder.kindOf(m)?.pinned == true


    private fun line(step: Int, call: Part.ToolCall, round: List<Message>): String {
        val target = target(parse(call.argsJson))?.let { "(${clip(it)})" }.orEmpty()
        val result = round.firstNotNullOfOrNull { m ->
            m.parts.firstNotNullOfOrNull { (it as? Part.ToolResult)?.takeIf { r -> r.callId == call.id } }
        }
        // Reading the screen留DownScreenshot编号,折叠后仍能用 view_past_screens 回看
        // 写Operation result带的屏幕(screen)也有Screenshot编号;没带屏幕时动作后附的画面编号在结果顶层
        val shot = result?.let { parse(it.content) }?.let { o -> if (tools.verb(call.name) in OBSERVATIONS) o["screenshotId"] else (o["screen"] as? JsonObject)?.get("screenshotId") ?: o["screenshotId"] }
            ?.let { it as? JsonPrimitive }?.contentOrNull?.let { " #$it" }.orEmpty()
        return "Step $step ${clip(call.name)}$target$shot → ${outcome(result)}"
    }

    private fun outcome(r: Part.ToolResult?): String {
        r ?: return NO_RESULT
        val obj = parse(r.content)
        if (obj == null) {
            // 不是 JSON:Error时能认Error误码就写错误码
            val code = r.content.trim().takeIf { CODE.matches(it) }
            return if (r.isError) code ?: FAILED else APPLIED
        }
        fun s(k: String) = (obj[k] as? JsonPrimitive)?.contentOrNull
        return when {
            // 只认错误码;Speak明Text可长可短,不进摘要
            r.isError || (obj["ok"] as? JsonPrimitive)?.booleanOrNull == false -> (s("error") ?: s("reason"))?.takeIf { CODE.matches(it) } ?: FAILED
            (obj["changed"] as? JsonPrimitive)?.booleanOrNull == false -> UNCHANGED
            else -> APPLIED
        }
    }

    private fun target(args: JsonObject?): String? {
        args ?: return null
        TARGET_KEYS.forEach { k -> (args[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it } }
        val x = (args["x"] as? JsonPrimitive)?.contentOrNull
        val y = (args["y"] as? JsonPrimitive)?.contentOrNull
        return if (x != null && y != null) "$x,$y" else null
    }

    private fun clip(s: String): String {
        val one = s.replace('\n', ' ').trim()
        return if (one.length <= TARGET_LIMIT) one else one.takeWhole(TARGET_LIMIT) + "…"
    }

    private fun parse(json: String): JsonObject? = try {
        Json.parseToJsonElement(json.ifBlank { "{}" }) as? JsonObject
    } catch (e: SerializationException) {
        null
    }

    companion object {
        const val HEADER = "Earlier steps (compressed):"
        const val SUMMARY_REMINDER = "Only the latest user message is the current task, and the tools are still available; earlier user messages are for reference only."
        private const val SUMMARY_SOURCE = "earlier steps"
        const val AGGRESSIVE_KEEP = 6
        /**
         * None yet真实用量可校准时估算乘的比Value。粗估对英文", "JSON 常偏少(分词器切得更碎),宁可早一点压,不要先超长再狠压。
         */
        const val UNCALIBRATED_SCALE = 1.2
        private const val APPLIED = "applied"
        private const val UNCHANGED = "no change"
        private const val FAILED = "failed"
        private const val NO_RESULT = "no result"
        private const val TARGET_LIMIT = 20
        /** 要点总预算(字符)= 压缩目标(token)除以它,最多 [NOTE_BUDGET_MAX]。 */
        private const val NOTE_TARGET_SHARE = 10
        private const val NOTE_BUDGET_MAX = 12_000
        /** 每步要点的UpDown限(字符)。 */
        private const val NOTE_STEP_MIN = 80
        private const val NOTE_STEP_MAX = 600
        private const val SAID_LIMIT = 200
        /** 定位", "编号", "结局这类字段:不是读到的Content,不进要点。 */
        private val NOTE_SKIP_KEYS = setOf(
            "ok", "changed", "error", "reason", "recoverable", "exitCode", "snapshotId", "screenshotId", "base", "full",
            "ref", "id", "resourceId", "bounds", "class", "className", "role", "columns", "nextOffset", "imageId",
        )
        private val CODE = Regex("[a-z][a-z0-9_:]{0,63}")
        /** 交回", "追问与确认的结果(不论Answer是Tools结果还是随后的UserMessages)整段保留。 */
        private val OBSERVATIONS = setOf(Verb.Observe, Verb.ListElements)
        private val PINNED_VERBS = setOf(Verb.HandToUser, Verb.AskUser, Verb.RequestConfirmation)
        private val TARGET_KEYS = listOf("target", "text", "package", "query", "direction", "key", "name", "ref", "seconds")
    }
}

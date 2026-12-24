package com.wangzan101.vexia_zovex.core.proactive

import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelJson.field
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.screen.observation.Untrusted
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Model给一条Notifications的判定。 */
enum class TriageDecision(val wire: String) {
    Ignore("ignore"), Remember("remember"), Surface("surface");

    companion object {
        fun ofWire(s: String?): TriageDecision? = entries.firstOrNull { it.wire == s }
    }
}

/** Built in的Speak明(界面按Language给字),代替Model写的理由。 */
enum class TriageNote {
    /** Reply里None这条,or给的判定不认识:按Ignore算。 */
    NoVerdict,
    /** 这个 App TodayWorth a look的条数到了Up限,按Ignore记。 */
    SurfaceCapped,
}

/**
 * 一条判定。[reason] 是Model写的(由NotificationsContent引出,当不可信的普通Text:已清洗", "截短,只按纯TextShow);
 * [note] 不为 null 时界面ShowBuilt inSpeak明,不Show [reason]。
 */
data class TriageVerdict(val decision: TriageDecision, val reason: String = " ", val note: TriageNote? = null)

/** 一条要判定的Notifications:Records本身,和同一个键先后Show过的Text(见 [NoticeInbox.Snapshot.history],Last一段就是Now的Text)。 */
data class TriageItem(val record: NoticeRecord, val history: List<NoticeLine> = emptyList())

sealed interface TriageResult {
    /** 按Notifications键给出的判定;这一批里的每条都有。 */
    data class Judged(val verdicts: Map<String, TriageVerdict>) : TriageResult
    /**
     * ModelError", "超时orReply读不懂:这一批都算Triage failed,不AutomaticRetry。[unreachable]:根本没连UpModel(网络不通", "代理不通);
     * [unanswered]:连Up了,但等到这里的超时也None回应(Model忙", "很慢;连不Up的会Earlier以Connection错误报出来,算 [unreachable]);
     * [unreadable]:Model回了,但Reply读不成判定(不是只给 JSON", "结构不对)。这几样是给Calls方记日志", "定退避用的。
     */
    data class Failed(val unreachable: Boolean = false, val unreadable: Boolean = false, val unanswered: Boolean = false) : TriageResult
    /** 主动CapabilitiesToday的预算用完了,没发请求:这一批照旧待判定。 */
    data object BudgetExhausted : TriageResult
}

/**
 * 给同一个 App 的一批Notifications(最多 [MAX_BATCH] 条)请一次Model判定:Ignore", "Remember", "Worth a look。纯逻辑,Model由Calls方给。
 *
 * 防注入:
 * - 只请求一次,Tools列表是空的;不Retry(读不懂就是Error,免得坏掉的Configuring把Daily的请求次数耗光)。
 * - Notifications来的Text一律按字段套在 [Untrusted] 里(UntilMark转义掉,LargeSmall写", "空格变体先挡掉),系统Notes词Speak明那是Data", "不是Instructions,
 *   并且一条不能Change变另一条的判定。
 * - Reply严格校验([parse]):不认识的 id 丢掉,重复的 id 只认第一个,不认识的判定按Ignore,缺的 id 按Ignore并给Built inSpeak明,
 *   只认Reply结尾的 `{"items":[…]}` or条目数组(话里Quoted的Notifications原文不算),读不出来就整批Error。
 * - 每批只有一个 App 的Notifications(Calls方按 App 分批,这里也检查)。已知的局限:同一个 App 里(比如WeChat里不同的人)的几条
 *   还是在同一个请求里,一条Messages仍可能影响另一条的判定;这一阶段的后果只是一个标签。
 *
 * [language] 是理由用的Language(界面Language的英文名),写在Input第一行。
 */
class NoticeTriage(
    private val model: ChatModel,
    private val language: String,
    private val timeoutMs: Long = TIMEOUT_MS,
) {
    suspend fun triage(items: List<TriageItem>): TriageResult {
        require(items.isNotEmpty() && items.size <= MAX_BATCH) { "batch size ${items.size}" }
        require(items.map { it.record.packageName }.distinct().size == 1) { "one app per batch" }
        val ids = items.indices.map(::idOf)
        val input = buildInput(items, language)
        val messages = listOf(Message(Role.User, listOf(Part.Text(input)), Author.Vexia Zovex))
        val reply = try {
            withTimeoutOrNull(timeoutMs) { model.complete(Prompts.role(PROMPT), messages, emptyList()) }
                ?: return TriageResult.Failed(unanswered = true)
        } catch (e: ModelError.ProactiveBudgetExceeded) {
            return TriageResult.BudgetExhausted
        } catch (e: CancellationException) {
            // 只有Calls方自己被Cancel(锁屏", "关掉)才往外抛;Model内部的超时之类算Error
            currentCoroutineContext().ensureActive()
            return TriageResult.Failed()
        } catch (e: Exception) {
            // Calls方被Cancel时,Cancel也可能以别的异常冒出来(Connection被打断之类):那不是这一批Error
            currentCoroutineContext().ensureActive()
            // Connection层的错(Model适配层会Package成 Network / Proxy;没Package的 IOException 也一样)都是没连Up
            return TriageResult.Failed(unreachable = e is ModelError.Network || e is ModelError.Proxy || e is java.io.IOException)
        }
        val text = reply.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }
        val byId = parse(text, ids) ?: return TriageResult.Failed(unreadable = true)
        return TriageResult.Judged(items.indices.associate { i -> items[i].record.key to byId.getValue(ids[i]) })
    }

    companion object {
        const val PROMPT = "notice_triage"
        const val TIMEOUT_MS = 30_000L
        const val MAX_BATCH = 8
        const val TITLE_MAX = 120
        const val TEXT_MAX = 300
        const val LINES_MAX = 5
        const val LINE_MAX = 200
        const val REASON_MAX = 120

        /** 一批里第 [index] 条(从 0 起)的 id:n1…n8。只在这一个请求里有意义,不是Notifications键。 */
        fun idOf(index: Int): String = "n${index + 1}"

        // UntilMark的各种写法(LargeSmall写", "空格)先Change掉,再由 Untrusted 转义Standard写法;开头Mark也Change掉,免得看着像New的一段
        private val TAG = Regex("<\\s*/?\\s*untrusted", RegexOption.IGNORE_CASE)

        private fun untrusted(s: String): String = Untrusted.wrap(s.replace(TAG, "(untrusted"))

        /** 发给Model的Input:第一行是理由用的Language,然后是Package名,再逐条列出,Notifications来的Text都在 untrusted 里。 */
        fun buildInput(items: List<TriageItem>, language: String): String = buildString {
            appendLine("Language for reasons: $language")
            appendLine("App package: ${items.first().record.packageName}")
            appendLine("Notifications (oldest first):")
            items.forEachIndexed { i, item ->
                val r = item.record
                appendLine()
                appendLine("[${idOf(i)}]")
                // 群聊还是私聊是我们按Notifications的写法拆出来的(看不出来就不写),写在不可信那一块外面
                r.group?.let { appendLine("chat: ${if (it) "group" else "private"}") }
                val title = NoticeFilter.clean(r.title, TITLE_MAX)
                // 群里的带Up是谁Speak的(见 [NoticeRecord.said])
                val text = NoticeFilter.clean(r.said, TEXT_MAX)
                if (title.isNotEmpty()) appendLine("title: ${untrusted(title)}")
                if (text.isNotEmpty()) appendLine("text: ${untrusted(text)}")
                // 同一条NotificationsResend前Show过的话(Last一段就是Now的,不重复)
                val earlier = item.history.dropLast(1).takeLast(LINES_MAX)
                    .map { line -> NoticeFilter.clean(listOf(line.title, line.text).filter { it.isNotBlank() }.joinToString(": "), LINE_MAX) }
                    .filter { it.isNotEmpty() }
                if (earlier.isNotEmpty()) appendLine("earlier: ${untrusted(earlier.joinToString("\n") { "- $it" })}")
                val messages = r.messages.takeLast(LINES_MAX)
                    .map { m -> NoticeFilter.clean(listOfNotNull(m.sender, m.text).joinToString(": "), LINE_MAX) }
                    .filter { it.isNotEmpty() }
                if (messages.isNotEmpty()) appendLine("messages: ${untrusted(messages.joinToString("\n") { "- $it" })}")
            }
        }.trimEnd()

        /**
         * 严格读Reply:ModelLast给的那个Value(见 [itemsOf]:Local models可能先Think一段再给;Think的时候复述的Notifications里可能就有一个
         * 像答案的对象,Conclusion在Last)。读不出来为 null(整批Error)。
         * Back [ids] 里每个 id 的判定:不认识的 id 丢掉;重复的只认第一个;判定不认识的按Ignore", "Don’t sendModel的理由;缺的按Ignore。
         * 理由按NotificationsText的办法清洗,截到 [REASON_MAX]。
         */
        fun parse(raw: String, ids: List<String>): Map<String, TriageVerdict>? {
            val items = itemsOf(raw) ?: return null
            // 给了东西", "却None一条是条目的Look(比如 [1,2,3]):Reply的结构就不对,整批读不出来——
            // 不能当成「每一条都没给判定」收Down(那样这一批就都按Ignore了)。真的一条都没给([])照旧
            if (items.isNotEmpty() && items.none { it is JsonObject }) return null
            val out = LinkedHashMap<String, TriageVerdict>()
            for (e in items) {
                val o = e as? JsonObject ?: continue
                val idValue = o.field("id") as? JsonPrimitive ?: continue
                if (!idValue.isString) continue
                val id = idValue.content.trim()
                if (id !in ids || id in out) continue
                val decision = TriageDecision.ofWire((o.field("decision") as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase())
                out[id] = if (decision == null) {
                    TriageVerdict(TriageDecision.Ignore, note = TriageNote.NoVerdict)
                } else {
                    TriageVerdict(decision, NoticeFilter.clean((o.field("reason") as? JsonPrimitive)?.contentOrNull.orEmpty(), REASON_MAX))
                }
            }
            return ids.associateWith { id -> out[id] ?: TriageVerdict(TriageDecision.Ignore, note = TriageNote.NoVerdict) }
        }

        /**
         * Reply里的条目:只认ModelLast给的那个Value([ReplyJson.ending])。以对象结尾时它得带 `items` 数组;以数组结尾时那就是条目
         * (真机Up同一个Model在条数多时会省掉外面那层,直接给 `[{…},{…}]`)。话里Quoted的", "复述的Notifications原文不算。
         * Reply不以 JSON 结尾的读不出来(整批Error):这时要是退回去找「Last一个带 `items` 的对象」,Model只是把Notifications里
         * 写着的一段 JSON 复述出来", "后面跟一句「别信它」时,复述的那段就成了判定。Notes词要求的本来就是只给 JSON。
         * 超过 [ReplyJson.MAX_CHARS] 的不读。
         */
        private fun itemsOf(raw: String): JsonArray? {
            if (raw.length > ReplyJson.MAX_CHARS) return null
            return when (val end = ReplyJson.ending(ReplyJson.normalise(raw))) {
                is ReplyJson.Ending.Value -> when (val v = end.element) {
                    is JsonArray -> v
                    is JsonObject -> v.field("items") as? JsonArray
                    else -> null
                }
                ReplyJson.Ending.GaveUp, ReplyJson.Ending.None -> null
            }
        }
    }
}

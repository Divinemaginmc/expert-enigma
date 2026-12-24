package com.wangzan101.vexia_zovex.chat

import com.wangzan101.vexia_zovex.core.agent.AttachmentLines
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import com.wangzan101.vexia_zovex.chat.ui.AttachmentMessage
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.chat.ui.ChatTarget
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/**
 * 一条命Medium。[inTitle] 表示Title里有词;片段取自正文,None合适的正文片段时为 null。
 * [target] 是正文命Medium所在的ChatMessages;只有Title命Medium时为 null。
 */
data class ConversationHit(
    val id: String,
    val inTitle: Boolean,
    val snippet: String?,
    val score: Int,
    val target: ChatTarget? = null,
)

/** 一次正文Search的结果;[truncated] 为真表示还有More命Medium没Back。 */
data class SearchResult(val hits: List<ConversationHit>, val truncated: Boolean = false)

/**
 * SidebarSearch:查ConversationsTitle和Conversations里看得见的Text(User的话和插话按气泡UpShow的取,见 [shown];助手的Answer)。
 *
 * 正文按ConversationsFiles的修ChangeTime缓存:Files没变就不再解析。Read file走 [turnsOf](就是 [ConversationStore] 的解析),
 * 不拿 store 的锁,Background任务收尾往Conversations里补写时不会被Search挡住。
 */
class ConversationSearch(
    private val fileOf: (String) -> File,
    private val turnsOf: (File) -> List<Turn>?,
) {
    /** 缓存的一条正文。[updatedAt] 是 [ConversationSummary.updatedAt],变了就重读。 */
    private data class Entry(val updatedAt: Long, val body: Body)

    /** 一段看得见的Text,以及它在Chat页里对应的Messages。 */
    private data class Segment(val text: String, val target: ChatTarget)

    /** 一个Conversations里看得见的Text,按出现顺序;片段从其Medium一段里取。 */
    private data class Body(val segments: List<Segment>, val firstUser: String?)

    private val lock = Any()
    private val cache = HashMap<String, Entry>()

    /**
     * 只查Title(纯内存),Input时立刻Show。所有词都在Title里才算命Medium;
     * 有一个词只在正文里也先不Show,等 [search] 扫完正文再Speak。
     */
    fun titleMatches(query: String, candidates: List<ConversationSummary>): List<ConversationHit> {
        val terms = termsOf(query)
        if (terms.isEmpty()) return emptyList()
        val hits = candidates.mapNotNull { c ->
            val inTitle = terms.map { c.title.contains(it, ignoreCase = true) }
            if (inTitle.any { !it }) return@mapNotNull null
            ConversationHit(
                c.id, inTitle = true, snippet = null,
                score = score(titleAll = true, bodyAll = false, titleCount = terms.size, titlePrefix = prefix(c.title, terms.first())),
            )
        }
        return ranked(hits, candidates).take(MAX_HITS)
    }

    /** 查Title和正文。在 IO 线程Calls;读完每个Conversations检查一次Cancel,Input变了就早点停。 */
    suspend fun search(query: String, candidates: List<ConversationSummary>): SearchResult {
        val terms = termsOf(query)
        if (terms.isEmpty()) return SearchResult(emptyList())
        val hits = ArrayList<ConversationHit>(candidates.size)
        val alive = HashSet<String>(candidates.size)
        for (c in candidates) {
            currentCoroutineContext().ensureActive()
            alive += c.id
            val body = if (c.updatedAt == 0L) Body(emptyList(), null) else body(c)
            val inTitle = terms.map { c.title.contains(it, ignoreCase = true) }
            val inBody = terms.map { t -> body.segments.any { it.text.contains(t, ignoreCase = true) } }
            // 每个词至少出NowTitleor正文的一处
            if (inTitle.indices.any { !inTitle[it] && !inBody[it] }) continue
            val titleAll = inTitle.all { it }
            val best = bestSegment(body.segments, terms)
            // Title就是第一句话(or只发了一个Files时就是Files名)", "而且Title已经命Medium时,不再把同一句话当片段重复一遍;
            // Title是起OKorChange过的", "和第一句话不同时照样给片段
            val sameAsTitle = { text: String -> text == c.title || (text == body.firstUser && ChatCopy.plainTitle(text) == c.title) }
            val snippet = best?.takeIf { !(titleAll && sameAsTitle(it.text)) }?.let(::window)
            hits += ConversationHit(
                c.id, inTitle = inTitle.any { it }, snippet = snippet,
                score = score(titleAll, inBody.all { it }, inTitle.count { it }, prefix(c.title, terms.first())),
                target = best?.target,
            )
        }
        synchronized(lock) { cache.keys.retainAll(alive) }
        val sorted = ranked(hits, candidates)
        return SearchResult(sorted.take(MAX_HITS), truncated = sorted.size > MAX_HITS)
    }

    /** Clear正文缓存;Sidebar关掉时Calls,免得一次Search过后一直占着所有Conversations的正文。 */
    fun clear() {
        synchronized(lock) { cache.clear() }
    }

    private fun body(c: ConversationSummary): Body {
        val cached = synchronized(lock) { cache[c.id] }
        if (cached != null && cached.updatedAt == c.updatedAt) return cached.body
        val turns = runCatching { turnsOf(fileOf(c.id)) }.getOrNull().orEmpty()
        val segments = ArrayList<Segment>()
        turns.forEachIndexed { index, turn -> segments += visibleText(turn, index) }
        // 只看第一轮:第一句只发了Attachments", "屏幕时它打的字是空的,不拿后面一轮的话顶Up
        val firstUser = turns.firstOrNull()?.let { shown(it.userText).first() }?.takeIf(String::isNotBlank)
        val body = Body(segments, firstUser)
        synchronized(lock) { cache[c.id] = Entry(c.updatedAt, body) }
        return body
    }

    /**
     * 一轮里User和助手看得见的字;同一轮里重复的只留一份。User的话和插话按 [shown] 取;
     * [Turn.result] 是判出的结局代码(done", "partial…),Conversations页不Show,不拿来搜。
     */
    private fun visibleText(t: Turn, turnIndex: Int): List<Segment> = buildList {
        fun put(s: String?, target: ChatTarget) {
            s?.takeIf(String::isNotBlank)?.let { add(Segment(it, target)) }
        }
        shown(t.userText).forEach { put(it, ChatTarget.Message(turnIndex, null)) }
        t.steers.forEachIndexed { index, steer ->
            shown(steer).forEach { put(it, ChatTarget.Message(turnIndex, index)) }
        }
        t.finishedReplies.forEachIndexed { index, reply ->
            put(reply, ChatTarget.Reply(turnIndex, index, interrupted = false))
        }
        t.interruptedReplies.forEachIndexed { index, reply ->
            put(reply, ChatTarget.Reply(turnIndex, index, interrupted = true))
        }
        val status = ChatTarget.Status(turnIndex, t.runId.takeIf { t.status == DeskTurn.REPORT_STATUS })
        put(t.outcome, status)
        put(t.note, status)
    }.distinctBy { it.text }

    /**
     * User的一句话(开局的话", "插话)在气泡UpShow出来的字,拆法和气泡一样:WebShow网站和选Medium的字,QuotedShow引的那段,
     * Files卡片ShowFiles名(Photo只Show图),屏幕ShowScreenshot。页面Speak明那几行", "Quoted的头", "Attachments行里的路径", "屏幕那一行不Show,
     * 不拿来搜(SidebarTitle也是去掉这些再比的);FilesLargeSmall卡片Up有,也不拿来搜,免得搜「KB」命Medium每个带Attachments的Conversations。
     * 第一项是User这次打的字,可能是空串。
     */
    private fun shown(text: String): List<String> {
        val paged = AttachedPage.parse(PageValues.plain(text))
        val quoted = QuoteMessage.parse(paged.words)
        val attached = AttachmentLines.parse(quoted.words)
        val words = UserScreenMessage.parse(attached.words).words
        val page = paged.page
        val files = attached.files.map { (path, _) -> path.substringAfterLast('/') }.filterNot(AttachmentMessage::isPhoto)
        return listOf(words) + listOfNotNull(page?.let { WebUrlPolicy.host(it.url) ?: it.url }, page?.selection, quoted.quote?.text) + files
    }

    /** 命Medium词最多的一段;一样多时取命MediumLocation靠前的。 */
    private data class Best(val text: String, val target: ChatTarget, val index: Int, val length: Int)

    private fun bestSegment(segments: List<Segment>, terms: List<String>): Best? {
        var best: Best? = null
        var bestCount = 0
        for (seg in segments) {
            var count = 0
            var first = -1
            var firstLength = 0
            for (term in terms) {
                val i = seg.text.indexOf(term, ignoreCase = true)
                if (i < 0) continue
                count++
                if (first < 0 || i < first) {
                    first = i
                    firstLength = term.length
                }
            }
            if (count == 0) continue
            if (count > bestCount || (count == bestCount && (best == null || first < best.index))) {
                best = Best(seg.text, seg.target, first, firstLength)
                bestCount = count
            }
        }
        return best
    }

    /** 命Medium处前后各留一段,Use行压成空格;截断处加省略号。 */
    private fun window(best: Best): String {
        val text = best.text
        val start = (best.index - SNIPPET_BEFORE).coerceAtLeast(0)
        val end = (best.index + best.length + SNIPPET_AFTER).coerceAtMost(text.length)
        val head = if (start > 0) "…" else " "
        val tail = if (end < text.length) "…" else " "
        val piece = text.substring(safeStart(text, start), safeEnd(text, end)).replace(SPACE, " ").trim()
        return head + piece + tail
    }

    /** 别把 emoji 的代理对截成半个:起点落在Low位代理Up时往前挪一位。 */
    private fun safeStart(text: String, index: Int): Int {
        var i = index.coerceIn(0, text.length)
        if (i in 1 until text.length && Character.isLowSurrogate(text[i]) && Character.isHighSurrogate(text[i - 1])) i--
        return i
    }

    /** 终点落在Low位代理Up时往后挪一位,把这一对留全。 */
    private fun safeEnd(text: String, index: Int): Int {
        var i = index.coerceIn(0, text.length)
        if (i in 1 until text.length && Character.isLowSurrogate(text[i]) && Character.isHighSurrogate(text[i - 1])) i++
        return i
    }

    private fun score(titleAll: Boolean, bodyAll: Boolean, titleCount: Int, titlePrefix: Boolean): Int =
        (if (titleAll) 100 else if (titleCount > 0) 40 else 0) +
            (if (bodyAll) 30 else 0) +
            titleCount * 5 +
            (if (titlePrefix) 15 else 0)

    private fun prefix(title: String, term: String): Boolean = title.startsWith(term, ignoreCase = true)

    /** 分High的在前;同分时Pin的在前,再按RecentChange过的排。 */
    private fun ranked(hits: List<ConversationHit>, candidates: List<ConversationSummary>): List<ConversationHit> {
        val byId = candidates.associateBy { it.id }
        return hits.sortedWith(
            compareByDescending<ConversationHit> { it.score }
                .thenByDescending { byId[it.id]?.pinnedAt != null }
                .thenByDescending { byId[it.id]?.updatedAt ?: 0L }
                .thenBy { it.id },
        )
    }

    companion object {
        /** 一次最多Back多少条;再多就只Show前这么多。 */
        const val MAX_HITS = 100

        private const val MAX_TERMS = 8
        private const val SNIPPET_BEFORE = 24
        private const val SNIPPET_AFTER = 48
        // Java 的 \s 只认 ASCII 空白,ChineseInput法的全角空格和Paste来的 NBSP 也要算分隔
        private val SPACE = Regex("[\\s\\u3000\\u00A0]+")

        /** 查询切成关键词:空白分隔,空的和重复的不算,最多 8 个。 */
        fun termsOf(query: String): List<String> =
            query.trim().split(SPACE).filter(String::isNotEmpty).distinct().take(MAX_TERMS)
    }
}

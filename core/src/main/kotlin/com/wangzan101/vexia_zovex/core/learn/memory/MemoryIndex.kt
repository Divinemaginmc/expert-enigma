package com.wangzan101.vexia_zovex.core.learn.memory

import java.util.Locale
import kotlin.math.ln
import kotlin.math.max

/**
 * 本机词法切词:汉字取相邻两字(单个汉字成词时保留单字),OtherText(拉丁", "西里尔", "阿拉伯", "韩文", "
 * 带组合附加符号的Text等)和数字按词", "Small写。汉字不走词分支,混排时也不会被并进相邻的单词。
 * [withUnigrams] 另外给出每个汉字的单字(查询用,让「辣」这类单字检索词能对Up)。
 */
object Tokenize {
    // 汉字由Up面的 han 分支处理;这里排除 Han,免得「用DiDi打车」这种混排被整段当成一个词
    private val WORD = Regex("[\\p{L}\\p{M}\\p{N}&&[^\\p{IsHan}]]+")

    fun terms(text: String, withUnigrams: Boolean = false): List<String> {
        val out = mutableListOf<String>()
        val han = StringBuilder()
        fun flushHan() {
            if (han.length == 1) out += han.toString()
            else {
                for (i in 0 until han.length - 1) out += han.substring(i, i + 2)
                if (withUnigrams) han.forEach { out += it.toString() }
            }
            han.clear()
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (isHan(c)) {
                han.append(c); i++; continue
            }
            flushHan()
            val m = WORD.matchAt(text, i)
            if (m != null) { out += m.value.lowercase(Locale.ROOT); i = m.range.last + 1 } else i++
        }
        flushHan()
        return out
    }

    internal fun isHan(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN

    internal fun isUnigram(term: String) = term.length == 1 && isHan(term[0])
}

/**
 * content + keywords 建倒排,BM25 打分(k1=1.2,b=0.75;检索词 tf 计两倍)。
 * Memory条数少时 IDF 按至少 [MIN_CORPUS] 条平滑,否则一两条Memory时什么都过不了阈Value。
 * [search] 只Back「相关」的条目:检索词对Up了,or至少两个不同的查询词(两字/单词)命Medium,
 * or唯一命Medium的词只有这一条有", "且是它的检索词。
 * 单字只参与打分,不算进这三条判断。
 * [lookup] 是User主动查找:Contentor检索词里Package含查询词的都算,同一个词在OK几条里都有也照样列出。
 */
class MemoryIndex(private val items: List<MemoryItem>) {
    private val docs: List<Map<String, Int>> = items.map { item ->
        val counts = HashMap<String, Int>()
        Tokenize.terms(item.content).forEach { counts.merge(it, 1, Int::plus) }
        // 单字检索词(「辣」)本身就切成单字;多字检索词不另拆单字,免得单字噪声盖过两字命Medium
        item.keywords.flatMap { Tokenize.terms(it) }.forEach { counts.merge(it, KEYWORD_TF, Int::plus) }
        counts
    }
    private val lengths = docs.map { d -> d.values.sum() }
    private val keywordTerms: List<Set<String>> = items.map { it.keywords.flatMap { k -> Tokenize.terms(k.lowercase(Locale.ROOT)) }.toSet() }

    /** 按分数从High到Low。 */
    fun search(query: String, limit: Int, includePending: Boolean = false): List<Pair<MemoryItem, Double>> =
        rank(query, limit, includePending, literal = false)

    /**
     * User主动查找(Settings页的Search框", "按User的Speak法找要Change要删的那一条):在 [search] 的基础Up,
     * Contentor检索词里Package含查询词的也Back——同一个词在OK几条里都有", "or者这一条没把它列为检索词,都不影响。
     * 查询按空白分词,每个词都要在Contentor某个检索词里对Previous match。
     * 顺序按分数从High到Low;切词对不Up", "只是Text里Package含的(如英文词形变化)分数为 0,排在后面。
     */
    fun lookup(query: String, limit: Int, includePending: Boolean = false): List<Pair<MemoryItem, Double>> =
        rank(query, limit, includePending, literal = true)

    private fun rank(query: String, limit: Int, includePending: Boolean, literal: Boolean): List<Pair<MemoryItem, Double>> {
        val eligible = items.indices.filter { includePending || items[it].status == MemoryStatus.active }
        if (eligible.isEmpty() || limit <= 0) return emptyList()
        val q = query.lowercase(Locale.ROOT)
        val words = if (literal) q.split(SPACE).filter { it.isNotEmpty() }.distinct() else emptyList()
        val terms = Tokenize.terms(q, withUnigrams = true).distinct().filter { it !in STOP_TERMS }
        if (words.isEmpty() && terms.isEmpty()) return emptyList()
        val termSet = terms.toSet()
        val corpus = max(eligible.size, MIN_CORPUS).toDouble()
        val avgLen = eligible.sumOf { lengths[it] }.toDouble() / eligible.size
        val df = terms.associateWith { t -> eligible.count { t in docs[it] } }
        val idf = df.mapValues { (_, n) -> ln(1 + (corpus - n + 0.5) / (n + 0.5)) }

        return eligible.mapNotNull { i ->
            val item = items[i]
            val doc = docs[i]
            val matched = terms.filter { it in doc }
            val multi = matched.filterNot(Tokenize::isUnigram)
            val keywordHit = item.keywords.any { kw ->
                val k = kw.lowercase(Locale.ROOT)
                val kt = Tokenize.terms(k)
                q.contains(k) || (kt.isNotEmpty() && kt.all { it in termSet })
            }
            // 只撞Previous match词:这个词要只此一条有,而且是这条的检索词(「以后」这类常用词撞Up不算)
            val relevant = keywordHit || multi.size >= 2 ||
                (multi.size == 1 && df.getValue(multi.single()) == 1 && multi.single() in keywordTerms[i])
            // 主动查找时,Contentor检索词里含着所搜词的也列出来,不管这个词稀不稀罕", "是不是检索词
            val contains = words.isNotEmpty() && words.all { w ->
                item.content.contains(w, ignoreCase = true) || item.keywords.any { it.contains(w, ignoreCase = true) }
            }
            if (!contains && !(matched.isNotEmpty() && relevant)) return@mapNotNull null
            val norm = K1 * (1 - B + B * lengths[i] / avgLen.coerceAtLeast(1.0))
            val score = matched.sumOf { t ->
                val tf = doc.getValue(t)
                idf.getValue(t) * tf * (K1 + 1) / (tf + norm)
            }
            item to score
        }.sortedByDescending { it.second }.take(limit)
    }

    private companion object {
        const val K1 = 1.2
        const val B = 0.75
        const val KEYWORD_TF = 2
        const val MIN_CORPUS = 50
        // 查询按空白分词:ChineseInput法的全角空格和Paste来的 NBSP 也算分隔
        val SPACE = Regex("[\\s\\u3000\\u00A0]+")
        // 只作用于查询词:口头的虚词两字组合,几乎每句话都有,不能单凭它们算相关
        val STOP_TERMS = setOf(
            "帮我", "给我", "一Down", "我的", "不要", "这个", "那个", "可以", "一个", "User",
            "Today", "这次", "Now", "什么", "怎么", "我们", "一些", "Take a look",
        )
    }
}

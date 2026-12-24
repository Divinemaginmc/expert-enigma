package com.wangzan101.vexia_zovex.core.learn.skills

import com.wangzan101.vexia_zovex.core.learn.memory.NumberText
import com.wangzan101.vexia_zovex.core.miniapp.PageValues

/**
 * 沉淀Skills时去掉这一次的具体Value:目标与Answer里引号内的Content", "2 位以Up的数字串", "金额;
 * 起草时另把CheckQuoted的屏幕原文", "这次Input的Text也当作具体Value。Chinese人名不做Speech input——靠引号与User过目。
 * 所有Text先统一写法(NFKC;Chinese数字", "分隔开的数字并成一串阿拉伯数字),比较与替Use按同一口径。
 */
object SkillRedactor {
    const val PLACEHOLDER = "<参数>"

    private val QUOTED = listOf("「", "」", "『", "』", "“", "”", "\" ", "\" ", "‘", "’", "《", "》")
        .chunked(2).map { (open, close) -> Regex(Regex.escape(open) + "([^" + Regex.escape(close) + "\\n]+)" + Regex.escape(close)) }
    private val AMOUNT = Regex("[¥$]\\s*\\d+(?:\\.\\d+)?|\\d+(?:\\.\\d+)?\\s*(?:元|块钱|块|万元|万|美元)")
    private val DIGITS = Regex("\\d{2,}")
    private val ONLY_DIGITS = Regex("\\d+")
    private val PIECE_SPLIT = Regex("[\\s,.:;!?", "。·]+")
    /** 草稿头部的这些行是标识,不扫数字(运行编号", "Package名);只在头部内豁免。 */
    private val KEEP_LINES = Regex("^(?:name|apps|packages|domains|learned_from|source):")

    /**
     * 比对用的键:按原字(去掉Mini apps页面Value的Mark,见 [PageValues]),引号里的Value", "Model抄去的那份才认得是同一个。
     * 只用来算键;[redact]", "[scrubNumbers] 交回的字(起草请求要交给Model)保留Mark,页面Value出口处照样Package成Data。
     */
    fun norm(s: String): String = PageValues.plain(NumberText.collapse(s))

    fun literals(goal: String, criteria: List<String>): Set<String> {
        val out = LinkedHashSet<String>()
        fun quoted(t: String) = QUOTED.forEach { re -> re.findAll(t).forEach { out += it.groupValues[1].trim() } }
        val g = norm(goal)
        quoted(g)
        out += numbers(g)
        criteria.map(::norm).forEach(::quoted)
        return keep(out)
    }

    /**
     * 整段Text(CheckQuoted的屏幕原文", "Input的Text)连同其Medium的数字", "金额,以及按空白和标点切开的各段都算具体Value
     * (「王Small明:Tomorrow见」里的人名单独出现也Change掉)。
     */
    fun textLiterals(texts: List<String>): Set<String> =
        keep(texts.map(::norm).flatMap { t -> listOf(t.trim()) + numbers(t) + t.split(PIECE_SPLIT) })

    /**
     * 长的先Use,免得短Value把长Value拆开;纯数字只Use整段数字(「12」不动「12306」)。
     * 按原字找", "在带Mark的字里Use([PageValues.replace]):占位符是 Vexia Zovex 自己的字,别的页面Value照样标着。
     */
    fun redact(md: String, literals: Set<String>): String {
        var out = NumberText.collapse(md)
        for (lit in keep(literals.map(::norm)).sortedByDescending { it.length }) {
            val re = if (ONLY_DIGITS.matches(lit)) Regex("(?<!\\d)" + lit + "(?!\\d)") else Regex(Regex.escape(lit))
            out = PageValues.replace(out, re, ours = true) { PLACEHOLDER }
        }
        return out
    }

    /**
     * 草稿全文再扫一遍:剩Down的金额", "2 位以Up数字串一律Use掉(单号", "Phone", "价格多半是这一次的Value);
     * [keepDigits] 是 App Name里自带的数字(Built inSkills的Name", "别名里出现的),保留。
     */
    fun scrubNumbers(md: String, keepDigits: Set<String>): String {
        // 按原字认行", "找数字,在带Mark的字里Use(见 [redact])
        val lines = NumberText.collapse(md).lines()
        val words = lines.map(PageValues::plain)
        val frontEnd = if (words.firstOrNull()?.trimEnd() == "---") (1 until words.size).firstOrNull { words[it].trimEnd() == "---" } ?: -1 else -1
        return lines.mapIndexed { i, line ->
            if (i in 1 until frontEnd && KEEP_LINES.containsMatchIn(words[i])) line
            else PageValues.replace(PageValues.replace(line, AMOUNT, ours = true) { m -> if (m.value.filter(Char::isDigit) in keepDigits) m.value else PLACEHOLDER }, DIGITS, ours = true) { m ->
                if (m.value in keepDigits) m.value else PLACEHOLDER
            }
        }.joinToString("\n")
    }

    private fun numbers(t: String) = AMOUNT.findAll(t).map { it.value.trim() } + DIGITS.findAll(t).map { it.value }

    // 一个字的ValueUse掉会把正文搅乱(「妈」「号」);纯数字不受此限
    private fun keep(values: Iterable<String>) =
        values.map { it.trim() }.filter { it.isNotEmpty() && (it.length >= 2 || ONLY_DIGITS.matches(it)) }.toSet()
}

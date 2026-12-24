package com.wangzan101.vexia_zovex.core.agent

/**
 * 随Tool calling写的字界面Up只当一步的Progress notesShow,Next就Use掉。Model有时把整段Answer(表格", "清单)写在这里,
 * 收尾那句只Speak「Up面表格里列出了…」:User", "Answer核对和渠道里拿到的Answer都缺了正文。
 * 一段随Calls写的字是有结构的正文([isBody]:至少两行表格行or列表项),就先Remember;
 * 交最终Answer时它的ContentAnswer里None([merge]),接在Answer前面一起交出。
 * 只认结构不认行数", "长度:随Calls写两三行Progress notes(「OnSettings。Now核对结果。」)很常见,那不是Answer的一部分。
 */
internal object AnswerCarry {
    /** 正文至少要有这么多行表格行or列表项。 */
    private const val MIN_ROWS = 2
    /** Markdown 表格行,orNone序 / 有序列表项。 */
    private val ROW = Regex("^\\s*(\\|.*\\||[-*•]\\s+\\S|\\d+(\\.\\s+|[", ")]\\s*)\\S)")
    /** 判断Answer里有None那段正文时,一行至少这么多个字才拿来比(太短的行处处都有)。 */
    private const val MIN_LINE = 6
    private val NON_TEXT = Regex("[^\\p{L}\\p{N}]+")

    fun isBody(text: String?): Boolean = text.orEmpty().lines().count { ROW.containsMatchIn(it) } >= MIN_ROWS

    /** [carried] 是Recent一段随Calls写的正文;Answer里已有它一半以Up的Content行时原样交出 [answer]。 */
    fun merge(carried: String?, answer: String): String {
        val body = carried?.trim()?.takeIf { isBody(it) } ?: return answer
        val lines = body.lines().map { it.replace(NON_TEXT, " ") }.filter { it.length >= MIN_LINE }
        val plain = answer.replace(NON_TEXT, " ")
        if (lines.isEmpty() || lines.count { it in plain } * 2 >= lines.size) return answer
        return body + "\n\n" + answer.trim()
    }
}

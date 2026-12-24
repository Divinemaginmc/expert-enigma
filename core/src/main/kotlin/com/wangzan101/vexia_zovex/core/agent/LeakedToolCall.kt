package com.wangzan101.vexia_zovex.core.agent

/**
 * Reply正文里漏出来的Tool calling:有的ReasoningServer偶尔没把Model的Tool calling解析出来,Calls原样当Text回来了。
 * 这样的Reply不是Answer,不能交给User。
 *
 * 只认常见的Tool callingMark,而且Mark后面要出现 Vexia Zovex 的某个Tools名(整词):Answer里讲这些Format本身不算。
 * 只判断,不解析也不执行Text里的Calls。
 */
internal object LeakedToolCall {
    /** Model写Tool calling时常用的Mark。 */
    private val MARKERS = listOf(
        "<tool_call>", "<function=",
        "<|python_tag|>",
        "[TOOL_CALLS]",
        "<｜tool▁calls▁begin｜>", "<｜tool▁call▁begin｜>",
        "<|tool_calls_section_begin|>", "<|tool_call_begin|>",
    )

    /**
     * [text] 里漏出了对 [toolNames] Medium某个Tools的调Time takenBack那个Tools名;None为 null。
     * 只看第一个CallsMark之后出现的Tools名,取最靠前的那个:Mark前面的话里出现 wait", "find 这类和Tools同名的词不算。
     */
    fun find(text: String, toolNames: Collection<String>): String? {
        val start = MARKERS.mapNotNull { m -> text.indexOf(m).takeIf { it >= 0 } }.minOrNull() ?: return null
        return toolNames.filter { it.isNotEmpty() }
            .mapNotNull { name -> wholeWord(name).find(text, start)?.let { name to it.range.first } }
            .minByOrNull { it.second }?.first
    }

    private fun wholeWord(name: String) = Regex("(?<![A-Za-z0-9_])" + Regex.escape(name) + "(?![A-Za-z0-9_])")
}

package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher

/**
 * User一句话里他自己的话(开局", "插话", "Answer追问", "前台核对派单的话一个口径)。LanguageNotes和Answer的Language检查只看他这次打的字([typed]);
 * Memory", "Skills的引文", "前台派单时核对的原话还认User写的批注和引的自己Speak过的话([said]),引的 Vexia Zovex 的Answer不算。
 * Mini apps页面填进派活目标的Value([PageValues])在这里一律去掉,哪个Calls方都一样(任务里", "前台", "引的自己那段里)。
 */
object UserWords {
    /**
     * [text] 是去掉屏幕Speak明后的那句(见 [UserScreenTurns]);再先后去掉Browser页的页面Speak明([ToolDispatcher.userWords])", "
     * 最前面引的那一段([QuoteMessage])和末尾的Attachments行([AttachmentLines])。都None时是原话;只引了一段", "只选了字", "只带了Attachments时为空。
     */
    fun typed(text: String, tools: ToolDispatcher): String = typed(tools.userWords(text))

    /** [typed] 之外,还认User引的自己的话和亲手写的批注。旧批注和 Vexia Zovex 原文的缩进行None法区分。 */
    fun said(text: String, tools: ToolDispatcher): String = said(tools.userWords(text))

    /**
     * 前台用的口径:前台手里NoneTools分发器,屏幕的Speak明([UserScreenMessage])和Browser页的页面Speak明([AttachedPage])都先去掉,再同 [said]。
     * 引的 Vexia Zovex 的Answer", "Attachments行都不算UserSpeak的话,前台派单时核对不过。
     */
    fun saidToDesk(text: String): String = said(AttachedPage.words(UserScreenMessage.parse(text).words))

    /** [text] 已去掉各Capabilities的Speak明。 */
    private fun typed(text: String): String = AttachmentLines.words(QuoteMessage.words(PageValues.ownWords(text)))

    private fun said(text: String): String {
        val words = PageValues.ownWords(text)
        val parsed = QuoteMessage.parseQuotes(words)
        val quotes = parsed.quotes
        return buildList {
            if (quotes != null) {
                val own = quotes.from == QuoteMessage.From.You
                for (item in quotes.items) {
                    if (own) add(item.text)
                    if (own || !item.legacyNote) add(item.note)
                }
            }
            add(AttachmentLines.words(parsed.words))
        }.filter { it.isNotBlank() }.joinToString("\n")
    }
}

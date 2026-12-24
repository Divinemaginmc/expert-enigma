package com.wangzan101.vexia_zovex.core.proactive

/**
 * User点开提醒时,Vexia Zovex 写进Conversations的那条Messages:把判为Worth a look的几条Notifications列出来。纯函数,不调Model;固定的几句话([Copy])由 App 按界面Language给。
 *
 * 这条Messages会按 Markdown Show(Conversations页和悬浮窗都是)。Notifications里的字是别人写的:一律先清洗", "截短([NoticeFilter.clean]),
 * 再把 Markdown 里有意义的符号转义掉([plain]),并且放在引号里", "不在Line start:Notifications里写的链接", "Images", "Title", "列表都只是字,
 * 点不了", "也排不了版。它交给Model时怎么对待不在这里管(见 [com.wangzan101.vexia_zovex.core.agent.NoticeTurn])。
 */
object NoticeTalk {
    /** 一条Messages里最多列几条(New的在前);多出来的只Speak还有几条。 */
    const val ITEMS_MAX = 6
    const val APP_MAX = 40
    const val TITLE_MAX = 60
    const val TEXT_MAX = 200
    const val REASON_MAX = 80

    /**
     * [app] 是按Package名从系统读的 App 名,[time] 是 App 排OKTime;[title](会话的Name)", "[text](那句话,群里的带着谁Speak的)
     * FromNotifications,[reason] 是Model写的理由。
     */
    data class Item(val app: String, val time: String, val title: String, val text: String, val reason: String)

    /** 固定的几句话:开头([intro],参数是列出的条数)", "理由那一行([reason],参数是理由)", "没列出的([more],参数是条数)", "结尾。 */
    class Copy(val intro: (Int) -> String, val reason: (String) -> String, val more: (Int) -> String, val outro: String)

    /**
     * 写OK那条Messages,和里面真列出来的条数([shown]:交进来的那些里的前几条)。只有列出来的才能记为看过:
     * 没列出来的要留着,Down次点开接着列。条数由写Messages的这里给,不让用的人另算一遍。
     */
    class Composed(val text: String, val shown: Int)

    /** [items] New的在前,列出前 [ITEMS_MAX] 条;空的时候Back null(None可Speak的)。 */
    fun compose(items: List<Item>, copy: Copy): Composed? {
        if (items.isEmpty()) return null
        val shown = items.take(ITEMS_MAX)
        val text = buildString {
            append(copy.intro(shown.size))
            shown.forEachIndexed { i, it ->
                append("\n\n")
                // 第一行:哪个 App", "哪个会话(Notifications的Title:人", "群,or「到账Notifications」这类)", "几点
                val title = field(it.title, TITLE_MAX)
                append("**").append(i + 1).append(". ").append(field(it.app, APP_MAX))
                if (title.isNotEmpty()) append(" · ").append(title)
                if (it.time.isNotBlank()) append(" · ").append(field(it.time, APP_MAX))
                append("**")
                // 第二行:那句话(群里的带着是谁Speak的)
                val text = field(it.text, TEXT_MAX)
                if (text.isNotEmpty()) append('\n').append('“').append(text).append('”')
                val reason = field(it.reason, REASON_MAX)
                if (reason.isNotEmpty()) append('\n').append(copy.reason(reason))
            }
            if (items.size > shown.size) append("\n\n").append(copy.more(items.size - shown.size))
            append("\n\n").append(copy.outro)
        }
        return Composed(text, shown.size)
    }

    private fun field(s: String, max: Int): String = plain(NoticeFilter.clean(s, max))

    // Markdown 里会起作用的符号(CommonMark 加Up表格", "Delete线):前面加反斜杠就只是字
    private const val SPECIAL = "\\`*_[]<>&~#|"

    /** 把 [s] 里 Markdown 有意义的符号转义掉;[s] 应当已经是一行(清洗过)。 */
    fun plain(s: String): String = buildString(s.length + 8) {
        for (ch in s) {
            if (ch in SPECIAL) append('\\')
            append(ch)
        }
    }
}

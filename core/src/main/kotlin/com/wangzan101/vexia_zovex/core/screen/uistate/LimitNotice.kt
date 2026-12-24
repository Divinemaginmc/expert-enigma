package com.wangzan101.vexia_zovex.core.screen.uistate

/**
 * 动作之后界面UpNew出现的「到Up限了」的Speak法:Today的次数用完了", "Actions太频繁", "Tomorrow再来一类。
 * 只认动作之后才出现的短Text(Notes条", "弹窗", "页面弹框的话):动作前就在屏Up的(Speak明Text", "帮助页)不算,
 * 长段落不算。不按网站", "App 认,只按Speak法认。
 */
object LimitNotice {
    /** 比对时去掉空白", "不分LargeSmall写。 */
    val WORDS = listOf(
        "次数已用完", "次数用完", "机会已用完", "额度已用完", "已达Up限", "已达到Up限", "达到Up限", "超过Up限", "超出Up限",
        "Tomorrow再来", "明日再来", "Tomorrow再试", "明日再试", "Actions过于频繁", "Actions太频繁", "Actions频繁", "请求过于频繁", "访问过于频繁",
        "limitreached", "reachedthelimit", "reachedyourlimit", "reachedthedailylimit", "reachedyourdailylimit", "dailylimit",
        "tryagaintomorrow", "comebacktomorrow", "toomanyrequests", "doingthattoooften",
    )

    /** 「已达到CommunicationUp限」「超过每日投递Up限」这样Medium间夹着几个字的Speak法。 */
    private val REACHED = Regex("(已达|达到|超过|超出)[^，,。.!！?？]{0,6}Up限")

    /** 算「短Text」的Up限(去掉空白后的字数):Notes条", "弹窗里的一两句话。 */
    private const val MAX_CHARS = 120

    /** [before] 是动作前的一屏(读不到为 null,这时屏Up的都算New出现的);BackNew出现的那句话,None为 null。 */
    fun find(before: ScreenSnapshot?, after: ScreenSnapshot?): String? {
        after ?: return null
        val earlier = before?.let(::texts).orEmpty().map(::compact).toSet()
        return texts(after).firstOrNull { t ->
            val c = compact(t)
            c.length <= MAX_CHARS && c !in earlier && (WORDS.any { it in c } || REACHED.containsMatchIn(c))
        }?.trim()
    }

    private fun texts(s: ScreenSnapshot): List<String> =
        s.elements.filter { !it.editable && !it.hint && it.name.isNotBlank() }.map { it.name } + listOfNotNull(s.web?.dialog?.message)

    private fun compact(t: String) = t.filterNot(Char::isWhitespace).lowercase()
}

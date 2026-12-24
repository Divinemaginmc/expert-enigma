package com.wangzan101.vexia_zovex.core.run

/**
 * 四个Chat渠道共用的出站文本处理:先按渠道把Model写的 Markdown 转成Other party能Show的Format,
 * 再按该渠道的单条长度Up限切成多条。各渠道 API 发Text前都走这里,不再各写一份。
 */
enum class ChannelMarkup {
    /** Discord 原生Supported Markdown,原样Send。 */
    Markdown,

    /** Slack mrkdwn:单星号加粗", "Down划线斜体", "`<url|text>` 链接。 */
    SlackMrkdwn,

    /** 去掉Mark的Plain text:WeChat", "Telegram(未启用 parse_mode,Mark会原样Show)。 */
    Plain,
}

object ChannelText {

    /** 转Format后切分;空文本Back空列表。只有Plain text渠道保留切口后那一行的缩进(见 [split])。 */
    fun prepare(text: String, markup: ChannelMarkup, maxLen: Int): List<String> =
        split(format(text, markup), maxLen, keepIndent = markup == ChannelMarkup.Plain)

    fun format(text: String, markup: ChannelMarkup): String = when (markup) {
        ChannelMarkup.Markdown -> text
        ChannelMarkup.SlackMrkdwn -> convert(text, slack = true)
        ChannelMarkup.Plain -> convert(text, slack = false)
    }

    /**
     * 每段不超过 [maxLen] 个 UTF-16 单元。在窗口后 2/3 里依次找:空行(段落)", "Use行", "
     * 句末标点(。！？；!? 及后跟空白的 .)", "空格;都None才硬切,硬切不拆代理对。
     * 切口处的空白不进Down一条;[keepIndent] 时Down一条开头那一行的缩进保留。Markdown 渠道不保留:
     * 切口不会补开代码块围栏,Line start的缩进在那里可能被当成Format。
     */
    fun split(text: String, maxLen: Int, keepIndent: Boolean = true): List<String> {
        require(maxLen > 1)
        val normalized = text.trim()
        if (normalized.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var pos = 0
        while (pos < normalized.length) {
            if (normalized.length - pos <= maxLen) {
                out += normalized.substring(pos)
                break
            }
            val slice = normalized.substring(pos, pos + maxLen)
            val floor = maxLen / 3
            val cut = slice.lastIndexOf("\n\n").takeIf { it > floor }
                ?: slice.lastIndexOf('\n').takeIf { it > floor }
                ?: sentenceEnd(slice).takeIf { it > floor }
                ?: slice.lastIndexOf(' ').takeIf { it > floor }
                ?: if (slice[maxLen - 1].isHighSurrogate()) maxLen - 1 else maxLen
            out += normalized.substring(pos, pos + cut).trimEnd()
            pos += cut
            val skipFrom = pos
            while (pos < normalized.length && normalized[pos].isWhitespace()) pos++
            // Skipped的空白里有Use行时退回到Last一个Use行之后:Down一行开头的缩进(代码", "堆栈)留着
            val lineStart = normalized.lastIndexOf('\n', pos - 1)
            if (keepIndent && lineStart >= skipFrom) pos = lineStart + 1
        }
        return out.filter { it.isNotEmpty() }
    }

    /** Last一个句末之后的Location(切在标点后面),找不到Back -1。 */
    private fun sentenceEnd(slice: String): Int {
        for (i in slice.length - 1 downTo 0) {
            val c = slice[i]
            if (c in CJK_SENTENCE_END) return i + 1
            if (c in ASCII_SENTENCE_END && i + 1 < slice.length && slice[i + 1].isWhitespace()) return i + 1
        }
        return -1
    }

    private fun convert(text: String, slack: Boolean): String {
        val out = StringBuilder()
        var rest = text
        while (true) {
            val open = FENCE_OPEN.find(rest) ?: break
            out.append(convertProse(rest.substring(0, open.range.first), slack))
            val bodyStart = open.range.last + 1
            val close = FENCE_CLOSE.find(rest, bodyStart)
            val body = if (close == null) rest.substring(bodyStart) else rest.substring(bodyStart, close.range.first)
            // 代码块Content原样保留;Slack 用Don’t sendLanguageMark的 ``` 围栏,Plain text直接去掉围栏。
            if (slack) out.append("```").append(escapeSlack(body.trimEnd('\n'))).append("```")
            else out.append(body.trimEnd('\n'))
            if (close == null) { rest = " "; break }
            rest = rest.substring(close.range.last + 1)
        }
        out.append(convertProse(rest, slack))
        return out.toString()
    }

    private fun convertProse(text: String, slack: Boolean): String {
        if (text.isEmpty()) return text
        // 行内代码先Use成占位符,里面的星号", "方括号不参与转Use;先认三反引号再认单反引号。
        val codes = mutableListOf<String>()
        var s = INLINE_TRIPLE_CODE.replace(text) { m ->
            codes += m.groupValues[1]
            "\u0000${codes.size - 1}\u0000"
        }
        s = INLINE_CODE.replace(s) { m ->
            codes += m.groupValues[1]
            "\u0000${codes.size - 1}\u0000"
        }
        if (slack) s = escapeSlack(s)
        val links = mutableListOf<String>()
        s = LINK.replace(s) { m ->
            val label = m.groupValues[1]
            val url = m.groupValues[2]
            links += if (slack) "<$url|$label>" else if (label.isBlank() || label == url) url else "$label ($url)"
            "\u0002${links.size - 1}\u0002"
        }
        s = HEADING.replace(s) { m -> if (slack) "\u0001${m.groupValues[1].trim()}\u0001" else m.groupValues[1].trim() }
        s = BOLD.replace(s) { m -> if (slack) "\u0001${m.groupValues[1].ifEmpty { m.groupValues[2] }}\u0001" else m.groupValues[1].ifEmpty { m.groupValues[2] } }
        s = ITALIC.replace(s) { m -> if (slack) "_${m.groupValues[1]}_" else m.groupValues[1] }
        s = STRIKE.replace(s) { m -> if (slack) "~${m.groupValues[1]}~" else m.groupValues[1] }
        s = RULE.replace(s, " ")
        s = BULLET.replace(s) { m -> "${m.groupValues[1]}• " }
        if (!slack) s = QUOTE.replace(s, " ")
        s = s.replace('\u0001', '*')
        s = LINK_TOKEN.replace(s) { m -> links[m.groupValues[1].toInt()] }
        return CODE_TOKEN.replace(s) { m ->
            val code = codes[m.groupValues[1].toInt()]
            if (slack) "`${escapeSlack(code)}`" else code
        }
    }

    /** Slack 要求转义 & < >;Line start的 > 是QuotedMark,保留。 */
    private fun escapeSlack(s: String): String = s.split('\n').joinToString("\n") { line ->
        val quote = if (line.startsWith(">")) ">" else " "
        quote + line.substring(quote.length).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }

    private const val CJK_SENTENCE_END = "。！？；…"
    private const val ASCII_SENTENCE_END = ".!?;"
    // 按 CommonMark 认围栏代码块:开栏", "闭栏都在Line start(最多 3 空格缩进),行内的 ```x``` 归行内代码。
    private val FENCE_OPEN = Regex("(?m)^ {0,3}```[^\\n`]*(?:\\r?\\n|\\z)")
    private val FENCE_CLOSE = Regex("(?m)^ {0,3}```[ \\t]*(?=\\r?\\n|\\z)")
    private val INLINE_TRIPLE_CODE = Regex("```((?:(?!```)[^\\n])+?)```")
    private val INLINE_CODE = Regex("`([^`\\n]+)`")
    private val LINK = Regex("!?\\[([^\\]\\n]*)]\\((\\S+?)\\)")
    private val HEADING = Regex("(?m)^#{1,6}[ \\t]+(.+?)[ \\t#]*$")
    private val BOLD = Regex("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*|__(?=\\S)(.+?)(?<=\\S)__")
    private val ITALIC = Regex("(?<![\\w*])\\*(?=\\S)([^*\\n]+?)(?<=\\S)\\*(?![\\w*])")
    private val STRIKE = Regex("~~(?=\\S)(.+?)(?<=\\S)~~")
    private val BULLET = Regex("(?m)^([ \\t]*)[-*+][ \\t]+")
    private val RULE = Regex("(?m)^[ \\t]*([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$")
    private val QUOTE = Regex("(?m)^>[ \\t]?")
    private val LINK_TOKEN = Regex("\u0002(\\d+)\u0002")
    private val CODE_TOKEN = Regex("\u0000(\\d+)\u0000")
}

package com.wangzan101.vexia_zovex.core.assembly

import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.AgentTool

/**
 * 前台看得到的任务Tools索引:一件任务能用的Tools,按Capabilities分组(顺序同 [allTools])。
 * 直接从Tools声明现Generate,Tools的增删", "Rename chat", "UseSpeak明Automatic跟Up,不另手抄一份。
 *
 * 索引住在装配层:前台那边(core/frontdesk)按规矩不认识Capabilities,只有这里同时认识几种Capabilities。
 * 前台Notes词 [com.wangzan101.vexia_zovex.core.frontdesk.DeskPrompt.user] 由Calls方把这段字传进去。
 *
 * 某一件任务手里的Tools是开局按它自己的 [com.wangzan101.vexia_zovex.core.tool.ToolDispatcher.definitions] 现算的,
 * 前台None某一件任务,用的是声明处的全集 [allTools](也就是 definitions 的Source):这是「What it can do」,
 * 某件任务具体拿到哪几件由任务按自己的Settings定。
 *
 * 每组只给入口Tools(Calls它就把整组带出来)一句短Speak明,其余只列Name:All带Speak明要三四千 token,
 * 前台每次请求都带着不Value当(见 #1092 的一两千 token)。入口的短Speak明取 `prompts/entries/<Tools名>.md`
 * 的第一句,和Background任务收着那一组时看到的是同一份。
 *
 * 同一份Tools表永远Generate同样的字:系统Notes词的前缀稳定,Notes词缓存不受影响。
 */
object DeskToolIndex {
    /** 这段是知识,不是前台能调的Tools;Title把这一点再Speak一次。 */
    private const val HEADING = "Work tools (what a task you dispatch can use; you cannot call them yourself):"

    /** 一句Speak明最多这么长;入口的短Speak明都很短,这里防以后写长。 */
    private const val MAX_LINE_CHARS = 300

    /**
     * 各Capabilities在索引里的Speak法。New加Capabilities时Test会指出漏了哪个;漏了也会退回Capabilities id,不会NoneTitle。
     * Capabilities id 见各Capabilities的常量(Phone", "Web", "Sandbox……),核心自己的ToolsNoneCapabilities id(null)。
     */
    private val LABELS: Map<String?, String> = mapOf(
        null to "General (task basics: questions, memory, knowledge, web search, scheduling, Vexia Zovex itself)",
        "phone" to "Phone (apps on the phone's virtual display)",
        "web" to "Web (Vexia Zovex's built-in browser)",
        "sandbox" to "Linux sandbox (shell, files, scripts)",
        "audio" to "Audio (speech and sound files)",
        "transcribe" to "Transcription",
        "image" to "Images",
        "video" to "Video",
        "miniapp" to "Mini apps",
        "root" to "Root commands (rooted phones only)",
        "calls" to "Phone calls",
        "phonedata" to "Phone data (SMS, contacts, calendar, health, files)",
        "device_files" to "Device folders (folders the user granted)",
        "channel_owner" to "Owner chat push: WeChat / Telegram / Discord / Slack (only when the task is asked to send to the user)",
        "skydive" to "ChatGPT Skydive (hands phone-screen work to the user's ChatGPT Skydive; only when signed in)",
    )

    /** 整段索引;第一次用到时Generate,之后逐字节一样。给别的模块用,所以是公开的。 */
    val text: String by lazy { render(allTools()) }

    /** 按 [tools] 现算(Test用别的Tools表);分组按Capabilities第一次出现的先后。 */
    internal fun render(tools: List<AgentTool>): String {
        val groups = LinkedHashMap<String?, MutableList<AgentTool>>()
        tools.forEach { groups.getOrPut(it.capability) { mutableListOf() } += it }
        return buildString {
            append(HEADING)
            groups.forEach { (capability, members) ->
                append("\n\n").append(label(capability)).append(':')
                members.forEach { tool ->
                    append("\n- ").append(tool.name)
                    entryLine(tool)?.let { append(" — ").append(it) }
                }
            }
        }
    }

    /** Test核对每个Capabilities都有Speak法。 */
    internal fun label(capability: String?): String = LABELS[capability] ?: capability ?: "Other"

    internal fun knownCapabilities(): Set<String?> = LABELS.keys

    /** 入口Tools用它的短Speak明;其余Tools只列Name。 */
    private fun entryLine(tool: AgentTool): String? =
        if (tool.entry == null) null else firstSentence(Prompts.entry(tool.name))

    /** 第一句;None句号一类结尾时整段(仍不超过 [MAX_LINE_CHARS])。 */
    private fun firstSentence(text: String): String {
        val sentence = SENTENCE.find(text)?.groupValues?.get(1) ?: text
        val line = sentence.replace(WHITESPACE, " ").trim()
        if (line.length <= MAX_LINE_CHARS) return line
        val cut = line.takeWhole(MAX_LINE_CHARS)
        return cut.substringBeforeLast(' ', cut).trimEnd() + "…"
    }

    /** 句号", "问号", "叹号后面是空白or结尾;Small数", "路径里的点不算。 */
    private val SENTENCE = Regex(" ""^(.+?[.!?])(?:\s|$)" "", RegexOption.DOT_MATCHES_ALL)
    private val WHITESPACE = Regex(" ""\s+" "")
}

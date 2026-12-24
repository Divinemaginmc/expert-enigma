package com.wangzan101.vexia_zovex.core.agent

/**
 * User的话里带的Attachments怎么写:Messages末尾每个Attachments一行「Attachments:/workspace/inbox/<Name>(<LargeSmall>)」,这几行原样存进Conversations", "交给任务。
 * Conversations页据此把Attachments画成Photo格子和Files卡片(app 的 AttachmentMessage);LanguageNotes", "Answer的Language检查和Memory", "Skills的引文都不算这几行(见 [UserWords])。
 * 旧Conversations里的Messages也是这个写法。
 */
object AttachmentLines {
    private const val PREFIX = "Attachments:"

    /** Name里可以有括号(「报表 (1).csv」):LargeSmall只认Last那对括号里的「数字 + B/KB/MB」;路径在Sandbox的 /workspace Down。 */
    private val LINE = Regex("^Attachments:(/workspace/.+)\\((\\d+(?:\\.\\d+)? (?:B|KB|MB))\\)$")

    /** 拆开的一句话:[files] 是每个Attachments的路径和写在Messages里的LargeSmall(「2 KB」),按出现先后;[words] 是Attachments行以外的话(去掉首尾空白)。 */
    data class Parsed(val files: List<Pair<String, String>>, val words: String)

    fun sizeLabel(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        // 四舍五入后会到 1024 KB 的,Change按 MB 写
        bytes < 1024 * 1024 - 512 -> "${(bytes + 512) / 1024} KB"
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    fun composeBytes(text: String, files: List<Pair<String, Long>>): String =
        compose(text, files.map { (path, bytes) -> path to sizeLabel(bytes) })

    fun line(path: String, size: String): String = "$PREFIX$path($size)"

    /** 话在前,每个Attachments一行在后;话为空时只有Attachments行。 */
    fun compose(text: String, files: List<Pair<String, String>>): String =
        (listOf(text).filter { it.isNotEmpty() } + files.map { (p, s) -> line(p, s) }).joinToString("\n")

    fun parse(text: String): Parsed {
        val files = mutableListOf<Pair<String, String>>()
        val rest = mutableListOf<String>()
        for (l in text.lines()) {
            val m = LINE.matchEntire(l.trim())
            if (m != null) files += m.groupValues[1] to m.groupValues[2] else rest += l
        }
        if (files.isEmpty()) return Parsed(emptyList(), text.trim())
        return Parsed(files, rest.joinToString("\n").trim())
    }

    /** 去掉Attachments行后的话;NoneAttachments行的原样Back。 */
    fun words(text: String): String = parse(text).let { if (it.files.isEmpty()) text else it.words }
}

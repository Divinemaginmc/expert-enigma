package com.wangzan101.vexia_zovex.core.prompt

import java.util.concurrent.ConcurrentHashMap

/**
 * 随 App 发布的Notes词,都在资源Directory prompts/ Down,分层见 prompts/README.md:
 * system/ 身份(L0)", "capabilities/ 各Capabilities一段(L1)", "tools/ 每个Tools的Speak明", "feedback/ Tools与主循环给Model的反馈", "
 * roles/ 内部角色(列Standard", "Check", "描述", "定位……)。
 * Text里的 {{name}} 由Calls方填;漏填的直接报错,不把占位符发给Model。
 */
object Prompts {
    private val cache = ConcurrentHashMap<String, String>()

    /** 资源原文(去掉首尾空白)。 */
    fun read(path: String): String = cache.getOrPut(path) {
        checkNotNull(Prompts::class.java.getResourceAsStream("/prompts/$path")) { "missing prompts/$path" }
            .bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
    }

    fun system(name: String): String = read("system/$name.md")

    fun capability(name: String): String = read("capabilities/$name.md")

    fun role(name: String): String = read("roles/$name.md")

    /** 入口Tools那一组收着时的短Speak明(prompts/entries/<Tools名>.md)。 */
    fun entry(tool: String): String = read("entries/$tool.md")

    /** 一个Tools发给Model的Speak明(prompts/tools/<file>.md),填OK占位符。 */
    fun tool(file: String, vararg vars: Pair<String, Any?>): String = fill(read("tools/$file.md"), vars.toMap())

    /** 一遍替Use:填进去的Value(屏Up的字", "User的话)里即使有 {{…}} 也原样保留。 */
    fun fill(template: String, vars: Map<String, Any?>): String = PLACEHOLDER.replace(template) { m ->
        val k = m.groupValues[1]
        check(k in vars) { "unfilled placeholder {{$k}} in: ${template.take(80)}" }
        vars[k].toString()
    }

    private val PLACEHOLDER = Regex("\\{\\{([a-z0-9_]+)\\}\\}")
}

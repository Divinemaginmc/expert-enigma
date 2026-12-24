package com.wangzan101.vexia_zovex.core.miniapp

import com.wangzan101.vexia_zovex.core.model.TokenEstimate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** 渲染给Model的查询结果：[text] 首行列名，之后一行一条；[shown] 条进了 [text]，共 [total] 条。 */
data class RenderedRows(val text: String, val shown: Int, val total: Int, val truncated: Boolean)

/**
 * Read only SQL 的事前检查和结果渲染。
 * 检查只是第一道关：真正写不进去由Read onlyConnection保证，这里负责尽早给出看得懂的Refuse原因。
 */
object ReadOnlySql {
    private val FORBIDDEN = Regex(
        "(?<![A-Za-z0-9_$])(ATTACH|DETACH|PRAGMA|INSERT|UPDATE|DELETE|REPLACE|CREATE|DROP|ALTER|VACUUM|REINDEX)(?![A-Za-z0-9_$])",
        RegexOption.IGNORE_CASE,
    )
    private val FIRST_WORD = Regex("^[A-Za-z0-9_$]+")
    private const val INTERNAL = "_vexia_zovex_"
    private const val MAX_VALUE_CHARS = 200

    /** null 表示可以执行；否则是错误码 multiple_statements / not_select / forbidden_keyword / internal_table。 */
    fun check(sql: String): String? {
        // 字面量", "标识符or块注释没关Up：语句本身就不完整，不放行
        val scanned = strip(sql) ?: return "not_select"
        val code = scanned.code.trim().removeSuffix(";").trimEnd()
        if (';' in code) return "multiple_statements"
        val first = FIRST_WORD.find(code)?.value?.uppercase()
        if (first != "SELECT" && first != "WITH") return "not_select"
        if (FORBIDDEN.containsMatchIn(code)) return "forbidden_keyword"
        // 引号里的Content也算：SQLite 认 '_vexia_zovex_log'", ""_vexia_zovex_log" 作表名，pragma_table_info('_vexia_zovex_log') 也能读结构；
        // 字面量里写 _vexia_zovex_（如 LIKE '%_vexia_zovex_%'）跟着被拒，可以接受，注释不算
        if ((listOf(code) + scanned.quoted).any { INTERNAL in it.lowercase() }) return "internal_table"
        return null
    }

    /** [code] 是去掉注释", "单引号字面量和双引号标识符（都Use成空格）后的语句；[quoted] 是单", "双引号里的Content。 */
    private class Scanned(val code: String, val quoted: List<String>)

    /** 按 SQLite 的词法去掉 `--` 行注释", "块注释", "单引号字面量和双引号标识符（两个引号连写是转义）；有没关Up的Back null。 */
    private fun strip(sql: String): Scanned? {
        val code = StringBuilder(sql.length)
        val quoted = mutableListOf<String>()
        var i = 0
        while (i < sql.length) {
            val c = sql[i]
            when {
                c == '-' && sql.startsWith("--", i) -> {
                    val end = sql.indexOf('\n', i)
                    // 行注释到Line end为止，Use行本身留着
                    i = if (end < 0) sql.length else end
                    code.append(' ')
                }
                c == '/' && sql.startsWith("/*", i) -> {
                    val end = sql.indexOf("*/", i + 2)
                    if (end < 0) return null
                    i = end + 2
                    code.append(' ')
                }
                c == '\'' || c == '"' -> {
                    val body = StringBuilder()
                    var j = i + 1
                    while (true) {
                        if (j >= sql.length) return null
                        if (sql[j] == c) {
                            if (j + 1 < sql.length && sql[j + 1] == c) {
                                body.append(c)
                                j += 2
                                continue
                            }
                            break
                        }
                        body.append(sql[j])
                        j++
                    }
                    quoted += body.toString()
                    i = j + 1
                    code.append(' ')
                }
                else -> {
                    code.append(c)
                    i++
                }
            }
        }
        return Scanned(code.toString(), quoted)
    }

    /**
     * 渲染成紧凑表格：首行列名用 ` | ` 连，之后一行一条；最多 [maxRows] 行，整段约不超过 [maxTokens] token。
     * 单个Value超过 200 字截断加 `…`；Value里的Use行写成 `\n`，不打乱一行一条。
     */
    fun render(rows: ActionResult.Rows, maxRows: Int = 50, maxTokens: Int = 2_000): RenderedRows {
        val header = rows.columns.joinToString(" | ")
        val text = StringBuilder(header)
        var tokens = TokenEstimate.of(header)
        var shown = 0
        for (row in rows.rows.take(maxRows)) {
            val line = "\n" + row.joinToString(" | ") { cell(it) }
            // 逐行累加的估算只会比整段估算略High，不会超出预算
            val cost = TokenEstimate.of(line)
            if (tokens + cost > maxTokens) break
            text.append(line)
            tokens += cost
            shown++
        }
        val total = maxOf(rows.total, rows.rows.size)
        return RenderedRows(text.toString(), shown, total, truncated = shown < total)
    }

    /** JSON null Show为空；字符串", "数字", "布尔ShowContent本身；对象", "数组Show紧凑 JSON。 */
    private fun cell(v: JsonElement): String {
        val raw = when (v) {
            is JsonNull -> " "
            is JsonPrimitive -> v.content
            else -> v.toString()
        }
        val flat = raw.replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n")
        if (flat.length <= MAX_VALUE_CHARS) return flat
        var cut = MAX_VALUE_CHARS
        // 不把一个代理对劈成两半
        if (flat[cut - 1].isHighSurrogate()) cut--
        return flat.substring(0, cut) + "…"
    }
}

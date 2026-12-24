package com.wangzan101.vexia_zovex.core.miniapp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/**
 * 列Value转Use：动作参数（JSON）→ 库里存的Value，库里的Value → 给界面和Model的 JSON（设计稿 §6.3）。
 * 存法：money 整数分", "time 毫秒", "date yyyy-MM-dd", "bool 0/1", "json 紧凑文本", "file data/files/ Down的相对路径。
 * JSON null 一律存 NULL；必填由动作检查，这里不管。
 */
object Values {
    /**
     * 把 [v] 转成 [col] 列要存的Value。Error时Messages是一句英文", "以列名 [name] 开头，如 `amount: expected a number`。
     * time 的 ISO 本地Time按 [zone] 解释，"now" 取 [nowMs]；date 的 "today" 是 [zone] 里 [nowMs] 那天。
     */
    fun toDb(name: String, col: ColumnDecl, v: JsonElement, nowMs: Long, zone: ZoneId): Result<Any?> {
        if (v is JsonNull) return Result.success(null)
        if (col.type == ColType.json) return Result.success(Json.encodeToString(JsonElement.serializer(), v))
        val p = v as? JsonPrimitive
        val text = p?.content?.trim()
        val value: Any? = when (col.type) {
            ColType.text -> p?.content
            ColType.number -> text?.let(::decimal)?.toDouble()?.takeIf { it.isFinite() }
            // 按十进制原文Use算到分，避免 1.005 这类二进制误差；用 scaleByPowerOfTen 只ChangeSmall数位，
            // movePointRight 会把负的Small数位补成整数（1e100000000 时就是Up亿位）
            ColType.money -> text?.let(::decimal)?.let { roundToLong(it.scaleByPowerOfTen(2)) }
            ColType.bool -> when (text) {
                "true", "1" -> 1L
                "false", "0" -> 0L
                else -> null
            }
            ColType.time -> text?.let { time(it, nowMs, zone) }
            ColType.date -> text?.let { date(it, nowMs, zone) }
            ColType.enum -> text?.takeIf { p.isString && it in col.values }
            ColType.ref -> text?.let(::decimal)?.let { runCatching { it.longValueExact() }.getOrNull() }
            ColType.file -> text?.takeIf { p.isString && isRelativePath(it) }
            ColType.json -> error("handled above")
        }
        return if (value != null) Result.success(value) else Result.failure(IllegalArgumentException("$name: ${expected(col)}"))
    }

    /** 库里的Value转回 JSON；money Output元，bool Output true/false，json 解析回原结构。类型对不Up（旧Data）时按原Value给出。 */
    fun fromDb(col: ColumnDecl, v: Any?): JsonElement = when {
        v == null -> JsonNull
        col.type == ColType.money && v is Number -> JsonPrimitive(v.toLong() / 100.0)
        col.type == ColType.bool && v is Number -> JsonPrimitive(v.toLong() != 0L)
        (col.type == ColType.time || col.type == ColType.ref) && v is Number -> JsonPrimitive(v.toLong())
        col.type == ColType.number && v is Number -> JsonPrimitive(v.toDouble())
        col.type == ColType.json && v is String ->
            runCatching { Json.parseToJsonElement(v) }.getOrElse { JsonPrimitive(v) }
        v is Number -> JsonPrimitive(v)
        v is ByteArray -> JsonPrimitive("<${v.size} bytes>")
        else -> JsonPrimitive(v.toString())
    }

    /**
     * 别人库里已经存着的Value（Imported data.db）按写入时的同一套 [toDb] 再过一遍：先按存法还原成动作参数会给的Look，
     * 再转成要存的Value。存储类型不对", "枚举不在选项里", "bool 不是 0/1", "Dateor JSON 写坏了", "Files路径越界都Error；
     * Date还得已经是规范写法（库里的 "today" 不是Date）。Messages和 [toDb] 一样以列名 [name] 开头。
     */
    fun fromStored(name: String, col: ColumnDecl, v: Any?): Result<Any?> {
        if (v == null) return Result.success(null)
        val input: JsonElement? = when (col.type) {
            ColType.text, ColType.date, ColType.enum, ColType.file -> (v as? String)?.let(::JsonPrimitive)
            ColType.json -> (v as? String)?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
            // 存的是分，还原成元的十进制原文，免得经过 Double 丢精度
            ColType.money -> (v as? Long)?.let { JsonPrimitive(BigDecimal.valueOf(it, 2).toPlainString()) }
            ColType.number -> (v as? Number)?.let(::JsonPrimitive)
            ColType.bool, ColType.time, ColType.ref -> (v as? Long)?.let(::JsonPrimitive)
        }
        val fail = { Result.failure<Any?>(IllegalArgumentException("$name: ${expected(col)}")) }
        if (input == null) return fail()
        // 时刻和Date都已是存法，用不到"Now"和Time zone；固定成 0 和 UTC，结果不随Device变
        val out = toDb(name, col, input, 0L, ZoneOffset.UTC)
        return if (col.type == ColType.date && out.getOrNull() != v) fail() else out
    }

    /**
     * 列声明的缺省ValueUse成库里存的Value；没写缺省Value为 null。缺省Value本身不合法（如 enum Change了 values）
     * 时抛 IllegalArgumentException，迁移靠这个整体回滚。"today" 按 [zone] 算。
     */
    fun defaultOf(col: ColumnDecl, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Any? =
        col.default?.let { toDb("default", col, it, nowMs, zone).getOrThrow() }

    /**
     * [col] 的缺省Value是否随写入的时刻变（time 的 "now"", ""today"，date 的 "today"）。不另列关键词：
     * 按两个不同的时刻各Use算一次，和 [time]", "[date] 认的写法同源，那边多认一个Speak法这里Automatic跟Up。
     * 缺省Value不合法时和 [defaultOf] 一样抛。
     */
    fun defaultDependsOnNow(col: ColumnDecl, zone: ZoneId): Boolean =
        col.default != null && defaultOf(col, 0L, zone) != defaultOf(col, TWO_DAYS_MS, zone)

    /** [defaultDependsOnNow] 比的第二个时刻：隔开两天，"today" 在任何Time zone都落到另一天。 */
    private const val TWO_DAYS_MS = 2 * 86_400_000L

    private fun expected(col: ColumnDecl): String = when (col.type) {
        ColType.text -> "expected a string"
        ColType.number, ColType.money -> "expected a number"
        ColType.bool -> "expected true, false, 0 or 1"
        ColType.time -> "expected milliseconds, \"now\", a local time like 2026-11-30T12:00, a date like 2026-11-30 or \"today\" "
        ColType.date -> "expected a date like 2026-11-30 or \"today\" "
        ColType.enum -> "expected one of ${col.values.joinToString(", ")}"
        ColType.ref -> "expected an integer row id"
        ColType.file -> "expected a relative path under data/files/"
        ColType.json -> "expected JSON"
    }

    /** 数字or数字字符串；NaN", "Infinity 这类 BigDecimal 不认，正OK拒掉。 */
    private fun decimal(s: String): BigDecimal? = s.toBigDecimalOrNull()

    /**
     * 四舍五入成 Long，放不Down时为 null。先按数量级挡掉：1e100000000 这种短字符串直接 setScale
     * 会造出Up亿位的整数（卡几十秒再内存溢出），1e-100000000 则要除以 10 的Up亿次方。
     */
    private fun roundToLong(d: BigDecimal): Long? {
        val intDigits = d.precision() - d.scale()
        return when {
            intDigits > 19 -> null
            // 绝对ValueSmall于 0.1，四舍五入必是 0
            intDigits < 0 -> 0L
            else -> runCatching { d.setScale(0, RoundingMode.HALF_UP).longValueExact() }.getOrNull()
        }
    }

    /**
     * 只有Date（2026-12-01", ""today"）的Value：给Time列时它Speak的是那一整天。Calls方据此把Up界放到那天Until（[ActionEngine] 的过滤）；
     * 不是字符串or带了时刻时为 null。
     */
    fun dayOnly(v: JsonElement, nowMs: Long, zone: ZoneId): LocalDate? {
        val s = (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: return null
        if (s == "today") return Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return runCatching { LocalDate.parse(s) }.getOrNull()
    }

    /**
     * 时刻：毫秒", ""now"", "ISO 本地Time（按 [zone]）or带Time zone的Time；Date和时刻Medium间写空格也收，只给Date（or "today"）时是那天 0 点。
     * Time参数", "Date参数都经这里，Model和界面常见的几种写法一处收齐。
     */
    private fun time(s: String, nowMs: Long, zone: ZoneId): Long? {
        if (s == "now") return nowMs
        // Date列认 "today"，Time列也认：和只给Date一样，是Today 0 点
        if (s == "today") return Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        decimal(s)?.let { return roundToLong(it) }
        instant(s, zone)?.let { return it }
        return runCatching { LocalDate.parse(s).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()
    }

    /** ISO 写法的时刻（本地按 [zone]，or带Time zone）；「2026-11-30 12:00」这样Medium间是空格的", "「9:00」这样一位数的Small时也认。不是时刻为 null。 */
    private fun instant(s: String, zone: ZoneId): Long? {
        val iso = DATE_TIME.matchEntire(s)?.let { "${it.groupValues[1]}T${it.groupValues[2].padStart(2, '0')}${it.groupValues[3]}" } ?: s
        return try {
            LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            // 带Time zone的写法（2026-11-30T04:00:00Z", "+08:00）也收
            runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
        }
    }

    /** Date：yyyy-MM-dd", ""today"，or一个时刻（取它在 [zone] 里是哪天）。 */
    private fun date(s: String, nowMs: Long, zone: ZoneId): String? {
        if (s == "today") return Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()
        runCatching { LocalDate.parse(s).toString() }.getOrNull()?.let { return it }
        return instant(s, zone)?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString() }
    }

    /** Date", "分隔（T or空格）", "Small时", "其余；一位数的Small时补成两位，LocalDateTime 只认两位。 */
    private val DATE_TIME = Regex(" ""(\d{4}-\d{2}-\d{2})(?:T| +)(\d{1,2})(:\d{2}.*)" "")

    /** 只收 data/files/ Down的相对路径：不能以 / 开头，不能有 .. 段or空段。 */
    private fun isRelativePath(s: String): Boolean =
        s.isNotEmpty() && !s.startsWith("/") && '\\' !in s && s.split('/').none { it.isEmpty() || it == "." || it == ".." }
}

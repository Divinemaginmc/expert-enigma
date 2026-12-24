package com.wangzan101.vexia_zovex.i18n

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/**
 * 界面UpShow钟点的统一How-tos:取界面Language的短TimeFormat,再Use成系统Settings的 12/24 hours制,Up午/Down午放哪边跟Language走。
 * 只管给人看的Text;日志", "Files名", "给Model看的Time不走这里。
 */
object ClockFormat {
    /** 系统此刻是不是 24 hours制。App 启动时装Up读系统Settings的实现;单测里Default 24 hours制。 */
    @Volatile
    var uses24Hour: () -> Boolean = { true }

    /** [locale] 的钟点Format,Use成 [use24Hour] 要的Small时制;[withSeconds] 时带秒。引号里的字面Text(如加拿Large法语的 'h')原样保留。 */
    fun timePattern(locale: Locale, use24Hour: Boolean, withSeconds: Boolean = false): String {
        val base = DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, IsoChronology.INSTANCE, locale)
        val hasDayPeriod = unquoted(base).any { it in DAY_PERIOD }
        val out = StringBuilder()
        var quoted = false
        var i = 0
        while (i < base.length) {
            val ch = base[i]
            if (ch == '\'') {
                quoted = !quoted
                out.append(ch)
                i++
                continue
            }
            if (quoted) {
                out.append(ch)
                i++
                continue
            }
            var j = i
            while (j < base.length && base[j] == ch) j++
            when (ch) {
                in HOURS -> out.append(
                    when {
                        use24Hour -> "HH"
                        (ch == 'h' || ch == 'K') && j - i >= 2 -> "hh"
                        else -> "h"
                    },
                )
                in DAY_PERIOD -> if (!use24Hour) out.append('a')
                'm' -> out.append(base, i, j).append(if (withSeconds) ":ss" else " ")
                else -> out.append(base, i, j)
            }
            i = j
        }
        val pattern = out.toString().trim { it.isWhitespace() || Character.isSpaceChar(it) }
        return when {
            use24Hour || hasDayPeriod -> pattern
            dayPeriodLeads(locale) -> "a$pattern"
            else -> "$pattern a"
        }
    }

    fun formatTime(time: LocalTime, use24Hour: Boolean, locale: Locale, withSeconds: Boolean = false): String =
        DateTimeFormatter.ofPattern(timePattern(locale, use24Hour, withSeconds), locale).format(time)

    /** 某一刻在 [zone] 的钟点,按界面Language和系统Small时制写。 */
    fun clock(atMs: Long, zone: ZoneId = ZoneId.systemDefault(), withSeconds: Boolean = false): String =
        formatTime(Instant.ofEpochMilli(atMs).atZone(zone).toLocalTime(), uses24Hour(), uiLocale(), withSeconds)

    /** 「2026-03-05 Down午3:20」:Date用数字,钟点按 [clock]。 */
    fun dateTime(atMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        "${DATE.format(Instant.ofEpochMilli(atMs).atZone(zone))} ${clock(atMs, zone)}"

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val HOURS = setOf('h', 'H', 'k', 'K')
    private val DAY_PERIOD = setOf('a', 'b', 'B')

    /** Medium日韩的 12 Small时制把Up午/Down午写在前面(「Up午9:05」)。只在这种LanguageDefault 24 hours制", "要补Up午/Down午时用。 */
    private fun dayPeriodLeads(locale: Locale) = locale.language in setOf("zh", "ja", "ko")

    internal fun unquoted(pattern: String): String =
        pattern.split('\'').filterIndexed { i, _ -> i % 2 == 0 }.joinToString(" ")
}

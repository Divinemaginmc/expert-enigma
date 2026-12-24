package com.wangzan101.vexia_zovex.core.learn.memory

import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import java.text.Normalizer

/**
 * 数字的统一写法,Memory校验与Skills脱敏共用:全角转半角,3 个以Up连写的Chinese数字逐字转成阿拉伯数字
 * (十百千去掉:两边用同一转Use,比较时一致即可),数字之间的空格", "连字符", "点", "逗号去掉
 * (「138 0013 8000」「1,234」「一三八零零一三八零零零」都变成一串数字)。
 * 各种Language里的十进制数字先归一成 ASCII,阿拉伯语", "波斯语界面Up的数字和拉丁数字才算同一个Value。
 */
internal object NumberText {
    private val CN_DIGIT = mapOf('零' to '0', '〇' to '0', '一' to '1', '二' to '2', '三' to '3', '四' to '4',
        '五' to '5', '六' to '6', '七' to '7', '八' to '8', '九' to '9')
    val CN_RUN = Regex("[零〇一二三四五六七八九十百千]{3,}")
    private val SEPARATED = Regex("\\d(?:[\\s\\-.,]*\\d)+")
    private const val MIN_SEPARATED = 3

    /**
     * Mini apps页面Value的Mark（见 [PageValues]）不挡数字：按原字找", "在带Mark的字里Use，Use完的字还要交给Model时页面Value照样标着
     * （NFKC 不动这两个Format字符）。
     */
    fun collapse(s: String): String {
        val t = PageValues.replace(asciiDigits(Normalizer.normalize(s, Normalizer.Form.NFKC)), CN_RUN) { m ->
            m.value.mapNotNull { CN_DIGIT[it] }.joinToString(" ").ifEmpty { m.value }
        }
        return PageValues.replace(t, SEPARATED) { m ->
            val digits = m.value.filter(Char::isDigit)
            if (digits.length >= MIN_SEPARATED) digits else m.value
        }
    }

    /** NFKC 只管全角;阿拉伯-印度", "波斯等别的十进制数字(Nd)也要落到 ASCII,否则 [SEPARATED] 的 \d 认不出它们。 */
    private fun asciiDigits(s: String): String = buildString(s.length) {
        for (c in s) {
            append(if (Character.getType(c) == Character.DECIMAL_DIGIT_NUMBER.toInt()) '0' + Character.digit(c, 10) else c)
        }
    }
}

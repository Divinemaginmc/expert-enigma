package com.wangzan101.vexia_zovex.selfcheck

import java.util.Locale

/**
 * 自检认自检页Up的Text时用的比法。Reading the screen给的Text不一定和页面Up写的一字不差:按钮Default会被系统主题Show成全Large写,
 * Reading the screen读到的就是Large写;空白也可能多一个", "少一个,or者Use成不断行空格。所以先把两边都规整一遍再比:
 * 前后空白去掉", "Medium间的空白并成一个普通空格", "LargeSmall写不分。
 */
internal object SelfCheckText {
    private val SPACES = Regex("[\\s\\p{Z}]+")

    /**
     * 把任意十进制数字变体统一成 ASCII 数字:阿拉伯-印度数字(٠-٩)", "Extensions阿拉伯-印度数字(۰-۹)", "全角数字等。
     * Reading the screen给的Text在阿拉伯语等Language里会把数字按本地写法报回来,而页面模板和别处代码按 ASCII 数字算,不统一就认不Up。
     */
    fun digitsToAscii(s: String): String = buildString(s.length) {
        for (c in s) {
            val d = Character.digit(c, 10)
            append(if (d >= 0) ('0' + d) else c)
        }
    }

    fun normalize(s: String): String = digitsToAscii(s).replace(SPACES, " ").trim().uppercase(Locale.ROOT).lowercase(Locale.ROOT)

    fun same(a: String, b: String): Boolean = normalize(a) == normalize(b)

    fun contains(text: String, part: String): Boolean = normalize(text).contains(normalize(part))

    /**
     * 带一个数字的Text(「点了 %d 次」「计时 %d」「第 %d 行」)。[template] 是把数字Use成 [sentinel] 后的整句;
     * 认的时候数字前后两段照Up面的比法比,Medium间只能是数字。
     */
    class Numbered(template: String, sentinel: String) {
        private val parts = normalize(template).split(normalize(sentinel))

        fun matches(s: String): Boolean {
            if (parts.size != 2) return false
            val (head, tail) = parts
            val n = normalize(s)
            if (n.length <= head.length + tail.length || !n.startsWith(head) || !n.endsWith(tail)) return false
            return n.substring(head.length, n.length - tail.length).all(Char::isDigit)
        }
    }
}

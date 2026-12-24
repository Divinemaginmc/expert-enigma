package com.wangzan101.vexia_zovex.core.model

import java.lang.Character.UnicodeScript

/**
 * Model给的Name(ConversationsTitle", "派出去的任务名", "Personal Assistant的任务名……)都过这一关:不像Name就不收,绝不截一段凑数。
 *
 * Model偶尔不起Name,而是Answer", "解释orRefuse那句话(「抱歉，我None法直接Open您DeviceUp的Settings……」);把这种Reply截到Up限存Down,
 * Name就成了半句Answer,还一直挂在列表", "卡片Up。所以:取第一行有字的,去掉两头的引号", "「Title:」前缀和结尾标点,
 * 超过Up限的不收(Name不会这么长,长成这样Speak明它没在起Name)。不收时由Calls方退回:起TitleUseNext matchModel", "都不行就不记
 * (界面用第一句话);任务名退回User的原话。
 */
object ModelName {
    /** ConversationsTitle:Medium日韩文 16 字,其余 40 字符(含任何Medium日韩Text就按 16)。 */
    val Title = Limit(16, 40)

    /** 派出去的一件事的Name:卡片", "汇报Up一行放得Down。 */
    val Task = Limit(24, 60)

    data class Limit(val cjk: Int, val alphabetic: Int) {
        fun of(name: String): Int = if (hasCjk(name)) cjk else alphabetic
    }

    private val PREFIX = Regex("^(Title|Name|任务名|title|name)\\s*[:：]\\s*", RegexOption.IGNORE_CASE)
    private val WRAP = "\"'“”‘’「」『』《》`*#".toSet()
    private val TAIL = "。.!！?？,，;；:：", " ".toSet()

    /** 收Down [raw] 当Name;空的", "超过 [limit] 的为 null。 */
    fun accept(raw: String?, limit: Limit): String? {
        var t = raw?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        t = t.replace(PREFIX, " ")
        t = t.trim { it in WRAP || it.isWhitespace() }.trimEnd { it in TAIL }.trim { it in WRAP || it.isWhitespace() }
        if (t.isBlank() || t.length > limit.of(t)) return null
        return t
    }

    /** 按码点认Text体系,含兼容汉字和基本多文种平面以外的汉字。 */
    private fun hasCjk(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            when (UnicodeScript.of(codePoint)) {
                UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.HANGUL -> return true
                else -> Unit
            }
            index += Character.charCount(codePoint)
        }
        return false
    }
}

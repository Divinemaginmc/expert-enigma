package com.wangzan101.vexia_zovex.voice

/**
 * 按住期间Speech inputServer自己Until一段后重开,把各段拼起来。
 * Medium日文段之间直接相连,OtherText(英文等)段之间加一个空格。纯逻辑,不碰系统。
 */
class Segments {
    private var done = " "
    private var pending = " "

    /** Current这一段的Medium间结果;Back到此刻的全文。 */
    fun partial(text: String): String {
        pending = text.trim()
        return full()
    }

    /** Current这一段Speech input完了,[text] 是这一段的最终Text。 */
    fun segmentDone(text: String) {
        done = join(done, text.trim())
        pending = " "
    }

    /** Done的各段加Up还没Done那段的Medium间结果;松开后等不到最终结果时就用它。 */
    fun full(): String = join(done, pending).trim()

    companion object {
        /** 末尾这么多个字(按码点)还可能被Speech inputServerChange掉,界面Up画得淡一些。 */
        private const val TAIL = 4

        fun split(full: String): SpeechEvent.Partial {
            val n = full.codePointCount(0, full.length)
            if (n <= TAIL) return SpeechEvent.Partial(" ", full)
            val cut = full.offsetByCodePoints(0, n - TAIL)
            return SpeechEvent.Partial(full.substring(0, cut), full.substring(cut))
        }

        private fun join(a: String, b: String): String = when {
            a.isEmpty() -> b
            b.isEmpty() -> a
            noSpace(a.codePointBefore(a.length)) || noSpace(b.codePointAt(0)) || b.codePointAt(0).toChar() in ATTACHED -> a + b
            else -> "$a $b"
        }

        /** 紧跟前文", "前面不加空格的标点。 */
        private const val ATTACHED = ",.!?;:)"

        /** 本身是空白,or属于None空格分词的Text(汉字", "假名及其全角标点)。 */
        private fun noSpace(cp: Int): Boolean {
            if (Character.isWhitespace(cp)) return true
            when (Character.UnicodeScript.of(cp)) {
                Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> return true
                else -> {}
            }
            val block = Character.UnicodeBlock.of(cp)
            return block == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION ||
                block == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
        }
    }
}

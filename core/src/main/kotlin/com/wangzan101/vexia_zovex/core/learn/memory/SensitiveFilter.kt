package com.wangzan101.vexia_zovex.core.learn.memory

import com.wangzan101.vexia_zovex.core.run.record.Redactor
import java.text.Normalizer
import java.time.DateTimeException
import java.time.LocalDate

/**
 * Memory与Skills草稿的敏感信息关卡:命Medium就不存。
 * Phone号", "Address", "生日", "家人Nickname不在此列——它们是办事常用的事实。
 */
object SensitiveFilter {
    private const val KEYWORDS =
        "支付Password|Password|口令|CAPTCHA|校验码|动态码|安全码|安全问题|" +
            "(?<![A-Za-z])(?:password|passcode|passwd|cvv|cvc|verification code|security code|security question|one-time code)(?![A-Za-z])"
    // 这两个词太短,常见于普通英文(pinned", "hotpot),只在后面跟数字时才算
    private const val DIGIT_KEYWORDS = "(?<![A-Za-z])(?:pin|otp)(?![A-Za-z])"
    private const val GAP = "[\\s:：=,，是为叫]{0,4}(?:(?:is|was|are)\\s+)?"
    private const val OWNER = "\\s*(?:就是|是|为)(?:我的|我|User的)?\\s*"
    // 关键词和Password之间Package着一层的引号
    private const val OPEN_QUOTE = "[\"'“‘「『]"
    private const val CLOSE_QUOTE = "[\"'”’」』]"
    // Password里的符号:ASCII 可见字符,除字母", "数字和引号(撇号是英文缩写 don't / can't 的一部分,不算)
    private const val SYMBOL = "[!#-&(-/:-@\\[-`{-~]"
    /**
     * 带符号的一段Password:字母or数字开头,夹着符号,字母数字合计至少 4 个", "至少 1 个字母(P@ssw0rd", "Abc@1234", "my_pass123)。
     * 不以字母数字开头的不算（`$DB_PASSWORD`", "`<your-password>` 是变量和占位符）;None字母的不算(「Password为 12-32 位」)。
     * 各项都用前瞻看,本体只认开头那一个字母数字。
     */
    private const val SYMBOL_SECRET =
        "(?=(?:$SYMBOL*[A-Za-z0-9]){4})(?=[A-Za-z0-9$SYMBOL]*[A-Za-z])[A-Za-z0-9](?=[A-Za-z0-9]*$SYMBOL)"

    // 关键词与 4 位以Up数字/字母串之间只Allow很短的Connection(「是」「:」「 is 」),免得一句普通话里的数字被误判
    private val KEYWORD_RULES = listOf(
        Regex("(?:$KEYWORDS)$GAP[A-Za-z0-9]{4,}", RegexOption.IGNORE_CASE),
        Regex("(?<![A-Za-z0-9])[A-Za-z0-9]{4,}$OWNER(?:$KEYWORDS)", RegexOption.IGNORE_CASE),
        Regex("$DIGIT_KEYWORDS$GAP[0-9]{4,}", RegexOption.IGNORE_CASE),
        Regex("(?<![A-Za-z0-9])[0-9]{4,}$OWNER$DIGIT_KEYWORDS", RegexOption.IGNORE_CASE),
        // Package在引号里的", "带符号的Password:Up面前两条只认紧跟关键词的连续字母数字,这两种写法漏过去
        Regex("(?:$KEYWORDS)$GAP$OPEN_QUOTE[A-Za-z0-9]{4,}", RegexOption.IGNORE_CASE),
        Regex("(?<![A-Za-z0-9])[A-Za-z0-9]{4,}$CLOSE_QUOTE$OWNER(?:$KEYWORDS)", RegexOption.IGNORE_CASE),
        Regex("(?:$KEYWORDS)$GAP$OPEN_QUOTE?$SYMBOL_SECRET", RegexOption.IGNORE_CASE),
        Regex("(?<![A-Za-z0-9])(?=(?:$SYMBOL*[A-Za-z0-9]){4})(?=[A-Za-z0-9$SYMBOL]*[A-Za-z])[A-Za-z0-9](?:[A-Za-z0-9]*$SYMBOL)+[A-Za-z0-9$SYMBOL]*$CLOSE_QUOTE?$OWNER(?:$KEYWORDS)", RegexOption.IGNORE_CASE),
    )
    private val ID_NUMBER = Regex("(?<![0-9])[1-9][0-9]{16}[0-9Xx](?![0-9A-Za-z])")
    // 数字之间Allow单个空格or连字符(卡号常分组书写)
    private val CARD_LIKE = Regex("(?<![0-9])[0-9](?:[ -]?[0-9]){12,18}(?![0-9])")
    private val SPACES = Regex("\\s+")
    private val ID_WEIGHTS = intArrayOf(7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2)
    private const val ID_CHECK = "10X98765432"

    /** 命Medium的类别名(`api_key`|`id_number`|`card_number`|`password`);未命Medium null。 */
    fun hit(text: String): String? {
        // 全角数字字母", "兼容字符先统一;关键词规则再对去掉空白的文本查一遍(「CAPTCHA 1 2 3 4」)
        val t = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val compact = SPACES.replace(t, " ")
        return when {
            Redactor.text(t) != t -> "api_key"
            ID_NUMBER.findAll(t).any { validId(it.value) } -> "id_number"
            CARD_LIKE.findAll(t).any { luhn(it.value.filter(Char::isDigit)) } -> "card_number"
            KEYWORD_RULES.any { it.containsMatchIn(t) || it.containsMatchIn(compact) } -> "password"
            else -> null
        }
    }

    /** 出生Date段是真实Date,末位符合 ISO 7064 MOD 11-2。 */
    private fun validId(id: String): Boolean {
        val birth = try {
            LocalDate.of(id.substring(6, 10).toInt(), id.substring(10, 12).toInt(), id.substring(12, 14).toInt())
        } catch (e: DateTimeException) {
            return false
        }
        if (birth.year < 1900) return false
        val sum = (0 until 17).sumOf { (id[it] - '0') * ID_WEIGHTS[it] }
        return ID_CHECK[sum % 11] == id[17].uppercaseChar()
    }

    private fun luhn(digits: String): Boolean {
        if (digits.length !in 13..19) return false
        var sum = 0
        digits.reversed().forEachIndexed { i, c ->
            var d = c - '0'
            if (i % 2 == 1) { d *= 2; if (d > 9) d -= 9 }
            sum += d
        }
        return sum % 10 == 0
    }
}

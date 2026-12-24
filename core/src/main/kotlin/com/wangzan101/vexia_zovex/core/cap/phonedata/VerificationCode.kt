package com.wangzan101.vexia_zovex.core.cap.phonedata

/**
 * 从一条短信里找CAPTCHA:先找「CAPTCHA/校验码/动态码/code/OTP」这类字旁边的 4–8 位数字(前后都认);
 * None这类字的短信不算CAPTCHA短信。phone_data_read kind=sms_code 用它挑出最New一条CAPTCHA短信。
 */
object VerificationCode {
    private const val WORDS = "CAPTCHA|校验码|动态码|动态Password|确认码|安全码|Sign in码|verification code|security code|one-time code|passcode|code|OTP"
    private val keyword = Regex("(?:$WORDS)", RegexOption.IGNORE_CASE)
    private val after = Regex("(?:$WORDS)[^0-9]{0,12}?(?<![0-9])([0-9]{4,8})(?![0-9])", RegexOption.IGNORE_CASE)
    private val before = Regex("(?<![0-9])([0-9]{4,8})(?![0-9])[^0-9]{0,12}?(?:$WORDS)", RegexOption.IGNORE_CASE)
    private val number = Regex("(?<![0-9])([0-9]{4,8})(?![0-9])")

    fun find(body: String): String? {
        if (!keyword.containsMatchIn(body)) return null
        after.find(body)?.let { return it.groupValues[1] }
        before.find(body)?.let { return it.groupValues[1] }
        return number.find(body)?.groupValues?.get(1)
    }
}

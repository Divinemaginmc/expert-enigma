package com.wangzan101.vexia_zovex.core.cap.phonedata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerificationCodeTest {
    /** 常见写法:码在关键字后面", "前面,Medium英文都认;None关键字的短信不算。 */
    @Test
    fun findsCodeNextToTheKeyword() {
        assertEquals("482913", VerificationCode.find("【淘宝】CAPTCHA482913，用于Sign in，5分钟内有效。"))
        assertEquals("7731", VerificationCode.find("【某银行】您的动态码为：7731，请勿泄露。"))
        assertEquals("590214", VerificationCode.find("590214是您的Sign inCAPTCHA，10分钟内有效【美团】"))
        assertEquals("123456", VerificationCode.find("Your verification code is 123456. It expires in 10 minutes."))
        assertEquals("88231", VerificationCode.find("G-88231 is your Google code."))
        assertNull(VerificationCode.find("【Delivery】您的Package裹已到 12 号柜，取件请到 3 栋。"))
    }

    /** 账户尾号", "Time这些别的数字不抢CAPTCHA。 */
    @Test
    fun prefersTheNumberByTheKeywordOverOtherNumbers() {
        assertEquals("246810", VerificationCode.find("【招商】尾号1234的账户Sign inCAPTCHA246810，2025年有效。"))
    }
}

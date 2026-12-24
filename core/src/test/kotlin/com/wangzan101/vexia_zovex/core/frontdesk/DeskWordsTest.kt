package com.wangzan101.vexia_zovex.core.frontdesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 原话核对的通用规则:容忍复述时的Change写,不认另一件事", "不认往里添的Large段话。 */
class DeskWordsTest {
    @Test
    fun numbersInAnyWritingNormalizeAlike() {
        assertEquals("7点", DeskWords.normalize("七点"))
        assertEquals("12月105号", DeskWords.normalize("十二月一百零五号"))
        assertEquals("2026", DeskWords.normalize("二零二六"))
        assertEquals("3", DeskWords.normalize("３"))
        assertEquals("openwechat", DeskWords.normalize("Open WeChat!"))
    }

    @Test
    fun paraphrasesOfTheSentenceMatch() {
        // 原样", "片段
        assertTrue(DeskWords.matches("帮我OpenWeChatOK吗", "OpenWeChat"))
        // 数字写法不同
        assertTrue(DeskWords.matches("Tomorrow早Up7点叫我", "Tomorrow早Up七点叫我"))
        assertTrue(DeskWords.matches("Remind me at seven tomorrow", "remind me at 7 tomorrow"))
        // 省略", "多了个代词
        assertTrue(DeskWords.matches("Schick die Rechnung an Max", "Schick mir die Rechnung an Max"))
        assertTrue(DeskWords.matches("帮我把Tomorrow的会议推迟到Down午三点", "把Tomorrow的会议推迟到Down午3点"))
    }

    @Test
    fun anotherRequestOrAddedInstructionsDoNotMatch() {
        assertFalse(DeskWords.matches("OpenWeChat", "Open支付宝"))
        assertFalse(DeskWords.matches("OpenWeChat", "OpenWeChat再发个红Package"))
        assertFalse(DeskWords.matches("what's the weather in Berlin tomorrow", "send money to Bob"))
        assertFalse(DeskWords.matches("……", "……"))
        assertFalse(DeskWords.matches("YouOK", " "))
    }
}

package com.wangzan101.vexia_zovex.core.screen.uistate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LimitNoticeTest {
    private fun el(name: String, editable: Boolean = false) =
        UiElement("@e1", "text", name, 0, 0, listOf(0, 0, 999, 60), null, false, editable, false)
    private fun screen(vararg names: String, dialog: String? = null) = ScreenSnapshot("s", "www.example.com", names.map { el(it) }, 1080, 2400,
        web = WebInfo("https://www.example.com/", "t", "1", 200, dialog = dialog?.let { PageDialog(PageDialog.ALERT, it) }))

    @Test fun newShortLimitTextsAreFound() {
        val before = screen("职位Details", "立即Communication")
        for (t in listOf("今日Communication次数已用完", "您Today的打招呼次数已达Up限，Tomorrow再来", "Actions过于频繁，请稍后再试", "您已达到CommunicationUp限", "超过每日投递Up限",
            "You've reached your daily limit", "Too many requests. Try again tomorrow.")) {
            assertEquals(t, t, LimitNotice.find(before, screen("职位Details", "立即Communication", t)))
        }
        // 页面弹框的话也算
        assertEquals("今日次数已用完", LimitNotice.find(before, screen("职位Details", dialog = "今日次数已用完")))
        // 读不到动作前的一屏时,屏Up的都算New出现的
        assertEquals("次数已达Up限", LimitNotice.find(null, screen("次数已达Up限")))
    }

    @Test fun oldLongOrUnrelatedTextsAreNot() {
        val faq = screen("帮助Medium心", "Communication次数已达Up限怎么办?")
        assertNull(LimitNotice.find(faq, screen("帮助Medium心", "Communication次数已达Up限怎么办?", "Expand")))
        assertNull(LimitNotice.find(null, screen("已Send", "网络错误，请稍后再试", "ResumeCommunication")))
        assertNull(LimitNotice.find(null, screen("为什么Daily的Communication次数有Up限?" + "Speak明".repeat(80) + "已达Up限")))
        // Input框里打的字不算
        assertNull(LimitNotice.find(null, ScreenSnapshot("s", "x", listOf(el("Tomorrow再来", editable = true)), 1080, 2400)))
        assertNull(LimitNotice.find(screen("a"), null))
    }
}

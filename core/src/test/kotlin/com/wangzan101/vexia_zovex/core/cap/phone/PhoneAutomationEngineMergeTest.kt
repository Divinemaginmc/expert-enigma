package com.wangzan101.vexia_zovex.core.cap.phone

import org.junit.Assert.assertEquals
import org.junit.Test

/** 文本收集两屏合并:同一条气泡的「已读」/ Time两屏顺序不同时,Content行对得Up就不重复接。 */
class PhoneAutomationEngineMergeTest {
    private fun content(xs: List<String>) = xs.map { it.replace("​", " ").trim() }.filter { it.length > 2 && !Regex(" ""\d{1,2}:\d{2}" "").matches(it) }

    // 第一屏:最Down面那条「TomorrowDown午有位子吗」的「已读」排在Time后面
    private val first = listOf("12/17(三)", "Think订两位", "​", "已读", "9:25", "OK帮您保留", "​", "已读", "11:01", "TomorrowDown午有位子吗", "​", "已读", "13:51")
    // 第二屏:往Down滚了一点,同一条的「已读」被排到了Content前面
    private val second = listOf("OK帮您保留", "​", "已读", "11:01", "已读", "TomorrowDown午有位子吗", "​", "13:51", "12/18(四)", "三点可以吗", "​", "16:31")

    @Test fun statusLinesInADifferentOrderDoNotDoubleTheChat() {
        val merged = PhoneAutomationEngine.appendPage(first, second)
        assertEquals(listOf("12/17(三)", "Think订两位", "OK帮您保留", "TomorrowDown午有位子吗", "12/18(四)", "三点可以吗"), content(merged))
    }

    @Test fun prependIsSymmetric() {
        assertEquals(content(PhoneAutomationEngine.appendPage(first, second)), content(PhoneAutomationEngine.prependPage(second, first)))
    }

    /** 「OK」看着像Status行,但Up一屏None:是NewMessages,不能丢。 */
    @Test fun aNewShortMessageAfterTheOverlapIsKept() {
        val a = listOf("Tomorrow几点开会", "Down午三点可以吗", "已读", "16:31")
        val b = listOf("Tomorrow几点开会", "Down午三点可以吗", "16:31", "已读", "OK", "16:32", "那到时候见")
        assertEquals(a + listOf("OK", "16:32", "那到时候见"), PhoneAutomationEngine.appendPage(a, b))
        val older = listOf("那就这样", "嗯", "Tomorrow几点开会", "已读", "Down午三点可以吗", "16:31")
        val newer = listOf("Tomorrow几点开会", "Down午三点可以吗", "已读", "16:31", "再见啦")
        assertEquals(listOf("那就这样", "嗯") + newer, PhoneAutomationEngine.prependPage(newer, older))
    }

    @Test fun exactOverlapAndSingleLineMatchUnchanged() {
        assertEquals(listOf("a1", "b1", "c1", "d1"), PhoneAutomationEngine.appendPage(listOf("a1", "b1", "c1"), listOf("b1", "c1", "d1")))
        val acc = listOf("第一条Messages", "已读", "第二条Messages", "9:01")
        val page = listOf("第二条Messages", "已读", "第三条Messages")
        assertEquals("只有 1 行Content相同不算重叠,照旧整段接", acc + page, PhoneAutomationEngine.appendPage(acc, page))
    }
}

package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Conversations页那一轮Down面留页的那一行:还开着", "关了(带原因orDon’t send),和剩余Time的Speak法。 */
class KeptPageCopyTest {
    @get:Rule val texts = EnglishTexts()

    private val page = KeptPage(1, "c1", "r1", "Play课程", "course.example.com", null, null, 0, 7_200_000)
    private fun ex(runId: String?, kept: String? = null, closed: String? = null) =
        Exchange("Play课程", emptyList(), ExchangeStatus.Done("OK了", null), live = false, runId = runId, keptPage = kept, keptPageClosed = closed)

    @Test fun rowFollowsTheLivePageAndTheTurnRecord() {
        assertEquals(KeptRow.Live(page), KeptRow.of(ex("r1", kept = "course.example.com"), page))
        // 刚收尾", "那一轮还没读回留页的Records时,照样按此刻留着的那一页Show
        assertEquals(KeptRow.Live(page), KeptRow.of(ex("r1"), page))
        assertEquals(KeptRow.Closed("expired"), KeptRow.of(ex("r1", kept = "course.example.com", closed = "expired"), null))
        // 别的一轮留的页不挂到这一轮Down面
        assertEquals(KeptRow.Closed(null), KeptRow.of(ex("r0", kept = "a.example.com"), page))
        assertNull(KeptRow.of(ex("r2"), page))
        assertNull(KeptRow.of(ex(null), null))
    }
}

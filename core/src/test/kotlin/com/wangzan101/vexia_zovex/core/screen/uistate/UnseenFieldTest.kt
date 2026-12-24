package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.prompt.Feedback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnseenFieldTest {
    private fun line(text: String, top: Int, left: Int = 100) = VisibleTextLine(text, listOf(left, top, left + 400, top + 40))

    private val chat = listOf(line("张三", 50), line("Tomorrow见", 200))

    @Test fun typedTextNewlyOnScreenMatches() {
        val after = chat + line("OK, 我 7 点到", 850)
        assertEquals(Verification.MATCH, UnseenField.verify("OK,我7点到", chat, after, changed = true))
        // 标点", "空格认得不一样也算
        assertEquals(Verification.MATCH, UnseenField.verify("OK，我 7 点到。", chat, after, changed = false))
    }

    @Test fun textAlreadyOnScreenMustAppearOnceMore() {
        // Type前ChatRecords里就有「Tomorrow见」:只出现那一次不算打进去了
        assertEquals(Verification.UNKNOWN, UnseenField.verify("Tomorrow见", chat, chat + line("Other", 850), changed = true))
        assertEquals(Verification.MATCH, UnseenField.verify("Tomorrow见", chat, chat + line("Tomorrow见", 850), changed = true))
    }

    @Test fun longTextIsCheckedByItsEnds() {
        val typed = "TodayDown午三点在公司楼Down的咖啡店见面可以吗"
        // OCR 把Medium间认错了一个字,还拆成了两行
        val after = chat + line("TodayDown午三点在公司楼Down", 800) + line("的咖非店见面可以吗", 850)
        assertEquals(Verification.MATCH, UnseenField.verify(typed, chat, after, changed = true))
        assertEquals(Verification.UNKNOWN, UnseenField.verify(typed, chat, chat + line("TodayDown午三点", 800), changed = true))
    }

    @Test fun nothingChangedIsMismatchOnlyWhenBothReadsAgree() {
        assertEquals(Verification.MISMATCH, UnseenField.verify("YouOK", chat, chat, changed = false))
        // 读不到字时不猜
        assertEquals(Verification.UNKNOWN, UnseenField.verify("YouOK", null, chat, changed = false))
        assertEquals(Verification.UNKNOWN, UnseenField.verify("YouOK", chat, null, changed = false))
        assertEquals(Verification.UNKNOWN, UnseenField.verify("YouOK", chat, chat, changed = true))
        // 全是表情", "标点:None能比的字
        assertEquals(Verification.UNKNOWN, UnseenField.verify("👍!!", chat, chat + line("👍", 850), changed = true))
    }

    @Test fun keyboardLinesAreIgnored() {
        val ime = listOf(0, 600, 999, 999)
        val keyboard = line("YouOK", 700)
        assertEquals(chat, UnseenField.outside(chat + keyboard, ime))
        assertEquals(chat + keyboard, UnseenField.outside(chat + keyboard, null))
        // 候选词条里的字不能当成框里的字
        assertEquals(Verification.UNKNOWN, UnseenField.verify("YouOK", chat, UnseenField.outside(chat + keyboard, ime), changed = true))
    }

    @Test fun pastedWithoutKeyboardIsReportedLikeWithIt() {
        val after = chat + line("OK", 850)
        for (keyboardUp in listOf(false, true)) {
            val r = UnseenField.typed("OK", chat, after, changed = true, keyboardUp = keyboardUp) as ActionResult.Ok
            assertEquals(Verification.MATCH, r.verification)
            assertEquals(Feedback["type.unseen_pasted"], r.hint)
        }
        // 变了但找不到这段字:不猜,照样交出
        val unknown = UnseenField.typed("OK", chat, chat + line("别的", 850), changed = true, keyboardUp = false) as ActionResult.Ok
        assertEquals(Verification.UNKNOWN, unknown.verification)
    }

    @Test fun nothingChangedWithoutKeyboardAsksToTapTheBoxFirst() {
        val r = UnseenField.typed("OK", chat, chat, changed = false, keyboardUp = false) as ActionResult.Failed
        assertEquals("no_focus", r.reason)
        assertEquals(Feedback["type.unseen_not_focused"], r.hint)
        // 弹着Input法时焦点确实在框Up:照旧报没打进去,由InputToolsSpeak
        val up = UnseenField.typed("OK", chat, chat, changed = false, keyboardUp = true) as ActionResult.Ok
        assertEquals(Verification.MISMATCH, up.verification)
    }

    @Test fun clearingWithoutKeyboardThatChangedNothingAsksToTapFirst() {
        val failed = UnseenField.cleared(ActionResult.Ok(changed = false), keyboardUp = false) as ActionResult.Failed
        assertEquals("no_focus", failed.reason)
        assertEquals(Feedback["clear.unseen_not_focused"], failed.hint)
        for ((changed, keyboardUp) in listOf(true to false, false to true, true to true)) {
            val r = UnseenField.cleared(ActionResult.Ok(changed = changed), keyboardUp) as ActionResult.Ok
            assertEquals(Feedback["clear.unseen_cleared"], r.hint)
        }
        val error = ActionResult.Failed("action_failed")
        assertTrue(UnseenField.cleared(error, keyboardUp = false) === error)
    }

    @Test fun atAPointNothingChangedMeansThePointDidNotTakeTheText() {
        for (keyboardUp in listOf(false, true)) {
            val r = UnseenField.typed("OK", chat, chat, changed = false, keyboardUp = keyboardUp, atPoint = true) as ActionResult.Failed
            assertEquals(UnseenField.POINT_NOT_TYPED, r.reason)
            assertEquals(Feedback["type.point_not_typed"], r.hint)
        }
        val ok = UnseenField.typed("OK", chat, chat + line("OK", 850), changed = true, keyboardUp = false, atPoint = true) as ActionResult.Ok
        assertEquals(Verification.MATCH, ok.verification)
        val cleared = UnseenField.cleared(ActionResult.Ok(changed = false), keyboardUp = true, atPoint = true) as ActionResult.Failed
        assertEquals(UnseenField.POINT_NOT_TYPED, cleared.reason)
        assertEquals(UnseenField.POINT_NOT_TYPED, (UnseenField.tapSwitched("com.example.web") as ActionResult.Failed).reason)
    }
}

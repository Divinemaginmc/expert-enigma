package com.wangzan101.vexia_zovex.core.screen.uistate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenDiagnosisTest {
    private fun facts(
        hasWindow: Boolean = true, readable: Int = 10, changing: Boolean = false, black: List<Boolean> = listOf(false, false),
        texts: List<String> = listOf("Settings", "WLAN"), password: Boolean = false,
    ) = ScreenFacts("com.x", hasWindow, readable, changing, black, texts, password)

    @Test fun normalScreen() {
        val c = ScreenDiagnosis.classify(facts())
        assertEquals(ScreenState.NORMAL, c.state); assertFalse(c.needsHuman)
    }

    @Test fun blankWithoutWindowOrElements() {
        assertEquals(ScreenState.BLANK, ScreenDiagnosis.classify(facts(hasWindow = false, readable = 0, black = emptyList())).state)
        val c = ScreenDiagnosis.classify(facts(readable = 0, texts = emptyList()))
        assertEquals(ScreenState.BLANK, c.state); assertFalse(c.needsHuman)
    }

    @Test fun unreadableWindowIsNotNoWindow() {
        val none = ScreenFacts(null, false, 0, false, emptyList(), emptyList(), false, anyWindow = false)
        assertEquals(ScreenDiagnosis.NO_WINDOW, ScreenDiagnosis.classify(none).cause)
        assertEquals(ScreenDiagnosis.UNREADABLE_WINDOW, ScreenDiagnosis.classify(none.copy(anyWindow = true)).cause)
    }

    @Test fun persistentBlackFramesAreUnavailableWithoutClaimingSecureWindow() {
        val readable = ScreenDiagnosis.classify(facts(black = listOf(true, true)))
        assertEquals(ScreenState.CAPTURE_UNAVAILABLE, readable.state)
        assertFalse("readable controls remain a usable fallback", readable.needsHuman)
        assertTrue(readable.cause.orEmpty().contains("cannot be distinguished"))

        val empty = ScreenDiagnosis.classify(facts(readable = 0, black = listOf(true, true), texts = emptyList()))
        assertEquals(ScreenState.CAPTURE_UNAVAILABLE, empty.state)
        assertTrue(empty.needsHuman)
        assertEquals(ScreenDiagnosis.DISPLAY_CAPTURE, empty.takeoverReason)
        assertEquals("payment", ScreenDiagnosis.classify(facts(black = listOf(true, true), texts = listOf("确认支付"))).takeoverReason)
        assertEquals("captcha", ScreenDiagnosis.classify(facts(black = listOf(true, true), texts = listOf("Security check"))).takeoverReason)
        assertEquals("login", ScreenDiagnosis.classify(facts(black = listOf(true, true), password = true)).takeoverReason)
        // None窗口时的黑屏只是空白
        assertEquals(ScreenState.BLANK, ScreenDiagnosis.classify(facts(hasWindow = false, readable = 0, black = listOf(true, true))).state)
        // 根节点不可读但系统仍有 App 窗口/前台任务时,同样不能退回「None App」or不断Retry。
        val unreadable = ScreenFacts(null, false, 0, false, listOf(true, true), emptyList(), false,
            anyWindow = true, foregroundApp = "com.x")
        val unavailable = ScreenDiagnosis.classify(unreadable)
        assertEquals(ScreenState.CAPTURE_UNAVAILABLE, unavailable.state)
        assertEquals("com.x", unavailable.currentApp)
        assertTrue(unavailable.needsHuman)
    }

    @Test fun oneBlackFrameIsNotPersistentCaptureFailure() {
        assertEquals(ScreenState.NORMAL, ScreenDiagnosis.classify(facts(black = listOf(true))).state)
        assertEquals(ScreenState.NORMAL, ScreenDiagnosis.classify(facts(black = listOf(false, true))).state)
    }

    @Test fun blackWhileChangingIsLoading() {
        val c = ScreenDiagnosis.classify(facts(changing = true, black = listOf(true, true)))
        assertEquals(ScreenState.LOADING, c.state); assertFalse(c.needsHuman)
    }

    @Test fun animationWithReadableContentIsUsable() {
        val c = ScreenDiagnosis.classify(facts(changing = true))
        assertEquals(ScreenState.NORMAL, c.state); assertFalse(c.needsHuman)
    }

    @Test fun changingWithoutReadableContentStillLoads() {
        assertEquals(ScreenState.LOADING, ScreenDiagnosis.classify(facts(changing = true, readable = 0)).state)
        assertEquals(ScreenState.LOADING, ScreenDiagnosis.classify(facts(changing = true, hasWindow = false)).state)
    }

    @Test fun animationDoesNotBypassHumanOnlyPages() {
        assertEquals(ScreenState.NEEDS_HUMAN, ScreenDiagnosis.classify(facts(changing = true, password = true)).state)
    }

    @Test fun humanOnlyPages() {
        assertEquals("captcha", ScreenDiagnosis.classify(facts(texts = listOf("请拖动滑块DoneSecurity check"))).takeoverReason)
        assertEquals("payment", ScreenDiagnosis.classify(facts(texts = listOf("请Input支付Password"))).takeoverReason)
        assertEquals("login", ScreenDiagnosis.classify(facts(password = true)).takeoverReason)
        assertEquals("login", ScreenDiagnosis.classify(facts(texts = listOf("Phone号", "GetCAPTCHA"))).takeoverReason)
        assertTrue(ScreenDiagnosis.classify(facts(texts = listOf("Verify you are human"))).needsHuman)
        // 普通Settings页里的「Password」字样不算
        assertFalse(ScreenDiagnosis.classify(facts(texts = listOf("Password与安全", "隐私"))).needsHuman)
    }
}

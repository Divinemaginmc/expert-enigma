package com.wangzan101.vexia_zovex.core.screen.user

import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import com.wangzan101.vexia_zovex.core.screen.uistate.VisibleTextLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class UserScreenTest {
    private val zone = ZoneOffset.UTC
    private val at = 1_761_624_120_000L

    @Test fun composeAndParse() {
        val text = UserScreenMessage.compose("s1", " 第三条有None坑? ")
        assertEquals("[[screen:s1]]\n第三条有None坑?", text)
        val p = UserScreenMessage.parse(text)
        assertEquals(listOf("s1"), p.screens)
        assertEquals("第三条有None坑?", p.words)
        assertEquals("[[screen:s1]]", UserScreenMessage.compose("s1", " "))
        assertEquals(" ", UserScreenMessage.parse("[[screen:s1]]").words)
    }

    @Test fun ordinaryTextAndAttachmentsAreNotScreens() {
        val text = "Take a look这张图\nAttachments:/workspace/inbox/a.jpg(12 KB)"
        assertFalse(UserScreenMessage.has(text))
        assertEquals(text, UserScreenMessage.parse(text).words)
        // 句子Medium间写着这几个字不算
        assertFalse(UserScreenMessage.has("我打了 [[screen:s1]] 这几个字"))
    }

    @Test fun saidSentences() {
        val s = UserScreen("s1", at, "com.example.pay", "支付")
        assertEquals("The user just captured the screen they are looking at (支付, Oct 28 04:02), with no words.", UserScreenPrompt.said("s1", s, " ", zone))
        assertEquals("The user just captured the screen they are looking at (支付, Oct 28 04:02), with these words: 记一Down", UserScreenPrompt.said("s1", s, "记一Down", zone))
        assertTrue(UserScreenPrompt.said("s1", s.copy(blocked = true), " ", zone).contains("does not allow screenshots"))
        assertTrue(UserScreenPrompt.said("s9", null, " ", zone).contains("no longer available"))
    }

    @Test fun earlierLine() {
        val s = UserScreen("s1", at, "com.example.pay", "支付", lines = listOf(ScreenLine("支付OK", 500, 200), ScreenLine("¥38.50", 500, 260)))
        assertEquals("(Screen s1 the user sent earlier: 支付, Oct 28 04:02; the screen begins with 「支付OK ¥38.50」)", UserScreenPrompt.earlier("s1", s, zone))
        assertTrue(UserScreenPrompt.earlier("s1", s.copy(lines = emptyList()), zone).contains("no text was read"))
        assertTrue(UserScreenPrompt.earlier("s1", s.copy(blocked = true), zone).contains("does not allow screenshots"))
        val long = s.copy(lines = listOf(ScreenLine("字".repeat(100), 0, 0)))
        assertEquals(UserScreenPrompt.GIST_CHARS + 1, UserScreenPrompt.gist(long)!!.length)
    }

    @Test fun appFallsBackToPackage() {
        assertEquals("com.example.pay", UserScreen("s", 0, "com.example.pay", null).app)
        assertEquals(UserScreen.UNKNOWN_APP, UserScreen("s", 0, null, null).app)
    }

    @Test fun jsonRoundTrip() {
        val s = UserScreen("s1", at, "com.example.pay", "支付", blocked = false, lines = listOf(ScreenLine("支付OK", 500, 200)), fromOcr = true)
        assertEquals(s, UserScreenJson.decode(UserScreenJson.encode(s)))
        assertNull(UserScreenJson.decode("not json"))
    }

    /** 和Reading the screenPort给的一样:Medium心是像素(按 1080×2400),bounds 已归一到 0–999;[x]/[y]/[w]/[h] 都按 0–999 给。 */
    private fun el(name: String, x: Int, y: Int, secret: Boolean = false, w: Int = 100, h: Int = 20) =
        UiElement("r", "TextView", name, Math.round(x * 1079 / 999.0).toInt(), Math.round(y * 2399 / 999.0).toInt(),
            listOf(x - w / 2, y - h / 2, x + w / 2, y + h / 2), null, false, false, false, secret = secret)

    @Test fun linesFromTreeAndOcrTopToBottomLeftToRight() {
        val snap = ScreenSnapshot("u", "com.example.chat", listOf(el("Right边的话", 800, 300), el("Left边的话", 200, 302), el("Password", 500, 500, secret = true)), 1080, 2400)
        val ocr = listOf(
            VisibleTextLine("Images里的字", listOf(100, 600, 400, 640)),
            VisibleTextLine("12:30", listOf(20, 2, 120, 20)),
        )
        val (lines, fromOcr) = UserScreenText.lines(snap, ocr, top = 30, bottom = 960)
        assertEquals(listOf("Left边的话", "Right边的话", "Images里的字"), lines.map { it.text })
        // 交给Model的Medium心点是 0–999,不是像素
        assertEquals(200, lines[0].x)
        assertEquals(302, lines[0].y)
        assertTrue(fromOcr)
        val (treeOnly, noOcr) = UserScreenText.lines(snap, null)
        assertEquals(2, treeOnly.size)
        assertFalse(noOcr)
    }

    @Test fun rowThatOnlyJoinsItsChildrenIsLeftOut() {
        // 一行Settings项:整行的Name是里面两段字连起来,只留里面那两段(各有各的Location);整行Name里有自己的字时照留
        val snap = ScreenSnapshot("u", "com.example.settings", listOf(
            el("WLAN 家里的网络", 500, 400, w = 900, h = 60), el("WLAN", 250, 400), el("家里的网络", 800, 400),
            el("移动网络", 500, 500, w = 900, h = 60), el("移动网络", 280, 500),
            el("蓝牙,On", 500, 600, w = 900, h = 60), el("蓝牙", 250, 600),
        ), 1080, 2400)
        val (lines, _) = UserScreenText.lines(snap, null)
        assertEquals(listOf("WLAN", "家里的网络", "移动网络", "蓝牙", "蓝牙,On"), lines.map { it.text })
    }

    @Test fun poorTreeNeedsOcr() {
        assertTrue(UserScreenText.needsOcr(ScreenSnapshot("u", "com.example.chat", emptyList(), 1080, 2400)))
        val rich = (0 until 10).map { el("第 $it 行", 500, 50 + it * 80) }
        assertFalse(UserScreenText.needsOcr(ScreenSnapshot("u", "com.example.chat", rich, 1080, 2400)))
    }

    // emoji 占两个单元:切点落在它Medium间时不留半个(Model读到的是问号),退一格
    @Test fun theEarlierScreenGistIsNotCutInsideAnEmoji() {
        val s = UserScreen("s1", at, "com.example.chat", "Chat", lines = listOf(ScreenLine("字".repeat(39) + "🎉生日Fast乐", 500, 200)))
        assertEquals("字".repeat(39) + "…", UserScreenPrompt.gist(s))
    }

    @Test fun aLongLineIsNotCutInsideAnEmoji() {
        val snap = ScreenSnapshot("u", "com.example.chat", listOf(el("字".repeat(199) + "🎉后面还有", 500, 300)), 1080, 2400)
        val ocr = listOf(VisibleTextLine("词".repeat(199) + "😂后面还有", listOf(100, 600, 900, 640)))
        val (lines, _) = UserScreenText.lines(snap, ocr)
        assertEquals(listOf("字".repeat(199) + "…", "词".repeat(199) + "…"), lines.map { it.text })
    }
}

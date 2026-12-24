package com.wangzan101.vexia_zovex.ui

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.UiText
import com.wangzan101.vexia_zovex.i18n.UiTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.wangzan101.vexia_zovex.chat.ui.StepRow
import com.wangzan101.vexia_zovex.chat.ui.StepState

class StepRowLanguageTest {

    @Before
    fun setUp() {
        // 单测None App 进程装 UiText.source;给 ui_locale 定死一个英文Value,让Default的「是否Chinese界面」判断稳定。
        UiText.source = object : UiTexts {
            override fun string(id: Int, args: Array<out Any?>): String =
                if (id == R.string.ui_locale) "en" else " "

            override fun plural(id: Int, count: Int, args: Array<out Any?>): String = " "
        }
    }

    @Test
    fun testShouldHideChineseReasonInNonChineseLocale() {
        assertTrue(StepRow.shouldHideRawReason("TapSearch按钮查找联系人 Ved", isChineseLocale = false))
        assertTrue(StepRow.shouldHideRawReason("在Search框Input“ved”", isChineseLocale = false))
    }

    @Test
    fun testShouldKeepEnglishReasonInNonChineseLocale() {
        assertFalse(StepRow.shouldHideRawReason("Tap search button to find Ved", isChineseLocale = false))
        assertFalse(StepRow.shouldHideRawReason("Type \"ved\" in search box", isChineseLocale = false))
        assertFalse(StepRow.shouldHideRawReason(" ", isChineseLocale = false))
    }

    @Test
    fun testShouldKeepChineseReasonInChineseLocale() {
        assertFalse(StepRow.shouldHideRawReason("TapSearch按钮查找联系人 Ved", isChineseLocale = true))
    }

    @Test
    fun testShouldKeepJapaneseReasonInNonChineseLocale() {
        // Japanese界面DownModel按LanguageInstructions写的Japanese用意:含汉字也含假名,不是Chinese,不该被Hide。
        assertFalse(StepRow.shouldHideRawReason("検索ボタンをタップして連絡先を探す", isChineseLocale = false))
        assertFalse(StepRow.shouldHideRawReason("「WeChat」アプリを開く", isChineseLocale = false))
        // Chinese界面DownJapanese用意照常Show(Chinese界面从不Hide)。
        assertFalse(StepRow.shouldHideRawReason("設定を開いてBluetoothを確認する", isChineseLocale = true))
    }

    @Test
    fun testShouldHideKanjiOnlyReasonInNonChineseLocale() {
        // 纯汉字None假名的文本None法与Chinese区分,非Chinese界面Down仍回退(残余局限,如实断言)。
        assertTrue(StepRow.shouldHideRawReason("設定確認", isChineseLocale = false))
    }

    @Test
    fun testStepRowTextFallback() {
        // 界面Language为英文(Up面装的 ui_locale=en)时,ModelOutput的Chinese用意回退到本地化Title。
        val rowFallback = StepRow(
            step = 1,
            title = "Tap · WeChat",
            subtitle = " ",
            state = StepState.Ok,
            reason = "Tap“WeChat”Apply图标",
        )
        assertEquals("Tap · WeChat", rowFallback.text)

        // ModelOutput英文用意时,始终直接展示。
        val rowEnglish = StepRow(
            step = 1,
            title = "Tap · WeChat",
            subtitle = " ",
            state = StepState.Ok,
            reason = "Tap \"WeChat\" icon to open app",
        )
        assertEquals("Tap \"WeChat\" icon to open app", rowEnglish.text)
    }

    @Test
    fun testStepRowTextShowsJapaneseReasonUnderJapaneseUi() {
        // Japanese界面(ui_locale=ja):Model按LanguageInstructions写的Japanese用意(含汉字)直接展示,不回退到本地化Title。
        UiText.source = object : UiTexts {
            override fun string(id: Int, args: Array<out Any?>): String =
                if (id == R.string.ui_locale) "ja" else " "

            override fun plural(id: Int, count: Int, args: Array<out Any?>): String = " "
        }
        val row = StepRow(
            step = 1,
            title = "タップ · WeChat",
            subtitle = " ",
            state = StepState.Ok,
            reason = "「WeChat」アプリを開く",
        )
        assertEquals("「WeChat」アプリを開く", row.text)
    }
}

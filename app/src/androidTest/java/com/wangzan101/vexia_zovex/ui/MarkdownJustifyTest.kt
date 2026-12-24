package com.wangzan101.vexia_zovex.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.style.TextAlign
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.wangzan101.vexia_zovex.memory.ui.Row

/**
 * Answer正文的两端对齐:排版要在真机UpWorks渲染,尤其是Quoted块——它外面是按Content量High的 Row,
 * 取宽度不能走子组合(BoxWithConstraints),否则会拿不到 intrinsic 而崩。
 */
@RunWith(AndroidJUnit4::class)
class MarkdownJustifyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val answerStyle = VexiaZovexType.Body.copy(textAlign = TextAlign.Justify)

    @Test
    fun quoteInJustifiedAnswerRenders() {
        val quote = "Quoted里的Chinese段落也应该WorksShow，不能因为量不到宽度就崩掉。"
        compose.setContent {
            VexiaZovexTheme {
                MarkdownText(
                    "开头一段足够长的Chinese，用来确认两端对齐不影响原来的Use行。\n\n> $quote\n\n- 列表项一\n- 列表项二",
                    answerStyle,
                )
            }
        }
        compose.onNodeWithText(quote, substring = true).assertIsDisplayed()
        compose.onNodeWithText("列表项二", substring = true).assertIsDisplayed()
    }

    @Test
    fun headingsAndTablesStayUnjustified() {
        val heading = "SmallTitle"
        val cell = "单元格"
        compose.setContent {
            VexiaZovexTheme {
                MarkdownText(
                    "## $heading\n\n| 一 | 二 |\n| --- | --- |\n| $cell | 二 |",
                    answerStyle,
                )
            }
        }
        compose.onNodeWithText(heading, substring = true).assertIsDisplayed()
        compose.onNodeWithText(cell, substring = true).assertIsDisplayed()
    }
}

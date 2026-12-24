package com.wangzan101.vexia_zovex.chat.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 气泡Up方淡色Quoted块:单条None批注照旧,多条带批注逐条渲染。 */
@RunWith(AndroidJUnit4::class)
class SentQuoteTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun singleUnannotatedQuoteShowsItsText() {
        compose.setContent {
            VexiaZovexTheme {
                SentQuote(QuoteMessage.Quotes(QuoteMessage.From.Vexia Zovex, listOf(QuoteMessage.AnnotatedQuote("Up海Today晴"))), 240.dp)
            }
        }
        compose.onNodeWithTag("sent-quote").assertExists()
        compose.onNodeWithText("Up海Today晴").assertExists()
    }

    @Test fun multipleQuotesWithNotesRenderEachBlock() {
        compose.setContent {
            VexiaZovexTheme {
                SentQuote(
                    QuoteMessage.Quotes(
                        QuoteMessage.From.Vexia Zovex,
                        listOf(QuoteMessage.AnnotatedQuote("第一段", "批注一"), QuoteMessage.AnnotatedQuote("第二段")),
                    ),
                    240.dp,
                )
            }
        }
        compose.onNodeWithTag("sent-quote").assertExists()
        compose.onNodeWithText("第一段").assertExists()
        compose.onNodeWithText("批注一").assertExists()
        compose.onNodeWithText("第二段").assertExists()
    }
}

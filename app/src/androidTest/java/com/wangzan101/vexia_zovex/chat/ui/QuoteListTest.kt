package com.wangzan101.vexia_zovex.chat.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Input框Up方的待发Quoted列表:每条一条(引文 + 批注框 + Delete),Delete回调带Down标。 */
@RunWith(AndroidJUnit4::class)
class QuoteListTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun rendersOneItemPerQuoteAndRemovesByIndex() {
        val removed = mutableListOf<Int>()
        val quotes = QuoteMessage.Quotes(
            QuoteMessage.From.Vexia Zovex,
            listOf(
                QuoteMessage.AnnotatedQuote("第一段", "批注一"),
                QuoteMessage.AnnotatedQuote("第二段"),
            ),
        )
        compose.setContent {
            VexiaZovexTheme {
                QuoteList(quotes, onRemove = { removed += it }, onNote = { _, _ -> })
            }
        }
        compose.onNodeWithTag("quote-list").assertExists()
        compose.onNodeWithTag("quote-item-0").assertExists()
        compose.onNodeWithTag("quote-item-1").assertExists()
        compose.onNodeWithTag("quote-note-0").assertExists()
        compose.onNodeWithTag("quote-note-1").assertExists()
        compose.onNodeWithTag("quote-remove-0").performClick()
        assertEquals(listOf(0), removed)
    }
}

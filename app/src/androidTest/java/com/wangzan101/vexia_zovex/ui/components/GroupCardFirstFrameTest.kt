package com.wangzan101.vexia_zovex.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 简约列表的分组卡片:同组各行交Up来的东西(图标", "Speak明)决定的整卡结果,第一帧就是最终Look。
 * 时钟不Automatic走,断言看到的就是第一帧的布局:各行交Up来以后触发的重组还没跑。
 */
@RunWith(AndroidJUnit4::class)
class GroupCardFirstFrameTest {
    @get:Rule val compose = createComposeRule()

    private fun firstFrame(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { VexiaZovexTheme { PlainListTheme { Column { content() } } } }
    }

    /** Title离卡片Left边多远:有图标 60dp,None 16dp。 */
    private fun textStart(card: String, title: String): Dp {
        val cardLeft = compose.onNodeWithTag(card).getUnclippedBoundsInRoot().left
        val titleLeft = compose.onNodeWithText(title).getUnclippedBoundsInRoot().left
        return titleLeft - cardLeft
    }

    @Test
    fun iconsTheRuleDropsAreNeverLaidOutOnFirstFrame() {
        firstFrame {
            // 有的行有图标有的None
            GroupCard(Modifier.testTag("mixed")) {
                ListRow(VexiaZovexIcons.Info, "mixed-a", first = true)
                ListRow(null, "mixed-b")
            }
            // 同一个图标出现三次
            GroupCard(Modifier.testTag("repeated")) {
                ListRow(VexiaZovexIcons.Info, "rep-a", first = true)
                ListRow(VexiaZovexIcons.Info, "rep-b")
                ListRow(VexiaZovexIcons.Info, "rep-c")
            }
        }
        listOf("mixed" to "mixed-a", "mixed" to "mixed-b", "repeated" to "rep-a", "repeated" to "rep-c").forEach { (card, title) ->
            assertEquals("$title 第一帧就不该留图标位", 16f, textStart(card, title).value, 1f)
        }
    }

    @Test
    fun iconsThatHelpAreShownOnFirstFrame() {
        firstFrame {
            GroupCard(Modifier.testTag("distinct")) {
                ListRow(VexiaZovexIcons.Info, "dist-a", first = true)
                ListRow(VexiaZovexIcons.Check, "dist-b")
                ListRow(VexiaZovexIcons.Info, "dist-c")
            }
        }
        listOf("dist-a", "dist-b", "dist-c").forEach { title ->
            assertEquals("$title 应该带图标", 60f, textStart("distinct", title).value, 1f)
        }
    }

    @Test
    fun rowNotesBecomeTheCardFootnoteOnFirstFrame() {
        firstFrame {
            GroupCard {
                ListRow(null, "row", first = true, note = "row-note")
            }
            GroupCard {
                RadioRow("one", selected = false, onClick = {}, first = true, note = "one-note")
                RadioRow("two", selected = true, onClick = {}, note = "two-note")
            }
        }
        compose.onNodeWithText("row-note").assertIsDisplayed()
        compose.onNodeWithText("two-note").assertIsDisplayed()
        compose.onNodeWithText("one-note").assertDoesNotExist()
    }
}

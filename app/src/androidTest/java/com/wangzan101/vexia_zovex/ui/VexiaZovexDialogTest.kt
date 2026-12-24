package com.wangzan101.vexia_zovex.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexNoticeDialog
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VexiaZovexDialogTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createComposeRule()

    @Test
    fun noticeRendersMarkdownAndKeepsDismissAction() {
        var dismissed by mutableStateOf(false)
        compose.setContent {
            VexiaZovexTheme {
                if (!dismissed) VexiaZovexNoticeDialog("Done **Edit**\n\n- 第一项\n- 第二项", onDismiss = { dismissed = true })
            }
        }
        compose.onNodeWithText("Done Edit").assertIsDisplayed()
        compose.onNodeWithText("第一项").assertIsDisplayed()
        compose.onNodeWithText("第二项").assertIsDisplayed()
        compose.onNodeWithText("Done **Edit**").assertDoesNotExist()
        compose.onNodeWithText("Got it").performClick()
        compose.runOnIdle { assertTrue(dismissed) }
        compose.onNodeWithText("Done Edit").assertDoesNotExist()
    }
}

package com.wangzan101.vexia_zovex.proactive

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Read notifications页只留开关和Status", "Which apps to read", "页尾一句;归纳出的东西", "DetailedSpeak明", "用法", "敏感类推断", "Up限", "诊断都不在这页。 */
@RunWith(AndroidJUnit4::class)
class ProactiveScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createComposeRule()

    @Test fun pageKeepsOnlyDecisions() {
        compose.setContent { VexiaZovexTheme { ProactiveScreen(onBack = {}) } }
        compose.onNodeWithTag("proactive-switch").assertIsDisplayed()
        compose.onNodeWithTag("proactive-apps").assertIsDisplayed()
        compose.onNodeWithText("NotificationsText会发给You选的Model", substring = true).assertExists()
        compose.onAllNodesWithTag("proactive-details").assertCountEquals(0)
        for (gone in listOf("Vexia Zovex Got it什么", "DetailedSpeak明", "用法", "任务里可以问Notifications", "Automatic把Today的Messages带进任务", "敏感类推断", "主动Capabilities每日 Token Up限", "诊断", "由 Vexia Zovex 助手Grant")) {
            compose.onAllNodesWithText(gone).assertCountEquals(0)
        }
    }
}

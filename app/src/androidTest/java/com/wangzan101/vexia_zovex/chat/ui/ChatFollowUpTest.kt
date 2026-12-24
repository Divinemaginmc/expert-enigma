package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.ChineseUi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.task.QueuedFollowUp
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatFollowUpTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // Chat走前台后,补充的话交给前台转达,排着的Messages不再带「Steer」Arrow
    @Test fun trayShowsMessagesWithoutAGuideArrow() {
        compose.setContent {
            VexiaZovexTheme {
                FollowUpTray(
                    listOf(QueuedFollowUp("a", "c", "Down一件"), QueuedFollowUp("b", "c", "再Down一件")),
                    active = true, onEdit = {}, onCancel = {}, onStartNow = {},
                )
            }
        }
        compose.onNodeWithText("Down一件").assertIsDisplayed()
        compose.onNodeWithText("再Down一件").assertIsDisplayed()
        compose.onNodeWithTag("follow-up-tray").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTag("follow-up-steer").fetchSemanticsNodes().size)
    }

    @Test fun longPressingAMessageOpensItsActions() {
        val actions = mutableListOf<String>()
        compose.setContent {
            VexiaZovexTheme {
                FollowUpTray(
                    listOf(QueuedFollowUp("a", "c", "Down一件")), active = true,
                    onEdit = {}, onCancel = {}, onStartNow = {}, onActions = { actions += "actions:${it.id}" },
                )
            }
        }
        compose.onNodeWithTag("follow-up-bubble").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(listOf("actions:a"), actions) }
    }

    @Test fun idleTrayStartsTheFirstQueuedTask() {
        val actions = mutableListOf<String>()
        compose.setContent {
            VexiaZovexTheme {
                FollowUpTray(
                    listOf(QueuedFollowUp("a", "c", "Down一件"), QueuedFollowUp("b", "c", "再Down一件")),
                    active = false, onEdit = {}, onCancel = {}, onStartNow = { actions += "start" },
                )
            }
        }
        compose.onNodeWithText("Queued · 2 件", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Start now").performClick()
        compose.runOnIdle { assertEquals(listOf("start"), actions) }
    }
}

package com.wangzan101.vexia_zovex.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.teach.TeachNotice
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.wangzan101.vexia_zovex.teach.ui.Summarizing
import com.wangzan101.vexia_zovex.teach.ui.TeachDonePage
import com.wangzan101.vexia_zovex.teach.ui.TeachIntroPage
import com.wangzan101.vexia_zovex.teach.ui.TeachSummaryPage
import com.wangzan101.vexia_zovex.teach.ui.TeachSummaryView

@RunWith(AndroidJUnit4::class)
class TeachScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun str(id: Int, vararg args: Any): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    private fun view(
        folded: List<String> = listOf("切到「桌面」", "点了「Small红书」"),
        basic: Boolean = false,
    ) = TeachSummaryView(
        display = "Small红书搜装修并收藏",
        description = "当YouSpeak「帮我找装修案例并收藏第一条」时用",
        body = " ""
            ## 入口
            直接启动Small红书。
            ## 步骤
            1. 启动Small红书
            ## 容易Error的地方
            收藏在笔记RightDown角。
            ## 怎样算办成(核实证据)
            底部出现已收藏。
            ## 什么时候Stop交给User
            进入Sign in页时停。
        " "".trimIndent(),
        folded = folded,
        basic = basic,
    )

    @Test fun summaryShowsTheSkillSectionsAndFoldedNote() {
        compose.setContent { VexiaZovexTheme { TeachSummaryPage(view(), {}, {}, {}) } }
        compose.onNodeWithText("入口").assertIsDisplayed()
        compose.onNodeWithText("怎样算办成", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(str(R.string.teach_folded_n, 2)).assertIsDisplayed()
        compose.onNodeWithTag("teach-accept").assertHasClickAction()
    }

    @Test fun summaryWithoutFoldedStepsHidesTheNote() {
        compose.setContent { VexiaZovexTheme { TeachSummaryPage(view(folded = emptyList()), {}, {}, {}) } }
        compose.onNodeWithTag("teach-folded").assertDoesNotExist()
    }

    @Test fun summaryWithoutModelExplainsTheLocalSummary() {
        compose.setContent { VexiaZovexTheme { TeachSummaryPage(view(basic = true), {}, {}, {}) } }
        compose.onNodeWithText(str(R.string.teach_basic_note)).assertIsDisplayed()
    }

    @Test fun acceptButtonCallsBack() {
        var accepted = 0
        compose.setContent { VexiaZovexTheme { TeachSummaryPage(view(), { accepted++ }, {}, {}) } }
        compose.onNodeWithTag("teach-accept").performClick()
        assertEquals(1, accepted)
    }

    @Test fun introStartCallsBack() {
        val started = mutableListOf<String>()
        compose.setContent { VexiaZovexTheme { TeachIntroPage(" ", { started += it }) } }
        // 没写目标:不From,框Down面直接Speak
        compose.onNodeWithTag("teach-start").performClick()
        assertEquals(0, started.size)
        compose.onNodeWithText("Enter a goal first.").assertExists()
        // 写了目标再From
        compose.onNodeWithTag("teach-goal").performTextInput("Daily早Up打卡")
        compose.onNodeWithTag("teach-start").performClick()
        assertEquals(listOf("Daily早Up打卡"), started)
    }

    @Test fun donePageOffersChatAndTeachAgain() {
        compose.setContent {
            VexiaZovexTheme { TeachDonePage("Small红书搜装修并收藏", "帮You在Small红书找案例并收藏第一条", {}, {}) }
        }
        compose.onNodeWithTag("teach-done").assertIsDisplayed()
        compose.onNodeWithTag("teach-back-chat").assertHasClickAction()
        compose.onNodeWithTag("teach-again").assertHasClickAction()
    }

    /** 没看到Actions的总结页:Speak清是哪一种Error,并留出「Try writing it again」和「Discard」两条路。 */
    @Test fun failedSummaryExplainsItselfAndOffersRetryAndDiscard() {
        var retried = 0
        var discarded = 0
        compose.setContent {
            VexiaZovexTheme {
                Summarizing(failed = true, notice = TeachNotice.NoSteps, onRetry = { retried++ }, onDiscard = { discarded++ })
            }
        }
        compose.onNodeWithText(str(R.string.teach_no_steps_again)).assertIsDisplayed()
        compose.onNodeWithTag("teach-retry").assertHasClickAction().performClick()
        compose.onNodeWithTag("teach-discard").assertHasClickAction().performClick()
        assertEquals(1, retried)
        assertEquals(1, discarded)
    }
}

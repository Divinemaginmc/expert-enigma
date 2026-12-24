package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.ChineseUi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CapsuleContentTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val clicks = mutableListOf<String>()

    private fun show(view: CapsuleView.Shown) {
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) {
                CapsuleContent(view, onTap = { clicks += "open" }, onStop = { clicks += "stop" }, onHandBack = { clicks += "back" })
            }
        }
    }

    @Test fun runningIsABallWithRingThatSaysWhatItDoesAndOpensOnTap() {
        show(CapsuleView.Shown(CapsuleKind.Running, "在搜牙膏", count = 1, runKey = "a", conversationId = "c"))
        compose.onNodeWithContentDescription("Vexia Zovex Working：在搜牙膏，点开看Details").assertIsDisplayed()
        compose.onNodeWithTag("capsule-ring", useUnmergedTree = true).assertIsDisplayed()
        // 一颗Up不写那句话
        compose.onNodeWithText("在搜牙膏").assertDoesNotExist()
        compose.onNodeWithTag("capsule-ball").performClick()
        assertEquals(listOf("open"), clicks)
    }

    /** Tapping出扇形的Look(空闲", "干活Medium):Reading the screenSpeak「Open shortcuts」;Needs you时照旧「Expand this task」。 */
    @Test fun tapSaysItOpensShortcuts() {
        var view by mutableStateOf(CapsuleView.Shown(CapsuleKind.Idle, " "))
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) { CapsuleContent(view, {}, {}, {}) }
        }
        fun labels() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes()
            .map { it.config[SemanticsActions.OnClick].label }
        assertEquals(listOf("Open shortcuts"), labels())
        view = CapsuleView.Shown(CapsuleKind.Running, "在搜牙膏", count = 1, runKey = "a", conversationId = "c")
        compose.waitForIdle()
        assertEquals(listOf("Open shortcuts"), labels())
        view = CapsuleView.Shown(CapsuleKind.NeedConfirm, "Needed your OK", count = 1, runKey = "a", conversationId = "c", pill = true)
        compose.waitForIdle()
        assertEquals(listOf("Expand this task"), labels())
    }

    @Test fun eachBallStateShowsItsMarks() {
        var view by mutableStateOf(CapsuleView.Shown(CapsuleKind.Running, "在搜", count = 3))
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) { CapsuleContent(view, {}, {}, {}) }
        }
        // OK几件:角Up写件数
        compose.onNodeWithTag("capsule-count", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("3", useUnmergedTree = true).assertIsDisplayed()
        // 等条件:灰圈,None件数
        view = CapsuleView.Shown(CapsuleKind.Held, "On hold：Queued", count = 1)
        compose.onNodeWithTag("capsule-ring", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("capsule-count", useUnmergedTree = true).assertDoesNotExist()
        // 看过的Needs you:还是一颗,橙圈
        view = CapsuleView.Shown(CapsuleKind.NeedConfirm, "Needed your OK：Send", count = 1, needCount = 1)
        compose.onNodeWithContentDescription("Needed your OK：Send，点开处理").assertIsDisplayed()
        compose.onNodeWithTag("capsule-ring", useUnmergedTree = true).assertIsDisplayed()
        // Done", "Could not finish it", "Stopped:角标,None圈
        for (kind in listOf(CapsuleKind.Done, CapsuleKind.Failed, CapsuleKind.Cancelled)) {
            view = CapsuleView.Shown(kind, "结果")
            compose.onNodeWithTag("capsule-badge", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("capsule-ring", useUnmergedTree = true).assertDoesNotExist()
        }
        // 空闲:只有图标
        view = CapsuleView.Shown(CapsuleKind.Idle, " ")
        compose.onNodeWithContentDescription(CapsuleCopy.IDLE).assertIsDisplayed()
        compose.onNodeWithTag("capsule-badge", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("capsule-ring", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun pillShowsItsLineAndOpensOnTap() {
        var view by mutableStateOf(CapsuleView.Shown(CapsuleKind.NeedTakeover, "需要You：Pay", pill = true))
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) { CapsuleContent(view, { clicks += "open" }, {}, {}) }
        }
        for (v in listOf(
            CapsuleView.Shown(CapsuleKind.NeedTakeover, "需要You：Pay", pill = true),
            CapsuleView.Shown(CapsuleKind.NeedConfirm, "Needed your OK：Send", pill = true),
            CapsuleView.Shown(CapsuleKind.NeedAnswer, "Vexia Zovex 问You：要哪个？", pill = true),
            CapsuleView.Shown(CapsuleKind.Done, "Done · tap to see the result", pill = true),
            CapsuleView.Shown(CapsuleKind.Failed, "Didn’t work out · tap to see why", pill = true),
            CapsuleView.Shown(CapsuleKind.Cancelled, "Stopped", pill = true),
            CapsuleView.Shown(CapsuleKind.NeedAnswer, "1 件Needs you · 共 2 件", count = 2, needCount = 1, pill = true),
        )) {
            view = v
            compose.onNodeWithText(v.text).assertIsDisplayed()
            compose.onNodeWithTag("capsule-ring", useUnmergedTree = true).assertDoesNotExist()
        }
        compose.onNodeWithTag("capsule").performClick()
        assertEquals(listOf("open"), clicks)
    }

    /** Expand", "缩回:同一块底Use宽度,缩回后是一颗那么宽。 */
    @Test fun pillShrinksBackToBall() {
        var view by mutableStateOf(CapsuleView.Shown(CapsuleKind.Done, "Done · tap to see the result", pill = true))
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) { CapsuleContent(view, {}, {}, {}, side = DockSide.Left) }
        }
        val wide = compose.onNodeWithTag("capsule").getBoundsInRoot().width
        view = view.copy(pill = false)
        compose.waitForIdle()
        val ball = compose.onNodeWithTag("capsule-ball").getBoundsInRoot()
        assertTrue("ball should be narrower: ${ball.width} vs $wide", ball.width < wide)
        assertEquals(ball.height.value, ball.width.value, 1f)
        compose.onNodeWithTag("capsule-badge", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun handedOverBarHasStopAndHandBack() {
        show(CapsuleView.Shown(CapsuleKind.HandedOver, CapsuleModel.HANDED_OVER, detail = "Pay · Tap the right side when done", runKey = "a"))
        compose.onNodeWithTag("capsule-bar").assertIsDisplayed()
        compose.onNodeWithText("Pay · Tap the right side when done").assertIsDisplayed()
        compose.onNodeWithText(CapsuleCopy.STOP).performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf("stop", "back"), clicks)
    }

    /** 同一段([CapsuleView.Shown.widthEpoch] 不变)里Use成短句,胶囊不变窄;Use了一段才重New定宽。 */
    @Test fun widthOnlyGrowsWithinEpoch() {
        var view by mutableStateOf(CapsuleView.Shown(CapsuleKind.NeedAnswer, "Vexia Zovex 问You：要三家店里哪一家的", pill = true, widthEpoch = 1))
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) { CapsuleContent(view, {}, {}, {}) }
        }
        val wide = compose.onNodeWithTag("capsule").getBoundsInRoot().width
        view = view.copy(text = "短")
        compose.onNodeWithTag("capsule").assertWidthIsAtLeast(wide)
        view = view.copy(widthEpoch = 2)
        compose.waitForIdle()
        val narrow = compose.onNodeWithTag("capsule").getBoundsInRoot().width
        assertTrue("new epoch should re-fit: $narrow vs $wide", narrow < wide)
    }

    /** 一颗淡Down去时外圈和角标照样在;Reading the screen时能「Move to the other side」。 */
    @Test fun fadedBallKeepsMarksAndOffersSwapSide() {
        var swapped = 0
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) {
                CapsuleContent(
                    CapsuleView.Shown(CapsuleKind.Running, "在搜", count = 2), {}, {}, {},
                    alpha = CapsuleFade.BALL, onSwapSide = { swapped++ },
                )
            }
        }
        compose.onNodeWithTag("capsule-ring", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("capsule-count", useUnmergedTree = true).assertIsDisplayed()
        val actions = compose.onNodeWithTag("capsule-ball").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { actions.first { it.label == CapsuleCopy.SWAP_SIDE }.action() }
        assertEquals(1, swapped)
    }

    /** Reading the screen时多一个「Talk」代替Long-pressing;Long-pressingTalkMedium胶囊亮蓝边。 */
    @Test fun talkActionAndHoldingRing() {
        var talked = 0
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) {
                CapsuleContent(
                    CapsuleView.Shown(CapsuleKind.Idle, " "), {}, {}, {},
                    holding = true, onTalk = { talked++ }, talkLabel = "Talk",
                )
            }
        }
        compose.onNodeWithTag("capsule-holding", useUnmergedTree = true).assertIsDisplayed()
        val actions = compose.onNodeWithTag("capsule-ball").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { actions.first { it.label == "Talk" }.action() }
        assertEquals(1, talked)
    }
}

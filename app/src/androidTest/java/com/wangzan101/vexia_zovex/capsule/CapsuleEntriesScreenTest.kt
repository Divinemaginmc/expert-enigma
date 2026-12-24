package com.wangzan101.vexia_zovex.capsule

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.capsule.ui.CapsuleEntriesScreen
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings › Floating capsule › Capsule shortcuts:四格按存Down的顺序列出,点一行New code", "Reading the screen「Move down」Change顺序", "Long-pressingTalk开关,Change了当场存Down。
 * 读写的是PhoneUp真的开关:测前Remember,测完放回。
 */
@RunWith(AndroidJUnit4::class)
class CapsuleEntriesScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val flags = FeatureFlags.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var slotsBefore: List<LaunchSlot>
    private var holdBefore = true

    private val mine = listOf(LaunchEntry.Type, LaunchEntry.AskScreen, LaunchEntry.Talk, LaunchEntry.Favorites).map { LaunchSlot(it) }

    @Before fun remember() {
        slotsBefore = flags.capsuleSlots()
        holdBefore = flags.capsuleHoldToTalk()
        flags.setCapsuleSlots(mine)
        flags.setCapsuleHoldToTalk(true)
    }

    @After fun restore() {
        flags.setCapsuleSlots(slotsBefore)
        flags.setCapsuleHoldToTalk(holdBefore)
    }

    private fun show() {
        compose.setContent { CapsuleEntriesScreen(onBack = {}) }
        compose.waitForIdle()
    }

    private fun rowText(index: Int): String =
        compose.onNodeWithTag("capsule-entry-$index").fetchSemanticsNode().config[SemanticsProperties.Text].first().text

    @Test fun showsFixedFourInSavedOrder() {
        show()
        assertEquals(listOf("Type", "Ask about this screen", "Talk", "Saved tasks"), (0..3).map(::rowText))
    }

    @Test fun deletedSavedTaskSaysWhatTheArcShowsInstead() {
        // 第三格Use进来的Saved tasks已经删了:扇形里用第一个还不在四格里的Default入口(Ask about this screen)代替,这一行照实写
        flags.setCapsuleSlots(listOf(LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Saved, "gone-for-test"), LaunchSlot(LaunchEntry.Favorites)))
        show()
        assertEquals("Deleted saved task", rowText(2))
        compose.onNodeWithText("扇形里暂时用「Ask about this screen」代替，点这里New code").assertExists()
    }

    @Test fun swappingASlotSavesIt() {
        show()
        compose.onNodeWithTag("capsule-entry-0").performClick()
        // 已在四格里的不列:候选里None「Ask about this screen」「Talk」
        compose.onNodeWithText("New chat").assertExists()
        assertTrue(compose.onAllNodesWithText("Ask about this screen").fetchSemanticsNodes().size == 1)
        compose.onNodeWithText("New chat").performClick()
        compose.waitUntil(5_000) { flags.capsuleSlots()[0] == LaunchSlot(LaunchEntry.NewChat) }
        assertEquals(LaunchSlot(LaunchEntry.NewChat), flags.capsuleSlots()[0])
        assertEquals(mine.drop(1), flags.capsuleSlots().drop(1))
    }

    @Test fun moveDownActionReorders() {
        show()
        val hasActions = SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)
        val first = compose.onNode(hasActions and hasAnyDescendant(hasText("Type"))).fetchSemanticsNode()
        val actions = first.config[SemanticsActions.CustomActions]
        // 第一行只能Move down,NoneMove up
        assertEquals(listOf("Move down"), actions.map { it.label })
        compose.runOnUiThread { actions.single().action() }
        compose.waitUntil(5_000) { flags.capsuleSlots()[0] == LaunchSlot(LaunchEntry.AskScreen) }
        assertEquals(listOf(mine[1], mine[0], mine[2], mine[3]), flags.capsuleSlots())
        // Last一行只能Move up
        compose.waitForIdle()
        val last = compose.onNode(hasActions and hasAnyDescendant(hasText("Saved tasks"))).fetchSemanticsNode()
        assertEquals(listOf("Move up"), last.config[SemanticsActions.CustomActions].map { it.label })
    }

    @Test fun holdToTalkSwitchSaves() {
        show()
        compose.onNodeWithTag("capsule-hold-to-talk").performClick()
        compose.waitUntil(5_000) { !flags.capsuleHoldToTalk() }
        assertFalse(flags.capsuleHoldToTalk())
    }
}

package com.wangzan101.vexia_zovex.capsule

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.voice.HoldToTalk
import com.wangzan101.vexia_zovex.voice.SpeechEngineSpec
import com.wangzan101.vexia_zovex.voice.SpeechEvent
import com.wangzan101.vexia_zovex.voice.SpeechSession
import com.wangzan101.vexia_zovex.voice.VoiceSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Talk面板([CapsuleVoicePanel]):扇形「Talk」None手指按着,面板Up有一个点得到的「Cancel」,点了这一段丢掉", "不发;
 * Long-pressingTalk时「Cancel」「Edit」只是拖过去的落点,点不了。用假的VoiceSource,NoneMicrophone", "不Grant access。
 */
@RunWith(AndroidJUnit4::class)
class CapsuleVoicePanelTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class FakeSession : SpeechSession {
        val out = Channel<SpeechEvent>(Channel.UNLIMITED)
        override val events: Flow<SpeechEvent> = out.receiveAsFlow()
        override val live = true
        @Volatile var released = 0
        @Volatile var cancelled = 0
        override fun release() { released++ }
        override fun cancel() { cancelled++; out.close() }
    }

    private val sessions = mutableListOf<FakeSession>()
    private val voice = object : VoiceSource {
        override fun spec(): SpeechEngineSpec = SpeechEngineSpec.System(onDevice = true)
        override fun start(language: String?): SpeechSession = FakeSession().also { sessions += it }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val results = mutableListOf<Pair<CapsuleVoice.Drop, HoldToTalk.State>>()
    private lateinit var talk: CapsuleTalk

    @After fun tearDown() {
        compose.runOnUiThread { talk.abort() }
        scope.cancel()
    }

    /** From一段Talk([byTouch] 为 false 是扇形「Talk」),画出面板;[onCancel] 是面板Up点「Cancel」时调的。 */
    private fun show(byTouch: Boolean, onCancel: (() -> Unit)?) {
        compose.runOnUiThread {
            talk = CapsuleTalk(compose.activity, { voice }, scope, onResult = { d, s -> results += d to s }, micGranted = { true })
            assertEquals(CapsuleTalk.Begin.Started, talk.begin("Listening", byTouch))
        }
        compose.setContent {
            VexiaZovexTheme(dark = false, reduceMotion = true) {
                CapsuleVoicePanel(talk, 900, 1000, 0, 0, tapSends = onCancel != null, onCancel = onCancel)
            }
        }
        compose.waitForIdle()
    }

    @Test fun arcTalkHasATappableCancelThatDropsTheTake() {
        var cancels = 0
        show(byTouch = false) {
            cancels++
            talk.finish(CapsuleVoice.Drop.Cancel)
        }
        compose.onNodeWithTag("capsule-voice-cancel", useUnmergedTree = true).assertIsDisplayed()
        // None手指可拖,「Edit」不出现
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Cancel").assertHasClickAction().performClick()
        compose.waitForIdle()
        assertEquals(1, cancels)
        assertFalse("Cancel后面板Collapse", talk.active)
        assertTrue("Cancel不Send: $results", results.isEmpty())
        assertEquals(1, sessions.single().cancelled)
        assertEquals(0, sessions.single().released)
        compose.onNodeWithTag("capsule-voice").assertDoesNotExist()
    }

    @Test fun holdToTalkTargetsAreDropSpotsNotButtons() {
        show(byTouch = true, onCancel = null)
        compose.onNodeWithText("Edit").assertExists()
        compose.onNodeWithText("Cancel").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
    }
}

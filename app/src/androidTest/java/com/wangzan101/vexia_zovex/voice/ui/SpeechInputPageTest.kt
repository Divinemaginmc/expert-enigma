package com.wangzan101.vexia_zovex.voice.ui

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.settings.Ability
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderPresets
import com.wangzan101.vexia_zovex.settings.ui.models.AddForm
import com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupUi
import com.wangzan101.vexia_zovex.settings.ui.models.VendorDirectoryRequest
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import com.wangzan101.vexia_zovex.voice.SystemCapability
import com.wangzan101.vexia_zovex.voice.model.SttBinding
import com.wangzan101.vexia_zovex.voice.model.SttProtocol
import com.wangzan101.vexia_zovex.voice.model.SttSelection
import com.wangzan101.vexia_zovex.voice.model.SttSelectionController
import com.wangzan101.vexia_zovex.voice.model.VoiceAccount
import com.wangzan101.vexia_zovex.voice.model.VoiceSelections
import com.wangzan101.vexia_zovex.voice.model.VoiceCatalogSnapshot
import com.wangzan101.vexia_zovex.voice.model.VoiceModel
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import com.wangzan101.vexia_zovex.voice.model.VoiceService
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Voice input页:「None」在最Up面,「This phone」里是System recognition,Providers的Model一家一组,
 * 选Medium的那一行Right边「Say a sentence」,最Down面「Add provider」Open按Voice筛OKDirectory。
 */
@RunWith(AndroidJUnit4::class)
class SpeechInputPageTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()
    @get:Rule val compose = createComposeRule()

    private val openai = Provider("p1", "My OpenAI", ProviderConfig.Kind.OpenAiResponses, "https://api.openai.com/v1")

    private fun ui(stt: SttSelection) = ModelSetupUi(
        AddForm.of(ProviderPresets.all.first()), providers = listOf(openai),
        systemSpeech = SystemCapability(available = true, onDevice = false),
        sttCatalog = VoiceCatalogSnapshot(
            services = listOf(
                SttSelectionController.SYSTEM_STT_SERVICE,
                VoiceService("provider:p1", "p1", VoiceAccount.ExistingProvider("p1")),
                VoiceService("stt-doubao", "豆PackageVoice", VoiceAccount.VoiceOwned("s")),
            ),
            models = listOf(
                SttSelectionController.SYSTEM_STT_MODEL,
                VoiceModel("provider:p1", "gpt-transcribe", "gpt-transcribe", stt = SttBinding(SttProtocol.AudioTranscriptions)),
                VoiceModel("stt-doubao", "doubao", "Doubao Streaming", stt = SttBinding(SttProtocol.DoubaoStreaming)),
            ),
            selections = VoiceSelections(stt = stt),
        ),
    )

    @Test fun providersAreGroupedAndAddProviderOpensTheVoiceDirectory() {
        val picked = mutableListOf<Any>()
        val asked = mutableListOf<VendorDirectoryRequest.Ask>()
        compose.setContent {
            VexiaZovexTheme {
                SpeechInputPage(
                    ui(SttSelection.Model(SttSelectionController.SYSTEM_STT_REF)),
                    SpeechPickActions(pick = { picked += it }, pickRef = { picked += it }),
                    onBack = {}, onOpenVoicePacks = null, onAsk = { asked += it },
                )
            }
        }
        compose.onNodeWithTag("speech-system").assertIsSelected()
        compose.onNodeWithTag("speech-try").assertExists()
        compose.onNodeWithText("This phone").assertExists()
        compose.onNodeWithText("My OpenAI").performScrollTo()
        compose.onNodeWithText("豆PackageVoice").performScrollTo()
        compose.onNodeWithText("Text after you finish · Billed by usage").assertExists()

        compose.onNodeWithTag("voice-choice-stt-doubao-doubao").performScrollTo().performClick()
        assertEquals(listOf<Any>(VoiceModelRef("stt-doubao", "doubao", com.wangzan101.vexia_zovex.voice.model.VoiceCapability.STT)), picked)

        compose.onNodeWithTag("speech-off").performClick()
        assertEquals(SpeechChoice.Off, picked.last())

        compose.onNodeWithTag("media-add-provider").performScrollTo().performClick()
        assertEquals(listOf(VendorDirectoryRequest.Ask(Ability.Listen)), asked)
    }
}

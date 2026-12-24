package com.wangzan101.vexia_zovex.calls.ui

import com.wangzan101.vexia_zovex.calls.CallConfig
import com.wangzan101.vexia_zovex.calls.CallMsg
import com.wangzan101.vexia_zovex.calls.CallRuntimeState
import com.wangzan101.vexia_zovex.i18n.ResFileTexts
import com.wangzan101.vexia_zovex.i18n.UiText
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class CallSetupChecklistTest {
    private fun <T> withTexts(folder: String, tag: String, block: () -> T): T {
        val previous = UiText.source
        UiText.source = ResFileTexts(folder, Locale.forLanguageTag(tag))
        try { return block() } finally { UiText.source = previous }
    }

    /** Background standby受阻原因必须走 CallText.display() 按Current界面LanguageShow,不能靠 toString() 拼进Chinese原文。 */
    @Test fun standbyBlockedReasonUsesCurrentUiLanguage() {
        val lockNote = "Lock screen note."
        val state = CallRuntimeState(backgroundStandbyBlockedReason = CallMsg.STANDBY_ALLOW_NOTIFICATIONS())

        withTexts("values", "en") {
            assertEquals(
                "Allow background standby notifications\n$lockNote",
                callBackgroundStandbyNote(state, lockNote),
            )
        }
        withTexts("values-ja", "ja") {
            assertEquals(
                "バックグラウンド待機のNotificationsを許可してください\n$lockNote",
                callBackgroundStandbyNote(state, lockNote),
            )
        }
        withTexts("values-zh", "zh") {
            assertEquals(
                "Allow background standby notifications\n$lockNote",
                callBackgroundStandbyNote(state, lockNote),
            )
        }
    }

    @Test fun standbyBlockedReasonIsHiddenWhileStartingOrAbsent() {
        val lockNote = "Lock screen note."
        val starting = CallRuntimeState(
            backgroundStandbyStarting = true,
            backgroundStandbyBlockedReason = CallMsg.STANDBY_ALLOW_NOTIFICATIONS(),
        )
        withTexts("values", "en") {
            assertEquals(lockNote, callBackgroundStandbyNote(starting, lockNote))
            assertEquals(lockNote, callBackgroundStandbyNote(CallRuntimeState(), lockNote))
        }
    }

    /** Phone call audio平时不算一步;第一通Phone后SpeakSoundNo,才多出这一步。 */
    @Test fun audioStepOnlyAfterAFailedSoundCheck() {
        val device = CallDeviceReadiness(emptyList(), CallNotificationBlock.None, CallBatteryPolicy.values().first())
        val state = CallRuntimeState(prepared = true, shellConnected = true)
        val ok = CallConfig(enabled = true)
        assertEquals(emptyList<CallSetupStep>(), callSetupMissing(ok, state, device, voiceReady = true).filter { it == CallSetupStep.Audio })
        assertEquals(listOf(CallSetupStep.Audio),
            callSetupMissing(ok.copy(audioCheckFailed = true), state, device, voiceReady = true).filter { it == CallSetupStep.Audio })
    }
}

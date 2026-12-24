package com.wangzan101.vexia_zovex.calls

import com.wangzan101.vexia_zovex.settings.FeatureFlagsCapsuleTest.MemoryPrefs
import org.junit.Assert.assertEquals
import org.junit.Test

/** AI 最长通话时长由 Vexia Zovex 定,不放出来:不管以前存过什么,读出来都是Default的 600 秒。 */
class CallSettingsDurationTest {
    @Test fun durationIsAlwaysTheDefault() {
        for (stored in listOf(0, 5, 120, 9_999)) {
            val prefs = MemoryPrefs()
            prefs.edit().putInt("max_seconds", stored).commit()
            assertEquals(CallPolicy.DEFAULT_SECONDS, CallSettings(prefs).state.value.maxCallSeconds)
        }
    }

    /** Sound检查SpeakNoRemember来,Use过接法清掉;重New读出来也一样。 */
    @Test fun audioCheckFailureSurvivesReloadUntilCleared() {
        val prefs = MemoryPrefs()
        val settings = CallSettings(prefs)
        settings.save(settings.state.value.copy(audioCheckFailed = true))
        assertEquals(true, CallSettings(prefs).state.value.audioCheckFailed)
        settings.save(settings.state.value.copy(audioMode = CallAudioMode.REDIRECT, audioCheckFailed = false))
        assertEquals(false, CallSettings(prefs).state.value.audioCheckFailed)
    }
}

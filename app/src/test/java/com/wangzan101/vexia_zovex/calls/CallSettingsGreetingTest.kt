package com.wangzan101.vexia_zovex.calls

import com.wangzan101.vexia_zovex.settings.FeatureFlagsCapsuleTest.MemoryPrefs
import org.junit.Assert.assertEquals
import org.junit.Test

class CallSettingsGreetingTest {
    @Test fun customAndExplicitlyEmptyGreetingsSurviveReopeningSettings() {
        val prefs = MemoryPrefs()
        val settings = CallSettings(prefs)
        assertEquals(CallPolicy.DEFAULT_GREETING, settings.state.value.greeting)

        settings.save(settings.state.value.copy(greeting = "YouOK", systemPrompt = "YouOK"))
        assertEquals("YouOK", prefs.getString("greeting", null))
        val reopened = CallSettings(prefs)
        assertEquals("YouOK", reopened.state.value.greeting)
        assertEquals("YouOK", reopened.state.value.systemPrompt)

        reopened.save(reopened.state.value.copy(greeting = " "))
        assertEquals(" ", prefs.getString("greeting", null))
        val cleared = CallSettings(prefs).state.value
        assertEquals(" ", cleared.greeting)
        assertEquals("YouOK", cleared.systemPrompt)
    }
}

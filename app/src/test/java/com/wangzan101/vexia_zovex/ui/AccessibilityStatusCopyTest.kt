package com.wangzan101.vexia_zovex.ui

import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import com.wangzan101.vexia_zovex.settings.ui.Fix
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy

class AccessibilityStatusCopyTest {
    @get:Rule val texts = EnglishTexts()

    @Test fun restrictedDisabledAccessibilityExplainsTheAppInfoRoute() {
        val problem = Problem.Accessibility(AccessibilityState.Off, restrictedSettings = true)
        assertTrue(StatusCopy.banner(problem).detail.contains("AllowRestricted制的Settings"))
        val explanation = StatusCopy.explain(problem, "14")
        assertTrue(explanation.body.contains("Apply信息"))
        assertTrue(explanation.body.contains("如果有此项"))
        assertFalse(explanation.body.contains("Turn off后重NewTurn on"))
        assertEquals(Fix.OpenAccessibility, explanation.fix)
        assertEquals(Fix.OpenAppInfo, explanation.secondaryAction?.second)
    }

    @Test fun unrestrictedDisabledAccessibilityOpensAccessibilitySettings() {
        val problem = Problem.Accessibility(AccessibilityState.Off)
        assertFalse(StatusCopy.banner(problem).detail.contains("AllowRestricted制的Settings"))
        val explanation = StatusCopy.explain(problem, "14")
        assertEquals(Fix.OpenAccessibility, explanation.fix)
        assertNull(explanation.secondaryAction)
    }
}

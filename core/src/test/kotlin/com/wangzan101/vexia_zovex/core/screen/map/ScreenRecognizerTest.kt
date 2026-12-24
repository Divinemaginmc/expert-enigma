package com.wangzan101.vexia_zovex.core.screen.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRecognizerTest {
    private fun node(id: String, vararg anchors: String) = ScreenNode(id = id, app = "com.example.app", anchors = anchors.associateWith { 1 })

    @Test fun fullMatchRecognizesScreen() {
        val n = node("a", "关于本机", "Settings", "More")
        val r = ScreenRecognizer.identify(setOf("关于本机", "Settings", "More"), listOf(n))
        assertNotNull(r)
        assertEquals("a", r!!.id)
        assertEquals(setOf("关于本机", "Settings", "More"), r.matched)
        assertEquals(1.0, r.confidence, 1e-9)
    }

    @Test fun missingOneAnchorStillRecognizes() {
        // 一页两种结构的「缺 banner」：少一个骨架锚点仍认对（覆盖率 < 1.0 容忍）
        val n = node("a", "关于本机", "Settings", "More")
        val r = ScreenRecognizer.identify(setOf("关于本机", "Settings"), listOf(n))
        assertNotNull(r)
        assertEquals("a", r!!.id)
        assertEquals(setOf("关于本机", "Settings"), r.matched)
        assertTrue(r.confidence >= 0.5)
    }

    @Test fun commonWordAcrossScreensDoesNotMergeThem() {
        // 「Confirm」在两屏都出现：只看到这个通用字，稀有度把置信度压到阈ValueDown，不认成任何一屏
        val a = node("a", "Save", "Confirm")
        val b = node("b", "Cancel", "Confirm")
        assertNull(ScreenRecognizer.identify(setOf("Confirm"), listOf(a, b)))
    }

    @Test fun rarityDisambiguatesWhenUniqueAnchorAlsoPresent() {
        // 通用字 + 只属于 A 的「Save」→ 认 A，不认 B
        val a = node("a", "Save", "Confirm")
        val b = node("b", "Cancel", "Confirm")
        val r = ScreenRecognizer.identify(setOf("Confirm", "Save"), listOf(a, b))
        assertNotNull(r)
        assertEquals("a", r!!.id)
    }

    @Test fun screenNotInGraphReturnsNull() {
        val n = node("a", "关于本机", "Settings")
        assertNull(ScreenRecognizer.identify(setOf("某个全New界面的Title"), listOf(n)))
    }

    @Test fun onlyFuzzyAnchorsReturnsNull() {
        // 两屏共享「Confirm」「Back」，只看到这些Blur字 → Low于阈Value → 不知道
        val a = node("a", "Confirm", "Back", "关于本机")
        val b = node("b", "Confirm", "Back", "Settings")
        assertNull(ScreenRecognizer.identify(setOf("Confirm", "Back"), listOf(a, b)))
    }
}

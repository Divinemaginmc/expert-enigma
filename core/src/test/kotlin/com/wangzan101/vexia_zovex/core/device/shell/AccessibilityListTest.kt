package com.wangzan101.vexia_zovex.core.device.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityListTest {
    private val vexia_zovex = PermissionCommands.accessibilityService("com.wangzan101.vexia_zovex")
    private val vexia_zovexLong = "com.wangzan101.vexia_zovex/com.wangzan101.vexia_zovex.a11y.VexiaZovexAccessibilityService"
    private val other = "com.example.reader/.ReaderService"
    private val other2 = "org.sample.keys/org.sample.keys.KeyService"

    @Test
    fun emptyOrUnsetValues() {
        listOf(null, " ", "   ", "null", "null\n", ":", " : ").forEach { raw ->
            assertEquals("raw=$raw", emptyList<String>(), AccessibilityList.entries(raw))
            assertFalse(AccessibilityList.contains(raw, vexia_zovex))
            assertEquals(vexia_zovex, AccessibilityList.with(raw, vexia_zovex))
            assertEquals(" ", AccessibilityList.without(raw, vexia_zovex))
        }
    }

    @Test
    fun appendKeepsOtherServicesInOrder() {
        assertEquals("$other:$vexia_zovex", AccessibilityList.with(other, vexia_zovex))
        assertEquals("$other:$other2:$vexia_zovex", AccessibilityList.with("$other:$other2\n", vexia_zovex))
    }

    @Test
    fun alreadyPresentIsNotDuplicated() {
        assertEquals("$other:$vexia_zovex", AccessibilityList.with("$other:$vexia_zovex", vexia_zovex))
        // 系统里存的是完整类名写法,也算已经有了
        assertEquals("$vexia_zovexLong:$other", AccessibilityList.with("$vexia_zovexLong:$other", vexia_zovex))
        assertTrue(AccessibilityList.contains(vexia_zovexLong, vexia_zovex))
    }

    @Test
    fun removeKeepsOthersAndHandlesBothSpellings() {
        assertEquals("$other:$other2", AccessibilityList.without("$other:$vexia_zovex:$other2", vexia_zovex))
        assertEquals(other, AccessibilityList.without("$vexia_zovexLong:$other", vexia_zovex))
        assertEquals(other, AccessibilityList.without(other, vexia_zovex))
        assertEquals(" ", AccessibilityList.without(vexia_zovex, vexia_zovex))
    }

    @Test
    fun strayColonsAndSpacesAreCleanedUp() {
        assertEquals("$other:$other2:$vexia_zovex", AccessibilityList.with(":$other:: $other2 :", vexia_zovex))
        assertEquals("$other:$other2", AccessibilityList.without("$other::$vexia_zovex:$other2:", vexia_zovex))
    }

    @Test
    fun differentServiceOfSamePackageIsNotConfused() {
        val sibling = "com.wangzan101.vexia_zovex/.a11y.OtherService"
        assertFalse(AccessibilityList.contains(sibling, vexia_zovex))
        assertEquals(sibling, AccessibilityList.without("$sibling:$vexia_zovex", vexia_zovex))
    }
}

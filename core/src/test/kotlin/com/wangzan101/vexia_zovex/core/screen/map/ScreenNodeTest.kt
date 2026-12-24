package com.wangzan101.vexia_zovex.core.screen.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ScreenNodeTest {
    @Test fun screenIdIsDeterministicAndStable() {
        val a = ScreenId.of("com.example.app", "关于本机|Settings")
        val b = ScreenId.of("com.example.app", "关于本机|Settings")
        assertEquals(a, b) // 同Input两次相同
        assertEquals(16, a.length) // 16 hex
        assertNotEquals(ScreenId.of("com.example.app", "关于本机|Settings"), ScreenId.of("com.other.app", "关于本机|Settings")) // 不同 app
        assertNotEquals(ScreenId.of("com.example.app", "关于本机|Settings"), ScreenId.of("com.example.app", "关于本机|Settings|More")) // 不同签名
        assertEquals(a, ScreenId.of("com.example.app", "关于本机|Settings")) // 稳定，不随Time变
    }

    @Test fun transitionKeyUsesTupleNotCounters() {
        val a = Transition("click", "Settings", TransitionEffect.NAVIGATED, "target", count = 1, offTrack = 0)
        val b = Transition("click", "Settings", TransitionEffect.NAVIGATED, "target", count = 9, offTrack = 3)
        assertEquals(a.key(), b.key()) // 同一 (动作, 目标, 效果, 到哪屏) 是一条边，次数/跑偏另计
        val c = Transition("click", "Back", TransitionEffect.NAVIGATED, "target", count = 1)
        assertNotEquals(a.key(), c.key()) // 目标不同则不同边
    }
}

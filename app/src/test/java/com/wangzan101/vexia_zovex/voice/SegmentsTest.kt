package com.wangzan101.vexia_zovex.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentsTest {
    @Test
    fun chineseSegmentsJoinWithoutSpace() {
        val s = Segments()
        assertEquals("帮我", s.partial("帮我"))
        s.segmentDone("帮我订票")
        assertEquals("帮我订票Tomorrow", s.partial("Tomorrow"))
    }

    @Test
    fun englishSegmentsJoinWithOneSpace() {
        val s = Segments()
        s.segmentDone("book a")
        assertEquals("book a train", s.partial("train"))
        s.segmentDone("train")
        assertEquals("book a train", s.full())
    }

    @Test
    fun fullTrimsAndIncludesPendingPartial() {
        val s = Segments()
        s.segmentDone("  hello ")
        s.partial(" world  ")
        assertEquals("hello world", s.full())
    }

    @Test
    fun blankSegmentsAreIgnored() {
        val s = Segments()
        s.segmentDone("YouOK")
        s.segmentDone(" ")
        assertEquals("YouOK", s.full())
    }

    @Test
    fun partialSplitsLastFourCodePointsAsTail() {
        assertEquals(SpeechEvent.Partial("帮我订", "TomorrowDown午"), Segments.split("帮我订TomorrowDown午"))
        assertEquals(SpeechEvent.Partial(" ", "hi"), Segments.split("hi"))
        // 表情占两个 UTF-16 单位,按码点数不拆开
        assertEquals(SpeechEvent.Partial("a", "b😀cd"), Segments.split("ab😀cd"))
    }
}

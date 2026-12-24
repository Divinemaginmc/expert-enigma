package com.wangzan101.vexia_zovex.core.learn.replay

import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteSlotsTest {
    private fun route(template: String, slots: Int) = Route("r", template, slots, emptyList(), emptyMap(), emptyList(), lastUsedMs = 0)

    @Test fun bindsExactOriginalTextAndOutOfOrderSlotNumbers() {
        assertEquals(listOf("hello world", "张三丰"),
            RouteSlots.extract(route("给 {2} 发MessagesSpeak {1}", 2), "给 张三丰 发MessagesSpeak hello world"))
        assertEquals(emptyList<String>(), RouteSlots.extract(route("OpenSettings", 0), "Open Settings"))
    }

    @Test fun preservesLeadingAndTrailingWhitespaceInsideOriginalParameterSpans() {
        val content = "    indented\n"
        assertEquals(listOf(content), RouteSlots.extract(route("把以DownContent写入备忘录：{1}", 1),
            "把以DownContent写入备忘录：$content"))
        assertEquals(listOf("\n  hello world\n", "张三"), RouteSlots.extract(route("给{2}Send「{1}」", 2),
            "给张三Send「\n  hello world\n」"))
        assertEquals(listOf("  hello  "), RouteSlots.extract(route("写{1}然后Save", 1), "写  hello  然后Save"))
    }

    @Test fun changedWhitespaceInFixedSegmentsFallsBackInsteadOfGuessingBoundaries() {
        assertNull(RouteSlots.extract(route("在 备忘录里写{1}", 1), "在备忘录里写Content"))
        assertNull(RouteSlots.extract(route("写{1}然后 Save", 1), "写Content然后Save"))
        assertNull(RouteSlots.extract(route("写{1} {2}", 2), "写Content Other"))
    }

    @Test fun ambiguousBoundariesAndRepeatedValuesAreNotGuessed() {
        assertNull(RouteSlots.extract(route("给{1}发MessagesSpeak{2}", 2), "给张三发MessagesSpeak李四发MessagesSpeakYouOK"))
        assertNull(RouteSlots.extract(route("给{1}发MessagesSpeak{2}", 2), "给OK发MessagesSpeakOK"))
        assertNull(RouteSlots.extract(route("写{1}{2}", 2), "写甲乙丙"))
        assertNull(RouteSlots.extract(route("写{1}然后{1}", 1), "写甲然后甲"))
    }

    @Test fun rejectsMissingBoundariesExtraInstructionsAndExcessiveSearch() {
        assertNull(RouteSlots.extract(route("OpenSettings", 0), "OpenSettings并Turn off蓝牙"))
        assertNull(RouteSlots.extract(route("写{1}然后Save", 1), "写Content然后Save并Delete"))
        assertNull(RouteSlots.extract(route("写{1}", 1), "写"))
        assertNull(RouteSlots.extract(route("写{1}", 1), "写" + "a".repeat(8_001)))
        assertNull(RouteSlots.extract(route("写{1}然后{2}Save", 2), "写Content" + "然后".repeat(200)))
    }

    /** 原话or模板带着Mini apps页面Value的Mark:都按原字比,两个方向都对得Up。 */
    @Test fun pageValueMarksDoNotBreakMatching() {
        val typed = route("搜{1}", 1)
        val asked = "搜" + PageValues.mark("香蕉")
        assertEquals(listOf("香蕉"), RouteSlots.extract(typed, asked))
        assertEquals(RouteChoice(typed, listOf("香蕉")), RouteMatcher.validated(typed, listOf("香蕉"), asked))
        // 早先按带Mark的原话Remember的模板
        val old = route("搜" + PageValues.OPEN + "{1}" + PageValues.CLOSE, 1)
        assertEquals(listOf("苹果"), RouteSlots.extract(old, "搜苹果"))
        assertEquals(RouteChoice(old, listOf("苹果")), RouteMatcher.validated(old, listOf("苹果"), "搜苹果"))
    }
}

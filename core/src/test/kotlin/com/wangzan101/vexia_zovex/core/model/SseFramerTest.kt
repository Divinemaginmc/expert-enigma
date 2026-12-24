package com.wangzan101.vexia_zovex.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SseFramerTest {
    private fun frame(body: String): List<String> {
        val framer = SseFramer()
        val out = body.lineSequence().mapNotNull { framer.feed(it) }.toMutableList()
        framer.flush()?.let { out += it }
        return out
    }

    /** Data为空白的事件Don’t sendContent,分帧层就不交出;流式读和整份 SSE Reply两条路都经过这里。 */
    @Test fun blankDataEventsAreNotEmitted() {
        val body = "data: a\n\ndata:\n\ndata: \n\ndata:\ndata:\n\nevent: ping\ndata:  \n\ndata: b\n\ndata:"
        assertEquals(listOf("a", "b"), frame(body))
    }

    /** 停顿看门狗只认带Content的 `data:` 行:空白事件是保活,不算Data。 */
    @Test fun onlyDataLinesWithContentCarryData() {
        val content = listOf("data: a", "data:  a", "data:{}", "data: [DONE]", "data:\t{}")
        val keepAlive = listOf("data:", "data: ", "data:  ", "data:\t", " ", " ", ": OPENROUTER PROCESSING", "event: ping", "id: 7", "retry: 100")
        content.forEach { assertTrue("「$it」带Content", SseFramer.carriesData(it)) }
        keepAlive.forEach { assertFalse("「$it」Don’t sendContent", SseFramer.carriesData(it)) }
    }

    @Test fun multiLineDataIsJoinedAndKept() {
        assertEquals(listOf("x\ny", "[DONE]"), frame("data: x\ndata: y\n\n: keep-alive\n\ndata: [DONE]\n\n"))
    }
}

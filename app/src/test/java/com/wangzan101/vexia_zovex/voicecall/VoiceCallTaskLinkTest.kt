package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.core.agent.Turn as ChatTurn
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCallTaskLinkTest {
    private val saved = listOf(
        ChatTurn("开Settings", "开OK了", "succeeded", runId = "run-1"),
        ChatTurn("再看Down蓝牙", "看了", "succeeded", runId = "run-2"),
        ChatTurn("谢谢", " ", "desk"),
    )

    @Test fun `On it的Open正在跑的那次`() {
        assertEquals("run-3", VoiceCallTaskLink.runFor(DeskTaskPhase.Running, "run-3") { saved })
        assertEquals("run-3", VoiceCallTaskLink.runFor(DeskTaskPhase.NeedsYou, "run-3") { saved })
    }

    @Test fun `On it却还没起运行时不拿Up一次的冒充`() {
        assertNull(VoiceCallTaskLink.runFor(DeskTaskPhase.Running, null) { saved })
    }

    @Test fun `Queue的还没开跑,退回会话`() {
        assertNull(VoiceCallTaskLink.runFor(DeskTaskPhase.Queued, "run-3") { saved })
    }

    @Test fun `办完的Open会话里Recent一次运行`() {
        assertEquals("run-2", VoiceCallTaskLink.runFor(DeskTaskPhase.Done, null) { saved })
        assertEquals("run-2", VoiceCallTaskLink.runFor(DeskTaskPhase.Failed, null) { saved })
        assertEquals("run-3", VoiceCallTaskLink.runFor(DeskTaskPhase.Cancelled, "run-3") { error("在跑的那次还在,None读存储") })
        assertNull(VoiceCallTaskLink.runFor(DeskTaskPhase.Done, null) { emptyList() })
    }
}

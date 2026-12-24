package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.agent.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceCallConversationTest {
    @get:Rule val tmp = TemporaryFolder()
    private val parents = mapOf("task-1" to "main")

    @Test fun `Chat页开着一条普通会话,通话接着它`() {
        assertEquals("main", VoiceCallConversation.pick("main", parents::get) { error("不该New开") })
    }

    @Test fun `Chat页停在前台派出的任务会话里,通话接回它的前台会话,之前的通话还在`() {
        assertEquals("main", VoiceCallConversation.pick("task-1", parents::get) { error("不该New开") })
    }

    @Test fun `Chat页是空白New chat,占Down一条,Chat页也停到这条Up,Down次Open还是它`() {
        var showing: String? = null
        val claim = { "fresh".also { showing = it } }
        val first = VoiceCallConversation.pick(showing, parents::get, claim)
        assertEquals("fresh", first)
        assertTrue(showing == "fresh")
        assertEquals(first, VoiceCallConversation.pick(showing, parents::get) { error("第二次不该再New开") })
    }

    @Test fun `父Conversations删掉后在保留子Conversations里发起通话,落在子Conversations且不复活父Conversations`() {
        val store = ConversationStore(tmp.newFolder())
        store.setDeskParent("child", "parent")
        // 父Conversations首轮尚未落盘时,本进程内派出的任务仍归属父Conversations
        assertEquals("parent", VoiceCallConversation.pick("child", store::availableDeskParent) { error("不该New开") })

        store.append("parent", Turn("帮我查车次", "已派Background处理", "succeeded"))
        store.append("child", Turn("查明早车次", "七点发车", "succeeded"))
        store.delete("parent")

        val picked = VoiceCallConversation.pick("child", store::availableDeskParent) { error("不该New开") }
        assertEquals("child", picked)
        store.append(picked, Turn("Change查后天的", "已查OK", "succeeded"))
        assertFalse(store.exists("parent"))
        assertEquals(listOf("child"), store.list().map { it.id })
    }
}

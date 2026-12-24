package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.CurrentChat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 点开空闲图标时卡片接着哪个Conversations:User在 App 里所在的那个([CurrentChat]),NoneRecords时接着Recent那个(Calls方读出来的兜底),
 * New开还没Talk的Conversations是一张New chat卡片。纯逻辑,不读盘;只有 [CapsuleIdle.started] 那条读写临时Directory里的ConversationsRecords。
 */
class CapsuleIdleTest {
    @get:Rule val tmp = TemporaryFolder()

    private val recent = CardView.Chat("c-old", title = "订票")

    @Test fun noRecordFallsBackToTheMostRecentConversation() {
        assertEquals(recent, CapsuleIdle.chat(null, recent))
        // 一个Conversations都None:New chat卡片
        assertEquals(CardView.Chat(null), CapsuleIdle.chat(null, null))
    }

    @Test fun aBrandNewConversationIsAFreshCard() {
        val card = CapsuleIdle.chat(CurrentChat.Fresh, recent)
        assertEquals(CardView.Chat(null, fresh = true), card)
        // None编号:在卡片里Talk时由Calls方New开一个
        assertEquals(null, card.target)
    }

    @Test fun theConversationOnScreenWins() {
        val asked = mutableListOf<String>()
        val card = CapsuleIdle.chat(CurrentChat.Open("c-new"), recent) { id -> asked += id; "查Delivery" }
        assertEquals(CardView.Chat("c-new", title = "查Delivery", current = true), card)
        // 只查它的Title:兜底那个的Title用不Up
        assertEquals(listOf("c-new"), asked)
        // 记着它是「User此刻在的那个」,卡片那边据此不让旧任务压过来
        assertEquals(true, card.current)
    }

    /** NoneTitle的Conversations(编号已有", "还没起OKName)照样接着它,只是卡片顶Up不写Title。 */
    @Test fun aConversationWithoutATitleIsStillContinued() {
        val card = CapsuleIdle.chat(CurrentChat.Open("c-new"), recent) { null }
        assertEquals(CardView.Chat("c-new", title = null, current = true), card)
        assertEquals("c-new", card.target)
    }

    /** 在胶囊里Fromor接着Speak的Conversations记为CurrentConversations(读写真实的ConversationsDirectory):再点开空闲图标接着它,不回到 App 里Up次Open的那个。 */
    @Test fun aConversationStartedInTheCapsuleBecomesCurrent() {
        val dir = tmp.newFolder()
        val store = ConversationStore(dir)
        store.setCurrent(CurrentChat.Open("c-app"))
        CapsuleIdle.started(store, "c-capsule")
        assertEquals("c-capsule", CapsuleIdle.chat(store.currentChat(), recent).target)
        // 记在盘Up:进程重启后读到的也是它
        assertEquals(CurrentChat.Open("c-capsule"), ConversationStore(dir).currentChat())
    }
}

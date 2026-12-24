package com.wangzan101.vexia_zovex.miniapp

import com.wangzan101.vexia_zovex.core.miniapp.ActionResult
import com.wangzan101.vexia_zovex.core.miniapp.AppOrigin
import com.wangzan101.vexia_zovex.core.miniapp.IndexApp
import com.wangzan101.vexia_zovex.core.miniapp.PageCaller
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppEntry
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppPort
import com.wangzan101.vexia_zovex.core.miniapp.SaveOutcome
import com.wangzan101.vexia_zovex.core.miniapp.SaveRequest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Mini apps绑定的Conversations（设计稿 §11.2）在前台Conversations里：Mini apps绑在建它的那个子ConversationsUp，「Edit」Open的是它所属的前台Conversations，
 * User在那里Speak的话由前台再开一个New的子Conversations去办。那个New的子Conversations也要按绑定的Conversations开局（预先Expand", "带名片）。
 */
class MiniAppBoundConversationTest {
    private fun entry(id: String, conversation: String?) = MiniAppEntry(id, id, 1, 0L, 0L, 0L, AppOrigin.Own, conversation)

    // 子Conversations → 前台Conversations
    private val parents = mapOf("child-1" to "desk", "child-2" to "desk", "other-child" to "other")

    @Test fun aNewDeskChildFindsTheAppBoundToItsSibling() {
        val entries = listOf(entry("ledger-3f9a", "child-1"))
        assertEquals("ledger-3f9a", MiniApps.boundInDesk(entries, "child-2", parents::get))
        // 前台Conversations自己（「派 Vexia Zovex 去办」", "建议的「OK」直接在绑定的Conversations里开任务时）也认
        assertEquals("ledger-3f9a", MiniApps.boundInDesk(entries, "desk", parents::get))
    }

    @Test fun aNewDeskChildFindsTheAppBoundToItsDesk() {
        // 「Edit」时还没绑过：New开一个Conversations绑Up，User在里面Speak的话也经前台交给子Conversations
        val entries = listOf(entry("ledger-3f9a", "desk"))
        assertEquals("ledger-3f9a", MiniApps.boundInDesk(entries, "child-1", parents::get))
    }

    @Test fun otherConversationsStayUnbound() {
        val entries = listOf(entry("ledger-3f9a", "child-1"), entry("price-8c21", null))
        assertNull(MiniApps.boundInDesk(entries, "other-child", parents::get))
        assertNull(MiniApps.boundInDesk(entries, "plain", parents::get))
    }

    @Test fun ownBindingWinsThenTheLatestInTheDesk() {
        val entries = listOf(entry("ledger-3f9a", "child-2"), entry("price-8c21", "child-1"))
        // 绑在自己身Up的优先
        assertEquals("ledger-3f9a", MiniApps.boundInDesk(entries, "child-2", parents::get))
        // 都是同一个前台Conversations里的：取登记里Last的（Recent建立or绑定的）
        assertEquals("price-8c21", MiniApps.boundInDesk(entries, "desk", parents::get))
    }

    @Test fun theTaskPortAnswersBoundToThroughTheDesk() {
        val base = object : MiniAppPort {
            override fun list(): List<IndexApp> = emptyList()
            override fun card(id: String): String? = null
            override fun file(id: String, path: String): String? = null
            override fun query(id: String, action: String?, sql: String?, params: JsonObject, forModel: Boolean): ActionResult = error("unused")
            override suspend fun run(id: String, action: String, params: JsonObject, source: String, allowAsk: Boolean, page: PageCaller?): ActionResult = error("unused")
            override fun undo(id: String, batch: Long, source: String): ActionResult = error("unused")
            override fun batchOf(id: String, table: String, row: Long): Long? = null
            override suspend fun save(req: SaveRequest): SaveOutcome = error("unused")
            override fun boundTo(conversationId: String): String? = null
            override fun signals(id: String, signals: Set<String>) {}
        }
        val port = MiniAppTaskPort(base, { null }, { }, bound = { if (it == "child-2") "ledger-3f9a" else null })
        assertEquals("ledger-3f9a", port.boundTo("child-2"))
        assertNull(port.boundTo("plain"))
    }
}

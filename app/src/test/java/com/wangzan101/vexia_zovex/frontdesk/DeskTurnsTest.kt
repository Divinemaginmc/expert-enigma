package com.wangzan101.vexia_zovex.frontdesk

import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.frontdesk.DeskBrain
import com.wangzan101.vexia_zovex.core.frontdesk.DeskLedger
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPort
import com.wangzan101.vexia_zovex.core.frontdesk.DeskToolExecutor
import com.wangzan101.vexia_zovex.core.frontdesk.DispatchOutcome
import com.wangzan101.vexia_zovex.core.frontdesk.ReplyContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 前台一轮(Chat页和外部入口共用的那一份)。 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeskTurnsTest {
    @get:Rule val tmp = TemporaryFolder()

    private object NoPort : DeskTaskPort {
        override fun dispatch(words: String, note: String, parentConversation: String, resultOf: String?) = DispatchOutcome.Failed("none")
        override fun state(taskId: String): StateFlow<TaskState>? = null
        override fun queuePosition(taskId: String): Int? = null
        override fun steer(taskId: String, words: String) = false
        override fun answer(taskId: String, words: String) = false
        override fun cancel(taskId: String) = false
    }

    private class SaysBrain(val words: String) : DeskBrain {
        val seeded = mutableListOf<List<Turn>>()
        override suspend fun reply(userText: String, ctx: ReplyContext) { ctx.say(words) }
        override suspend fun lateResult(name: String, result: JsonObject, ctx: ReplyContext) {}
        override suspend fun notice(text: String, ctx: ReplyContext) {}
        override fun remember(assistantText: String) {}
        override fun seed(prior: List<Turn>) { seeded += prior }
    }

    private fun TestScope.turns(store: ConversationStore) = DeskTurns(
        store, { id, words -> DeskToolExecutor(NoPort, DeskLedger(), words, { 0L }, id) }, { _, _ -> },
        backgroundScope, StandardTestDispatcher(testScheduler),
    )

    @Test fun externalWriteFailureIsVisibleWithoutLosingLocalUiFallback() = runTest {
        // 用普通Files代替ConversationsDirectory，让写入ConfirmError。
        val line = turns(ConversationStore(tmp.newFile())).line("c")
        val turn = Turn("question", "answer", DeskTurn.STATUS, via = "Claude")
        val failure = runCatching { line.persist(turn) }.exceptionOrNull()
        assertEquals(true, failure is java.io.IOException)
        line.persist(turn.copy(via = null))
    }

    @Test fun externalPersistOfDeletedConversationFailsWhileChatPersistStaysSilent() = runTest {
        val store = ConversationStore(tmp.newFolder())
        store.append("c", Turn("旧话", "旧回话", DeskTurn.STATUS))
        val turns = turns(store)
        runCurrent()
        val line = turns.line("c")
        store.delete("c")
        val external = Turn("question", "answer", DeskTurn.STATUS, via = "Claude")
        val failure = runCatching { line.persist(external) }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        line.persist(external.copy(via = null))
        assertTrue(store.turns("c").isEmpty())
    }

    @Test fun everyEntryGetsTheSameLineSoOneConversationHasOneQueue() = runTest {
        val turns = turns(ConversationStore(tmp.newFolder()))
        assertSame(turns.line("c"), turns.line("c"))
        assertSame(turns.line("c").queue, turns.line("c").queue)
    }

    @Test fun wordsFromAnotherAssistantAreStoredWithWhereTheyCameFrom() = runTest {
        val store = ConversationStore(tmp.newFolder())
        store.append("c", Turn("在 Vexia Zovex 里Speak的", "OK", DeskTurn.STATUS))
        val line = turns(store).line("c")
        val brain = SaysBrain("OK,我去查。")
        val outcome = line.queue.withLock { line.reply(brain, "帮我比较三款扫地Bot", "desk-1", 5L, object : DeskTurnSink {}, via = "Claude") }
        assertEquals("OK,我去查。", outcome.spoken)
        // 存Down的按时刻排,这一轮按User的话找
        val saved = store.turns("c").single { it.runId == "desk-1" }
        assertEquals("Claude", saved.via)
        assertEquals("帮我比较三款扫地Bot", saved.userText)
        assertEquals("OK,我去查。", saved.outcome)
        // 垫给前台的是存Down的轮次,在 Vexia Zovex 里Speak的也在
        assertEquals(listOf("在 Vexia Zovex 里Speak的"), brain.seeded.single().map { it.userText })
    }

    /** 按步Talk的前台:每一项是一步Speak的话(空串是这一步没开口)。 */
    private class RoundsBrain(val rounds: List<String>) : DeskBrain {
        override suspend fun reply(userText: String, ctx: ReplyContext) {
            rounds.forEachIndexed { i, words -> if (i > 0) ctx.nextRound(); if (words.isNotEmpty()) ctx.say(words) }
        }
        override suspend fun lateResult(name: String, result: JsonObject, ctx: ReplyContext) {}
        override suspend fun notice(text: String, ctx: ReplyContext) {}
        override fun remember(assistantText: String) {}
        override fun seed(prior: List<Turn>) {}
    }

    // 一轮只留一句回话:看到Tools结果后又开口,就Use掉前面几步Speak的;后面不开口,前面Speak的就是回话
    @Test fun aTurnKeepsTheWordsOfTheLastRoundThatSpoke() = runTest {
        val store = ConversationStore(tmp.newFolder())
        val line = turns(store).line("c")
        val live = mutableListOf<String>()
        val sink = object : DeskTurnSink { override suspend fun said(now: String) { live += now } }
        suspend fun turn(id: String, vararg rounds: String) =
            line.queue.withLock { line.reply(RoundsBrain(rounds.toList()), "看Down我的主页", id, 1L, sink) }.spoken
        assertEquals("已经From了:点「我」进主页,读昵称和Data。", turn("d1", "我来接着Actions。", " ", "已经From了:点「我」进主页,读昵称和Data。"))
        assertEquals("OK,我去查。", turn("d2", "OK,我去查。", " "))
        assertEquals("已经From了:点「我」进主页,读昵称和Data。", store.turns("c").single { it.runId == "d1" }.outcome)
        // Chat页Up同样是Use掉,不是接在后面
        assertEquals("已经From了:点「我」进主页,读昵称和Data。", live[1])
    }

    // Delete后旧入口的迟到回话不写回;删后复用编号时UseNew入口,迟到的DeleteNotifications不把New入口丢掉
    @Test fun deletingAConversationDropsLateRepliesAndStartsAFreshLineWhenTheIdIsReused() = runTest {
        val store = ConversationStore(tmp.newFolder())
        store.append("c", Turn("旧话", "旧回话", DeskTurn.STATUS))
        val turns = turns(store)
        runCurrent()
        val stale = turns.line("c")
        assertEquals(0L, stale.epoch)

        // DeleteNotifications还没被收走(没 runCurrent):按旧代次写回也不该把Conversations写回来
        store.delete("c")
        val fresh = turns.line("c")
        assertNotSame(stale, fresh)
        assertTrue(fresh.epoch > stale.epoch)
        stale.persist(Turn("迟到的回话", "旧", DeskTurn.STATUS))
        assertTrue(store.turns("c").isEmpty())

        // 删后New触发的计划在原编号Down留Down结果;New入口照常写入,旧入口的回话仍被丢弃
        store.append("c", Turn("Scheduled结果", "Good morning", "succeeded"), runEpoch = store.epoch("c"))
        stale.persist(Turn("迟到的回话", "旧", DeskTurn.STATUS))
        fresh.persist(Turn("New话", "New回话", DeskTurn.STATUS))
        assertEquals(listOf("Scheduled结果", "New话"), store.turns("c").map { it.userText })
        // 迟到的DeleteNotifications只丢掉旧入口,New入口还在
        assertSame(fresh, turns.line("c"))
    }
}

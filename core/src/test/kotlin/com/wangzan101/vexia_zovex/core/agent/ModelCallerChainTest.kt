package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.net.RateLimitGovernor
import com.wangzan101.vexia_zovex.core.testing.answerReply
import com.wangzan101.vexia_zovex.core.tool.FakeScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Project 3 的链行为:Main modelErrorAutomaticUse备援", "Use过去就留在备援", "不该Use的原样Error。 */
class ModelCallerChainTest {
    private class Scripted(override val name: String, var fail: ModelError?) : ChatModel {
        override val capabilities = Capabilities(toolCalls = true, vision = true, contextTokens = 32_000, reasoning = false)
        var calls = 0
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
            calls++
            fail?.let { throw it }
            return answerReply("ok-$name")
        }
    }

    private val history = listOf(Message(Role.User, listOf(Part.Text("YouOK")), Author.User))

    private fun caller(main: ChatModel, fallbacks: List<ChatModel>) =
        ModelCaller(main, toolDispatcher(FakeScreen()), null, SpeedFlags.OFF, RetryPolicy.NONE, {}, { 0 },
            fallbacks = fallbacks).also { it.reset(" ") }

    @Test fun quotaFallsToFallbackAndSticks() = runTest {
        val main = Scripted("main", ModelError.QuotaExceeded())
        val backup = Scripted("backup", null)
        val caller = caller(main, listOf(backup))
        caller.ask(history, emptyList(), step = 1)
        assertSame(backup, caller.lastMainUsed)
        assertEquals(1, main.calls)
        assertEquals(1, backup.calls)
        // 切过去之后Next直接问备援,不再先撞一次坏掉的Main model
        caller.ask(history, emptyList(), step = 2)
        assertEquals(1, main.calls)
        assertEquals(2, backup.calls)
    }

    @Test fun noFallbackBehavesLikeBefore() = runTest {
        val main = Scripted("main", ModelError.QuotaExceeded())
        val caller = caller(main, emptyList())
        var thrown: Throwable? = null
        try { caller.ask(history, emptyList(), step = 1) } catch (e: ModelError) { thrown = e }
        assertEquals(true, thrown is ModelError.QuotaExceeded)
        assertEquals(1, main.calls)
    }

    @Test fun rateLimitWithNoRetriesFallsToFallbackImmediately() = runTest {
        RateLimitGovernor.reset()
        val main = Scripted("main-rate-limit-none", ModelError.RateLimited(300_000L))
        val backup = Scripted("backup-rate-limit-none", null)
        val caller = caller(main, listOf(backup))
        caller.ask(history, emptyList(), step = 1)
        assertEquals(1, main.calls)
        assertEquals(1, backup.calls)
    }

    @Test fun rateLimitWithFallbackDoesNotWaitForTheFullRetryAfter() = runTest {
        RateLimitGovernor.reset()
        val main = Scripted("main-rate-limit-fallback", ModelError.RateLimited(30_000L))
        val backup = Scripted("backup-rate-limit-fallback", null)
        val retry = RetryPolicy(maxRetries = 3, jitter = { 0.0 })
        val caller = ModelCaller(main, toolDispatcher(FakeScreen()), null, SpeedFlags.OFF, retry, {}, { 0 }, fallbacks = listOf(backup))
            .also { it.reset(" ") }
        caller.ask(history, emptyList(), step = 1)
        assertEquals(1, main.calls)
        assertEquals(1, backup.calls)
    }

    @Test fun rateLimitWithoutFallbackRetriesUpToThePolicyLimit() = runTest {
        // 单Model", "None备援:限流照Strategy的次数Retry(1 次请求 + 3 次Retry),用完原样交出。
        RateLimitGovernor.reset()
        val err = ModelError.RateLimited(1L)
        val main = Scripted("main-rate-limit-single", err)
        val retry = RetryPolicy(maxRetries = 3, jitter = { 0.0 })
        val caller = ModelCaller(main, toolDispatcher(FakeScreen()), null, SpeedFlags.OFF, retry, {}, { 0 })
            .also { it.reset(" ") }
        var thrown: Throwable? = null
        try { caller.ask(history, emptyList(), step = 1) } catch (e: ModelError) { thrown = e }
        RateLimitGovernor.reset()
        assertSame(err, thrown)
        assertEquals(4, main.calls)
    }

    /** 任务主循环和前台同一条规则:Main model在别处撞了限流还在冷却,New任务先问备援", "不干等;备援答不出再回头等Main model。 */
    @Test fun coolingPrimaryIsSkippedForBackupThenRevisited() = runTest {
        RateLimitGovernor.reset { testScheduler.currentTime }
        try {
            RateLimitGovernor.reportRateLimited("main-cooling", 30_000L)
            val main = Scripted("main-cooling", null)
            val backup = Scripted("backup-cooling", null)
            val caller = caller(main, listOf(backup))
            caller.ask(history, emptyList(), step = 1)
            assertEquals(0L, testScheduler.currentTime)
            assertEquals(0, main.calls)
            assertSame(backup, caller.lastMainUsed)

            // 备援答不出:回头等Main model冷却完再问它
            caller.reset(" ")
            backup.fail = ModelError.QuotaExceeded()
            caller.ask(history, emptyList(), step = 1)
            assertEquals(2, backup.calls)
            assertEquals(1, main.calls)
            assertSame(main, caller.lastMainUsed)
            assertEquals(30_000L, testScheduler.currentTime)
        } finally {
            RateLimitGovernor.reset()
        }
    }

    @Test fun chainExhaustionSurfacesPrimaryError() = runTest {
        // 整条链都Error:主Messages是Main model最初的错误,备援的错误进Records(MK-1 第 2 批;第 1 批是直接交出主错误)。
        val mainErr = ModelError.Server(500)
        val main = Scripted("main", mainErr)
        val backup = Scripted("backup", ModelError.Server(503))
        val caller = caller(main, listOf(backup))
        var thrown: Throwable? = null
        try { caller.ask(history, emptyList(), step = 1) } catch (e: ModelError) { thrown = e }
        val chain = thrown as ModelError.ChainFailed
        assertSame(mainErr, chain.primary)
        assertEquals(listOf("main", "backup"), chain.entries.map { it.first })
        assertEquals(1, backup.calls)
    }

    @Test fun mixedFailureSurfacesPrimaryWithTrail() = runTest {
        // Main model是可切Use的错", "备援是不可切Use的错:照样以Main model的错领头,备援的错进Records(MK-1 第 2 批)。
        val mainErr = ModelError.RateLimited(null)
        val main = Scripted("main", mainErr)
        val backup = Scripted("backup", ModelError.BadResponse("HTTP 400 wrapped"))
        val caller = caller(main, listOf(backup))
        var thrown: Throwable? = null
        try { caller.ask(history, emptyList(), step = 1) } catch (e: ModelError) { thrown = e }
        val chain = thrown as ModelError.ChainFailed
        assertSame(mainErr, chain.primary)
        assertEquals(2, chain.entries.size)
        assertTrue(chain.entries[1].second is ModelError.BadResponse)
    }

    @Test fun laterStepFailureStillSurfacesPrimary() = runTest {
        // 第一步切到备援并OK,第二步备援自己Error:Main model的错靠任务级Records还在,仍由它领头(MK-1 第 2 批)。
        val mainErr = ModelError.QuotaExceeded()
        val main = Scripted("main", mainErr)
        val backup = Scripted("backup", null)
        val caller = caller(main, listOf(backup))
        caller.ask(history, emptyList(), step = 1)
        backup.fail = ModelError.BadResponse("HTTP 400 wrapped")
        var thrown: Throwable? = null
        try { caller.ask(history, emptyList(), step = 2) } catch (e: ModelError) { thrown = e }
        val chain = thrown as ModelError.ChainFailed
        assertSame(mainErr, chain.primary)
        assertEquals(listOf("main", "backup"), chain.entries.map { it.first })
    }

    @Test fun singleModelFailureIsNotWrapped() = runTest {
        // None备援", "只试过一个Model:原样交出,不Package ChainFailed。
        val err = ModelError.BadResponse("HTTP 400 wrapped")
        val main = Scripted("main", err)
        val caller = caller(main, emptyList())
        var thrown: Throwable? = null
        try { caller.ask(history, emptyList(), step = 1) } catch (e: ModelError) { thrown = e }
        assertSame(err, thrown)
    }

    @Test fun server4xxSwitchesWithoutSameModelRetry() = runTest {
        // 4xx 是这份请求本身被拒:同一家Retry也没用,直接UseDown一家(MK-1 A-D1 第一点)。
        val main = Scripted("main", ModelError.Server(400))
        val backup = Scripted("backup", null)
        val caller = ModelCaller(main, toolDispatcher(FakeScreen()), null, SpeedFlags.OFF,
            RetryPolicy(maxRetries = 3, jitter = { 0.0 }), {}, { 0 }, fallbacks = listOf(backup)).also { it.reset(" ") }
        caller.ask(history, emptyList(), step = 1)
        assertEquals(1, main.calls)
        assertEquals(1, backup.calls)
        assertSame(backup, caller.lastMainUsed)
    }

    @Test fun server5xxRetriesSameModelFirst() = runTest {
        // 5xx 是一时的故障:先在同一家把Retry用完,才Use备援。
        val main = Scripted("main", ModelError.Server(500))
        val backup = Scripted("backup", null)
        val caller = ModelCaller(main, toolDispatcher(FakeScreen()), null, SpeedFlags.OFF,
            RetryPolicy(maxRetries = 3, jitter = { 0.0 }), {}, { 0 }, fallbacks = listOf(backup)).also { it.reset(" ") }
        caller.ask(history, emptyList(), step = 1)
        assertEquals(4, main.calls)
        assertEquals(1, backup.calls)
        assertSame(backup, caller.lastMainUsed)
    }

    @Test fun nonSwitchableErrorPropagates() = runTest {
        val main = Scripted("main", ModelError.ContentRefused())
        val backup = Scripted("backup", null)
        val caller = caller(main, listOf(backup))
        var thrown: Throwable? = null
        try { caller.ask(history, emptyList(), step = 1) } catch (e: ModelError) { thrown = e }
        assertEquals(true, thrown is ModelError.ContentRefused)
        assertEquals(0, backup.calls)
    }

    @Test fun resetReturnsToMain() = runTest {
        val main = Scripted("main", ModelError.QuotaExceeded())
        val backup = Scripted("backup", null)
        val caller = caller(main, listOf(backup))
        caller.ask(history, emptyList(), step = 1)
        assertSame(backup, caller.lastMainUsed)
        main.fail = null
        caller.reset(" ")
        caller.ask(history, emptyList(), step = 2)
        assertSame(main, caller.lastMainUsed)
    }

    /** 先给一条带私有字段的Reply", "之后按 [thenFail] Error的假Model;顺手RememberLast一次收到的历史。 */
    private class Recorder(override val name: String, val first: ModelReply?, val thenFail: ModelError?) : ChatModel {
        override val capabilities = Capabilities(toolCalls = true, vision = true, contextTokens = 32_000, reasoning = false)
        var calls = 0
        var seen: List<Message> = emptyList()
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
            calls++
            seen = messages
            if (calls == 1 && first != null) return first
            thenFail?.let { throw it }
            return answerReply("ok-$name")
        }
    }

    private val richReply = ModelReply(
        listOf(
            Part.Thinking("inner", opaque = "think-opaque"),
            Part.ToolCall("c1", "tap", "{}", opaque = "call-opaque"),
            Part.Text("answer with tools"),
        ), StopReason.EndTurn, null)

    @Test fun switchStripsPreviousMainPrivateParts() = runTest {
        val main = Recorder("main", richReply, ModelError.QuotaExceeded())
        val backup = Recorder("backup", null, null)
        val caller = caller(main, listOf(backup))
        val first = caller.ask(history, emptyList(), step = 1)
        val h2 = history + Message(Role.Assistant, first.parts, Author.Vexia Zovex)
            .also { caller.noteReply(it, caller.lastMainUsed, first.usage) }
        caller.ask(h2, emptyList(), step = 2)
        assertSame(backup, caller.lastMainUsed)
        val sent = backup.seen.single { it.role == Role.Assistant }
        assertEquals(false, sent.parts.any { it is Part.Thinking })
        assertEquals(null, sent.parts.filterIsInstance<Part.ToolCall>().single().opaque)
        assertEquals("answer with tools", sent.parts.filterIsInstance<Part.Text>().single().text)
    }

    @Test fun ownRepliesKeepPrivateParts() = runTest {
        val main = Recorder("main", richReply, null)
        val caller = caller(main, emptyList())
        val first = caller.ask(history, emptyList(), step = 1)
        val h2 = history + Message(Role.Assistant, first.parts, Author.Vexia Zovex)
            .also { caller.noteReply(it, caller.lastMainUsed, first.usage) }
        caller.ask(h2, emptyList(), step = 2)
        val sent = main.seen.single { it.role == Role.Assistant }
        assertEquals("think-opaque", sent.parts.filterIsInstance<Part.Thinking>().single().opaque)
        assertEquals("call-opaque", sent.parts.filterIsInstance<Part.ToolCall>().single().opaque)
    }

    @Test fun firstFailoverStripsUnrecordedReplies() = runTest {
        // 任务第一次Calls就 fallover:history 里有一条未RecordsSource的 assistant Reply(视同Main model给的),
        // 发给备援时必须剥除私有字段,不能因为 replyOrigin 为空就整份原样直送(审查 T-1112-b649d2 第 3 轮 D1)。
        val main = Recorder("main", null, ModelError.QuotaExceeded())
        val backup = Recorder("backup", null, null)
        val caller = caller(main, listOf(backup))
        val h = history + Message(Role.Assistant, richReply.parts, Author.Vexia Zovex)
        caller.ask(h, emptyList(), step = 1)
        assertSame(backup, caller.lastMainUsed)
        val sent = backup.seen.single { it.role == Role.Assistant }
        assertEquals(false, sent.parts.any { it is Part.Thinking })
        assertEquals(null, sent.parts.filterIsInstance<Part.ToolCall>().single().opaque)
        assertEquals("answer with tools", sent.parts.filterIsInstance<Part.Text>().single().text)
    }

    @Test fun lightViewStripsUnrecordedReplies() = runTest {
        // 一条Source未被Records的 assistant Reply(任务刚From", "replyOrigin 还是空的)发给Light model时,
        // 仍须剥除私有字段,不能因为 map 为空就原样直送(审查 T-1112-b649d2 第 2 轮 D1)。
        val main = Recorder("main", null, null)
        val light = Recorder("light", null, null)
        val caller = ModelCaller(main, toolDispatcher(FakeScreen()), ModelRouter(main, light),
            SpeedFlags.OFF, RetryPolicy.NONE, {}, { 0 }).also { it.reset(" ") }
        val h = history + Message(Role.Assistant, richReply.parts, Author.Vexia Zovex)
        caller.ask(h, emptyList(), step = 1, using = light)
        val sent = light.seen.single { it.role == Role.Assistant }
        assertEquals(false, sent.parts.any { it is Part.Thinking })
        assertEquals(null, sent.parts.filterIsInstance<Part.ToolCall>().single().opaque)
        assertEquals("answer with tools", sent.parts.filterIsInstance<Part.Text>().single().text)
    }
}

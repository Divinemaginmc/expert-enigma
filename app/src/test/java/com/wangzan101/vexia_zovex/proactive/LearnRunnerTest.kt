package com.wangzan101.vexia_zovex.proactive

import android.service.notification.NotificationListenerService
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.proactive.ContactDrop
import com.wangzan101.vexia_zovex.core.proactive.ContactPoolData
import com.wangzan101.vexia_zovex.core.proactive.ContactRelation
import com.wangzan101.vexia_zovex.core.proactive.DigestData
import com.wangzan101.vexia_zovex.core.proactive.DayDigest
import com.wangzan101.vexia_zovex.core.proactive.DigestLine
import com.wangzan101.vexia_zovex.core.proactive.DigestNote
import com.wangzan101.vexia_zovex.core.proactive.SpanKind
import com.wangzan101.vexia_zovex.core.proactive.TopicPool
import com.wangzan101.vexia_zovex.core.proactive.LearnDrop
import com.wangzan101.vexia_zovex.core.proactive.DigestPool
import com.wangzan101.vexia_zovex.core.proactive.SpanDigest
import com.wangzan101.vexia_zovex.core.proactive.DigestLevel
import com.wangzan101.vexia_zovex.core.proactive.LearnTuning
import com.wangzan101.vexia_zovex.core.proactive.NoticeJournal
import com.wangzan101.vexia_zovex.core.proactive.NoticeEntry
import com.wangzan101.vexia_zovex.core.proactive.ProactiveCall
import com.wangzan101.vexia_zovex.core.proactive.NoticeJournalData
import com.wangzan101.vexia_zovex.core.proactive.NoticeMessage
import com.wangzan101.vexia_zovex.core.proactive.NoticeRecord
import com.wangzan101.vexia_zovex.core.proactive.ObservedContact
import com.wangzan101.vexia_zovex.core.proactive.ObservedTopic
import com.wangzan101.vexia_zovex.core.proactive.TopicKind
import com.wangzan101.vexia_zovex.core.proactive.TargetedModel
import com.wangzan101.vexia_zovex.core.proactive.TopicPoolData
import com.wangzan101.vexia_zovex.core.proactive.TriageConsent
import com.wangzan101.vexia_zovex.core.proactive.TriageTarget
import com.wangzan101.vexia_zovex.core.model.usage.ProactiveBudget
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LearnRunnerTest {
    private class Fake(var reply: () -> String = { " ""{"signals":[]}" "" }) : ChatModel {
        override val capabilities = Capabilities(toolCalls = false, vision = false, contextTokens = 8_000, reasoning = false)
        val calls = mutableListOf<List<Message>>()
        val tools = mutableListOf<List<ToolSpec>>()
        var gate: CompletableDeferred<Unit>? = null
        var cancelled = 0
        var error: Exception? = null
        /** 设了就在Down一次Calls里不理Cancel:等它放行后抛「预算用完」(只用一次)。 */
        var late: CompletableDeferred<Unit>? = null
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
            calls += messages
            this.tools += tools
            error?.let { throw it }
            late?.let { d ->
                late = null
                withContext(NonCancellable) { d.await() }
                throw ModelError.ProactiveBudgetExceeded(1, 1)
            }
            try {
                gate?.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled++
                throw e
            }
            // 分段归纳(当日Messages归纳的第 1 级)的请求另给Reply
            val text = (messages.single().parts.single() as Part.Text).text
            val out = when {
                text.startsWith("Language for notes") -> notesReply()
                isSpan(text, "Week") -> weekReply()
                isSpan(text, "Month") -> monthReply()
                text.startsWith("Language for the digest") -> dayReply()
                else -> reply()
            }
            return ModelReply(listOf(Part.Text(out)), StopReason.EndTurn, null)
        }
        var notesReply: () -> String = { " ""{"notes":[]}" "" }
        /** 当日归纳(第 2 级)的请求的Reply。 */
        var dayReply: () -> String = { " ""{"lines":[]}" "" }
        /** 周归纳(第 3 级)", "月归纳(第 4 级)的请求的Reply。 */
        var weekReply: () -> String = { " ""{"lines":[]}" "" }
        var monthReply: () -> String = { " ""{"lines":[]}" "" }
        /** 周", "月归纳的Input第二行写着是哪一周", "哪个月。 */
        private fun isSpan(text: String, what: String) = text.startsWith("Language for the digest") && text.lineSequence().drop(1).firstOrNull()?.startsWith("$what: ") == true
        /** 第 [i] 次请求是哪一种:learn(归纳话题)", "notes(分段归纳)", "day(当日归纳)", "week", "month。 */
        fun kind(i: Int) = when {
            input(i).startsWith("Language for notes") -> "notes"
            isSpan(input(i), "Week") -> "week"
            isSpan(input(i), "Month") -> "month"
            input(i).startsWith("Language for the digest") -> "day"
            else -> "learn"
        }
        val kinds get() = calls.indices.map(::kind)
        fun isNotes(i: Int) = input(i).startsWith("Language for notes")
        fun input(i: Int) = (calls[i].single().parts.single() as Part.Text).text
        fun packages() = calls.indices.map { Regex("App package: (\\S+)").find(input(it))!!.groupValues[1] }
    }

    private class MemStore : TopicPoolStore {
        var data = TopicPoolData()
        var saves = 0
        var failLoad = false
        var failSave = false
        /** 另存的旧Files有几份", "整份删过几次。 */
        var brokenCopies = 0
        var wipes = 0
        override fun load(): TopicPoolData {
            if (failLoad) throw java.security.KeyStoreException("busy")
            return data
        }
        var onSave: () -> Unit = {}
        override fun save(data: TopicPoolData) {
            if (failSave) throw java.io.IOException("disk")
            this.data = data; saves++; onSave()
        }
        override fun dropBroken() { brokenCopies = 0 }
        var failWipe = false
        override fun wipe() {
            if (failWipe) throw java.io.IOException("could not delete")
            data = TopicPoolData(); brokenCopies = 0; wipes++
        }
    }

    private class MemJournal : NoticeJournalStore {
        var data: NoticeJournalData? = null
        var saves = 0
        var wipes = 0
        var failLoad = false
        var failSave = false
        var failWipe = false
        override fun load(): NoticeJournalData? {
            if (failLoad) throw java.security.KeyStoreException("busy")
            return data
        }
        override fun save(data: NoticeJournalData) {
            if (failSave) throw java.io.IOException("disk")
            this.data = data; saves++
        }
        override fun wipe() {
            if (failWipe) throw java.io.IOException("could not delete")
            data = null; wipes++
        }
        val texts get() = data?.entries.orEmpty().map { it.text }
    }

    private class MemDigest : DigestStore {
        var data = DigestData()
        var saves = 0
        var wipes = 0
        var failLoad = false
        /** 存盘这一步Error(存储满了之类);[saveAttempts] 连没存Up的也数。 */
        var failSave = false
        var saveAttempts = 0
        override fun load(): DigestData {
            if (failLoad) throw java.security.KeyStoreException("busy")
            return data
        }
        override fun save(data: DigestData) {
            saveAttempts++
            if (failSave) throw java.io.IOException("disk")
            this.data = data; saves++
        }
        var failWipe = false
        override fun wipe() {
            if (failWipe) throw java.io.IOException("could not delete")
            data = DigestData(); wipes++
        }
        val texts get() = data.notes.map { it.text }
    }

    private class MemPurges : LearnPurges {
        /** 写过几次(每写一次就是一次Preferences落盘)。 */
        var writes = 0
        /** 话题那份Down一次写Up之后要做的事(只做一次):模拟写完这一笔进程就没了。 */
        var afterTopicWrite: (() -> Unit)? = null
        override var topicPurges: Set<String> = emptySet()
            set(v) { field = v; writes++; afterTopicWrite?.also { afterTopicWrite = null }?.invoke() }
        override var contactPurges: Set<String> = emptySet()
            set(v) { field = v; writes++ }
        override var digestPurges: Set<String> = emptySet()
            set(v) { field = v; writes++ }
        override var journalPurges: Set<String> = emptySet()
            set(v) { field = v; writes++ }
    }

    private class MemContacts : ContactPoolStore {
        var data = ContactPoolData()
        var saves = 0
        var failLoad = false
        var failSave = false
        var brokenCopies = 0
        var wipes = 0
        override fun load(): ContactPoolData {
            if (failLoad) throw java.security.KeyStoreException("busy")
            return data
        }
        var onSave: () -> Unit = {}
        override fun save(data: ContactPoolData) {
            if (failSave) throw java.io.IOException("disk")
            this.data = data; saves++; onSave()
        }
        override fun dropBroken() { brokenCopies = 0 }
        var failWipe = false
        override fun wipe() {
            if (failWipe) throw java.io.IOException("could not delete")
            data = ContactPoolData(); brokenCopies = 0; wipes++
        }
    }

    private val target = TriageTarget("p1", "Provider", "m1")
    private val start = 20_000 * LearnTuning.DAY_MS

    private inner class Env(val scope: TestScope) {
        val locked = MutableStateFlow(false)
        val busy = MutableStateFlow(false)
        var on = true
        var sensitive = false
        val contacts = MemContacts()
        var consent: TriageConsent? = TriageConsent.of(target)
        var effective: TriageTarget? = target
        /** 建Model那一次读到的目标(null 时同 [effective])。 */
        var built: TriageTarget? = null
        val model = Fake()
        val store = MemStore()
        var calls = 0L
        /** 建Model(要解密 Key)这一步Error。 */
        var buildFails = false
        /** 读「Now配的是哪个Model」这一步Error(Configuring一时读不出来)。 */
        var targetFails = false
        /** 读锁屏Status这一步Error。 */
        var lockReadFails = false
        var builds = 0
        /** 每次建Model时Speak的是要发哪一种请求(ReplyUp限跟着它定)。 */
        val asked = mutableListOf<ProactiveCall>()
        val purges = MemPurges()
        /** 「当日Messages归纳」开关。 */
        var digest = false
        val journal = MemJournal()
        val digestStore = MemDigest()
        /** 没选(不归纳)的 App。 */
        val optOut = HashSet<String>()
        val runner = LearnRunner(
            TriageHooks(
                target = { if (targetFails) throw IllegalStateException("temporary configuration read failure"); effective },
                model = {
                    builds++
                    asked += it
                    if (buildFails) throw java.security.KeyStoreException("busy")
                    (built ?: effective)?.let { TargetedModel(it, model) }
                },
                tokensToday = { 0 }, callsToday = { calls },
                usageVersion = { MutableStateFlow(0L) }, busy = busy,
            ),
            on = { on }, consent = { consent }, budgetLimit = { ProactiveBudget.DEFAULT_DAILY_LIMIT },
            language = { "English" },
            eligible = { it !in optOut },
            sensitive = { sensitive },
            store = store,
            contactStore = contacts, purges = purges,
            digest = { digest }, journalStore = journal, digestStore = digestStore,
            appLabel = { "App ${it.substringAfterLast('.')}" },
            clock = { now() }, zone = { ZoneOffset.UTC },
        )

        fun now() = start + scope.testScheduler.currentTime

        init {
            scope.backgroundScope.launch { runner.watch(locked) { if (lockReadFails) throw IllegalStateException("lock state unavailable"); locked.value } }
            scope.runCurrent()
        }

        private var n = 0
        fun post(pkg: String = "com.shop", count: Int = 1) {
            repeat(count) {
                n++
                runner.capture(NoticeRecord("k$n", pkg, now(), "title $n", "text $n"))
            }
            scope.runCurrent()
        }

        /** Chat App 里一个会话发来 [count] 条:同一个键(同一个 tag Resend)", "同一个Title。 */
        fun chat(key: String, title: String, count: Int = 1, pkg: String = "com.chat") {
            repeat(count) {
                n++
                runner.capture(NoticeRecord(key, pkg, now(), title, "message $n"))
            }
            scope.runCurrent()
        }
    }

    private fun TestScope.wait(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun newTopic(vararg ids: String, label: String = "Hiking") =
        " ""{"signals":[{"ids":[${ids.joinToString(",") { "\"$it\" " }}],"new":{"kind":"interest","label":"$label"}}]}" ""

    @Test fun notDueSendsNothingAndThereIsNoTimer() = runTest {
        val e = Env(this)
        e.post(count = LearnTuning.DUE_COUNT - 1)
        assertEquals(LearnStatus.Waiting, e.runner.state.value.status)
        // 过了 30 分钟", "几个Small时,None任何事发生:不发(NoneScheduled器)
        wait(5 * 3_600_000L)
        assertTrue(e.model.calls.isEmpty())
        // 有事发生(又来一条别的 App 的)时才看一遍:这时最旧的早过了 30 分钟
        e.post(pkg = "com.other")
        assertEquals(1, e.model.calls.size)
        assertEquals(listOf("com.shop"), e.model.packages())
    }

    @Test fun twelveEventsMakeOneRequestWithNoTools() = runTest {
        val e = Env(this)
        e.model.reply = { newTopic("n1", "n2") }
        e.post(count = LearnTuning.DUE_COUNT)
        assertEquals(1, e.model.calls.size)
        assertTrue(e.model.tools.single().isEmpty())
        assertEquals(LearnTuning.BATCH_MAX, Regex("\\[n\\d+]").findAll(e.model.input(0)).count())
        val s = e.runner.state.value
        assertEquals(LearnStatus.Idle, s.status)
        assertEquals(0, s.pending)
        assertEquals(e.now(), s.lastDistilledAtMs)
        val f = s.feed.getValue("com.shop")
        assertEquals(LearnFeed(captured = 12, distilled = 12, batches = 1, accepted = 1), f)
        assertEquals(1, e.store.saves)
        assertEquals(listOf("Hiking"), e.store.data.topics.map { it.label })
        assertEquals(setOf("com.shop"), e.store.data.topics.single().evidence.keys)
        assertEquals(listOf("Hiking"), e.runner.topics.value.map { it.label })
    }

    @Test fun lockedSendsNothingCancelsInFlightAndKeepsEvents() = runTest {
        val e = Env(this)
        e.locked.value = true
        runCurrent()
        e.post(count = 12)
        assertEquals(LearnStatus.Locked, e.runner.state.value.status)
        assertTrue(e.model.calls.isEmpty())
        // 解锁后发;发的途Medium锁屏:Cancel,事件留着
        e.model.gate = CompletableDeferred()
        e.locked.value = false
        runCurrent()
        assertEquals(1, e.model.calls.size)
        assertTrue(e.runner.requestActive)
        e.locked.value = true
        runCurrent()
        assertFalse(e.runner.requestActive)
        assertEquals(1, e.model.cancelled)
        assertEquals(12, e.runner.state.value.pending)
        assertEquals(0, e.runner.state.value.feed.getValue("com.shop").failed)
        // 再解锁:重New发同一批
        e.model.gate = null
        e.model.reply = { newTopic("n1") }
        e.locked.value = false
        runCurrent()
        assertEquals(2, e.model.calls.size)
        assertEquals(0, e.runner.state.value.pending)
    }

    // 锁屏Cancel了请求,Model却不理Cancel", "晚些时候才回来;这期间解锁后New的一批已经在发:晚回来的那次什么都不能动
    @Test fun staleRequestReturningLateDoesNotTouchTheNewerBatch() = runTest {
        val e = Env(this)
        e.model.reply = { newTopic("n1") }
        val late = CompletableDeferred<Unit>()
        e.model.late = late
        e.post(count = LearnTuning.DUE_COUNT)
        assertTrue(e.runner.requestActive)
        e.locked.value = true
        runCurrent()
        assertFalse(e.runner.requestActive)
        e.model.gate = CompletableDeferred()
        e.locked.value = false
        runCurrent()
        assertEquals(2, e.model.calls.size)
        assertTrue(e.runner.requestActive)
        late.complete(Unit)
        runCurrent()
        assertTrue("New的一批还在发", e.runner.requestActive)
        assertEquals(LearnStatus.Sending, e.runner.state.value.status)
        assertEquals(0, e.runner.state.value.pending)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertEquals(listOf("Hiking"), e.store.data.topics.map { it.label })
        assertEquals("晚回来的「预算用完」不算数", LearnStatus.Idle, e.runner.state.value.status)
    }

    @Test fun busyWaits() = runTest {
        val e = Env(this)
        e.busy.value = true
        runCurrent()
        e.post(count = 12)
        assertEquals(LearnStatus.Busy, e.runner.state.value.status)
        assertTrue(e.model.calls.isEmpty())
        e.busy.value = false
        runCurrent()
        assertEquals(1, e.model.calls.size)
    }

    // Model回了", "但Reply读不懂:这批丢掉不Retry;Down一批要停一段才发(不Scheduled,到点后等Down一件事发生)
    @Test fun unreadableReplyDropsTheBatchAndHoldsTheNextOne() = runTest {
        val e = Env(this)
        e.model.reply = { "I cannot help with that." }
        e.post(count = 12)
        assertEquals(1, e.model.calls.size)
        assertEquals(0, e.runner.state.value.buffered)
        assertEquals(1, e.runner.state.value.feed.getValue("com.shop").failed)
        // 马Up又攒够一批:停着,不发
        e.post(count = 12)
        assertEquals(1, e.model.calls.size)
        assertEquals(LearnStatus.Waiting, e.runner.state.value.status)
        assertEquals(12, e.runner.state.value.pending)
        e.busy.value = true; runCurrent(); e.busy.value = false; runCurrent()
        assertEquals(1, e.model.calls.size)
        // 到点了也NoneScheduled器;有事发生时才发
        wait(LearnTuning.failureHoldMs(1))
        assertEquals(1, e.model.calls.size)
        e.model.reply = { newTopic("n1") }
        e.post(pkg = "com.other")
        assertEquals(2, e.model.calls.size)
        assertEquals(listOf("com.shop", "com.shop"), e.model.packages())
        // 成了一次就不再停:别的 App 攒够了马Up发
        e.post(pkg = "com.other", count = 11)
        assertEquals(3, e.model.calls.size)
    }

    // Model一出问题,到期的各个 App 不会一批接一批地Send去", "Error
    @Test fun oneFailureDoesNotCascadeAcrossApps() = runTest {
        val e = Env(this)
        e.model.error = ModelError.Server(500)
        e.locked.value = true
        runCurrent()
        e.post(pkg = "com.a", count = 12)
        e.post(pkg = "com.b", count = 12)
        e.post(pkg = "com.c", count = 12)
        e.locked.value = false
        runCurrent()
        assertEquals(1, e.model.calls.size)
        assertEquals(24, e.runner.state.value.pending)
        assertEquals(LearnStatus.Waiting, e.runner.state.value.status)
        // 连续Error,一级一级停得更久:2", "5", "15", "30 分钟,之后都是 30 分钟
        var expected = 1
        for (hold in listOf(2, 5, 15, 30, 30)) {
            wait(hold * 60_000L - 1)
            e.busy.value = true; runCurrent(); e.busy.value = false; runCurrent()
            assertEquals("停满 $hold 分钟之前不发", expected, e.model.calls.size)
            wait(1)
            e.busy.value = true; runCurrent(); e.busy.value = false; runCurrent()
            if (expected < 3) expected++
            assertEquals(expected, e.model.calls.size)
        }
        // 三个 App 各丢了一批,之后None东西可发
        assertEquals(0, e.runner.state.value.buffered)
    }

    // 根本没连UpModel(Model只在家里的网络Up", "人出门了):这批留着,停一段再试,连Up了就归纳
    @Test fun unreachableModelKeepsTheBatchAndRetriesLater() = runTest {
        val e = Env(this)
        e.model.error = ModelError.Network()
        e.post(count = 12)
        assertEquals(1, e.model.calls.size)
        assertEquals(12, e.runner.state.value.pending)
        assertEquals(1, e.runner.state.value.feed.getValue("com.shop").failed)
        assertEquals(LearnStatus.Waiting, e.runner.state.value.status)
        assertFalse(e.runner.requestActive)
        e.post()
        assertEquals(1, e.model.calls.size)
        wait(LearnTuning.failureHoldMs(1))
        e.post()
        assertEquals(2, e.model.calls.size)
        assertEquals(14, e.runner.state.value.pending)
        // 第二次Error停 5 分钟
        wait(LearnTuning.failureHoldMs(1))
        e.post()
        assertEquals(2, e.model.calls.size)
        // 连Up了:同一批(最旧的 12 条)Send去,归纳完
        e.model.error = null
        e.model.reply = { newTopic("n1") }
        wait(LearnTuning.failureHoldMs(2))
        e.post()
        assertEquals(3, e.model.calls.size)
        assertEquals(e.model.input(0).substringAfter("Notifications"), e.model.input(2).substringAfter("Notifications"))
        assertEquals(listOf("Hiking"), e.store.data.topics.map { it.label })
        assertEquals(4, e.runner.state.value.pending)
        assertEquals(12, e.runner.state.value.feed.getValue("com.shop").distilled)
    }

    // 建Model(要解密 Key)Error:不是这批的问题,留着;也停一段,不会每来一条Notifications就再出一次错
    @Test fun modelBuildFailureKeepsTheBatchAndHolds() = runTest {
        val e = Env(this)
        e.buildFails = true
        e.post(count = 12)
        assertEquals(1, e.builds)
        assertTrue(e.model.calls.isEmpty())
        assertEquals(12, e.runner.state.value.pending)
        assertEquals(1, e.runner.state.value.feed.getValue("com.shop").failed)
        assertEquals(LearnStatus.Waiting, e.runner.state.value.status)
        e.post(count = 5)
        assertEquals(1, e.builds)
        e.buildFails = false
        e.model.reply = { newTopic("n1") }
        wait(LearnTuning.failureHoldMs(1))
        e.post()
        assertEquals(2, e.builds)
        assertEquals(1, e.model.calls.size)
        assertEquals(6, e.runner.state.value.pending)
    }

    // UserOpen归纳页:不再停着,有到期的马UpTry again(多半是刚Change了Settings)
    @Test fun openingThePageLiftsTheHold() = runTest {
        val e = Env(this)
        e.model.error = ModelError.Network()
        e.post(count = 12)
        assertEquals(1, e.model.calls.size)
        e.model.error = null
        e.model.reply = { newTopic("n1") }
        e.runner.open()
        runCurrent()
        assertEquals(2, e.model.calls.size)
        assertEquals(0, e.runner.state.value.pending)
        assertEquals(LearnStatus.Idle, e.runner.state.value.status)
    }

    // 关掉归纳再Open:从头算,Don’t send着Up次的停顿
    @Test fun switchingOffForgetsTheHold() = runTest {
        val e = Env(this)
        e.model.error = ModelError.Server(500)
        e.post(count = 12)
        assertEquals(1, e.model.calls.size)
        e.on = false
        e.runner.clear(); e.runner.poke()
        e.on = true
        e.runner.poke()
        e.model.error = null
        e.post(count = 12)
        assertEquals(2, e.model.calls.size)
    }

    @Test fun timeoutCountsAsFailure() = runTest {
        val e = Env(this)
        e.model.gate = CompletableDeferred()
        e.post(count = 12)
        wait(LearnTuning.TIMEOUT_MS)
        assertEquals(1, e.runner.state.value.feed.getValue("com.shop").failed)
        assertEquals(0, e.runner.state.value.buffered)
        assertEquals(1, e.model.calls.size)
    }

    @Test fun budgetExhaustedIsQuietAndKeepsEvents() = runTest {
        val e = Env(this)
        e.model.error = ModelError.ProactiveBudgetExceeded(1, 1)
        e.post(count = 12)
        assertEquals(1, e.model.calls.size)
        assertEquals(LearnStatus.BudgetUsedUp, e.runner.state.value.status)
        assertEquals(12, e.runner.state.value.pending)
        // 当天不再发
        e.post()
        e.busy.value = true; runCurrent(); e.busy.value = false; runCurrent()
        assertEquals(1, e.model.calls.size)
        // 账本那边到Up限也不发
        val f = Env(this)
        // 请求次数的Up限跟着 Token Up限走;归纳按整份算
        f.calls = ProactiveBudget.callLimit(ProactiveBudget.DEFAULT_DAILY_LIMIT)
        f.post(count = 12)
        assertTrue(f.model.calls.isEmpty())
        assertEquals(LearnStatus.BudgetUsedUp, f.runner.state.value.status)
    }

    // Approve过一次就算数:Use了Model照常归纳
    @Test fun modelChangeKeepsLearning() = runTest {
        val e = Env(this)
        e.effective = TriageTarget("p2", "Other", "m2")
        e.post(count = LearnTuning.DUE_COUNT)
        assertTrue(e.model.calls.isNotEmpty())
    }

    @Test fun optedOutAppIsNeverSent() = runTest {
        val e = Env(this)
        e.optOut += "com.chat"
        e.post(pkg = "com.chat", count = 20)
        assertEquals(0, e.runner.state.value.buffered)
        e.post(pkg = "com.shop", count = 5)
        // 先收Down", "再关掉:已收的去掉
        e.optOut += "com.shop"
        e.runner.poke(); runCurrent()
        assertEquals(0, e.runner.state.value.buffered)
        wait(3_600_000)
        e.post(pkg = "com.chat")
        assertTrue(e.model.calls.isEmpty())
    }

    @Test fun switchOffClearsAndCapturesNothing() = runTest {
        val e = Env(this)
        e.post(count = 3)
        e.on = false
        e.runner.clear(); e.runner.poke(); runCurrent()
        assertEquals(LearnStatus.Off, e.runner.state.value.status)
        assertEquals(0, e.runner.state.value.buffered)
        e.post(count = 12)
        assertEquals(0, e.runner.state.value.buffered)
        assertTrue(e.model.calls.isEmpty())
    }

    // 池子里的话题比给Model看的Location多:这一批的 App 自己印证过的那个哪怕弱也给Model看(它再推同样的东西时Model才Quoted得Up,
    // 不然只能另起一个Speak法差不多的);别的 App 的一批还是只按强度挑,轮不到它
    @Test fun theAppsOwnTopicsAreShownToTheModelEvenWhenWeak() = runTest {
        val e = Env(this)
        val today = 20_000L
        val old = start - 5 * LearnTuning.DAY_MS
        e.store.data = TopicPoolData(topics =
            (0 until LearnTuning.EXISTING_MAX + 10).map {
                ObservedTopic("kn$it", TopicKind.Interest, "News $it", start, start, mapOf("com.news" to listOf(today - 2, today - 1, today)))
            } + ObservedTopic("kshop", TopicKind.Shopping, "Tents", old, old, mapOf("com.shop" to listOf(today - 5))))
        e.post(count = 12)
        val lines = e.model.input(0).lines()
        assertEquals(LearnTuning.EXISTING_MAX, lines.count { it.contains("] kind: ") })
        // 排在第一个(话题名在那一行的Down一行,不可信的块里)
        assertEquals("Tents", lines[lines.indexOfFirst { it.contains("] kind: ") } + 1])
        e.post(pkg = "com.other", count = 12)
        assertEquals(listOf("com.shop", "com.other"), e.model.packages())
        assertFalse(e.model.input(1).contains("Tents"))
    }

    @Test fun lateOutcomeReachesTheTopic() = runTest {
        val e = Env(this)
        e.model.reply = { newTopic("n1") }
        e.post(count = 12)
        e.runner.removed("k1", NotificationListenerService.REASON_CLICK)
        e.runner.removed("k2", NotificationListenerService.REASON_CANCEL_ALL)
        assertEquals(1, e.store.data.topics.single().opened)
        assertEquals(2, e.store.saves)
    }

    // 「敏感类推断」关掉之后,早先归到敏感话题Up的Notifications才被点开:不往Up补
    @Test fun lateOutcomeSkipsSensitiveTopicsWhenTheSwitchIsOff() = runTest {
        val e = Env(this)
        e.sensitive = true
        e.model.reply = { " ""{"signals":[{"ids":["n1","n2"],"new":{"kind":"interest","label":"Diabetes","sensitive":true}}]}" "" }
        e.post(count = 12)
        assertTrue(e.store.data.topics.single().sensitive)
        e.sensitive = false
        val saves = e.store.saves
        e.runner.removed("k1", NotificationListenerService.REASON_CLICK)
        assertEquals(0, e.store.data.topics.single().opened)
        assertEquals(saves, e.store.saves)
        // 再Open开关:之后点开的照常补
        e.sensitive = true
        e.runner.removed("k2", NotificationListenerService.REASON_CLICK)
        assertEquals(1, e.store.data.topics.single().opened)
    }

    @Test fun unreadablePoolIsNotOverwritten() = runTest {
        val e = Env(this)
        e.store.failLoad = true
        e.post(count = 12)
        assertEquals(LearnStatus.StoreUnavailable, e.runner.state.value.status)
        assertTrue(e.model.calls.isEmpty())
        assertEquals(0, e.store.saves)
        assertEquals(12, e.runner.state.value.pending)
        e.store.failLoad = false
        e.post()
        assertEquals(1, e.model.calls.size)
    }

    @Test fun sensitiveSwitch() = runTest {
        val e = Env(this)
        val flagged = " ""{"signals":[{"ids":["n1"],"new":{"kind":"interest","label":"Diabetes","sensitive":true}}]}" ""
        e.model.reply = { flagged }
        e.post(count = 12)
        assertTrue(e.model.input(0).contains("Sensitive topics: not allowed"))
        assertTrue(e.store.data.topics.isEmpty())
        e.sensitive = true
        e.post(count = 12)
        assertTrue(e.model.input(1).contains("Sensitive topics: allowed"))
        assertTrue(e.store.data.topics.single().sensitive)
        // 关掉并选Delete:删掉并存盘
        e.sensitive = false
        val saves = e.store.saves
        e.runner.deleteSensitive()
        assertTrue(e.store.data.topics.isEmpty())
        assertEquals(saves + 1, e.store.saves)
    }

    // ---- 联系人与关系 ----

    private val aliceReply =
        " ""{"signals":[{"ids":["n1","n2"],"new":{"kind":"interest","label":"Hiking"}}],"contacts":[{"ids":["n1","n2","n3"],"type":"person","relation":"friend","name":"Mallory"}]}" ""

    @Test fun contactsRideOnTheSameSingleRequest() = runTest {
        val e = Env(this)
        e.model.reply = { aliceReply }
        e.chat("0|com.chat|7|null|1", "Alice", count = 6)
        e.chat("0|com.chat|8|null|1", "Promo", count = 6)
        // 和第一部分一样:12 条只发一次请求
        assertEquals(1, e.model.calls.size)
        assertTrue(e.model.input(0).lines().contains("Contacts: on"))
        val c = e.contacts.data.contacts.single()
        // Name取自NotificationsTitle,不取Model给的
        assertEquals("Alice", c.name)
        assertEquals("com.chat", c.packageName)
        assertEquals(listOf(e.store.data.topics.single().id), c.topics)
        val f = e.runner.state.value.feed.getValue("com.chat")
        assertEquals(1, f.contactsAccepted)
        assertEquals(0, f.contactDroppedTotal)
        assertEquals(listOf("Alice"), e.runner.contactsView.value.contacts.map { it.name })
        // 只有键和Title的哈希,None原始的键
        assertFalse(c.id.contains("com.chat") || c.id.contains("Alice"))
    }

    // 先存话题再存联系人:联系人存Down去的那一刻,它连着的话题已经在存OK话题池里了
    @Test fun topicsAreSavedBeforeTheContactsThatLinkToThem() = runTest {
        val e = Env(this)
        val order = ArrayList<String>()
        var danglingAtSave: Set<String>? = null
        e.store.onSave = { order += "topics" }
        e.contacts.onSave = {
            order += "contacts"
            val saved = e.store.data.topics.map { it.id }.toSet()
            danglingAtSave = e.contacts.data.contacts.flatMap { it.topics }.toSet() - saved
        }
        e.model.reply = { aliceReply }
        e.chat("0|com.chat|7|null|1", "Alice", count = 6)
        e.chat("0|com.chat|8|null|1", "Promo", count = 6)
        assertEquals(listOf("topics", "contacts"), order)
        assertEquals(emptySet<String>(), danglingAtSave)
        assertEquals(1, e.contacts.data.contacts.single().topics.size)
    }

    @Test fun optedOutAppRecordsNoContacts() = runTest {
        val e = Env(this)
        e.optOut += "com.chat"
        e.model.reply = { aliceReply }
        e.chat("a", "Alice", count = 20)
        wait(3_600_000)
        e.post(pkg = "com.chat")
        assertTrue(e.model.calls.isEmpty())
        assertEquals(0, e.contacts.saves)
    }

    @Test fun pageActionsOnContacts() = runTest {
        val e = Env(this)
        e.model.reply = { aliceReply }
        e.chat("a", "Alice", count = 12)
        val id = e.contacts.data.contacts.single().id
        e.runner.setContactRelation(id, ContactRelation.Family)
        assertEquals(ContactRelation.Family, e.contacts.data.contacts.single().userRelation)
        // 删掉话题:联系人Up的Connection也去掉
        e.runner.deleteTopic(e.store.data.topics.single().id)
        assertTrue(e.contacts.data.contacts.single().topics.isEmpty())
        // 删掉联系人:同一个会话不再记
        e.runner.deleteContact(id)
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertEquals(1, e.runner.contactsView.value.blocked)
        e.chat("a", "Alice", count = 12)
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertEquals(1, e.runner.state.value.feed.getValue("com.chat").contactDropped[ContactDrop.Blocked])
        e.runner.allowDeletedContacts()
        assertEquals(0, e.runner.contactsView.value.blocked)
        e.chat("a", "Alice", count = 12)
        assertEquals(1, e.contacts.data.contacts.size)
        // 清掉某个 App 的", "Clear all:联系人也去掉,但不挡
        e.runner.clearApp("com.chat")
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertEquals(0, e.runner.contactsView.value.blocked)
        e.chat("a", "Alice", count = 12)
        assertEquals(1, e.contacts.data.contacts.size)
        e.runner.clearAll()
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertTrue(e.store.data.topics.isEmpty())
        assertEquals(0, e.runner.contactsView.value.blocked)
    }

    // 话题页Up把一个话题并进另一个:存Down来只剩并进去的那个,证据并过去;联系人Up的ConnectionChange指它;早先归到并掉的那个Up的Notifications
    // 之后才被点开,算到它Up面;Model再New起并掉的那个Name,不另起。并掉不是删掉:不进「不再Records」,不记待删
    @Test fun mergingATopicMovesItsEvidenceLinksAndName() = runTest {
        val e = Env(this)
        e.model.reply = { aliceReply }
        repeat(12) { e.runner.capture(NoticeRecord("a$it", "com.chat", e.now(), "Alice", "message $it")) }
        runCurrent()
        val hiking = e.store.data.topics.single().id
        assertEquals(listOf(hiking), e.contacts.data.contacts.single().topics)
        e.model.reply = { newTopic("n1", label = "Trails") }
        e.post(count = 12)
        val trails = e.store.data.topics.single { it.label == "Trails" }.id
        e.runner.mergeTopic(hiking, trails)
        val merged = e.store.data.topics.single()
        assertEquals(trails, merged.id)
        assertEquals("Trails", merged.label)
        assertEquals(setOf("com.chat", "com.shop"), merged.evidence.keys)
        assertEquals(listOf(trails), e.runner.topics.value.map { it.id })
        assertEquals(listOf(trails), e.contacts.data.contacts.single().topics)
        assertEquals(listOf(trails), e.runner.contactsView.value.contacts.single().topics)
        assertTrue(e.store.data.blocked.isEmpty())
        assertEquals(0, e.runner.topicsBlocked.value)
        // 两份都存Up了:None记着要补做的
        assertTrue(e.purges.topicPurges.isEmpty())
        assertTrue(e.purges.contactPurges.isEmpty())
        // 归到「Hiking」Up的那条ChatNotifications这时才被点开
        e.runner.removed("a0", NotificationListenerService.REASON_CLICK)
        assertEquals(1, e.store.data.topics.single().opened)
        // Model再New起「Hiking」:算到「Trails」Up
        e.model.reply = { newTopic("n1") }
        e.post(count = 12)
        assertEquals(listOf("Trails"), e.store.data.topics.map { it.label })
        assertFalse(LearnDrop.Blocked in e.runner.state.value.feed.getValue("com.shop").dropped)
        // New code进程:存Down来的就是并OKLook,Name也还认
        assertEquals(1, e.store.data.merged.size)
        val again = newProcess(e)
        again.open()
        assertEquals(listOf(trails), again.topics.value.map { it.id })
        // 同一个", "已经None的:什么都不做,也不存
        val saves = e.store.saves
        e.runner.mergeTopic(trails, trails)
        e.runner.mergeTopic(hiking, trails)
        assertEquals(saves, e.store.saves)
    }

    /** 两个话题「Hiking」(Chat App 里 Alice 的会话连着它)和「Trails」。Back两个的 id。 */
    private fun TestScope.hikingAndTrails(e: Env): Pair<String, String> {
        e.model.reply = { aliceReply }
        repeat(12) { e.runner.capture(NoticeRecord("a$it", "com.chat", e.now(), "Alice", "message $it")) }
        runCurrent()
        e.model.reply = { newTopic("n1", label = "Trails") }
        e.post(count = 12)
        val hiking = e.store.data.topics.single { it.label == "Hiking" }.id
        assertEquals(listOf(hiking), e.contacts.data.contacts.single().topics)
        return hiking to e.store.data.topics.single { it.label == "Trails" }.id
    }

    // 合并没存Up(存储满了之类),User接着把并OK那个删了,也没存Up,进程没了。Down次读出来:Files里两个话题都还在,
    // 合并和Delete都得补做——只补Delete的话,并掉的那个带着它的证据回来了,Name也不在「不再Records」里
    @Test fun anUnsavedMergeIsRedoneBeforeTheDeleteThatFollowedIt() = runTest {
        val e = Env(this)
        val (hiking, trails) = hikingAndTrails(e)
        e.store.failSave = true
        e.runner.mergeTopic(hiking, trails)
        e.runner.deleteTopic(trails)
        assertEquals(2, e.store.data.topics.size)
        assertEquals(2, e.purges.topicPurges.size)
        e.store.failSave = false
        val again = newProcess(e)
        again.open()
        assertTrue(again.topics.value.isEmpty())
        assertTrue(e.store.data.topics.isEmpty())
        // 两个Name都进了「不再Records」
        assertEquals(setOf(TopicPool.fingerprint("Hiking"), TopicPool.fingerprint("Trails")), e.store.data.blocked.toSet())
        assertTrue(e.purges.topicPurges.isEmpty())
        // 联系人Up不再连着它们
        assertTrue(e.contacts.data.contacts.single().topics.isEmpty())
    }

    // 只是合并没存Up", "进程没了:Down次读出来补做,NoneUser再并一次;并掉的Name照样认
    @Test fun anUnsavedMergeIsRedoneWhenThePoolLoadsAgain() = runTest {
        val e = Env(this)
        val (hiking, trails) = hikingAndTrails(e)
        e.store.failSave = true
        e.runner.mergeTopic(hiking, trails)
        assertEquals(2, e.store.data.topics.size)
        e.store.failSave = false
        val again = newProcess(e)
        again.open()
        assertEquals(listOf(trails), e.store.data.topics.map { it.id })
        assertEquals(setOf("com.chat", "com.shop"), e.store.data.topics.single().evidence.keys)
        assertEquals(mapOf(TopicPool.fingerprint("Hiking") to trails), e.store.data.merged)
        assertTrue(e.store.data.blocked.isEmpty())
        assertEquals(listOf(trails), e.contacts.data.contacts.single().topics)
        assertTrue(e.purges.topicPurges.isEmpty())
        // 存Up了就不再记着:再New code进程不会重做,也不多存
        val saves = e.store.saves
        newProcess(e).open()
        assertEquals(saves, e.store.saves)
    }

    // 合并的那一刻联系人那份读不出来(密钥库一时Unavailable),话题那份照常并了", "存了。联系人读得出来之后:
    // 连着并掉的那个话题的Change连并进去的那个,不被当成指着空处的Connection去掉
    @Test fun contactLinksFollowAMergeMadeWhileContactsWereUnreadable() = runTest {
        val e = Env(this)
        val (hiking, trails) = hikingAndTrails(e)
        e.contacts.failLoad = true
        val later = newProcess(e)
        later.open()
        later.mergeTopic(hiking, trails)
        assertEquals(listOf(trails), e.store.data.topics.map { it.id })
        assertEquals(listOf(hiking), e.contacts.data.contacts.single().topics)
        assertEquals(1, e.purges.contactPurges.size)
        e.contacts.failLoad = false
        later.open()
        assertEquals(listOf(trails), e.contacts.data.contacts.single().topics)
        assertEquals(listOf(trails), later.contactsView.value.contacts.single().topics)
        assertTrue(e.purges.contactPurges.isEmpty())
    }

    // 联系人那份Change了却没存Up", "进程没了:Down次读出来补做
    @Test fun contactLinksFollowAMergeWhoseContactSaveFailed() = runTest {
        val e = Env(this)
        val (hiking, trails) = hikingAndTrails(e)
        e.contacts.failSave = true
        e.runner.mergeTopic(hiking, trails)
        assertEquals(listOf(trails), e.store.data.topics.map { it.id })
        assertEquals(listOf(hiking), e.contacts.data.contacts.single().topics)
        e.contacts.failSave = false
        val again = newProcess(e)
        again.open()
        assertEquals(listOf(trails), e.contacts.data.contacts.single().topics)
        assertTrue(e.purges.contactPurges.isEmpty())
    }

    // 一次合并要记到话题", "联系人两份Up。记完进程就没了(两份Files都还没Change):Down次读出来两份都补做,联系人Up的Connection跟着Change指
    @Test fun aMergeRecordedJustBeforeTheProcessDiedIsRedoneOnBothStores() = runTest {
        class Died : Error("process death")
        val e = Env(this)
        val (hiking, trails) = hikingAndTrails(e)
        e.purges.afterTopicWrite = { throw Died() }
        try {
            e.runner.mergeTopic(hiking, trails)
            org.junit.Assert.fail("the injected death should interrupt the merge")
        } catch (_: Died) {}
        assertEquals(2, e.store.data.topics.size)
        assertEquals(listOf(hiking), e.contacts.data.contacts.single().topics)
        val again = newProcess(e)
        again.open()
        assertEquals(listOf(trails), e.store.data.topics.map { it.id })
        assertEquals(listOf(trails), e.contacts.data.contacts.single().topics)
        assertTrue(e.purges.topicPurges.isEmpty())
        assertTrue(e.purges.contactPurges.isEmpty())
    }

    // 同一个NameUp「删掉」和「并进别的」是后做的算数,没存Up", "进程没了之后补做也一样:
    // 先删了「Tea」(兴趣),后把同名的另一个(在买的)并进「Drinks」→「Tea」算并掉的,不在「不再Records」里
    @Test fun unsavedDeletesAndMergesAreRedoneInTheOrderTheUserMadeThem() = runTest {
        fun topic(id: String, kind: TopicKind, label: String) = ObservedTopic(id, kind, label, start, start, mapOf("com.shop" to listOf(20_000L)))
        val tea = TopicPool.fingerprint("Tea")
        val e = Env(this)
        e.store.data = TopicPoolData(topics = listOf(
            topic("k1", TopicKind.Interest, "Tea"), topic("k3", TopicKind.Shopping, "Tea"), topic("k4", TopicKind.Routine, "Drinks")))
        e.runner.open()
        e.store.failSave = true
        e.runner.deleteTopic("k1")
        e.runner.mergeTopic("k3", "k4")
        assertEquals(0, e.runner.topicsBlocked.value)
        e.store.failSave = false
        newProcess(e).open()
        assertEquals(listOf("k4"), e.store.data.topics.map { it.id })
        assertEquals("k4", e.store.data.merged[tea])
        assertFalse(tea in e.store.data.blocked)
        // 反过来:先把一个并掉,后把同名的另一个删了 →「Tea」不再记
        val f = Env(this)
        f.store.data = TopicPoolData(topics = listOf(
            topic("k1", TopicKind.Interest, "Tea"), topic("k3", TopicKind.Shopping, "Tea"), topic("k4", TopicKind.Routine, "Drinks")))
        f.runner.open()
        f.store.failSave = true
        f.runner.mergeTopic("k3", "k4")
        f.runner.deleteTopic("k1")
        f.store.failSave = false
        newProcess(f).open()
        assertEquals(listOf("k4"), f.store.data.topics.map { it.id })
        assertTrue(f.store.data.merged.isEmpty())
        assertTrue(tea in f.store.data.blocked)
    }

    // 两个同名的话题先后并进两个不同的目标:Name算在后并的那个目标Up,正着做", "反着做补出来都得对
    @Test fun theLaterOfTwoSameNameMergesWinsAfterAReplay() = runTest {
        fun topic(id: String, kind: TopicKind, label: String) = ObservedTopic(id, kind, label, start, start, mapOf("com.shop" to listOf(20_000L)))
        for (reverse in listOf(false, true)) {
            val e = Env(this)
            e.store.data = TopicPoolData(topics = listOf(
                topic("k1", TopicKind.Interest, "Tea"), topic("k2", TopicKind.Interest, "Coffee"),
                topic("k3", TopicKind.Shopping, "Tea"), topic("k4", TopicKind.Shopping, "Drinks")))
            e.runner.open()
            e.store.failSave = true
            val ops = listOf("k1" to "k2", "k3" to "k4").let { if (reverse) it.reversed() else it }
            ops.forEach { (from, into) -> e.runner.mergeTopic(from, into) }
            e.store.failSave = false
            newProcess(e).open()
            assertEquals("reverse=$reverse", ops.last().second, e.store.data.merged[TopicPool.fingerprint("Tea")])
        }
    }

    // 目标是刚归纳出来", "还没存Up的话题(存储满了之类):这时不并。记号里只有两个 id,进程一没目标不在Files里,
    // 这次合并补不回来;并了的话,User看到并OK了,重启后并掉的那个却回来了", "目标没了
    @Test fun aMergeIntoATopicThatIsNotSavedYetIsNotDone() = runTest {
        val e = Env(this)
        e.model.reply = { newTopic("n1") }
        e.post(count = 12)
        val hiking = e.store.data.topics.single().id
        e.store.failSave = true
        e.model.reply = { newTopic("n1", label = "Trails") }
        e.post(count = 12)
        val trails = e.runner.topics.value.single { it.label == "Trails" }.id
        assertEquals(listOf(hiking), e.store.data.topics.map { it.id })
        e.runner.mergeTopic(hiking, trails)
        // 没并:两个都还在,什么都没记
        assertEquals(setOf(hiking, trails), e.runner.topics.value.map { it.id }.toSet())
        assertTrue(e.purges.topicPurges.isEmpty())
        assertTrue(e.purges.contactPurges.isEmpty())
        // 存得Up了:先把话题池存Up,再并
        e.store.failSave = false
        e.runner.mergeTopic(hiking, trails)
        assertEquals(listOf(trails), e.store.data.topics.map { it.id })
        assertEquals(listOf(trails), e.runner.topics.value.map { it.id })
        assertTrue(e.purges.topicPurges.isEmpty())
    }

    // 连着并了两回都没存Up:补做时照先后来,一路跟到Last并进去的那个
    @Test fun unsavedMergesInARowEndUpOnTheLastTopic() = runTest {
        val e = Env(this)
        val (hiking, trails) = hikingAndTrails(e)
        e.model.reply = { newTopic("n1", label = "Camping") }
        e.post(count = 12)
        val camping = e.store.data.topics.single { it.label == "Camping" }.id
        e.store.failSave = true
        e.contacts.failSave = true
        e.runner.mergeTopic(hiking, trails)
        e.runner.mergeTopic(trails, camping)
        assertEquals(3, e.store.data.topics.size)
        e.store.failSave = false
        e.contacts.failSave = false
        val again = newProcess(e)
        again.open()
        assertEquals(listOf(camping), e.store.data.topics.map { it.id })
        assertEquals(mapOf(TopicPool.fingerprint("Hiking") to camping, TopicPool.fingerprint("Trails") to camping), e.store.data.merged)
        assertEquals(listOf(camping), e.contacts.data.contacts.single().topics)
        assertTrue(e.purges.topicPurges.isEmpty())
        assertTrue(e.purges.contactPurges.isEmpty())
    }

    // 请求在途时User把它要Quoted的话题并掉了:ReplyQuoted的还是并掉的那个,算到并进去的那个Up,不当成「被删了」丢掉
    @Test fun aReplyCitingATopicMergedMeanwhileCountsOnTheOther() = runTest {
        val e = Env(this)
        e.model.reply = { newTopic("n1") }
        e.post(count = 12)
        e.model.reply = { newTopic("n1", label = "Trails") }
        e.post(count = 12)
        val hiking = e.store.data.topics.single { it.label == "Hiking" }.id
        val trails = e.store.data.topics.single { it.label == "Trails" }.id
        wait(LearnTuning.DAY_MS)
        e.model.gate = CompletableDeferred()
        e.post(count = 12)
        assertEquals(3, e.model.calls.size)
        // 这次给Model看的话题里「Hiking」是第几个
        val lines = e.model.input(2).lines()
        val ref = lines[lines.indexOf("Hiking") - 1].substringAfter("[").substringBefore("]")
        e.model.reply = { " ""{"signals":[{"ids":["n1"],"topic":"$ref"}]}" "" }
        e.runner.mergeTopic(hiking, trails)
        e.model.gate!!.complete(Unit)
        runCurrent()
        val t = e.store.data.topics.single()
        assertEquals(trails, t.id)
        assertEquals(2, t.days)
        assertFalse(LearnDrop.NotApplied in e.runner.state.value.feed.getValue("com.shop").dropped)
    }

    @Test fun unreadableContactStoreDoesNotBlockTopics() = runTest {
        val e = Env(this)
        e.contacts.failLoad = true
        e.model.reply = { aliceReply }
        e.chat("a", "Alice", count = 12)
        assertEquals(1, e.model.calls.size)
        assertTrue(e.model.input(0).lines().contains("Contacts: off"))
        assertEquals(1, e.store.data.topics.size)
        assertEquals(0, e.contacts.saves)
        e.runner.open()
        assertEquals(0, e.contacts.saves)
    }

    private fun seededTopics() = TopicPoolData(topics = listOf(
        ObservedTopic("ka", TopicKind.Interest, "Hiking", 1L, start, mapOf("com.shop" to listOf(20_000L), "com.chat" to listOf(20_000L))),
        ObservedTopic("kb", TopicKind.Interest, "Diabetes", 1L, start, mapOf("com.chat" to listOf(20_000L)), sensitive = true),
    ))

    private fun seededContacts() = ContactPoolData(contacts = listOf(
        ObservedContact("c1", "com.chat", "Alice", 1L, start, relationVotes = mapOf(ContactRelation.Partner to listOf(20_000L)), days = listOf(20_000L)),
        ObservedContact("c2", "com.mail", "Bob", 1L, start, days = listOf(20_000L)),
    ))

    // 「Clear all」时四份都读不出来:连Files一起删掉,不能什么都没做(读不出来的存盘只有这一条出路)
    @Test fun clearAllWorksWhenNothingCanBeRead() = runTest {
        val e = Env(this)
        e.digest = true
        e.store.data = seededTopics(); e.store.brokenCopies = 1
        e.contacts.data = seededContacts(); e.contacts.brokenCopies = 2
        e.digestStore.data = DigestData(days = listOf(DayDigest(20_000, start, listOf(DigestLine("一句", apps = listOf("com.shop"))))))
        e.journal.data = NoticeJournalData(sinceMs = start, entries = listOf(NoticeEntry("com.shop", start, "t", text = "x")))
        e.store.failLoad = true; e.contacts.failLoad = true; e.digestStore.failLoad = true; e.journal.failLoad = true
        e.purges.topicPurges = setOf("com.old"); e.purges.contactPurges = setOf("com.old")
        e.runner.clearAll()
        assertEquals(1, e.store.wipes)
        assertEquals(1, e.contacts.wipes)
        assertEquals(1, e.digestStore.wipes)
        assertEquals(1, e.journal.wipes)
        assertTrue(e.digestStore.data.days.isEmpty())
        assertEquals(null, e.journal.data)
        assertEquals(0, e.store.brokenCopies)
        assertEquals(0, e.contacts.brokenCopies)
        assertTrue(e.store.data.topics.isEmpty())
        assertTrue(e.contacts.data.contacts.isEmpty())
        // 都Clear了,记着的补删也None做了
        assertEquals(emptySet<String>(), e.purges.topicPurges)
        assertEquals(emptySet<String>(), e.purges.contactPurges)
        // 之后照常能用:None等读得出来
        e.model.reply = { newTopic("n1") }
        e.post(count = 12)
        assertEquals(listOf("Hiking"), e.store.data.topics.map { it.label })
    }

    // 「Clear all」读得出来", "却存不Up:Files里还是旧的,Down次启动会读回来——把Files删掉
    @Test fun clearAllDeletesTheFileWhenTheEmptyPoolCannotBeSaved() = runTest {
        val e = Env(this)
        e.store.data = seededTopics()
        e.contacts.data = seededContacts()
        e.runner.open()
        e.store.failSave = true; e.contacts.failSave = true
        e.runner.clearAll()
        assertEquals(1, e.store.wipes)
        assertEquals(1, e.contacts.wipes)
        assertTrue(e.store.data.topics.isEmpty())
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertTrue(e.runner.topics.value.isEmpty())
    }

    // 关掉「敏感类推断」并Delete时读不出来:Remember来,读得出来时先补删(进程没了也还记着:记在 LearnPurges 里)
    @Test fun sensitiveDeleteIsMadeUpWhenTheStoresCanBeReadAgain() = runTest {
        val e = Env(this)
        e.store.data = seededTopics()
        e.contacts.data = seededContacts()
        e.store.failLoad = true; e.contacts.failLoad = true
        e.runner.deleteSensitive()
        assertEquals(2, e.store.data.topics.size)
        assertEquals(setOf(LearnRunner.PURGE_SENSITIVE), e.purges.topicPurges)
        assertEquals(setOf(LearnRunner.PURGE_SENSITIVE), e.purges.contactPurges)
        // New code进程(New的 LearnRunner", "同一份Records):一读出来就补删,还没等到任何别的Actions
        e.store.failLoad = false; e.contacts.failLoad = false
        val again = LearnRunner(
            TriageHooks(target = { target }, model = { null }, tokensToday = { 0 }, callsToday = { 0 },
                usageVersion = { MutableStateFlow(0L) }, busy = MutableStateFlow(false)),
            on = { true }, consent = { null }, budgetLimit = { 1 }, language = { "English" }, eligible = { true }, sensitive = { false },
            store = e.store, contactStore = e.contacts, purges = e.purges, clock = { e.now() },
        )
        again.open()
        assertEquals(listOf("Hiking"), e.store.data.topics.map { it.label })
        assertTrue(e.contacts.data.contacts.none { ContactRelation.Partner in it.relationVotes })
        assertEquals(2, e.contacts.data.contacts.size)
        assertEquals(emptySet<String>(), e.purges.topicPurges)
        assertEquals(emptySet<String>(), e.purges.contactPurges)
    }

    // 「清掉这个 App 的」也一样;只有一份读不出来时,读得出来的那份当场清
    @Test fun clearAppIsMadeUpForTheStoreThatCouldNotBeRead() = runTest {
        val e = Env(this)
        e.store.data = seededTopics()
        e.contacts.data = seededContacts()
        e.contacts.failLoad = true
        e.runner.clearApp("com.chat")
        assertEquals(mapOf("Hiking" to setOf("com.shop")), e.store.data.topics.associate { it.label to it.evidence.keys })
        assertEquals(emptySet<String>(), e.purges.topicPurges)
        assertEquals(setOf("com.chat"), e.purges.contactPurges)
        assertEquals(2, e.contacts.data.contacts.size)
        e.contacts.failLoad = false
        e.runner.open()
        assertEquals(listOf("Bob"), e.contacts.data.contacts.map { it.name })
        assertEquals(emptySet<String>(), e.purges.contactPurges)
    }

    // 删了却没存Up:还记着(这时进程没了,Down次读出来会补做)
    @Test fun aPurgeThatCouldNotBeSavedStaysPending() = runTest {
        val e = Env(this)
        e.store.data = seededTopics()
        e.contacts.data = seededContacts()
        e.store.failSave = true; e.contacts.failSave = true
        e.runner.clearApp("com.chat")
        assertEquals(setOf("com.chat"), e.purges.topicPurges)
        assertEquals(setOf("com.chat"), e.purges.contactPurges)
        assertEquals(listOf("Hiking"), e.runner.topics.value.map { it.label })
        assertEquals(listOf("Bob"), e.runner.contactsView.value.contacts.map { it.name })
        // Files里还是旧的
        assertEquals(2, e.store.data.topics.size)
        assertEquals(2, e.contacts.data.contacts.size)
    }

    // 删了", "当时没存Up", "后来存Up了:不再记着。否则Down次启动会再删一遍,把这之后New攒的也删掉
    @Test fun aPurgeIsNotRepeatedOnceItReachedTheDisk() = runTest {
        val e = Env(this)
        e.store.data = seededTopics()
        e.contacts.data = seededContacts()
        e.store.failSave = true; e.contacts.failSave = true
        e.runner.clearApp("com.chat")
        // 存盘OK了;这个 App 之后又攒出了New的话题和联系人
        e.store.failSave = false; e.contacts.failSave = false
        e.model.reply = { aliceReply }
        e.chat("a", "Alice", count = 12)
        assertEquals(emptySet<String>(), e.purges.topicPurges)
        assertEquals(emptySet<String>(), e.purges.contactPurges)
        assertEquals(setOf("com.shop", "com.chat"), e.store.data.topics.single().evidence.keys)
        assertEquals(setOf("Alice", "Bob"), e.contacts.data.contacts.map { it.name }.toSet())
        // New code进程再Open:New攒的还在
        val again = LearnRunner(
            TriageHooks(target = { target }, model = { null }, tokensToday = { 0 }, callsToday = { 0 },
                usageVersion = { MutableStateFlow(0L) }, busy = MutableStateFlow(false)),
            on = { true }, consent = { null }, budgetLimit = { 1 }, language = { "English" }, eligible = { true }, sensitive = { false },
            store = e.store, contactStore = e.contacts, purges = e.purges, clock = { e.now() },
        )
        again.open()
        assertEquals(setOf("com.shop", "com.chat"), e.store.data.topics.single().evidence.keys)
        assertEquals(setOf("Alice", "Bob"), e.contacts.data.contacts.map { it.name }.toSet())
    }

    // 同一个进程里对同一个 App 再点一次「清掉」:照样再删(Up一次之后内存里可能又攒了New的)
    @Test fun askingAgainPurgesAgain() = runTest {
        val e = Env(this)
        e.runner.open()
        e.model.reply = { aliceReply }
        e.chat("a", "Alice", count = 12)
        e.runner.clearApp("com.chat")
        assertTrue(e.store.data.topics.isEmpty())
        e.chat("a", "Alice", count = 12)
        assertEquals(1, e.store.data.topics.size)
        e.runner.clearApp("com.chat")
        assertTrue(e.store.data.topics.isEmpty())
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertEquals(emptySet<String>(), e.purges.topicPurges)
    }

    // User删了东西:读不出来时另存的旧Files(里面可能还有刚删的)一并删掉
    @Test fun deletionsDropTheSetAsideCopies() = runTest {
        val e = Env(this)
        e.store.data = seededTopics()
        e.contacts.data = seededContacts()
        fun copies() { e.store.brokenCopies = 1; e.contacts.brokenCopies = 1 }
        fun gone() = e.store.brokenCopies == 0 && e.contacts.brokenCopies == 0
        copies(); e.runner.open(); assertFalse("只是Open页面不删", gone())
        e.runner.deleteTopic("ka"); assertTrue(gone())
        copies(); e.runner.deleteContact("c2"); assertTrue(gone())
        copies(); e.runner.clearApp("com.chat"); assertTrue(gone())
        copies(); e.runner.deleteSensitive(); assertTrue(gone())
        copies(); e.runner.clearAll(); assertTrue(gone())
    }

    // ---- Notifications日志(Notifications原文,「当日Messages归纳」用) ----

    private fun TestScope.lockAndUnlock(e: Env) {
        e.locked.value = true; runCurrent(); e.locked.value = false; runCurrent()
    }

    // 只有「当日Messages归纳」开着才记,而且只记归纳收的那些 App
    @Test fun journalTakesOnlyWhatLearningTakesAndOnlyWhenDigestIsOn() = runTest {
        val e = Env(this)
        e.post(pkg = "com.shop")
        assertEquals(0, e.runner.state.value.journal)
        e.digest = true
        e.optOut += "com.bank"
        e.post(pkg = "com.shop", count = 2)
        e.post(pkg = "com.bank")
        assertEquals(2, e.runner.state.value.journal)
        // 归纳关着时一条都不记
        e.on = false
        e.post(pkg = "com.shop")
        e.on = true
        lockAndUnlock(e)
        assertEquals(listOf("text 2", "text 3"), e.journal.texts)
    }

    // 不Scheduled存盘:锁屏时存;攒够 20 段存一次;不再看守时存
    @Test fun journalIsSavedOnLockAndEveryTwentyEntries() = runTest {
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.a", count = 3)
        assertEquals(0, e.journal.saves)
        e.locked.value = true; runCurrent()
        assertEquals(1, e.journal.saves)
        assertEquals(3, e.journal.texts.size)
        e.locked.value = false; runCurrent()
        // NoneNew的,解锁不重复存
        assertEquals(1, e.journal.saves)
        // 一个 App 攒不到 12 条就不会发请求,Use着 App 来,只看存盘
        (1..LearnRunner.JOURNAL_FLUSH_EVERY).forEach { e.post(pkg = "com.b${it % 4}") }
        assertEquals(2, e.journal.saves)
        assertEquals(3 + LearnRunner.JOURNAL_FLUSH_EVERY, e.journal.texts.size)
    }

    // 到期的要删,NoneNewNotifications来也一样(Down一次锁屏or解锁时)
    @Test fun journalExpiresWithoutNewNotifications() = runTest {
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.a", count = 2)
        lockAndUnlock(e)
        assertEquals(2, e.journal.texts.size)
        wait(NoticeJournal.KEEP_MS + 60_000)
        assertEquals(2, e.journal.texts.size)
        lockAndUnlock(e)
        assertEquals(0, e.journal.texts.size)
        assertEquals(0, e.runner.state.value.journal)
    }

    // New code进程:接着Up次存Down的;同一条Notifications原样Resend不再记一遍
    @Test fun journalSurvivesARestartWithoutDuplicates() = runTest {
        val e = Env(this)
        e.digest = true
        e.runner.capture(NoticeRecord("k", "com.chat", e.now(), "家长群", "Tomorrow开会", sender = "王老师", group = true))
        e.runner.capture(NoticeRecord("g", "com.gone", e.now(), "别的", "别的"))
        lockAndUnlock(e)
        val again = LearnRunner(
            TriageHooks(target = { target }, model = { null }, tokensToday = { 0 }, callsToday = { 0 },
                usageVersion = { MutableStateFlow(0L) }, busy = MutableStateFlow(false)),
            on = { true }, consent = { TriageConsent.of(target) }, budgetLimit = { 1 }, language = { "English" }, eligible = { true }, sensitive = { false },
            store = e.store, digest = { true }, journalStore = e.journal, clock = { e.now() },
        )
        again.capture(NoticeRecord("k", "com.chat", e.now() + 5, "家长群", "Tomorrow开会", sender = "王老师", group = true))
        again.capture(NoticeRecord("k", "com.chat", e.now() + 9, "家长群", "收到", sender = "李老师", group = true))
        assertEquals(3, again.state.value.journal)
        // 清掉另一个 App 的:有Change动,存一次盘(这个实例没在看守,None锁屏来触发存盘)
        again.clearApp("com.gone")
        assertEquals(listOf("王老师" to "Tomorrow开会", "李老师" to "收到"), e.journal.data!!.entries.map { it.sender to it.text })
    }

    /** New code进程:同样的Files", "同样记着的待删,New的实例。 */
    private fun newProcess(e: Env) = LearnRunner(
        TriageHooks(target = { target }, model = { null }, tokensToday = { 0 }, callsToday = { 0 },
            usageVersion = { MutableStateFlow(0L) }, busy = MutableStateFlow(false)),
        on = { true }, consent = { TriageConsent.of(target) }, budgetLimit = { 1 }, language = { "English" },
        eligible = { it !in e.optOut }, sensitive = { false },
        store = e.store, contactStore = e.contacts, purges = e.purges,
        digest = { true }, journalStore = e.journal, digestStore = e.digestStore, clock = { e.now() }, zone = { ZoneOffset.UTC },
    )

    private fun rawApps(e: Env) = e.journal.data?.entries.orEmpty().map { it.packageName }

    // 不再从这个 App 归纳时原文那份正OK读不出来:Remember来,读得出来时先补删。不然之后这个 App 又被Allow,旧原文就又回来了
    @Test fun revokedAppsRawTextIsRemovedOnceTheJournalLoadsAgain() = runTest {
        val e = Env(this)
        e.journal.data = NoticeJournalData(sinceMs = e.now() - 2_000, entries = listOf(
            NoticeEntry("com.a", e.now() - 1_000, "旧会话", text = "Undo之前的原文"),
            NoticeEntry("com.b", e.now() - 900, "别的", text = "别的 App 的"),
        ))
        e.digest = true
        e.journal.failLoad = true
        e.optOut += "com.a"
        e.runner.forgetApps(setOf("com.a"))
        assertEquals(setOf("com.a"), e.purges.journalPurges)
        assertEquals("读不出来不整份删", 0, e.journal.wipes)
        // 之后读得出来了,这个 App 也重New被Allow
        e.journal.failLoad = false
        e.optOut -= "com.a"
        val view = e.runner.notices(e.now() - 10_000, e.now() + 1)!!
        assertEquals(listOf("com.b"), view.entries.map { it.packageName })
        assertEquals(listOf("com.b"), rawApps(e))
        assertTrue("存Up了就不再记着", e.purges.journalPurges.isEmpty())
        // 重NewAllow之后New来的照常记", "照常留着:New code进程也不会被Up次的待删带走
        e.runner.capture(NoticeRecord("n1", "com.a", e.now(), "New会话", "重NewAllow之后的"))
        lockAndUnlock(e)
        val again = newProcess(e)
        assertEquals(listOf("com.b", "com.a"), again.notices(e.now() - 10_000, e.now() + 1)!!.entries.map { it.packageName })
    }

    // 删了却没存Up", "进程又没了:Files里还是旧的。记着的待删在Down次读出来时补做
    @Test fun revokedAppsRawTextStaysDeletedAfterAFailedSaveAndARestart() = runTest {
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.a", count = 2)
        e.post(pkg = "com.b", count = 1)
        lockAndUnlock(e)
        assertEquals(3, rawApps(e).size)
        e.journal.failSave = true
        e.optOut += "com.a"
        e.runner.forgetApps(setOf("com.a"))
        assertEquals("没存Up:Files里还是三条", 3, rawApps(e).size)
        assertEquals(setOf("com.a"), e.purges.journalPurges)
        e.journal.failSave = false
        e.optOut -= "com.a"
        val again = newProcess(e)
        assertEquals(listOf("com.b"), again.notices(e.now() - 10_000, e.now() + 1)!!.entries.map { it.packageName })
        assertEquals(listOf("com.b"), rawApps(e))
        assertTrue(e.purges.journalPurges.isEmpty())
    }

    // 「清掉这个 App 的」时原文读不出来:整份删;连删也删不掉的话记着这个 App,读得出来时补做
    @Test fun clearingAnAppWhileTheJournalCanNeitherBeReadNorDeletedIsReplayedLater() = runTest {
        val e = Env(this)
        e.journal.data = NoticeJournalData(sinceMs = e.now() - 2_000, entries = listOf(
            NoticeEntry("com.a", e.now() - 1_000, "旧会话", text = "要清掉的"),
            NoticeEntry("com.b", e.now() - 900, "别的", text = "别的 App 的"),
        ))
        e.digest = true
        e.journal.failLoad = true
        e.journal.failWipe = true
        e.runner.clearApp("com.a")
        // 读不出来时本来是整份删;删不掉,记着的就是「全清」
        assertEquals(setOf(":all"), e.purges.journalPurges)
        e.journal.failLoad = false
        e.journal.failWipe = false
        assertTrue(newProcess(e).notices(e.now() - 10_000, e.now() + 1)!!.entries.isEmpty())
        assertTrue(e.journal.data!!.entries.isEmpty())
        assertTrue(e.purges.journalPurges.isEmpty())
        // 删得掉的时候整份删了,就None要补做的
        val e2 = Env(this)
        e2.journal.data = NoticeJournalData(sinceMs = e2.now() - 2_000, entries = listOf(NoticeEntry("com.a", e2.now() - 1_000, "旧会话", text = "要清掉的")))
        e2.digest = true
        e2.journal.failLoad = true
        e2.runner.clearApp("com.a")
        assertEquals(1, e2.journal.wipes)
        assertTrue(e2.purges.journalPurges.isEmpty())
    }

    // 页面要知道还留着哪些 App 的Notifications原文(只有Package名):只有原文", "还没归纳出东西的 App 也得能单独清掉
    @Test fun stateListsTheAppsThatStillHaveRawText() = runTest {
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.a", count = 2)
        e.post(pkg = "com.b", count = 1)
        assertEquals(setOf("com.a", "com.b"), e.runner.state.value.journalApps)
        e.runner.clearApp("com.a")
        assertEquals(setOf("com.b"), e.runner.state.value.journalApps)
        // New code进程", "没在看守:OpenContent页时把原文读出来,页面Up照样列得出
        lockAndUnlock(e)
        val again = newProcess(e)
        assertEquals(emptySet<String>(), again.state.value.journalApps)
        again.open()
        assertEquals(setOf("com.b"), again.state.value.journalApps)
    }

    // Clear all时,有一份既读不出来", "Files也删不掉:不能当成清掉了。记一个「全清」,读得出来时照它Clear
    @Test fun clearAllThatCouldNotWipeAFileIsFinishedWhenItLoadsAgain() = runTest {
        val e = Env(this)
        e.digest = true
        e.store.data = TopicPoolData(topics = listOf(ObservedTopic("k1", TopicKind.Interest, "徒步", 1L, start).on("com.a" to listOf(20_000L, 19_999L))))
        e.contacts.data = ContactPoolData(contacts = listOf(ObservedContact("c1", "com.a", "张三", 1L, start, days = listOf(20_000L))))
        e.journal.data = NoticeJournalData(sinceMs = e.now() - 2_000, entries = listOf(NoticeEntry("com.a", e.now() - 1_000, "会话", text = "原文")))
        e.digestStore.data = DigestData(days = listOf(DayDigest(20_000, start, listOf(DigestLine("一句", apps = listOf("com.a"))))))
        e.store.failLoad = true; e.store.failWipe = true
        e.contacts.failLoad = true; e.contacts.failWipe = true
        e.journal.failLoad = true; e.journal.failWipe = true
        e.digestStore.failLoad = true; e.digestStore.failWipe = true
        e.runner.clearAll()
        assertEquals(setOf(":all"), e.purges.topicPurges)
        assertEquals(setOf(":all"), e.purges.contactPurges)
        assertEquals(setOf(":all"), e.purges.journalPurges)
        assertEquals(setOf(":all"), e.purges.digestPurges)
        // 存储OK了,New code进程:读出来时都Clear,并且存Up", "不再记着
        e.store.failLoad = false; e.store.failWipe = false
        e.contacts.failLoad = false; e.contacts.failWipe = false
        e.journal.failLoad = false; e.journal.failWipe = false
        e.digestStore.failLoad = false; e.digestStore.failWipe = false
        val again = newProcess(e)
        again.open()
        assertTrue(again.topics.value.isEmpty())
        assertTrue(again.contactsView.value.contacts.isEmpty())
        assertTrue(again.digestDays.value.isEmpty())
        assertEquals(0, again.state.value.journal)
        assertTrue(e.store.data.topics.isEmpty())
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertTrue(e.journal.data!!.entries.isEmpty())
        assertTrue(e.digestStore.data.days.isEmpty())
        for (left in listOf(e.purges.topicPurges, e.purges.contactPurges, e.purges.journalPurges, e.purges.digestPurges)) assertTrue(left.isEmpty())
    }

    // 单删一个联系人没存Up(内存里已经空了,Files里还在),再Clear all:内存是空的也得把Files清掉,不能只把待删划掉
    @Test fun clearAllAfterAnUnsavedContactDeleteStillCleansTheFile() = runTest {
        fun seeded() = Env(this).also {
            it.contacts.data = ContactPoolData(contacts = listOf(ObservedContact("c1", "com.a", "张三", 1L, start, days = listOf(20_000L))))
        }
        // Clear时存储已经OK了:存Up空的,不再记着
        seeded().let { e ->
            e.contacts.failSave = true
            e.runner.deleteContact("c1")
            assertEquals(setOf(":contact:c1"), e.purges.contactPurges)
            assertEquals("没存Up,Files里还在", 1, e.contacts.data.contacts.size)
            e.contacts.failSave = false
            e.runner.clearAll()
            assertTrue(e.contacts.data.contacts.isEmpty())
            assertTrue(e.purges.contactPurges.isEmpty())
            val again = newProcess(e)
            again.open()
            assertTrue(again.contactsView.value.contacts.isEmpty())
        }
        // Clear时还是存不Up:退到删Files
        seeded().let { e ->
            e.contacts.failSave = true
            e.runner.deleteContact("c1")
            e.runner.clearAll()
            assertEquals(1, e.contacts.wipes)
            assertTrue(e.contacts.data.contacts.isEmpty())
            assertTrue(e.purges.contactPurges.isEmpty())
        }
        // Clear时既存不Up也删不掉:待删不能丢,记成「全清」;存储OK了之后补清
        seeded().let { e ->
            e.contacts.failSave = true
            e.runner.deleteContact("c1")
            e.contacts.failWipe = true
            e.runner.clearAll()
            assertEquals(setOf(":all"), e.purges.contactPurges)
            assertEquals(1, e.contacts.data.contacts.size)
            e.contacts.failSave = false
            e.contacts.failWipe = false
            val again = newProcess(e)
            again.open()
            assertTrue(again.contactsView.value.contacts.isEmpty())
            assertTrue(e.contacts.data.contacts.isEmpty())
            assertTrue(e.purges.contactPurges.isEmpty())
        }
    }

    // 第一次Clear all时联系人既没存Up也没删掉,存储OK了之后在同一个进程里再清一次:内存早就空了,这一次也要真的把Files清掉
    @Test fun aSecondClearAllFinishesWhatTheFirstCouldNot() = runTest {
        val e = Env(this)
        e.contacts.data = ContactPoolData(contacts = listOf(ObservedContact("c1", "com.a", "张三", 1L, start, days = listOf(20_000L))))
        e.contacts.failSave = true
        e.contacts.failWipe = true
        e.runner.clearAll()
        assertEquals(setOf(":all"), e.purges.contactPurges)
        assertEquals(1, e.contacts.data.contacts.size)
        e.contacts.failSave = false
        e.contacts.failWipe = false
        e.runner.clearAll()
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertTrue(e.purges.contactPurges.isEmpty())
    }

    // 以前按Notifications键存Down来的联系人:读出来时同名的并成一条并存Up;记着的", "没存Up的Delete(记的是以前的 id)先补做,删掉的不借着合并回来
    @Test fun storedContactsAreMergedByConversationNameWhenLoaded() = runTest {
        fun old(key: String, title: String) = com.wangzan101.vexia_zovex.core.proactive.ContactIdentity.of(
            "com.chat", key, title, com.wangzan101.vexia_zovex.core.proactive.ContactIdStrategy.KeyAndTitle)!!.id
        val e = Env(this)
        e.contacts.data = ContactPoolData(contacts = listOf(
            ObservedContact(old("k1", "家长群"), "com.chat", "家长群", 1L, start, days = listOf(19_998L)),
            ObservedContact(old("k2", "家长群"), "com.chat", "家长群", 1L, start, days = listOf(19_999L)),
            ObservedContact(old("k3", "家长群"), "com.chat", "家长群", 1L, start, days = listOf(20_000L)),
            ObservedContact(old("k4", "删掉的群"), "com.chat", "删掉的群", 1L, start, days = listOf(20_000L)),
            ObservedContact(old("k5", "删掉的群"), "com.chat", "删掉的群", 1L, start, days = listOf(19_999L)),
        ))
        e.purges.contactPurges = setOf(":contact:" + old("k4", "删掉的群"))
        e.runner.open()
        val shown = e.runner.contactsView.value.contacts
        assertEquals(listOf("家长群"), shown.map { it.name })
        assertEquals(listOf(19_998L, 19_999L, 20_000L), shown.single().days)
        assertTrue(shown.single().established)
        // 存Up了:Files里也是并OK一条,记着的Delete划掉了
        assertEquals(1, e.contacts.data.contacts.size)
        assertTrue(e.contacts.data.contacts.single().id.startsWith("t"))
        assertTrue(e.purges.contactPurges.isEmpty())
        // New code进程再读:不再动
        val saves = e.contacts.saves
        val again = newProcess(e)
        again.open()
        assertEquals(1, again.contactsView.value.contacts.size)
        assertEquals(saves, e.contacts.saves)
    }

    // Use身份之后没存Up(存储满了之类),User删掉了UseOK那一条,也没存Up,进程没了。Down次读出来的还是Use之前的Files:
    // 记着的Delete要作数,同名的那几条不能再Use一遍身份就回来
    @Test fun aDeleteMadeAfterAnUnsavedMigrationStillHolds() = runTest {
        fun old(key: String, title: String) = com.wangzan101.vexia_zovex.core.proactive.ContactIdentity.of(
            "com.chat", key, title, com.wangzan101.vexia_zovex.core.proactive.ContactIdStrategy.KeyAndTitle)!!.id
        val e = Env(this)
        e.contacts.data = ContactPoolData(contacts = listOf(
            ObservedContact(old("k1", "家长群"), "com.chat", "家长群", 1L, start, days = listOf(19_999L)),
            ObservedContact(old("k2", "家长群"), "com.chat", "家长群", 1L, start, days = listOf(20_000L)),
        ))
        e.contacts.failSave = true
        e.runner.open()
        val merged = e.runner.contactsView.value.contacts.single()
        assertTrue(merged.id.startsWith("t"))
        e.runner.deleteContact(merged.id)
        assertEquals(2, e.contacts.data.contacts.size)
        assertEquals(1, e.purges.contactPurges.size)
        e.contacts.failSave = false
        val again = newProcess(e)
        again.open()
        assertTrue(again.contactsView.value.contacts.isEmpty())
        assertTrue(e.contacts.data.contacts.isEmpty())
        assertTrue(merged.id in e.contacts.data.blocked)
        assertTrue(e.purges.contactPurges.isEmpty())
    }

    // Clear allWorks做完:None记着的待删(以前记着的也一并划掉)
    @Test fun clearAllLeavesNoPendingDeletionsWhenItWorked() = runTest {
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.a", count = 2)
        e.purges.topicPurges = setOf(":topic:k9")
        e.purges.digestPurges = setOf("com.gone")
        e.purges.journalPurges = setOf("com.gone")
        e.runner.clearAll()
        for (left in listOf(e.purges.topicPurges, e.purges.contactPurges, e.purges.journalPurges, e.purges.digestPurges)) assertTrue(left.toString(), left.isEmpty())
    }

    // 一个Notifications键被认成反复Resend的StatusShow(导航播报之类):它刚收进来", "还没归纳的那几条去掉,Notifications原文里的也去掉;别的键不动
    @Test fun aKeyRecognisedAsAStatusDisplayLosesWhatItJustAdded() = runTest {
        val e = Env(this)
        e.digest = true
        // 同一个键Up一Small时前的一条WorksNotifications(很多 App 所有推送共用一个Notifications键):不能跟着丢
        e.runner.capture(NoticeRecord("nav", "com.maps", e.now(), "常去的地方有New的评价", "点开Take a look"))
        wait(3_600_000L)
        val burst = e.now()
        repeat(3) { i -> e.runner.capture(NoticeRecord("nav", "com.maps", burst + i * 2_000L, "${300 - i * 10} 米后Right转", "某某路")) }
        e.runner.capture(NoticeRecord("promo", "com.maps", burst + 9, "周边优惠", "满减券到账"))
        runCurrent()
        assertEquals(5, e.runner.state.value.journal)
        e.runner.dropLive("nav", "com.maps", burst + 6_000L - 60_000L)
        assertEquals(listOf("常去的地方有New的评价", "周边优惠"), e.journal.data!!.entries.map { it.title })
        assertEquals(2, e.runner.state.value.journal)
        // None这个键的东西时什么都不做
        val saves = e.journal.saves
        e.runner.dropLive("nothing", "com.maps", 0)
        assertEquals(saves, e.journal.saves)
    }

    // 认出一个键是StatusShow时,正在给这个 App 写分段归纳的请求Cancel:不然Reply回来,照着刚去掉的那几条原文写的句子还是进了归纳。
    // 别的 App 的请求不动
    @Test fun aNotesRequestInFlightIsCancelledWhenItsAppTurnsOutToPostAStatusDisplay() = runTest {
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.maps", count = 19)
        e.model.gate = CompletableDeferred()
        e.model.notesReply = { oneNote }
        e.post(pkg = "com.maps")
        assertTrue(e.runner.requestActive)
        e.runner.dropLive("x", "com.other", 0)
        assertTrue(e.runner.requestActive)
        e.runner.dropLive("k20", "com.maps", e.now() - 60_000L)
        assertFalse(e.runner.requestActive)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(e.digestStore.data.notes.isEmpty())
        assertEquals(19, e.runner.state.value.journal)
    }

    // 认出StatusShow时,归纳话题的请求正带着它刚收进来的那几条在途:Cancel,那几条去掉。不然Reply回来,照着它们归纳出的话题还是存Down了;
    // 锁屏再Cancel一次的话,它们回到待归纳,解锁后又发给Model
    @Test fun aLearnRequestInFlightIsCancelledWhenItCarriesAStatusDisplay() = runTest {
        val e = Env(this)
        repeat(9) { i -> e.runner.capture(NoticeRecord("normal-$i", "com.maps", e.now(), "普通Notifications $i", "普通Content $i")) }
        e.model.gate = CompletableDeferred()
        e.model.reply = { " ""{"signals":[{"ids":["n10"],"new":{"kind":"routine","label":"导航播报"}}]}" "" }
        repeat(3) { i -> e.runner.capture(NoticeRecord("nav", "com.maps", e.now() + i * 2_000L, "导航", "NAV_TEXT_$i")) }
        runCurrent()
        assertEquals(1, e.model.calls.size)
        assertTrue(e.runner.requestActive)
        assertTrue(e.model.input(0).contains("NAV_TEXT_0"))
        e.runner.dropLive("nav", "com.maps", e.now() - 60_000L)
        runCurrent()
        assertFalse(e.runner.requestActive)
        assertEquals(1, e.model.cancelled)
        assertEquals(9, e.runner.state.value.pending)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(e.store.data.topics.isEmpty())
        // 剩Down的照常再发(到期之后),里面None那几条
        e.model.gate = null
        e.model.reply = { " ""{"signals":[]}" "" }
        wait(LearnTuning.DUE_AGE_MS + 1)
        e.post(pkg = "com.other")
        val resent = e.model.calls.indices.first { it > 0 && e.model.packages()[it] == "com.maps" }
        assertTrue(e.model.input(resent).contains("普通Content 0"))
        assertFalse(e.model.input(resent).contains("NAV_TEXT"))
        // 别的键", "这个键Earlier的事件在途时不Cancel
        val f = Env(this)
        f.model.gate = CompletableDeferred()
        f.post(pkg = "com.maps", count = 12)
        assertTrue(f.runner.requestActive)
        f.runner.dropLive("nav", "com.maps", f.now() - 60_000L)
        f.runner.dropLive("k1", "com.maps", f.now() + 1)
        assertTrue(f.runner.requestActive)
    }

    // 认出StatusShow的那一刻Notifications原文读不出来(密钥库一时Unavailable):Remember来,读得出来时先去掉那一阵的再选批。
    // 不然它们还算没归纳过,Down一次分段归纳又发给Model。同一个键Up之后的WorksNotifications不动
    @Test fun aStatusDisplaysRawTextIsRemovedOnceTheJournalLoadsAgain() = runTest {
        val e = Env(this)
        e.digest = true
        val since = start - 60_000L
        val keyId = com.wangzan101.vexia_zovex.core.proactive.NoticeDedup.idOf("nav")
        e.journal.data = NoticeJournalData(sinceMs = start - 3_600_000L, entries = listOf(
            NoticeEntry("com.maps", start - 3_000_000L, "Earlier的WorksNotifications", text = "同一个键", keyId = keyId),
            NoticeEntry("com.maps", start - 30_000L, "导航", text = "300 米后Right转", keyId = keyId),
            NoticeEntry("com.maps", start - 20_000L, "导航", text = "200 米后Right转", keyId = keyId),
            NoticeEntry("com.maps", start - 10_000L, "周边优惠", text = "另一个键", keyId = "other"),
            NoticeEntry("com.maps", start + 600_000L, "之后的WorksNotifications", text = "同一个键", keyId = keyId),
        ))
        e.journal.failLoad = true
        e.runner.dropLive("nav", "com.maps", since)
        assertEquals(1, e.purges.journalPurges.size)
        assertEquals(5, e.journal.data!!.entries.size)
        e.journal.failLoad = false
        e.runner.open()
        assertEquals(listOf("Earlier的WorksNotifications", "周边优惠", "之后的WorksNotifications"), e.journal.data!!.entries.map { it.title })
        assertTrue(e.purges.journalPurges.isEmpty())
    }

    // 原文去掉了却没存Up", "进程没了:Files里还是旧的,Down次读出来补做
    @Test fun aStatusDisplaysRawTextRemovalSurvivesAFailedSave() = runTest {
        val e = Env(this)
        e.digest = true
        wait(60_000L)
        repeat(3) { i -> e.runner.capture(NoticeRecord("nav", "com.maps", e.now() - 6_000L + i * 2_000L, "${300 - i * 10} 米后Right转", "某某路")) }
        e.runner.capture(NoticeRecord("promo", "com.maps", e.now() - 9, "周边优惠", "满减券到账"))
        runCurrent()
        lockAndUnlock(e)
        assertEquals(4, e.journal.data!!.entries.size)
        e.journal.failSave = true
        e.runner.dropLive("nav", "com.maps", e.now() - 60_000L)
        assertEquals(4, e.journal.data!!.entries.size)
        assertEquals(1, e.purges.journalPurges.size)
        e.journal.failSave = false
        val again = newProcess(e)
        again.open()
        assertEquals(listOf("周边优惠"), e.journal.data!!.entries.map { it.title })
        assertTrue(e.purges.journalPurges.isEmpty())
    }

    // 每一条Clear路径都要把Notifications原文带走(和「禁用 App 后要清掉排着队的」是同一类)
    @Test fun journalFollowsEveryPurgePath() = runTest {
        fun Env.seed(): Env {
            digest = true
            post(pkg = "com.a", count = 2)
            post(pkg = "com.b", count = 1)
            return this
        }
        fun apps(e: Env) = e.journal.data?.entries.orEmpty().map { it.packageName }
        // Cancel勾选", "在「App access」里禁用", "「不从它归纳」:都是这个 App 不再归纳,然后重New看一遍
        Env(this).seed().let { e ->
            e.optOut += "com.a"
            e.runner.forgetApps(setOf("com.a"))
            assertEquals(listOf("com.b"), apps(e))
            assertEquals(1, e.runner.state.value.journal)
        }
        // 清掉这个 App 的
        Env(this).seed().let { e ->
            e.runner.clearApp("com.a")
            assertEquals(listOf("com.b"), apps(e))
        }
        // Clear all
        Env(this).seed().let { e ->
            lockAndUnlock(e)
            assertEquals(3, apps(e).size)
            e.runner.clearAll()
            assertEquals(emptyList<String>(), apps(e))
            assertEquals(0, e.runner.state.value.journal)
        }
        // 关掉「当日Messages归纳」
        Env(this).seed().let { e ->
            lockAndUnlock(e)
            e.digest = false
            e.runner.poke()
            assertEquals(emptyList<String>(), apps(e))
            assertTrue(e.journal.wipes > 0)
            assertEquals(0, e.runner.state.value.journal)
        }
        // 关掉归纳", "关掉主动Capabilities(都走 clear)
        Env(this).seed().let { e ->
            lockAndUnlock(e)
            e.on = false
            e.runner.clear()
            assertEquals(emptyList<String>(), apps(e))
            assertEquals(0, e.runner.state.value.journal)
        }
    }

    // 日志一时读不出来:不记", "不存(不拿空的去盖);「Clear all」「清掉这个 App 的」照样把Files删掉
    @Test fun unreadableJournalIsNeverOverwrittenButCanStillBeWiped() = runTest {
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.a", count = 2)
        lockAndUnlock(e)
        val saved = e.journal.data
        // New code进程,这时读不出来
        e.journal.failLoad = true
        val again = LearnRunner(
            TriageHooks(target = { target }, model = { null }, tokensToday = { 0 }, callsToday = { 0 },
                usageVersion = { MutableStateFlow(0L) }, busy = MutableStateFlow(false)),
            on = { true }, consent = { TriageConsent.of(target) }, budgetLimit = { 1 }, language = { "English" }, eligible = { true }, sensitive = { false },
            store = e.store, digest = { true }, journalStore = e.journal, clock = { e.now() },
        )
        val saves = e.journal.saves
        again.capture(NoticeRecord("x", "com.a", e.now(), "t", "new"))
        again.poke()
        assertEquals(saves, e.journal.saves)
        assertEquals(saved, e.journal.data)
        again.clearApp("com.a")
        assertEquals(null, e.journal.data)
        e.journal.data = saved
        again.clearAll()
        assertEquals(null, e.journal.data)
    }

    // ---- 当日Messages归纳的第 1 级:分段归纳 ----

    private val oneNote = " ""{"notes":[{"ids":["e1","e2"],"text":"买的东西发货了"}]}" ""

    // 一个 App 攒够 20 段没归纳过的:发一批(只有这个 App", "NoneTools),Remember句子和它的依据,这一批不再发
    @Test fun notesBatchIsSentWhenDueAndStoredWithItsGrounds() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        e.post(pkg = "com.shop", count = LearnTuning.NOTES_DUE_COUNT - 1)
        // 归纳话题的那一批(12 条)先发过了;分段归纳还差一段
        assertEquals(listOf(false), e.model.calls.indices.map(e.model::isNotes))
        e.post(pkg = "com.shop")
        assertEquals(listOf(false, true), e.model.calls.indices.map(e.model::isNotes))
        assertTrue(e.model.tools.last().isEmpty())
        assertEquals(LearnTuning.NOTES_BATCH_MAX, Regex("\\[e\\d+] time:").findAll(e.model.input(1)).count())
        val note = e.digestStore.data.notes.single()
        assertEquals("买的东西发货了", note.text)
        assertEquals("com.shop", note.packageName)
        assertEquals(2, note.count)
        assertEquals(listOf("买的东西发货了"), e.runner.digestNotes.value.map { it.text })
        // 这 20 段记成做过了(原文还留着),不再发
        assertEquals(LearnTuning.NOTES_DUE_COUNT, e.journal.data!!.entries.count { it.noted })
        e.busy.value = true; runCurrent(); e.busy.value = false; runCurrent()
        assertEquals(2, e.model.calls.size)
        assertEquals(LearnStatus.Waiting, e.runner.state.value.status)
    }

    // 攒不够 20 段的,最旧的一段过了Two hours也发(有事发生时才看,不Scheduled)
    @Test fun notesBatchIsSentWhenItsOldestEntryIsOldEnough() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        e.post(pkg = "com.a", count = 3)
        wait(LearnTuning.NOTES_DUE_AGE_MS)
        assertTrue(e.model.calls.none { e.model.isNotes(e.model.calls.indexOf(it)) })
        // 归纳话题的那一批(过了 30 分钟)先发,回来之后接着发分段归纳
        e.post(pkg = "com.other")
        assertEquals(listOf("com.a" to false, "com.a" to true), e.model.calls.indices.map { e.model.packages()[it] to e.model.isNotes(it) })
        assertEquals(1, e.digestStore.data.notes.size)
    }

    // Reply读不懂:这一批算做过(不再发同一批),停一段;根本没连Up:留着,停一段之后再发同一批
    @Test fun notesFailuresFollowTheSameRulesAsLearning() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.reply = { " ""{"signals":[]}" "" }
        e.model.notesReply = { "I cannot do that." }
        e.post(pkg = "com.a", count = 20)
        assertEquals(1, e.model.calls.indices.count(e.model::isNotes))
        assertEquals(20, e.journal.data!!.entries.count { it.noted })
        assertTrue(e.digestStore.data.notes.isEmpty())
        assertEquals(LearnStatus.Waiting, e.runner.state.value.status)
        // 没连Up
        val f = Env(this)
        f.digest = true
        f.model.reply = { " ""{"signals":[]}" "" }
        f.post(pkg = "com.a", count = 19)
        f.model.error = ModelError.Network()
        f.post(pkg = "com.a")
        val notesCalls = { f.model.calls.indices.count(f.model::isNotes) }
        assertEquals(1, notesCalls())
        assertEquals(0, f.journal.data?.entries.orEmpty().count { it.noted })
        f.model.error = null
        f.model.notesReply = { oneNote }
        f.busy.value = true; runCurrent(); f.busy.value = false; runCurrent()
        assertEquals("停着的时候不发", 1, notesCalls())
        wait(LearnTuning.failureHoldMs(1))
        f.busy.value = true; runCurrent(); f.busy.value = false; runCurrent()
        assertEquals(2, notesCalls())
        assertEquals(listOf("买的东西发货了"), f.digestStore.texts)
    }

    // 锁屏:正在发的分段归纳Cancel,那一批留着,解锁后Resend
    @Test fun lockCancelsTheNotesRequestAndKeepsTheBatch() = runTest {
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.a", count = 19)
        e.model.gate = CompletableDeferred()
        e.model.notesReply = { oneNote }
        e.post(pkg = "com.a")
        assertTrue(e.runner.requestActive)
        e.locked.value = true; runCurrent()
        assertFalse(e.runner.requestActive)
        assertTrue(e.digestStore.data.notes.isEmpty())
        e.model.gate = null
        e.locked.value = false; runCurrent()
        assertEquals(listOf("买的东西发货了"), e.digestStore.texts)
    }

    // Clear的几条路都带走攒Down的句子;关开关Don’t send走(只删Notifications原文);请求在途时Clear的,结果回来不能把清掉的带回来
    @Test fun notesFollowEveryPurgePath() = runTest {
        fun seeded(): Env = Env(this).also { e ->
            e.digest = true
            e.model.notesReply = { oneNote }
            e.post(pkg = "com.a", count = 20)
            e.post(pkg = "com.b", count = 20)
            assertEquals(listOf("com.a", "com.b"), e.digestStore.data.notes.map { it.packageName })
        }
        fun apps(e: Env) = e.digestStore.data.notes.map { it.packageName }
        seeded().let { e -> e.optOut += "com.a"; e.runner.forgetApps(setOf("com.a")); assertEquals(listOf("com.b"), apps(e)); assertEquals(1, e.runner.digestNotes.value.size) }
        seeded().let { e -> e.runner.clearApp("com.a"); assertEquals(listOf("com.b"), apps(e)) }
        seeded().let { e -> e.runner.clearAll(); assertEquals(emptyList<String>(), apps(e)); assertTrue(e.runner.digestNotes.value.isEmpty()) }
        // 关掉「当日Messages归纳」", "关掉总开关:Notifications原文删掉,已经写Down的句子留着(页面Up还看得到", "删得掉)
        seeded().let { e ->
            e.digest = false; e.runner.poke()
            assertEquals(listOf("com.a", "com.b"), apps(e)); assertEquals(0, e.digestStore.wipes); assertEquals(null, e.journal.data)
            assertEquals(2, e.runner.digestNotes.value.size)
        }
        seeded().let { e ->
            e.on = false; e.runner.clear()
            assertEquals(listOf("com.a", "com.b"), apps(e)); assertEquals(0, e.digestStore.wipes); assertEquals(null, e.journal.data)
        }
        seeded().let { e ->
            val id = e.digestStore.data.notes.first().id
            e.runner.deleteNote(id)
            assertEquals(listOf("com.b"), apps(e))
        }
        // 在途时Clear
        val e = Env(this)
        e.digest = true
        e.post(pkg = "com.a", count = 19)
        e.model.gate = CompletableDeferred()
        e.model.notesReply = { oneNote }
        e.post(pkg = "com.a")
        assertTrue(e.runner.requestActive)
        e.runner.clearAll()
        assertFalse(e.runner.requestActive)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(e.digestStore.data.notes.isEmpty())
        assertEquals(null, e.journal.data)
    }

    // 页面Up点开一句分段归纳:给出它那段Time", "那个 App 还存着的Notifications;过了两天的None了;关掉「当日Messages归纳」之后Speak的是「关着」
    @Test fun aNotesRawNotificationsCanBeLookedUpWhileTheyLast() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        e.post(pkg = "com.shop", count = 20)
        val note = e.digestStore.data.notes.single()
        val found = e.runner.rawFor(note) as RawNotices.Found
        assertTrue(found.entries.isNotEmpty())
        assertTrue(found.entries.all { it.packageName == "com.shop" && it.atMs in note.fromMs..note.toMs })
        wait(NoticeJournal.KEEP_MS + 1)
        assertEquals(RawNotices.Found(emptyList()), e.runner.rawFor(note))
        e.digest = false
        assertEquals(RawNotices.Off, e.runner.rawFor(note))
        e.digest = true
        e.on = false
        assertEquals(RawNotices.Off, e.runner.rawFor(note))
    }

    // ---- 当日Messages归纳的第 2 级:当日归纳 ----

    private val oneLine = " ""{"lines":[{"ids":["s1"],"text":"买的东西发货了,Today到"}]}" ""
    private fun TestScope.nudge(e: Env) { e.busy.value = true; runCurrent(); e.busy.value = false; runCurrent() }

    /** Today有一句分段归纳的环境。 */
    private fun TestScope.withANote(): Env = Env(this).also { e ->
        e.digest = true
        e.model.notesReply = { oneNote }
        e.model.dayReply = { oneLine }
        e.post(pkg = "com.shop", count = 20)
        assertEquals(listOf("learn", "notes"), e.model.kinds)
    }

    // 一天过完之后(有事发生时才看)把那一天的句子合成一份;放进请求的只有句子和 App 的Name;做过了不重做
    @Test fun dayDigestIsMadeOnceTheDayIsOver() = runTest {
        val e = withANote()
        nudge(e)
        assertFalse("当天不Automatic做", "day" in e.model.kinds)
        wait(LearnTuning.DAY_MS)
        assertFalse("NoneScheduled器", "day" in e.model.kinds)
        nudge(e)
        assertEquals("day", e.model.kinds.last())
        val input = e.model.input(e.model.calls.lastIndex)
        assertTrue(input, "[s1] app: App shop" in input && "买的东西发货了" in input)
        assertFalse("NoneNotifications原文", "text 1" in input || "title 1" in input)
        assertTrue(e.model.tools.last().isEmpty())
        val d = e.digestStore.data.days.single()
        assertEquals(20_000L, d.day)
        assertFalse(d.partial)
        assertEquals(listOf("买的东西发货了,Today到"), d.lines.map { it.text })
        assertEquals(listOf("com.shop"), d.lines.single().apps)
        assertEquals(listOf(20_000L), e.runner.digestDays.value.map { it.day })
        val calls = e.model.calls.size
        nudge(e)
        assertEquals(calls, e.model.calls.size)
    }

    // Model和句子一起给的一句概述存Down来给页面用;任务拿不到它(Read notifications的Tools", "带进任务的那一段都只从句子里取)
    @Test fun theBriefIsStoredForThePageAndNeverGivenToTasks() = runTest {
        val e = withANote()
        e.model.dayReply = { " ""{"lines":[{"ids":["s1"],"text":"买的东西发货了"}],"brief":"概述只给页面看"}" "" }
        e.runner.digestToday()
        runCurrent()
        assertEquals("概述只给页面看", e.digestStore.data.days.single().brief)
        assertEquals("概述只给页面看", e.runner.digestDays.value.single().brief)
        val given = e.runner.digests(DigestLevel.Day)!!
        assertEquals(listOf("买的东西发货了"), given.digests.single().lines.map { it.text })
        // 重做时Model没给:不留着Up一份的
        e.model.dayReply = { " ""{"lines":[{"ids":["s1"],"text":"买的东西发货了"}]}" "" }
        e.runner.digestToday()
        runCurrent()
        assertEquals(" ", e.digestStore.data.days.single().brief)
    }

    private val fiveNotes = " ""{"notes":[" "" + (1..5).joinToString(",") { " ""{"ids":["e$it"],"text":"第 $it 件事"}" "" } + "]}"

    // Today的句子攒够了,NoneUser去点:有事发生时Automatic做一份「到Now为止」的;NoneNew句子", "离Up一份不够久都不再做;过完这一天重做完整的
    @Test fun todaysDigestIsMadeWithoutBeingAskedOnceEnoughNotesHaveGathered() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { fiveNotes }
        e.model.dayReply = { oneLine }
        e.post(pkg = "com.shop", count = 20)
        assertEquals("None人点过,自己做了", "day", e.model.kinds.last())
        val d = e.digestStore.data.days.single()
        assertTrue(d.partial)
        assertEquals(20_000L, d.day)
        // NoneNew句子:再有事也不重做(哪怕离Up一份已经够久)
        nudge(e)
        wait(LearnTuning.TODAY_AUTO_INTERVAL_MS)
        nudge(e)
        assertEquals(e.model.kinds.toString(), 1, e.model.kinds.count { it == "day" })
        // 过完这一天:重做完整的
        wait(LearnTuning.DAY_MS)
        nudge(e)
        assertEquals("day", e.model.kinds.last())
        assertFalse(e.digestStore.data.days.single { it.day == 20_000L }.partial)
    }

    // TodayAutomatic做的几次Reply都读不懂:不再Automatic试;但这不算在「这一天完整的那一份」头Up,过完这一天照样做
    @Test fun unreadableAutomaticDigestsDoNotUseUpTheFullDigestsTries() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { fiveNotes }
        e.model.dayReply = { "I cannot do that." }
        e.post(pkg = "com.shop", count = 20)
        repeat(8) {
            nudge(e)
            wait(LearnTuning.FAILURE_HOLD_MS.last())
        }
        assertEquals(LearnTuning.DAY_TRIES_MAX, e.model.kinds.count { it == "day" })
        assertTrue(e.digestStore.data.days.isEmpty())
        e.model.dayReply = { oneLine }
        wait(LearnTuning.DAY_MS)
        nudge(e)
        val d = e.digestStore.data.days.single()
        assertEquals(20_000L, d.day)
        assertFalse("完整的那一份照样做了", d.partial)
    }

    // User删掉了Today的那一份:不Automatic做回来(哪怕又来了New句子)
    @Test fun aDeletedTodayIsNotMadeAgainByItself() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { fiveNotes }
        e.model.dayReply = { oneLine }
        e.post(pkg = "com.shop", count = 20)
        assertTrue(e.digestStore.data.days.single().partial)
        e.runner.deleteDay(20_000L)
        runCurrent()
        val days = e.model.kinds.count { it == "day" }
        wait(LearnTuning.TODAY_AUTO_INTERVAL_MS)
        e.post(pkg = "com.shop", count = 20)
        nudge(e)
        assertEquals(days, e.model.kinds.count { it == "day" })
    }

    // 建Model时Speak清要发哪一种请求:Reply长的(分段", "当日", "周", "月归纳)不能和判定共用一个短Up限
    @Test fun everyRequestSaysWhichKindItIsWhenTheModelIsBuilt() = runTest {
        val e = withANote()
        assertEquals(listOf(ProactiveCall.Learn, ProactiveCall.Notes), e.asked)
        e.model.weekReply = { weekLine }
        e.model.monthReply = { monthLine }
        e.runner.digestMonth()
        runCurrent()
        assertEquals(listOf("day", "week", "month"), e.model.kinds.takeLast(3))
        assertEquals(listOf(ProactiveCall.Day, ProactiveCall.Span, ProactiveCall.Span), e.asked.takeLast(3))
    }

    // User点「归纳Today到Now的」:马Up做一份标着「到Now为止」的;这一天过完后重做完整的
    @Test fun todayOnDemandIsPartialAndIsRedoneAfterTheDay() = runTest {
        val e = withANote()
        e.runner.digestToday()
        runCurrent()
        assertEquals("day", e.model.kinds.last())
        assertTrue(e.digestStore.data.days.single().partial)
        // 再点一次才再做;TodayNone句子时点了不发请求
        val calls = e.model.calls.size
        nudge(e)
        assertEquals(calls, e.model.calls.size)
        e.model.dayReply = { " ""{"lines":[{"ids":["s1"],"text":"完整的一份"}]}" "" }
        wait(LearnTuning.DAY_MS)
        nudge(e)
        val d = e.digestStore.data.days.single()
        assertFalse(d.partial)
        assertEquals(listOf("完整的一份"), d.lines.map { it.text })
        val empty = Env(this)
        empty.digest = true
        empty.runner.digestToday()
        runCurrent()
        assertTrue(empty.model.calls.isEmpty())
    }

    // 那一天还有没做过分段归纳的Notifications:先做分段归纳,再做当日归纳
    @Test fun dayDigestWaitsForTheDaysNotes() = runTest {
        val e = withANote()
        e.post(pkg = "com.mail", count = 3)
        wait(LearnTuning.DAY_MS)
        nudge(e)
        val after = e.model.kinds.drop(2)
        assertEquals("day", after.last())
        assertTrue(after.toString(), after.indexOf("notes") in 0 until after.lastIndex)
        assertTrue("[s2]" in e.model.input(e.model.calls.lastIndex))
    }

    // Reply总读不懂:同一天在一个进程里最多试 3 次;没连UpModel的不算次数
    @Test fun unreadableDayDigestIsTriedAFewTimesOnly() = runTest {
        val e = withANote()
        e.model.dayReply = { "I cannot do that." }
        wait(LearnTuning.DAY_MS)
        repeat(8) {
            nudge(e)
            wait(LearnTuning.FAILURE_HOLD_MS.last())
        }
        assertEquals(LearnTuning.DAY_TRIES_MAX, e.model.kinds.count { it == "day" })
        assertTrue(e.digestStore.data.days.isEmpty())
    }

    // Clear路径:清掉这个 App 的", "Clear all都带走当日归纳;关掉「当日Messages归纳」Don’t send走;请求在途时Clear的不会写回来;可以单删一天
    @Test fun dayDigestFollowsThePurgePaths() = runTest {
        fun TestScope.made(): Env = withANote().also { e ->
            wait(LearnTuning.DAY_MS)
            nudge(e)
            assertEquals(1, e.digestStore.data.days.single().lines.size)
        }
        made().let { e -> e.runner.clearApp("com.shop"); assertTrue(e.digestStore.data.days.single().lines.isEmpty()) }
        made().let { e -> e.digest = false; e.runner.poke(); assertEquals(1, e.digestStore.data.days.single().lines.size); assertEquals(1, e.runner.digestDays.value.size) }
        made().let { e -> e.runner.clearAll(); assertTrue(e.digestStore.data.days.isEmpty()) }
        // (同一个Test里几个环境共用一个虚拟时钟,这一份的那一天不是第一天)
        made().let { e ->
            e.runner.deleteDay(e.digestStore.data.days.single().day)
            // 留Down的只是「删掉了」的记号:None句子,读的人看不到
            assertTrue(e.runner.digestDays.value.isEmpty())
            assertTrue(e.digestStore.data.days.single().let { it.removed && it.lines.isEmpty() })
        }
        val e = withANote()
        e.model.gate = CompletableDeferred()
        e.runner.digestToday()
        runCurrent()
        assertTrue(e.runner.requestActive)
        e.runner.clearAll()
        assertFalse(e.runner.requestActive)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(e.digestStore.data.days.isEmpty() && e.digestStore.data.notes.isEmpty())
    }

    // Yesterday的归纳已经做了,昨晚的Notifications之后才补收进来:写成句子之后,Yesterday重做一份,只重做一次
    @Test fun aDayIsRedoneOnceWhenLateNotesArrive() = runTest {
        val e = withANote()
        wait(LearnTuning.DAY_MS)
        nudge(e)
        assertEquals(1, e.model.kinds.count { it == "day" })
        e.model.dayReply = { " ""{"lines":[{"ids":["s1","s2"],"text":"连同后来补收到的"}]}" "" }
        // 过了一会儿才补收进来:SendTime是Yesterday
        wait(60_000)
        repeat(20) { i -> e.runner.capture(NoticeRecord("late$i", "com.mail", e.now() - LearnTuning.DAY_MS + i, "title", "late $i")) }
        runCurrent()
        nudge(e)
        assertEquals(2, e.model.kinds.count { it == "day" })
        assertEquals(listOf("连同后来补收到的"), e.digestStore.data.days.single { it.day == 20_000L }.lines.map { it.text })
        val calls = e.model.calls.size
        nudge(e)
        assertEquals(calls, e.model.calls.size)
    }

    // 当日归纳在途时,其Medium一个 App 不再归纳:请求Cancel,那个 App 的句子不会出Now任何一句里;之后按剩Down的重做
    @Test fun purgingAnAppCancelsTheDayRequestInFlight() = runTest {
        val e = withANote()
        e.post(pkg = "com.mail", count = 20)
        assertEquals(listOf("com.shop", "com.mail"), e.digestStore.data.notes.map { it.packageName })
        e.model.dayReply = { " ""{"lines":[{"ids":["s1","s2"],"text":"两个 App 合在一起的一句"}]}" "" }
        e.model.gate = CompletableDeferred()
        e.runner.digestToday()
        runCurrent()
        assertTrue(e.runner.requestActive)
        e.optOut += "com.mail"
        e.runner.forgetApps(setOf("com.mail"))
        assertFalse(e.runner.requestActive)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(e.digestStore.data.days.isEmpty())
        // 再要一次:只剩一个 App 的句子,合并句里Quoted的第二句已经不存在,整句不要
        e.model.gate = null
        e.runner.digestToday()
        runCurrent()
        val last = e.model.input(e.model.calls.lastIndex)
        assertTrue("[s1]" in last && "[s2]" !in last)
        assertTrue(e.digestStore.data.days.single().lines.isEmpty())
    }

    // ---- 带进任务的那一段:选了的 App 的 ----

    private fun ObservedTopic.on(vararg apps: Pair<String, List<Long>>) = copy(evidence = apps.toMap())

    // 任务Read notifications:选了的 App 都给;「当日Messages归纳」关着时None
    @Test fun noticesForTasksGiveEverySelectedApp() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        e.post(pkg = "com.high", count = 20)
        e.post(pkg = "com.mid", count = 20)
        val from = start
        val to = start + LearnTuning.DAY_MS
        val aggressive = e.runner.notices(from, to)!!
        assertEquals(40, aggressive.entries.size)
        assertEquals(2, aggressive.notes.size)
        assertEquals(0, aggressive.withheldApps)
        assertFalse(aggressive.notesUnavailable)
        // Time范围之外的不给
        assertTrue(e.runner.notices(to, to + LearnTuning.DAY_MS)!!.entries.isEmpty())
        // 归纳那份这会儿读不出来(New code进程):原文照给,句子是空的,并且Speak得出「读不出来」
        e.digestStore.failLoad = true
        val unreadable = restarted(e).notices(from, to)!!
        assertEquals(40, unreadable.entries.size)
        assertTrue(unreadable.notes.isEmpty())
        assertTrue(unreadable.notesUnavailable)
        e.digestStore.failLoad = false
        e.digest = false
        assertEquals(null, e.runner.notices(from, to))
    }

    // ---- 当日Messages归纳的第 3 级(周)", "第 4 级(月) ----
    // Test的第一天(纪元日 20000)是 2024-10-04 周五:这一周从 9-30(19996)到 10-06,算十月的;Down周一是 20003;11-01 是 20028

    private val weekLine = " ""{"lines":[{"ids":["d1"],"text":"10 月 4 日买的东西发货了"}],"brief":"这一周:买的东西发货"}" ""
    private val monthLine = " ""{"lines":[{"ids":["d1"],"text":"十月初买的东西到了"}],"brief":"这个月:东西到了"}" ""

    /** 周五有一句分段归纳", "周六做了周五的当日归纳的环境。 */
    private fun TestScope.withADay(): Env = withANote().also { e ->
        e.model.weekReply = { weekLine }
        e.model.monthReply = { monthLine }
        wait(LearnTuning.DAY_MS)
        nudge(e)
        assertEquals("day", e.model.kinds.last())
    }

    // 一周过完之后(有事发生时才看)把这一周各天的当日归纳合成一份:放进请求的只有当日归纳的句子,每句写着是哪一天的;做过了不重做
    @Test fun weekDigestIsMadeOnceTheWeekIsOver() = runTest {
        val e = withADay()
        wait(LearnTuning.DAY_MS)
        nudge(e)
        assertFalse("周日:这一周还没过完", "week" in e.model.kinds)
        wait(LearnTuning.DAY_MS)
        assertFalse("NoneScheduled器", "week" in e.model.kinds)
        nudge(e)
        assertEquals("week", e.model.kinds.last())
        val input = e.model.input(e.model.calls.lastIndex)
        assertTrue(input, "Week: 2024-09-30 (Mon) to 2024-10-06 (Sun)" in input)
        assertTrue(input, "[d1] date: 2024-10-04 (Fri), apps: App shop" in input && "买的东西发货了,Today到" in input)
        assertFalse("NoneNotifications原文", "text 1" in input || "title 1" in input)
        assertTrue(e.model.tools.last().isEmpty())
        val w = e.digestStore.data.weeks.single()
        assertEquals(19_996L, w.start)
        assertFalse(w.partial)
        // Model一起给的一句概述也存Down了
        assertEquals("这一周:买的东西发货", w.brief)
        val line = w.lines.single()
        assertEquals("10 月 4 日买的东西发货了", line.text)
        assertEquals(listOf(20_000L), line.days)
        assertEquals(listOf("com.shop"), line.apps)
        assertEquals(e.digestStore.data.notes.map { it.id }, line.notes)
        assertEquals(listOf(19_996L), e.runner.digestWeeks.value.map { it.start })
        val calls = e.model.calls.size
        nudge(e)
        assertEquals(calls, e.model.calls.size)
        assertTrue(e.digestStore.data.months.isEmpty())
    }

    // 一个月过完之后把Until在这个月的各周的周归纳合成一份;Input只有周归纳的句子
    @Test fun monthDigestIsMadeOnceTheMonthIsOver() = runTest {
        val e = withADay()
        wait(2 * LearnTuning.DAY_MS)
        nudge(e)
        assertEquals("week", e.model.kinds.last())
        wait(20 * LearnTuning.DAY_MS)
        nudge(e)
        assertFalse("十月还没过完", "month" in e.model.kinds)
        wait(5 * LearnTuning.DAY_MS)
        nudge(e)
        assertEquals("month", e.model.kinds.last())
        val input = e.model.input(e.model.calls.lastIndex)
        assertTrue(input, "Month: 2024-10" in input)
        assertTrue(input, "[d1] week: 2024-09-30 (Mon) to 2024-10-06 (Sun), apps: App shop" in input && "10 月 4 日买的东西发货了" in input)
        assertFalse("None当日归纳的句子", "Today到" in input)
        val m = e.digestStore.data.months.single()
        assertEquals("这个月:东西到了", m.brief)
        assertEquals(19_997L, m.start)
        assertFalse(m.partial)
        assertEquals(listOf(19_996L), m.lines.single().weeks)
        assertEquals(listOf(20_000L), m.lines.single().days)
        assertEquals(listOf(19_997L), e.runner.digestMonths.value.map { it.start })
        val calls = e.model.calls.size
        nudge(e)
        assertEquals(calls, e.model.calls.size)
    }

    // User点「归纳This week到Now的」:Today有New句子就先把Today到Now的做了,再做这一周的;两份都标着「到Now为止」,过完之后各自重做完整的
    @Test fun weekOnDemandDoesTodayFirstAndIsRedoneAfterTheWeek() = runTest {
        val e = withANote()
        e.model.weekReply = { weekLine }
        e.runner.digestWeek()
        runCurrent()
        assertEquals(listOf("day", "week"), e.model.kinds.takeLast(2))
        assertTrue(e.digestStore.data.days.single().partial)
        assertTrue(e.digestStore.data.weeks.single().partial)
        // 再点一次:TodayNoneNew句子,只重做这一周的
        e.runner.digestWeek()
        runCurrent()
        assertEquals(listOf("day", "week", "week"), e.model.kinds.takeLast(3))
        // 没点的时候不自己做
        val calls = e.model.calls.size
        nudge(e)
        assertEquals(calls, e.model.calls.size)
        wait(3 * LearnTuning.DAY_MS)
        nudge(e)
        assertEquals(listOf("day", "week"), e.model.kinds.takeLast(2))
        assertFalse(e.digestStore.data.days.single().partial)
        assertFalse(e.digestStore.data.weeks.single().partial)
        // 这一周什么都None时点了不发请求
        val empty = Env(this)
        empty.digest = true
        empty.runner.digestWeek()
        empty.runner.digestMonth()
        runCurrent()
        assertTrue(empty.model.calls.isEmpty())
    }

    // User点「归纳This month到Now的」:Today", "This week", "This month依次做,都标着「到Now为止」
    @Test fun monthOnDemandDoesTodayAndTheWeekFirst() = runTest {
        val e = withANote()
        e.model.weekReply = { weekLine }
        e.model.monthReply = { monthLine }
        e.runner.digestMonth()
        runCurrent()
        assertEquals(listOf("day", "week", "month"), e.model.kinds.takeLast(3))
        val m = e.digestStore.data.months.single()
        assertTrue(m.partial)
        assertEquals(19_997L, m.start)
        assertEquals("十月初买的东西到了", m.lines.single().text)
    }

    // 这一周的当日归纳都NoneValue得Speak的:不问Model,直接记成做过了(不然Up面一级一直等它);月也一样
    @Test fun aWeekWithNothingToMergeIsRecordedWithoutAModelCall() = runTest {
        val e = withANote()
        e.model.dayReply = { " ""{"lines":[]}" "" }
        wait(LearnTuning.DAY_MS)
        nudge(e)
        assertTrue(e.digestStore.data.days.single().lines.isEmpty())
        wait(2 * LearnTuning.DAY_MS)
        nudge(e)
        assertFalse("week" in e.model.kinds)
        val w = e.digestStore.data.weeks.single()
        assertTrue(w.lines.isEmpty() && !w.partial)
        wait(25 * LearnTuning.DAY_MS)
        nudge(e)
        assertFalse("month" in e.model.kinds)
        assertTrue(e.digestStore.data.months.single().lines.isEmpty())
    }

    // 这一周里还有Notifications没做过分段归纳:先做分段归纳", "再做那一天的当日归纳,Last才做这一周的
    @Test fun weekDigestWaitsForTheWeeksNotesAndDays() = runTest {
        val e = withADay()
        // 周六来了几条,还没攒够一批
        e.post(pkg = "com.mail", count = 3)
        e.model.dayReply = { " ""{"lines":[{"ids":["s1"],"text":"周六的邮件"}]}" "" }
        e.model.weekReply = { " ""{"lines":[{"ids":["d1","d2"],"text":"两天的事"}]}" "" }
        wait(2 * LearnTuning.DAY_MS)
        nudge(e)
        assertEquals(listOf("notes", "day", "week"), e.model.kinds.takeLast(3))
        val input = e.model.input(e.model.calls.lastIndex)
        assertTrue(input, "[d1] date: 2024-10-04 (Fri)" in input && "[d2] date: 2024-10-05 (Sat)" in input)
        assertEquals(listOf(20_000L, 20_001L), e.digestStore.data.weeks.single().lines.single().days)
    }

    // 周一一早先做了Up周的周归纳,周日夜里的Notifications之后才补收进来:周日的当日归纳做出来之后,Up周跟着重做一次
    @Test fun aWeekIsRedoneOnceWhenOneOfItsDaysIsDoneLater() = runTest {
        val e = withADay()
        wait(2 * LearnTuning.DAY_MS)
        nudge(e)
        assertEquals(1, e.model.kinds.count { it == "week" })
        e.model.dayReply = { " ""{"lines":[{"ids":["s1"],"text":"周日夜里补收到的"}]}" "" }
        e.model.weekReply = { " ""{"lines":[{"ids":["d1","d2"],"text":"重做的一周"}]}" "" }
        wait(60_000)
        // SendTime是周日
        repeat(20) { i -> e.runner.capture(NoticeRecord("late$i", "com.mail", e.now() - LearnTuning.DAY_MS + i, "title", "late $i")) }
        runCurrent()
        nudge(e)
        assertEquals(listOf("notes", "day", "week"), e.model.kinds.filter { it != "learn" }.takeLast(3))
        val w = e.digestStore.data.weeks.single()
        assertEquals(listOf("重做的一周"), w.lines.map { it.text })
        assertEquals(listOf(20_000L, 20_002L), w.lines.single().days)
        val calls = e.model.calls.size
        nudge(e)
        assertEquals(calls, e.model.calls.size)
    }

    // Reply总读不懂:同一周在一个进程里最多试 3 次,之后不再试
    @Test fun unreadableWeekDigestIsTriedAFewTimesOnly() = runTest {
        val e = withADay()
        e.model.weekReply = { "I cannot do that." }
        wait(2 * LearnTuning.DAY_MS)
        repeat(8) {
            nudge(e)
            wait(LearnTuning.FAILURE_HOLD_MS.last())
        }
        assertEquals(LearnTuning.SPAN_TRIES_MAX, e.model.kinds.count { it == "week" })
        assertTrue(e.digestStore.data.weeks.isEmpty())
    }

    // Clear路径:清掉这个 App 的", "关掉「当日Messages归纳」", "Clear all都带走周", "月归纳;可以单删一周", "一个月;删一句分段归纳,各级里依据它的句子都没了
    @Test fun spanDigestsFollowThePurgeAndDeletePaths() = runTest {
        fun TestScope.made(): Env = withANote().also { e ->
            e.model.weekReply = { weekLine }
            e.model.monthReply = { monthLine }
            e.runner.digestMonth()
            runCurrent()
            assertEquals(1, e.digestStore.data.weeks.single().lines.size)
            assertEquals(1, e.digestStore.data.months.single().lines.size)
        }
        made().let { e ->
            e.runner.clearApp("com.shop")
            assertTrue(e.digestStore.data.weeks.single().lines.isEmpty() && e.digestStore.data.months.single().lines.isEmpty())
        }
        // 关掉「当日Messages归纳」:周", "月归纳留着
        made().let { e ->
            e.digest = false
            e.runner.poke()
            assertEquals(1, e.digestStore.data.weeks.single().lines.size)
            assertEquals(1, e.digestStore.data.months.single().lines.size)
            assertEquals(1, e.runner.digestWeeks.value.size)
        }
        made().let { e -> e.runner.clearAll(); assertTrue(e.digestStore.data.weeks.isEmpty() && e.digestStore.data.months.isEmpty()) }
        made().let { e ->
            e.runner.deleteNote(e.digestStore.data.notes.single().id)
            assertTrue(e.digestStore.data.days.single().lines.isEmpty())
            assertTrue(e.digestStore.data.weeks.single().lines.isEmpty() && e.digestStore.data.months.single().lines.isEmpty())
        }
        made().let { e ->
            val week = e.digestStore.data.weeks.single().start
            e.runner.deleteSpan(SpanKind.Week, week)
            assertTrue(e.runner.digestWeeks.value.isEmpty())
            assertTrue(e.digestStore.data.weeks.single().let { it.removed && it.lines.isEmpty() })
            assertTrue("月归纳里依据这一周的句子也去掉", e.digestStore.data.months.single().lines.isEmpty())
            val month = e.digestStore.data.months.single().start
            e.runner.deleteSpan(SpanKind.Month, month)
            assertTrue(e.runner.digestMonths.value.isEmpty())
            assertEquals(setOf(SpanKind.Week to week, SpanKind.Month to month), e.runner.digestRemoved.value)
        }
    }

    // 周归纳在途时:Clear all,结果不写回来;其Medium一个 App 不再归纳,请求Cancel
    @Test fun purgesCancelASpanRequestInFlight() = runTest {
        val e = withANote()
        e.model.weekReply = { weekLine }
        e.runner.digestToday()
        runCurrent()
        e.model.gate = CompletableDeferred()
        e.runner.digestWeek()
        runCurrent()
        assertEquals("week", e.model.kinds.last())
        assertTrue(e.runner.requestActive)
        e.optOut += "com.shop"
        e.runner.forgetApps(setOf("com.shop"))
        assertFalse(e.runner.requestActive)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(e.digestStore.data.weeks.isEmpty())
        val f = withANote()
        f.model.weekReply = { weekLine }
        f.runner.digestToday()
        runCurrent()
        f.model.gate = CompletableDeferred()
        f.runner.digestWeek()
        runCurrent()
        assertTrue(f.runner.requestActive)
        f.runner.clearAll()
        assertFalse(f.runner.requestActive)
        f.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(f.digestStore.data.weeks.isEmpty() && f.digestStore.data.days.isEmpty())
    }

    // 「This month到Now的」:Today所在的这一周要到Next month才Until时,这一周算Next month的,不放进这个月——只把Today到Now的做了,不做周", "月
    @Test fun monthOnDemandLeavesOutAWeekThatEndsNextMonth() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        e.model.dayReply = { oneLine }
        e.model.weekReply = { weekLine }
        e.model.monthReply = { monthLine }
        // 10-30 周三:这一周在 11-03 Until
        wait(26 * LearnTuning.DAY_MS)
        e.post(pkg = "com.shop", count = 20)
        e.runner.digestMonth()
        runCurrent()
        assertEquals("day", e.model.kinds.last())
        assertFalse("week" in e.model.kinds || "month" in e.model.kinds)
        assertTrue(e.digestStore.data.days.single().partial)
        assertTrue(e.digestStore.data.weeks.isEmpty() && e.digestStore.data.months.isEmpty())
        // None东西可做的那次点按不留着:之后也不会自己冒出一份This month的
        nudge(e)
        assertFalse("week" in e.model.kinds || "month" in e.model.kinds)
    }

    // 任务读存着的归纳:各级New的在前,选了的 App 的句子都给;条件和Read notifications原文一样
    @Test fun digestsForTasksGiveEverySelectedApp() = runTest {
        val e = Env(this)
        e.digest = true
        val oct = java.time.LocalDate.of(2024, 10, 1).toEpochDay()
        e.digestStore.data = DigestData(
            days = listOf(
                DayDigest(19_999, start, listOf(DigestLine("YesterdayHigh档的", apps = listOf("com.high")), DigestLine("Yesterday两档合的", apps = listOf("com.high", "com.mid"))), leftOut = 4),
                DayDigest(20_000, start, listOf(DigestLine("TodayMedium档的", apps = listOf("com.mid"))), partial = true),
            ),
            weeks = listOf(SpanDigest(19_989, start, listOf(DigestLine("Up周High档的", apps = listOf("com.high"))))),
            months = listOf(SpanDigest(oct, start, listOf(DigestLine("十月High档的", apps = listOf("com.high"))), partial = true)),
        )
        val all = e.runner.digests(DigestLevel.Day)!!
        // 做的时候漏了几句也带给读的人
        assertEquals(4, all.digests.single { it.start == 19_999L }.leftOut)
        assertEquals(listOf(20_000L, 19_999L), all.digests.map { it.start })
        assertEquals(listOf(true, false), all.digests.map { it.partial })
        assertEquals(0, all.withheldLines)
        val week = e.runner.digests(DigestLevel.Week)!!.digests.single()
        assertEquals(19_989L to 19_995L, week.start to week.end)
        // 月归纳:给的是它实际管到的日子(2024 年 10 月管 9-30 到 10-27)
        val month = e.runner.digests(DigestLevel.Month)!!.digests.single()
        assertEquals(java.time.LocalDate.of(2024, 9, 30).toEpochDay() to java.time.LocalDate.of(2024, 10, 27).toEpochDay(), month.start to month.end)
        assertTrue(month.partial)
        e.digest = false
        assertEquals(null, e.runner.digests(DigestLevel.Week))
    }

    // ---- 删了就不再Automatic做 ----

    // 删掉Yesterday的当日归纳:不再做回来——那天还有句子", "之后又补收到那天的Notifications也一样;周一也不会拿它去做周归纳
    @Test fun aDeletedDayDigestIsNotMadeAgain() = runTest {
        val e = withADay()
        e.runner.deleteDay(20_000)
        assertTrue(e.runner.digestDays.value.isEmpty())
        val days = e.model.kinds.count { it == "day" }
        nudge(e)
        assertEquals(days, e.model.kinds.count { it == "day" })
        // 又补收到周五的Notifications(SendTime是周五),写成了句子:周五的当日归纳仍然不做
        repeat(20) { i -> e.runner.capture(NoticeRecord("late$i", "com.mail", start + 20 * 3_600_000L + i, "title", "late $i")) }
        runCurrent()
        nudge(e)
        assertEquals("notes", e.model.kinds.filter { it != "learn" }.last())
        assertEquals(days, e.model.kinds.count { it == "day" })
        wait(2 * LearnTuning.DAY_MS)
        nudge(e)
        assertFalse("week" in e.model.kinds)
        assertTrue(e.runner.digestWeeks.value.isEmpty())
    }

    // 删掉Up周的周归纳:不再做回来——之后周日夜里的Notifications补收进来", "周日的当日归纳做了出来,也Don’t send着它重做;月归纳也不会拿它当Input
    @Test fun aDeletedWeekDigestIsNotMadeAgain() = runTest {
        val e = withADay()
        wait(2 * LearnTuning.DAY_MS)
        nudge(e)
        assertEquals(1, e.model.kinds.count { it == "week" })
        e.runner.deleteSpan(SpanKind.Week, 19_996)
        assertTrue(e.runner.digestWeeks.value.isEmpty())
        assertEquals(setOf(SpanKind.Week to 19_996L), e.runner.digestRemoved.value)
        nudge(e)
        e.model.dayReply = { " ""{"lines":[{"ids":["s1"],"text":"周日夜里补收到的"}]}" "" }
        wait(60_000)
        repeat(20) { i -> e.runner.capture(NoticeRecord("late$i", "com.mail", e.now() - LearnTuning.DAY_MS + i, "title", "late $i")) }
        runCurrent()
        nudge(e)
        assertEquals("day", e.model.kinds.filter { it != "learn" }.last())
        assertEquals(1, e.model.kinds.count { it == "week" })
        wait(26 * LearnTuning.DAY_MS)
        nudge(e)
        assertFalse("month" in e.model.kinds)
        assertTrue(e.digestStore.data.months.isEmpty())
    }

    // 删掉This week「到Now为止」的那份:不会自己再出现,这一周过完也不Automatic做;再点一次才重New做,之后照常在Weekends补成完整的
    @Test fun aDeletedCurrentWeekComesBackOnlyWhenAskedAgain() = runTest {
        val e = withANote()
        e.model.weekReply = { weekLine }
        e.runner.digestWeek()
        runCurrent()
        assertEquals(1, e.model.kinds.count { it == "week" })
        e.runner.deleteSpan(SpanKind.Week, 19_996)
        nudge(e)
        wait(3 * LearnTuning.DAY_MS)
        nudge(e)
        assertEquals(1, e.model.kinds.count { it == "week" })
        assertTrue(e.runner.digestWeeks.value.isEmpty())
        // 这时已经是Down一周:删掉的那一周None按钮可点了。另起一个环境看「再点一次」
        val f = withANote()
        f.model.weekReply = { weekLine }
        val thisWeek = DigestPool.weekOf(f.now() / LearnTuning.DAY_MS)
        f.runner.digestWeek()
        runCurrent()
        f.runner.deleteSpan(SpanKind.Week, thisWeek)
        assertEquals(setOf(SpanKind.Week to thisWeek), f.runner.digestRemoved.value)
        f.runner.digestWeek()
        runCurrent()
        assertEquals(2, f.model.kinds.count { it == "week" })
        assertTrue(f.runner.digestRemoved.value.isEmpty())
        assertTrue(f.runner.digestWeeks.value.single().partial)
    }

    // 刚点了「归纳This week到Now的」还没Send去就删:那一次点按作废,不会过后冒出来
    @Test fun deletingClearsAQueuedTap() = runTest {
        val e = withANote()
        e.model.weekReply = { weekLine }
        e.model.monthReply = { monthLine }
        e.runner.digestToday()
        runCurrent()
        e.busy.value = true
        runCurrent()
        e.runner.digestMonth()
        runCurrent()
        assertFalse("week" in e.model.kinds || "month" in e.model.kinds)
        e.runner.deleteSpan(SpanKind.Week, 19_996)
        e.runner.deleteSpan(SpanKind.Month, 19_997)
        e.busy.value = false
        runCurrent()
        assertFalse("week" in e.model.kinds || "month" in e.model.kinds)
    }

    // User单独删掉的话题:Model之后再New起同名的不收,页面Up有个数,丢弃原因里记着;重NewAllow之后可以再学。Clear all不算
    @Test fun aDeletedTopicIsNotLearnedAgain() = runTest {
        val e = Env(this)
        e.model.reply = { newTopic("n1", "n2") }
        e.post(count = LearnTuning.DUE_COUNT)
        e.runner.deleteTopic(e.store.data.topics.single().id)
        assertEquals(1, e.runner.topicsBlocked.value)
        assertEquals(1, e.store.data.blocked.size)
        e.post(count = LearnTuning.DUE_COUNT)
        assertEquals(2, e.model.calls.size)
        assertTrue(e.store.data.topics.isEmpty())
        assertEquals(1, e.runner.state.value.feed.getValue("com.shop").dropped[LearnDrop.Blocked])
        e.runner.allowDeletedTopics()
        assertEquals(0, e.runner.topicsBlocked.value)
        assertTrue(e.store.data.blocked.isEmpty())
        e.post(count = LearnTuning.DUE_COUNT)
        assertEquals(listOf("Hiking"), e.store.data.topics.map { it.label })
        // Clear all是重来:不记
        e.runner.clearAll()
        assertEquals(0, e.runner.topicsBlocked.value)
        e.post(count = LearnTuning.DUE_COUNT)
        assertEquals(listOf("Hiking"), e.store.data.topics.map { it.label })
    }

    // This week的归纳被删掉之后点「归纳This month到Now的」:不顺带把This week的做回来;这个月None别的周Ready,也就不做
    @Test fun monthOnDemandDoesNotBringBackADeletedWeek() = runTest {
        val e = withANote()
        e.model.weekReply = { weekLine }
        e.model.monthReply = { monthLine }
        e.runner.digestWeek()
        runCurrent()
        assertEquals(1, e.model.kinds.count { it == "week" })
        e.runner.deleteSpan(SpanKind.Week, 19_996)
        e.runner.digestMonth()
        runCurrent()
        assertEquals(1, e.model.kinds.count { it == "week" })
        assertFalse("month" in e.model.kinds)
        assertEquals(setOf(SpanKind.Week to 19_996L), e.runner.digestRemoved.value)
        assertTrue(e.runner.digestWeeks.value.isEmpty() && e.runner.digestMonths.value.isEmpty())
        // Today的当日归纳被删掉之后点「归纳This week到Now的」:同样不把Today的做回来
        val f = withANote()
        f.model.weekReply = { weekLine }
        f.runner.digestToday()
        runCurrent()
        val today = f.now() / LearnTuning.DAY_MS
        f.runner.deleteDay(today)
        val days = f.model.kinds.count { it == "day" }
        f.runner.digestWeek()
        runCurrent()
        assertEquals(days, f.model.kinds.count { it == "day" })
        assertFalse("week" in f.model.kinds)
        assertTrue(f.runner.digestDays.value.isEmpty())
    }

    // ---- 开关关着时:已经归纳出的东西还留着,Clear", "Delete", "到期照样做 ----

    /** 有句子", "当日", "周", "月归纳各一份的环境。 */
    private fun TestScope.withEveryLevel(): Env = withANote().also { e ->
        e.model.weekReply = { weekLine }
        e.model.monthReply = { monthLine }
        e.runner.digestMonth()
        runCurrent()
        assertEquals(1, e.digestStore.data.months.single().lines.size)
    }

    // 关掉总开关(Approve随之没了):请求Cancel,Notifications原文和没处理完的清掉;句子和各级归纳留着,也不再发任何请求
    @Test fun turningTheFeatureOffKeepsWhatWasDistilled() = runTest {
        val e = withEveryLevel()
        e.post(pkg = "com.shop", count = 3)
        assertTrue(e.journal.data!!.entries.isNotEmpty())
        e.on = false
        e.consent = null
        e.runner.clear()
        assertEquals(null, e.journal.data)
        assertEquals(1, e.digestStore.data.notes.size)
        assertEquals(1, e.digestStore.data.days.single().lines.size)
        assertEquals(1, e.digestStore.data.weeks.single().lines.size)
        assertEquals(1, e.digestStore.data.months.single().lines.size)
        assertEquals(0, e.digestStore.wipes)
        val calls = e.model.calls.size
        e.runner.digestToday(); e.runner.digestWeek(); e.runner.digestMonth()
        e.post(pkg = "com.shop", count = 20)
        nudge(e)
        assertEquals(calls, e.model.calls.size)
        // 关着的时候Tools也读不到
        assertEquals(null, e.runner.digests(DigestLevel.Day))
    }

    // 关着的时候(总开关关着,or「当日Messages归纳」关着):清掉某个 App", "把它调成不再归纳", "单删", "Clear all,都照样去掉各级里的句子
    @Test fun purgesAndDeletesWorkWhileSwitchedOff() = runTest {
        for (off in listOf<(Env) -> Unit>({ it.on = false; it.consent = null; it.runner.clear() }, { it.digest = false; it.runner.poke() })) {
            withEveryLevel().let { e ->
                off(e)
                e.runner.clearApp("com.shop")
                assertTrue(e.digestStore.data.notes.isEmpty())
                assertTrue(e.digestStore.data.days.single().lines.isEmpty())
                assertTrue(e.digestStore.data.weeks.single().lines.isEmpty() && e.digestStore.data.months.single().lines.isEmpty())
            }
            withEveryLevel().let { e ->
                off(e)
                e.optOut += "com.shop"
                e.runner.forgetApps(setOf("com.shop"))
                assertTrue(e.digestStore.data.notes.isEmpty())
                assertTrue(e.digestStore.data.weeks.single().lines.isEmpty() && e.digestStore.data.months.single().lines.isEmpty())
            }
            withEveryLevel().let { e ->
                off(e)
                e.runner.deleteNote(e.digestStore.data.notes.single().id)
                assertTrue(e.digestStore.data.days.single().lines.isEmpty())
                assertTrue(e.digestStore.data.weeks.single().lines.isEmpty() && e.digestStore.data.months.single().lines.isEmpty())
            }
            withEveryLevel().let { e ->
                off(e)
                e.runner.deleteSpan(SpanKind.Week, e.digestStore.data.weeks.single().start)
                assertTrue(e.runner.digestWeeks.value.isEmpty())
                assertTrue(e.digestStore.data.months.single().lines.isEmpty())
            }
            withEveryLevel().let { e ->
                off(e)
                e.runner.clearAll()
                assertTrue(e.digestStore.data.notes.isEmpty() && e.digestStore.data.days.isEmpty() && e.digestStore.data.weeks.isEmpty() && e.digestStore.data.months.isEmpty())
            }
        }
    }

    // 关着的时候期限照算:Open页面时,过了期的句子和归纳照样删
    @Test fun expiryStillRunsWhileSwitchedOff() = runTest {
        val e = withEveryLevel()
        e.digest = false
        e.runner.poke()
        wait((LearnTuning.NOTES_KEEP_DAYS + 2) * LearnTuning.DAY_MS)
        e.runner.open()
        assertTrue(e.digestStore.data.notes.isEmpty())
        assertEquals(1, e.digestStore.data.days.size)
        wait(LearnTuning.DAYS_KEEP * LearnTuning.DAY_MS)
        e.runner.open()
        assertTrue(e.digestStore.data.days.isEmpty())
        assertEquals(1, e.digestStore.data.weeks.size)
    }

    // 总开关开着", "但User还没Approve过把Notifications发给Model(没配Model时Open的):归纳这边什么都不攒,原文也不落盘;
    // Approve之后才From收
    @Test fun nothingIsGatheredForLearningBeforeConsent() = runTest {
        val e = Env(this)
        e.digest = true
        e.consent = null
        e.post(pkg = "com.shop", count = 20)
        assertEquals(0, e.runner.state.value.pending)
        assertEquals(null, e.journal.data)
        assertTrue(e.model.calls.isEmpty())
        e.consent = TriageConsent.of(target)
        e.runner.poke()
        e.model.notesReply = { oneNote }
        e.post(pkg = "com.shop", count = 20)
        assertEquals(listOf("learn", "notes"), e.model.kinds)
    }

    // ---- Clear要彻底,读不出来的时候不能误删 ----

    // Which apps to read 的名单读不出来时,每个 App 都「不够格」:不再收", "不再发,但存着的原文和各级归纳一条不删。
    // User随后只把一个 App 勾回来,别的 App 攒Down的照样留着——只有点了名的(Cancel勾选", "调成Low", "被禁用)才删
    @Test fun onlyNamedAppsAreForgotten() = runTest {
        val e = withEveryLevel()
        e.post(pkg = "com.shop", count = 3)
        lockAndUnlock(e)
        val journal = e.journal.data!!.entries.size
        // 名单读不出来:com.shop 一Down子「不够格」了
        e.optOut += "com.shop"
        e.runner.poke()
        assertEquals(1, e.digestStore.data.notes.size)
        assertEquals(1, e.digestStore.data.days.single().lines.size)
        assertEquals(1, e.digestStore.data.weeks.single().lines.size)
        assertEquals(1, e.digestStore.data.months.single().lines.size)
        assertEquals(journal, e.journal.data!!.entries.size)
        val calls = e.model.calls.size
        e.post(pkg = "com.shop", count = 20)
        assertEquals(calls, e.model.calls.size)
        // User把另一个 App 勾了回来(名单从此读得出来,里面None com.shop):com.shop 的归纳还在
        e.runner.forgetApps(emptySet())
        e.runner.poke()
        assertEquals(1, e.digestStore.data.months.single().lines.size)
        // 点了名的才删
        e.runner.forgetApps(setOf("com.shop"))
        assertTrue(e.digestStore.data.notes.isEmpty())
        assertTrue(e.digestStore.data.days.single().lines.isEmpty())
        assertTrue(e.digestStore.data.weeks.single().lines.isEmpty() && e.digestStore.data.months.single().lines.isEmpty())
        assertTrue(e.journal.data!!.entries.isEmpty())
        // 归纳那份读不出来时点名:Remember来,读得出来时补做
        val f = Env(this)
        f.digestStore.data = DigestData(days = listOf(DayDigest(19_990, start, listOf(DigestLine("购物的一句", apps = listOf("com.shop"))))))
        f.digestStore.failLoad = true
        f.runner.forgetApps(setOf("com.shop"))
        assertEquals(setOf("com.shop"), f.purges.digestPurges)
        f.digestStore.failLoad = false
        f.runner.open()
        assertTrue(f.digestStore.data.days.single().lines.isEmpty())
        assertTrue(f.purges.digestPurges.isEmpty())
    }

    // 「ClearFrom某 App 的」:它正在发的那一批Cancel,Reply回来不把话题加回去;缓冲里它还没发的也去掉,过后不会再发给Model
    @Test fun clearingAnAppStopsItsBatchAndDropsItsPendingEvents() = runTest {
        val e = Env(this)
        e.model.reply = { newTopic("n1", "n2") }
        e.model.gate = CompletableDeferred()
        e.post(pkg = "com.shop", count = LearnTuning.DUE_COUNT + 5)
        e.post(pkg = "com.other", count = 2)
        assertTrue(e.runner.requestActive)
        assertEquals(listOf("com.shop"), e.model.packages())
        e.runner.clearApp("com.shop")
        assertFalse(e.runner.requestActive)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(e.store.data.topics.isEmpty())
        // 剩Down的只有另一个 App 的那两条
        assertEquals(2, e.runner.state.value.pending)
        e.model.gate = null
        wait(LearnTuning.DUE_AGE_MS + 1)
        e.post(pkg = "com.other")
        assertEquals(listOf("com.shop", "com.other"), e.model.packages())
        assertFalse(e.model.input(1).contains("com.shop"))
    }

    // 「Clear all」:正在发的那一批Cancel", "结果不写回,缓冲Clear
    @Test fun clearingEverythingStopsTheBatchAndEmptiesTheBuffer() = runTest {
        val e = Env(this)
        e.model.reply = { newTopic("n1", "n2") }
        e.model.gate = CompletableDeferred()
        e.post(pkg = "com.shop", count = LearnTuning.DUE_COUNT + 5)
        assertTrue(e.runner.requestActive)
        e.runner.clearAll()
        assertFalse(e.runner.requestActive)
        e.model.gate!!.complete(Unit)
        runCurrent()
        assertTrue(e.store.data.topics.isEmpty())
        assertEquals(0, e.runner.state.value.pending)
        e.model.gate = null
        wait(LearnTuning.DUE_AGE_MS + 1)
        nudge(e)
        assertEquals(1, e.model.calls.size)
    }

    // 「ClearFrom某 App 的」时归纳那份读不出来(密钥库一时Unavailable):不整份删(里面有留两年的月归纳),Remember来;
    // 读得出来时补做,做完", "存Up了就不再记着——之后New攒的不受影响
    @Test fun clearingAnAppWhileDigestsAreUnreadableIsDoneLaterNotByWipingEverything() = runTest {
        val e = Env(this)
        e.digest = true
        e.digestStore.data = DigestData(
            days = listOf(DayDigest(19_990, start, listOf(DigestLine("购物的一句", apps = listOf("com.shop")), DigestLine("Chat的一句", apps = listOf("com.chat"))))),
            months = listOf(SpanDigest(19_967, start, listOf(DigestLine("两个合起来的", apps = listOf("com.shop", "com.chat")), DigestLine("只有Chat的", apps = listOf("com.chat"))))),
        )
        e.digestStore.failLoad = true
        e.runner.clearApp("com.shop")
        assertEquals(0, e.digestStore.wipes)
        assertEquals(setOf("com.shop"), e.purges.digestPurges)
        assertEquals(2, e.digestStore.data.days.single().lines.size)
        e.digestStore.failLoad = false
        e.runner.open()
        assertEquals(listOf("Chat的一句"), e.digestStore.data.days.single().lines.map { it.text })
        assertEquals(listOf("只有Chat的"), e.digestStore.data.months.single().lines.map { it.text })
        assertTrue(e.purges.digestPurges.isEmpty())
        // Clear all时,记着的也一并清掉
        val f = Env(this)
        f.digestStore.failLoad = true
        f.runner.clearApp("com.shop")
        assertEquals(setOf("com.shop"), f.purges.digestPurges)
        f.runner.clearAll()
        assertTrue(f.purges.digestPurges.isEmpty())
    }

    // ---- 删了却没存Up:记着,Down次读出来时补做;存Up了才不再记 ----

    /** 同一份存盘", "同一份记着的Delete,New code进程。 */
    private fun restarted(e: Env) = LearnRunner(
        TriageHooks(target = { target }, model = { null }, tokensToday = { 0 }, callsToday = { 0 },
            usageVersion = { MutableStateFlow(0L) }, busy = e.busy),
        on = { true }, consent = { TriageConsent.of(target) }, budgetLimit = { ProactiveBudget.DEFAULT_DAILY_LIMIT },
        language = { "English" }, eligible = { true }, sensitive = { false }, store = e.store,
        contactStore = e.contacts, purges = e.purges, digest = { true }, journalStore = e.journal,
        digestStore = e.digestStore, clock = { e.now() }, zone = { ZoneOffset.UTC },
    )

    private fun seedDigests(e: Env) {
        val at = e.now()
        e.digestStore.data = DigestData(
            notes = listOf(
                DigestNote("d1", "com.shop", 20_000L, at, at, 1, text = "店里的一句", madeAtMs = at),
                DigestNote("d2", "com.mail", 20_000L, at, at, 1, text = "邮件的一句", madeAtMs = at),
            ),
            days = listOf(
                DayDigest(20_000, at, listOf(DigestLine("Today店里的", notes = listOf("d1"), apps = listOf("com.shop")), DigestLine("Today邮件的", notes = listOf("d2"), apps = listOf("com.mail")))),
                DayDigest(19_999, at, listOf(DigestLine("Yesterday邮件的", apps = listOf("com.mail")))),
            ),
            weeks = listOf(SpanDigest(19_992, at, listOf(DigestLine("Up周邮件的", apps = listOf("com.mail"))))),
            months = listOf(SpanDigest(19_967, at, listOf(DigestLine("Up月邮件的", apps = listOf("com.mail"))))),
        )
        e.runner.open()
    }

    // 清掉某个 App 的", "调成不读orLow:归纳读得出来", "删了却没存Up,也要记着(不是只在读不出来时才记)
    @Test fun purgingAnAppIsRememberedWhenTheDigestCannotBeSaved() = runTest {
        for (viaTier in listOf(false, true)) {
            val e = Env(this)
            seedDigests(e)
            e.digestStore.failSave = true
            if (viaTier) e.runner.forgetApps(setOf("com.shop")) else e.runner.clearApp("com.shop")
            assertTrue("$viaTier", "com.shop" in e.purges.digestPurges)
            // 这次运行里已经看不到了;Files里还是旧的
            assertEquals(listOf("邮件的一句"), e.runner.digestNotes.value.map { it.text })
            assertEquals(2, e.digestStore.data.notes.size)
            // New code进程:读出来时补做,存Up了就不再记
            e.digestStore.failSave = false
            val again = restarted(e)
            again.open()
            assertEquals(listOf("邮件的一句"), again.digestNotes.value.map { it.text })
            assertEquals(listOf("邮件的一句"), e.digestStore.data.notes.map { it.text })
            assertTrue(e.digestStore.data.days.none { d -> d.lines.any { "com.shop" in it.apps } })
            assertFalse("com.shop" in e.purges.digestPurges)
        }
    }

    // 单删一句", "某一天", "某一周", "某个月的归纳:没存Up", "进程又没了,Down次启动不能回来
    @Test fun singleDigestDeletesSurviveAFailedSaveAndARestart() = runTest {
        val e = Env(this)
        seedDigests(e)
        e.digestStore.failSave = true
        e.runner.deleteNote("d1")
        e.runner.deleteDay(19_999)
        e.runner.deleteSpan(SpanKind.Week, 19_992)
        e.runner.deleteSpan(SpanKind.Month, 19_967)
        assertEquals(setOf(":note:d1", ":day:19999", ":week:19992", ":month:19967"), e.purges.digestPurges)
        assertEquals(listOf("d2"), e.runner.digestNotes.value.map { it.id })
        // Files里一样都没少
        assertEquals(2, e.digestStore.data.notes.size)
        assertEquals(1, e.digestStore.data.weeks.single().lines.size)

        e.digestStore.failSave = false
        val again = restarted(e)
        again.open()
        assertEquals(listOf("d2"), again.digestNotes.value.map { it.id })
        assertEquals(listOf(20_000L), again.digestDays.value.map { it.day })
        // 依据过那一句的当日归纳的句子也跟着去掉了(和当场删一样)
        assertEquals(listOf("Today邮件的"), again.digestDays.value.single().lines.map { it.text })
        assertTrue(again.digestWeeks.value.isEmpty())
        assertTrue(again.digestMonths.value.isEmpty())
        // 删掉的那一天", "那一周", "那个月留着「删过」的记号:不会被Automatic做回来
        assertTrue(e.digestStore.data.days.single { it.day == 19_999L }.removed)
        assertTrue(e.digestStore.data.weeks.single().removed)
        assertTrue(e.digestStore.data.months.single().removed)
        assertEquals(emptySet<String>(), e.purges.digestPurges)
    }

    // 没存Up之后,这个进程里Down一次存Up了:不再记着——过后不会把这之后New攒的也删掉
    @Test fun aLaterSuccessfulSaveSettlesTheRememberedDeletes() = runTest {
        val e = Env(this)
        seedDigests(e)
        e.digestStore.failSave = true
        e.runner.clearApp("com.shop")
        e.runner.deleteNote("d2")
        assertEquals(setOf("com.shop", ":note:d2"), e.purges.digestPurges)
        // 再点一次同样的Delete(已经没东西可删):只是再存一次
        e.digestStore.failSave = false
        e.runner.deleteNote("d2")
        assertEquals(emptySet<String>(), e.purges.digestPurges)
        assertTrue(e.digestStore.data.notes.isEmpty())
        // 之后这个 App 又攒了New的:New code进程也不会被删
        e.digestStore.data = e.digestStore.data.copy(notes = listOf(DigestNote("d9", "com.shop", 20_000L, e.now(), e.now(), 1, text = "New的一句", madeAtMs = e.now())))
        val again = restarted(e)
        again.open()
        assertEquals(listOf("d9"), again.digestNotes.value.map { it.id })
    }

    // None可删的就不记", "不存:启动时把「App access」里禁用的 App 整份再清一遍,不该每次都写Preferences", "Write file
    @Test fun forgettingAppsWithNothingStoredWritesNothing() = runTest {
        val e = Env(this)
        seedDigests(e)
        val writes = e.purges.writes
        val attempts = e.digestStore.saveAttempts
        e.runner.forgetApps(setOf("com.blocked", "com.other"))
        assertEquals(writes, e.purges.writes)
        assertEquals(attempts, e.digestStore.saveAttempts)
    }

    // 单删一个话题", "一个联系人:没存Up", "进程又没了,Down次启动不能回来;话题的Name照样记进「不再学」
    @Test fun singleTopicAndContactDeletesSurviveAFailedSaveAndARestart() = runTest {
        val e = Env(this)
        e.store.data = seededTopics()
        e.contacts.data = seededContacts()
        e.runner.open()
        val topic = e.runner.topics.value.first()
        val contact = e.runner.contactsView.value.contacts.first()
        e.store.failSave = true
        e.contacts.failSave = true
        e.runner.deleteTopic(topic.id)
        e.runner.deleteContact(contact.id)
        assertEquals(setOf(":topic:${topic.id}"), e.purges.topicPurges)
        assertEquals(setOf(":contact:${contact.id}"), e.purges.contactPurges)
        assertTrue(e.store.data.topics.any { it.id == topic.id })
        assertTrue(e.contacts.data.contacts.any { it.id == contact.id })

        e.store.failSave = false
        e.contacts.failSave = false
        val again = restarted(e)
        again.open()
        assertTrue(again.topics.value.none { it.id == topic.id })
        assertTrue(again.contactsView.value.contacts.none { it.id == contact.id })
        assertTrue(e.store.data.topics.none { it.id == topic.id })
        assertTrue(e.contacts.data.contacts.none { it.id == contact.id })
        assertEquals(1, e.store.data.blocked.size)
        assertEquals(1, e.contacts.data.blocked.size)
        assertEquals(emptySet<String>(), e.purges.topicPurges)
        assertEquals(emptySet<String>(), e.purges.contactPurges)
        // 别的话题", "联系人都还在
        assertEquals(seededTopics().topics.size - 1, e.store.data.topics.size)
    }

    // ---- 分段归纳的句子没存Up:原文不能先标成「做过了」 ----

    // 句子没存Up时,原文照样排着队(标成「做过了」并存Down去的话:重启后句子None", "原文也不再归纳,这一批就丢了);
    // 内存里的句子退回去;一直存不Up就不再发请求;存得Up了再归纳一次,这回留得住
    @Test fun notesAreNotMarkedDoneUntilTheyAreSaved() = runTest {
        val e = Env(this)
        e.digest = true
        // 请求回来的那一刻存盘FromError
        e.model.notesReply = { e.digestStore.failSave = true; oneNote }
        fun notesCalls() = e.model.kinds.count { it == "notes" }

        e.post(count = LearnTuning.NOTES_DUE_COUNT)
        assertEquals(1, notesCalls())
        // Files里None句子;原文一条都没标成做过;内存里也没留Down这一批的句子
        assertTrue(e.digestStore.data.notes.isEmpty())
        assertEquals(0, e.journal.data!!.entries.count { it.noted })
        assertTrue(e.runner.digestNotes.value.isEmpty())
        assertEquals(LearnTuning.NOTES_DUE_COUNT, e.runner.state.value.journal)

        // 一直存不Up:停着的那一阵过了也不再发(先补存,存不Up就不发)
        wait(LearnTuning.FAILURE_HOLD_MS.last() + 1)
        e.runner.poke()
        runCurrent()
        wait(LearnTuning.NOTES_DUE_AGE_MS)
        e.runner.poke()
        runCurrent()
        assertEquals(1, notesCalls())
        assertEquals(LearnStatus.StoreUnavailable, e.runner.state.value.status)
        assertEquals(0, e.journal.data!!.entries.count { it.noted })

        // 存得Up了:把这一批归纳一次,这回句子和「做过了」都落了盘
        e.model.notesReply = { oneNote }
        e.digestStore.failSave = false
        e.runner.poke()
        runCurrent()
        assertEquals(2, notesCalls())
        assertEquals(listOf("买的东西发货了"), e.digestStore.data.notes.map { it.text })
        assertEquals(LearnTuning.NOTES_DUE_COUNT, e.journal.data!!.entries.count { it.noted })
        // New code进程:句子在,这一批原文不再Queue
        val again = restarted(e)
        again.open()
        assertEquals(1, again.digestNotes.value.size)
    }

    // 归纳那份有没存Up的Delete时,不发分段归纳的请求(结果留不住);存得Up了,先把那次Delete落盘,再发
    @Test fun noNotesRequestWhileADeleteIsStillUnsaved() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        val at = e.now()
        e.digestStore.data = DigestData(notes = listOf(DigestNote("old", "com.gone", 20_000L, at, at, 1, text = "要清掉的 App 的一句", madeAtMs = at)))
        e.runner.open()
        e.digestStore.failSave = true
        e.runner.clearApp("com.gone")
        assertEquals(setOf("com.gone"), e.purges.digestPurges)
        e.post(count = LearnTuning.NOTES_DUE_COUNT)
        assertEquals(0, e.model.kinds.count { it == "notes" })
        assertEquals(LearnStatus.StoreUnavailable, e.runner.state.value.status)
        assertEquals(setOf("com.gone"), e.purges.digestPurges)
        e.digestStore.failSave = false
        e.runner.poke()
        runCurrent()
        assertEquals(1, e.model.kinds.count { it == "notes" })
        assertEquals(emptySet<String>(), e.purges.digestPurges)
        assertEquals(listOf("com.shop"), e.digestStore.data.notes.map { it.packageName })
    }

    // 当日归纳的结果没存Up:不Resend请求,Down一次有事时先补存
    @Test fun aDayDigestThatCouldNotBeSavedIsWrittenLaterWithoutAskingAgain() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        e.model.dayReply = { " ""{"lines":[{"ids":["s1"],"text":"Today的一句"}]}" "" }
        e.post(count = LearnTuning.NOTES_DUE_COUNT)
        assertEquals(1, e.digestStore.data.notes.size)
        e.digestStore.failSave = true
        e.runner.digestToday()
        runCurrent()
        assertEquals(1, e.model.kinds.count { it == "day" })
        assertTrue(e.digestStore.data.days.isEmpty())
        assertEquals(1, e.runner.digestDays.value.size)
        // 存得Up了:Down一次有事(哪怕None归纳要做)就补存Up,不再问Model
        e.digestStore.failSave = false
        e.runner.poke()
        runCurrent()
        assertEquals(listOf("Today的一句"), e.digestStore.data.days.single().lines.map { it.text })
        assertEquals(1, e.model.kinds.count { it == "day" })
    }

    // 分段归纳的请求在途时,User清掉了另一个 App 的", "偏偏没存Up;随后句子也没存Up要退回去:
    // 退回去的是「清掉之后」的Look,那次Clear照样记着", "照样作数
    @Test fun backingOutNotesKeepsADeleteMadeWhileTheRequestWasInFlight() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        val at = e.now()
        e.digestStore.data = DigestData(notes = listOf(DigestNote("old", "com.gone", 20_000L, at, at, 1, text = "要清掉的 App 的一句", madeAtMs = at)))
        e.runner.open()
        e.model.gate = CompletableDeferred()
        e.post(count = LearnTuning.NOTES_DUE_COUNT)
        // 归纳话题的那一批先发;放它过去,让分段归纳的请求停在途Medium
        while (e.model.kinds.lastOrNull() != "notes") {
            e.model.gate!!.complete(Unit)
            e.model.gate = CompletableDeferred()
            runCurrent()
        }
        assertTrue(e.runner.requestActive)
        e.digestStore.failSave = true
        e.runner.clearApp("com.gone")
        assertTrue(e.runner.requestActive)
        assertEquals(setOf("com.gone"), e.purges.digestPurges)
        e.model.gate!!.complete(Unit)
        e.model.gate = null
        runCurrent()
        // 句子没留Down,清掉的也没回来,那次Clear还记着
        assertTrue(e.runner.digestNotes.value.isEmpty())
        assertEquals(setOf("com.gone"), e.purges.digestPurges)
        assertEquals(0, e.journal.data!!.entries.count { it.noted })
        assertEquals(listOf("old"), e.digestStore.data.notes.map { it.id })
        // 存得Up了:Clear落盘,再把那一批归纳一次
        e.digestStore.failSave = false
        wait(LearnTuning.FAILURE_HOLD_MS.last() + 1)
        e.runner.poke()
        runCurrent()
        assertEquals(emptySet<String>(), e.purges.digestPurges)
        assertEquals(listOf("com.shop"), e.digestStore.data.notes.map { it.packageName })
    }

    // ---- 留存期:到期的按期从Files里去掉,读的人也拿不到 ----

    // Notifications原文:读进来时就有过期的,内存里当场去掉了——Files里也得去掉(等别的Change动顺带存的话,可能一直等不到)
    @Test fun expiredRawTextIsRemovedFromTheFileAsSoonAsItIsLoaded() = runTest {
        val e = Env(this)
        e.digest = true
        val old = e.now() - NoticeJournal.KEEP_MS - 1
        e.journal.data = NoticeJournalData(sinceMs = old, entries = listOf(
            NoticeEntry("com.shop", old, "Title", text = "过期的原文"),
            NoticeEntry("com.shop", e.now() - 1_000, "Title", text = "还New的原文"),
        ))
        val saves = e.journal.saves
        e.runner.poke()
        runCurrent()
        assertEquals(listOf("还New的原文"), e.journal.texts)
        assertEquals(saves + 1, e.journal.saves)
        // None过期的就不为这个多存一次(New code进程,让它把原文读进来)
        val again = restarted(e)
        val view = again.notices(e.now() - LearnTuning.DAY_MS, e.now() + 1)!!
        assertEquals(listOf("还New的原文"), view.entries.map { it.text })
        assertEquals(saves + 1, e.journal.saves)
    }

    // 各级归纳:任务来读的时候,过了留存期的不给,Files里也去掉——None等UserOpen页面
    @Test fun expiredDigestsAreNeitherGivenToTasksNorKept() = runTest {
        val today = 20_000L
        fun line(text: String) = listOf(DigestLine(text, apps = listOf("com.shop")))
        val at = start
        val data = DigestData(
            notes = listOf(
                DigestNote("gone", "com.shop", today - LearnTuning.NOTES_KEEP_DAYS - 1, at - 9 * LearnTuning.DAY_MS, at - 9 * LearnTuning.DAY_MS, 1, text = "过期的一句", madeAtMs = at),
                DigestNote("kept", "com.shop", today, at, at, 1, text = "Today的一句", madeAtMs = at),
            ),
            days = listOf(DayDigest(today - LearnTuning.DAYS_KEEP - 1, 1, line("过期的一天")), DayDigest(today - 1, 1, line("Yesterday"))),
            weeks = listOf(
                SpanDigest(today - LearnTuning.WEEKS_KEEP_DAYS - 7, 1, line("过期的一周")),
                SpanDigest(DigestPool.weekOf(today) - 7, 1, line("Up周")),
            ),
            months = listOf(
                SpanDigest(today - LearnTuning.MONTHS_KEEP_DAYS - 31, 1, line("过期的一个月")),
                SpanDigest(DigestPool.monthOf(DigestPool.monthOf(today) - 1), 1, line("Previous month")),
            ),
        )
        // 两条读的路,各自从一份没清过的FilesFrom
        run {
            val e = Env(this); e.digest = true; e.digestStore.data = data
            val days = e.runner.digests(DigestLevel.Day)!!
            assertEquals(listOf("Yesterday"), days.digests.flatMap { d -> d.lines.map { it.text } })
            assertEquals(listOf("Up周"), e.runner.digests(DigestLevel.Week)!!.digests.flatMap { d -> d.lines.map { it.text } })
            assertEquals(listOf("Previous month"), e.runner.digests(DigestLevel.Month)!!.digests.flatMap { d -> d.lines.map { it.text } })
            // Files里也去掉了
            assertEquals(listOf("kept"), e.digestStore.data.notes.map { it.id })
            assertEquals(listOf(today - 1), e.digestStore.data.days.map { it.day })
            assertEquals(1, e.digestStore.data.weeks.size)
            assertEquals(1, e.digestStore.data.months.size)
        }
        run {
            val e = Env(this); e.digest = true; e.digestStore.data = data
            e.journal.data = NoticeJournalData(sinceMs = start, entries = emptyList())
            val view = e.runner.notices(start - 30 * LearnTuning.DAY_MS, start + LearnTuning.DAY_MS)!!
            assertEquals(listOf("Today的一句"), view.notes.map { it.text })
            assertEquals(listOf("kept"), e.digestStore.data.notes.map { it.id })
        }
        // 没人读也一样:平常有事看一遍时就清
        run {
            val e = Env(this); e.digest = true; e.digestStore.data = data
            e.post()
            assertEquals(listOf("kept"), e.digestStore.data.notes.map { it.id })
            assertEquals(listOf(today - 1), e.digestStore.data.days.map { it.day })
            assertEquals(1, e.digestStore.data.weeks.size)
            assertEquals(1, e.digestStore.data.months.size)
        }
        // 「当日Messages归纳」关着(东西还留着,期限照算):已经读进来的那份照样清
        run {
            val e = Env(this); e.digest = false
            e.digestStore.data = DigestData(days = listOf(DayDigest(today - LearnTuning.DAYS_KEEP + 1, 1, line("Fast到期的一天")), DayDigest(today - 1, 1, line("Yesterday"))))
            e.runner.open()
            assertEquals(2, e.runner.digestDays.value.size)
            wait(3 * LearnTuning.DAY_MS)
            e.post()
            assertEquals(listOf(today - 1), e.digestStore.data.days.map { it.day })
        }
    }

    // 会话样式的Notifications:正文是空的,话在Messages列表里——归纳的请求里要有这回才见到的那几条
    @Test fun newMessagesReachTheLearningRequest() = runTest {
        val e = Env(this)
        repeat(LearnTuning.DUE_COUNT) { i ->
            val said = NoticeMessage("Alice", "第 ${i + 1} 句:Tomorrow三点开会", e.now())
            e.runner.capture(NoticeRecord("chat$i", "com.chat", e.now(), "Alice", " ", messages = listOf(said), conversation = true), listOf(said))
        }
        runCurrent()
        assertEquals(1, e.model.calls.size)
        val input = e.model.input(0)
        assertTrue("Alice: 第 1 句:Tomorrow三点开会" in input)
        assertTrue("第 ${LearnTuning.DUE_COUNT} 句" in input)
    }

    // ---- 在发的请求不该被None关的事Cancel ----

    // Up一次看守时在发的是某个 App 的分段归纳;看守停了又开,这一次在发的是别的 App 的归纳话题。
    // 这时前一个 App 不再归纳了:不能凭Up一次留Down的「在发的是它的」把Now这个请求Cancel掉
    @Test fun aRequestLeftFromAnEarlierWatchDoesNotCancelALaterOne() = runTest {
        val model = Fake().also { it.gate = CompletableDeferred() }
        val busy = MutableStateFlow(false)
        val journal = MemJournal().also {
            it.data = NoticeJournalData(sinceMs = start, entries = (1..LearnTuning.NOTES_DUE_COUNT).map { i -> NoticeEntry("com.old.notes", start + i, "t", text = "text $i") })
        }
        var oldAppEligible = true
        val locked = MutableStateFlow(false)
        val runner = LearnRunner(
            TriageHooks(target = { target }, model = { TargetedModel(target, model) }, tokensToday = { 0 }, callsToday = { 0 },
                usageVersion = { MutableStateFlow(0L) }, busy = busy),
            on = { true }, consent = { TriageConsent.of(target) }, budgetLimit = { ProactiveBudget.DEFAULT_DAILY_LIMIT },
            language = { "English" }, eligible = { it != "com.old.notes" || oldAppEligible }, sensitive = { false },
            store = MemStore(), digest = { true }, journalStore = journal, digestStore = MemDigest(),
            clock = { start + testScheduler.currentTime }, zone = { ZoneOffset.UTC },
        )
        val first = backgroundScope.launch { runner.watch(locked) { locked.value } }
        runCurrent()
        assertEquals(listOf("notes"), model.kinds)
        first.cancel()
        runCurrent()
        // 有任务在跑时重NewFrom看守,攒够一批;任务跑完,发的是归纳话题的请求
        busy.value = true
        backgroundScope.launch { runner.watch(locked) { locked.value } }
        runCurrent()
        repeat(LearnTuning.DUE_COUNT) { i -> runner.capture(NoticeRecord("k$i", "com.shop", start + testScheduler.currentTime, "title $i", "text $i")) }
        runCurrent()
        busy.value = false
        runCurrent()
        assertEquals(listOf("notes", "learn"), model.kinds)
        assertTrue(runner.requestActive)
        val cancelled = model.cancelled
        oldAppEligible = false
        runner.poke()
        runCurrent()
        assertTrue(runner.requestActive)
        assertEquals(cancelled, model.cancelled)
        assertEquals(listOf("notes", "learn"), model.kinds)
    }

    // 看一遍时读Configuring出了一次错:在发的请求不动,只是这一回不发New的
    @Test fun aFailedConfigurationReadLeavesTheRequestInFlightAlone() = runTest {
        val e = Env(this)
        e.model.gate = CompletableDeferred()
        e.post(count = LearnTuning.DUE_COUNT)
        assertTrue(e.runner.requestActive)
        val real = e.effective
        e.targetFails = true
        e.runner.poke()
        runCurrent()
        assertTrue(e.runner.requestActive)
        assertEquals(0, e.model.cancelled)
        assertEquals(LearnStatus.Sending, e.runner.state.value.status)
        e.targetFails = false
        e.effective = real
        e.model.reply = { newTopic("n1") }
        e.model.gate!!.complete(Unit)
        e.model.gate = null
        runCurrent()
        assertEquals(1, e.model.calls.size)
        assertEquals(listOf("Hiking"), e.store.data.topics.map { it.label })
    }

    // 锁屏Status读不出来的时候不能留着请求:锁屏不发是硬规矩,不知道锁没锁就当锁了。这一批留着
    @Test fun aFailedLockReadStopsTheRequest() = runTest {
        val e = Env(this)
        e.model.gate = CompletableDeferred()
        e.post(count = LearnTuning.DUE_COUNT)
        assertTrue(e.runner.requestActive)
        e.lockReadFails = true
        e.runner.poke()
        runCurrent()
        assertFalse(e.runner.requestActive)
        assertEquals(1, e.model.cancelled)
        assertEquals(LearnTuning.DUE_COUNT, e.runner.state.value.pending)
    }

    // 删掉Today的当日归纳:页面要Speak得出「删掉了,不会再Automatic做」(不是「None yet,过完这一天会Automatic归纳」);
    // User又点了「归纳到Now」做回来之后,就不再算删掉的
    @Test fun aDeletedDayIsReportedAsDeleted() = runTest {
        val e = Env(this)
        e.digest = true
        e.model.notesReply = { oneNote }
        e.model.dayReply = { " ""{"lines":[{"ids":["s1"],"text":"Today的一句"}]}" "" }
        e.post(count = LearnTuning.NOTES_DUE_COUNT)
        e.runner.digestToday()
        runCurrent()
        assertEquals(listOf(20_000L), e.runner.digestDays.value.map { it.day })
        assertTrue(e.runner.digestRemovedDays.value.isEmpty())
        e.runner.deleteDay(20_000)
        assertTrue(e.runner.digestDays.value.isEmpty())
        assertEquals(setOf(20_000L), e.runner.digestRemovedDays.value)
        // New code进程也Speak得出来
        val again = restarted(e)
        again.open()
        assertEquals(setOf(20_000L), again.digestRemovedDays.value)
        e.runner.digestToday()
        runCurrent()
        assertEquals(listOf(20_000L), e.runner.digestDays.value.map { it.day })
        assertTrue(e.runner.digestRemovedDays.value.isEmpty())
    }
}

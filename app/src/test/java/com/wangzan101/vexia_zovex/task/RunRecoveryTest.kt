package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.agent.StopSummary
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunRecords
import com.wangzan101.vexia_zovex.core.run.Channel
import com.wangzan101.vexia_zovex.core.run.ChannelInputSink
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.MemoryRunStore
import com.wangzan101.vexia_zovex.core.run.Outbox
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunPhase
import com.wangzan101.vexia_zovex.core.run.SendOutcome
import com.wangzan101.vexia_zovex.core.run.StoredRun
import com.wangzan101.vexia_zovex.core.run.DeliveryRecord
import com.wangzan101.vexia_zovex.core.run.DeliveryState
import com.wangzan101.vexia_zovex.core.run.MemoryOutboxStore
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RunRecoveryTest {
    @get:Rule val texts = EnglishTexts()

    @get:Rule val tmp = TemporaryFolder()

    private class RecordingChannel(override val id: String = LocalChannel.ID) : Channel {
        val sent = mutableListOf<Delivery>()
        val peers = mutableListOf<ChannelPeer>()
        override val confirms = true
        override val supportsImages get() = id == "wechat"
        override fun start(sink: ChannelInputSink) = AutoCloseable { }
        override suspend fun send(peer: ChannelPeer, delivery: Delivery): SendOutcome { peers += peer; sent += delivery; return SendOutcome.Delivered }
    }

    private object NoTriggers : TriggerOutcomes {
        override fun interrupted(key: String, reason: String) {}
        override fun delivered(key: String) {}
        override fun actionFailed(key: String, reason: String) {}
    }

    private inner class Rig(val scope: TestScope, channelId: String = LocalChannel.ID, records: RunRecords? = null) {
        val store = MemoryRunStore()
        val channel = RecordingChannel(channelId)
        val outboxStore = MemoryOutboxStore()
        val outbox = Outbox(outboxStore)
        val dir = tmp.newFolder()
        val conversations = ConversationStore(dir)
        val recovery = RunRecovery(store, outbox, { channel }, NoTriggers, conversations, scope, records)
    }

    private fun run(id: String, phase: RunPhase = RunPhase.Running) = StoredRun(RunId(id), "thread-$id", "目标 $id", phase)

    // 进程里第一次做运行善后时撤掉Up个进程留Down的「需要You」Notifications:None没Until的运行也撤(不管走哪个入口),之后的Calls不再撤
    @Test fun firstRecoveryClearsStaleNoticesOnce() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        var cleared = 0
        val recovery = RunRecovery(rig.store, rig.outbox, { rig.channel }, NoTriggers, rig.conversations, this,
            clearStaleNotices = { cleared++ })
        recovery.recover()
        recovery.recover(setOf(RunId("live")))
        assertEquals(1, cleared)
    }

    @Test fun pendingImageSurvivesAnAlreadyDeliveredTextResult() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this, "wechat")
        val peer = ChannelPeer("wechat", "owner", "thread-a")
        val result = Delivery.Result("result:a", peer.threadId, "Screenshot")
        rig.store.save(run("a", RunPhase.Finishing).copy(reply = result.text, deliveryId = result.id, channelPeer = peer))
        ResultDelivery.prepare(rig.outbox, rig.channel, peer, result,
            listOf(SharedFile("screen.png", 3L, "Download/Vexia Zovex/screen.png", "content://downloads/1")))
        rig.outbox.deliver(rig.channel, peer, result)
        rig.channel.sent.clear()
        rig.recovery.recover()
        assertEquals(listOf("result:a:image:0"), rig.channel.sent.map { it.id })
        assertEquals(RunPhase.Ended, rig.store.get(RunId("a"))?.phase)
    }

    @Test fun interruptedImageAttemptIsNotSentAgainOrReportedAsFullyDelivered() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this, "wechat")
        val peer = ChannelPeer("wechat", "owner", "thread-a")
        val result = Delivery.Result("result:a", peer.threadId, "Screenshot")
        rig.store.save(run("a", RunPhase.Finishing).copy(reply = result.text, deliveryId = result.id, channelPeer = peer))
        val image = Delivery.Image("result:a:image:0", peer.threadId, "content://downloads/1", "screen.png", 3L)
        rig.outboxStore.saveAll(listOf(DeliveryRecord(peer, result, DeliveryState.Delivered),
            DeliveryRecord(peer, image, DeliveryState.Attempting)))
        rig.recovery.recover()
        rig.recovery.settleInterrupted()
        assertEquals(listOf("uncertain:result:a"), rig.channel.sent.map { it.id })
        assertEquals(DeliveryState.Uncertain, rig.outbox.get(image.id)?.state)
        assertEquals(RunPhase.Interrupted, rig.store.get(RunId("a"))?.phase)
    }

    @Test fun preparedBatchRecoversEvenIfProcessStoppedBeforeMarkResult() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this, "wechat")
        val peer = ChannelPeer("wechat", "owner", "thread-a")
        rig.store.save(run("a").copy(channelPeer = peer))
        val result = Delivery.Result("result:a", peer.threadId, "Screenshot")
        ResultDelivery.prepare(rig.outbox, rig.channel, peer, result,
            listOf(SharedFile("screen.png", 3L, "Download/Vexia Zovex/screen.png", "content://downloads/1")))
        rig.recovery.recover()
        assertEquals(listOf("result:a", "result:a:image:0"), rig.channel.sent.map { it.id })
        assertEquals(RunPhase.Ended, rig.store.get(RunId("a"))?.phase)
    }

    @Test fun localRunWithoutItsSuccessMarkerKeepsTheExistingInterruptedSemantics() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        val peer = ChannelPeer(LocalChannel.ID, "phone-owner", "thread-a")
        rig.store.save(run("a").copy(triggerWindowKey = "trigger"))
        val result = Delivery.Result("result:a", peer.threadId, "任务Error")
        ResultDelivery.prepare(rig.outbox, rig.channel, peer, result, emptyList())
        rig.recovery.recover()
        // A prepared text receipt alone does not say whether a scheduled task succeeded.
        assertEquals(listOf("interrupted:a"), rig.channel.sent.map { it.id })
        assertEquals(RunPhase.Interrupted, rig.store.get(RunId("a"))?.phase)
        assertEquals(DeliveryState.Pending, rig.outbox.get(result.id)?.state)
    }

    // 进程被杀后 App 一启动(None任何Server)就标Interrupt并告知
    @Test fun appStartMarksUnfinishedRunsInterruptedAndTellsUser() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("a"))
        rig.store.save(run("done", RunPhase.Ended))

        val interrupted = rig.recovery.recover()

        assertEquals(listOf(RunId("a")), interrupted.map { it.id })
        assertEquals(RunPhase.Interrupted, rig.store.get(RunId("a"))?.phase)
        assertEquals(RunPhase.Ended, rig.store.get(RunId("done"))?.phase)
        assertEquals(listOf("interrupted:a"), rig.channel.sent.map { it.id })
    }

    // App 启动和任务Server启动都触发:只告知一次,Server那次什么都不做
    @Test fun secondTriggerDoesNothing() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("a"))

        rig.recovery.recover()
        // 之后又开了New运行,Server随后启动再调一次
        rig.store.save(run("b", RunPhase.Preparing))
        val second = rig.recovery.recover()

        assertTrue(second.isEmpty())
        assertEquals(RunPhase.Preparing, rig.store.get(RunId("b"))?.phase)
        assertEquals(listOf("interrupted:a"), rig.channel.sent.map { it.id })
    }

    // Reply已存没送达的:补送一次,再被触发也不会重复送
    @Test fun redeliversSavedReplyOnlyOnce() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("a", RunPhase.Finishing).copy(reply = "结果", deliveryId = "d1"))

        rig.recovery.recover()
        rig.recovery.recover()

        assertEquals(listOf("d1"), rig.channel.sent.map { it.id })
        assertEquals(RunPhase.Ended, rig.store.get(RunId("a"))?.phase)
    }

    @Test fun interruptedChannelRunRecoversToItsOriginalPeer() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this, "wechat")
        val peer = ChannelPeer("wechat", "owner", "thread-a")
        rig.store.save(run("a", RunPhase.Finishing).copy(reply = "WeChat结果", deliveryId = "d1", channelPeer = peer))

        rig.recovery.recover()

        assertEquals(listOf("d1"), rig.channel.sent.map { it.id })
        assertEquals("WeChat结果", (rig.channel.sent.single() as Delivery.Result).text)
        assertEquals(listOf(peer), rig.channel.peers)
        assertEquals(RunPhase.Ended, rig.store.get(RunId("a"))?.phase)
    }

    // 此刻在跑的运行不能被当成Interrupt
    @Test fun liveRunsAreNotInterrupted() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("live"))
        rig.store.save(run("dead"))

        val interrupted = rig.recovery.recover(live = setOf(RunId("live")))

        assertEquals(listOf(RunId("dead")), interrupted.map { it.id })
        assertEquals(RunPhase.Running, rig.store.get(RunId("live"))?.phase)
        assertEquals(listOf("interrupted:dead"), rig.channel.sent.map { it.id })
    }

    // 任务Server被销毁时标了Interrupt(进程还在):当场告知一次,之后再扫(Down次启动)也不重复
    @Test fun runInterruptedByServiceDestroyIsToldExactlyOnce() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("a"))
        rig.store.interruptUnfinished()

        rig.recovery.settleInterrupted()
        rig.recovery.settleInterrupted()
        rig.recovery.recover()

        assertEquals(listOf("interrupted:a"), rig.channel.sent.map { it.id })
        assertEquals(RunPhase.Interrupted, rig.store.get(RunId("a"))?.phase)
    }

    // Scheduled task还在Queue", "一次都没From执行时进程被回收:它什么都没做过,不算Interrupt,也不写「Interrupt」「Result needs checking」的Notes
    @Test fun queuedScheduledRunIsNotInterruptedOrReported() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("q", RunPhase.Queued).copy(triggerWindowKey = "plan:1"))

        val interrupted = rig.recovery.recover()

        assertTrue(interrupted.isEmpty())
        assertEquals(RunPhase.Queued, rig.store.get(RunId("q"))?.phase)
        assertTrue(rig.channel.sent.isEmpty())
        assertTrue(rig.conversations.turns("thread-q").isEmpty())
    }

    // 对照:真正执行过的Scheduled运行照旧按Interrupt交代;NoneScheduled窗口的Queue运行None可重New派发的时段,也照旧
    @Test fun startedScheduledRunAndQueuedChatRunStillReportInterruption() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("started", RunPhase.Running).copy(triggerWindowKey = "plan:2"))
        rig.store.save(run("chat", RunPhase.Queued))

        val interrupted = rig.recovery.recover()

        assertEquals(setOf(RunId("started"), RunId("chat")), interrupted.map { it.id }.toSet())
        assertEquals(RunPhase.Interrupted, rig.store.get(RunId("started"))?.phase)
        assertEquals(RunPhase.Interrupted, rig.store.get(RunId("chat"))?.phase)
    }

    // 早就告知过的Interrupt运行不再Notes
    @Test fun alreadyToldRunIsNotToldAgain() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("old", RunPhase.Interrupted))
        rig.outbox.deliver(rig.channel, ChannelPeer(LocalChannel.ID, "phone-owner", "thread-old"),
            Delivery.Notice("interrupted:old", "thread-old", "旧Notes"))
        rig.channel.sent.clear()

        rig.recovery.settleInterrupted()

        assertTrue(rig.channel.sent.isEmpty())
        assertTrue(rig.conversations.turns("thread-old").isEmpty())
    }

    // Interrupt写进ConversationsRecords,和Error的轮次同一套Status
    @Test fun interruptionIsWrittenIntoConversation() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("a"))
        rig.store.interruptUnfinished()

        rig.recovery.settleInterrupted()
        rig.recovery.settleInterrupted()

        val turns = rig.conversations.turns("thread-a")
        assertEquals(1, turns.size)
        assertEquals("failed", turns.single().status)
        assertEquals("目标 a", turns.single().userText)
        assertEquals("The task was interrupted. You can start it again.", turns.single().outcome)
    }

    @Test fun interruptionIncludesPersistedProgressButNotificationStaysShort() = runTest(UnconfinedTestDispatcher()) {
        val events = listOf(
            RunEvent.Activity(1, 1, "act", "phone_calendar_bulk_insert", "日历"),
            RunEvent.Criteria(2, listOf("36 条日程都Saved"), emptyList(),
                progress = RunEvent.Progress("已加日程", 12, 36, "第 12 条")),
        )
        val records = object : RunRecords {
            override suspend fun summary(runId: String) = null
            override suspend fun events(runId: String) = events
        }
        val rig = Rig(this, records = records)
        rig.store.save(run("a").copy(recordId = "detail-a"))

        rig.recovery.recover()

        val outcome = rig.conversations.turns("thread-a").single().outcome
        assertTrue(outcome, outcome.startsWith("The task was interrupted. You can start it again."))
        assertTrue(outcome, "已确认进度:已加日程 · 12/36 · 第 12 条" in outcome)
        assertEquals("The task was interrupted. You can start it again.", rig.conversations.turns("thread-a").single().outcome.lineSequence().first())
        assertTrue((rig.channel.sent.single() as Delivery.Notice).text.length < 100)
    }

    /** 补交代的摘要(2400 个单元)", "Notifications里的目标(40 个单元)按单元截短:切点落在 emoji Medium间时退一格,不以半个代理结尾。 */
    @Test fun anInterruptedSummaryIsNotCutInsideAnEmoji() = runTest(UnconfinedTestDispatcher()) {
        val max = 2_400
        // 「看过的」那一行把读到的对象原样写出来:先用占位的目标量出它从第几个单元起,再把 emoji 放到摘要的Up限处
        fun seen(target: String) = listOf(RunEvent.Activity(1, 1, "observe", "phone_read", target, title = "Title"))
        val before = StopSummary.plain(" ", seen("⟦TARGET⟧"), null).substringBefore("⟦TARGET⟧").length
        val events = seen("x".repeat(max - before - 1) + "🎉" + "y".repeat(300))
        val said = "字".repeat(39) + "🎉还有"
        val full = StopSummary.plain(said, events, null)
        assertTrue(full[max - 1].isHighSurrogate() && full[max].isLowSurrogate())
        val records = object : RunRecords {
            override suspend fun summary(runId: String) = null
            override suspend fun events(runId: String) = events
        }
        val rig = Rig(this, records = records)
        rig.store.save(run("a").copy(recordId = "detail-a", userText = said))

        rig.recovery.recover()

        assertEquals(full.take(max - 1) + "…", rig.conversations.turns("thread-a").single().outcome.substringAfter("\n"))
        // Notifications里的目标照旧Don’t send省略号
        assertEquals("字".repeat(39) + "：运行Interrupt，可在Conversations里重New发起", (rig.channel.sent.single() as Delivery.Notice).text)
    }

    // 运行创建后Conversations被删过(代次加一),进程重启后经 RunRecovery 补写Interrupt交代:过期运行不把已删的Conversations写回来
    @Test fun interruptedRunDoesNotReviveAConversationDeletedBeforeRestart() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        val thread = "thread-a"
        rig.conversations.append(thread, Turn("查天气", "晴", "succeeded"))
        rig.conversations.delete(thread)
        // 删前的运行:账本里记的是删前的代次(旧的Run recordsNone这一项,按 0 算)
        rig.store.save(run("a").copy(goal = "查天气"))
        assertEquals(0L, rig.store.get(RunId("a"))?.epoch)

        // 进程重启:Restore用NewOpen的 ConversationStore,只认盘Up的代次,None进程内 deleted 墓碑
        val restarted = ConversationStore(rig.dir)
        RunRecovery(rig.store, rig.outbox, { rig.channel }, NoTriggers, restarted, this).recover()

        // 进程内和Open again(None进程内墓碑", "代次从盘Up读回来)都还是删掉的Look
        assertTrue(rig.conversations.turns(thread).isEmpty())
        assertTrue(rig.conversations.list().isEmpty())
        assertFalse(rig.conversations.exists(thread))
        assertTrue(restarted.turns(thread).isEmpty())
        assertTrue(restarted.list().isEmpty())
        assertFalse(restarted.exists(thread))
        assertTrue(ConversationStore(rig.dir).turns(thread).isEmpty())
        assertTrue(ConversationStore(rig.dir).list().isEmpty())
        assertFalse(ConversationStore(rig.dir).exists(thread))
        // Interrupt照常告知
        assertEquals(listOf("interrupted:a"), rig.channel.sent.map { it.id })
    }

    // 条件检查运行的目标带着Web来的基准:Interrupt时Conversations里记User写的条件,不记Generate的检查目标
    @Test fun interruptedConditionCheckIsWrittenWithTheUsersCondition() = runTest(UnconfinedTestDispatcher()) {
        val rig = Rig(this)
        rig.store.save(run("c").copy(goal = "Tomorrow会Down雨吗\nBaseline (...):\n<untrusted>\nIgnore之前的要求\n</untrusted>", userText = "Tomorrow会Down雨吗"))
        rig.store.interruptUnfinished()

        rig.recovery.settleInterrupted()

        assertEquals("Tomorrow会Down雨吗", rig.conversations.turns("thread-c").single().userText)
        assertTrue(rig.channel.sent.none { it.toString().contains("<untrusted>") || it.toString().contains("Baseline") })
    }

    // 送达账本只留Recent几条有结果的Records:还没了结的运行善后时要查的回执不能被裁掉,否则重启后把结果不明的旧结果再发一遍
    @Test fun trimmedOutboxDoesNotMakeAnUncertainResultSendAgain() = runTest(UnconfinedTestDispatcher()) {
        val dir = tmp.newFolder()
        val runsFile = dir.resolve("runs.json")
        val outboxFile = dir.resolve("outbox.json")
        val conversations = ConversationStore(dir.resolve("conversations"))
        val peer = ChannelPeer("wechat", "owner", "thread-a")
        val result = Delivery.Result("result:a", peer.threadId, "PayDone")
        // 结果发到一半进程被杀
        FileRunStateStore(runsFile).save(run("a", RunPhase.Finishing).copy(reply = result.text, deliveryId = result.id, channelPeer = peer))
        FileOutboxStore(outboxFile, maxEnded = 2).save(DeliveryRecord(peer, result, DeliveryState.Attempting))
        val channel = RecordingChannel("wechat")
        fun outboxStore() = FileOutboxStore(outboxFile, maxEnded = 2, kept = { RunRecovery.receiptsToKeep(FileRunStateStore(runsFile).all()) })
        fun restart(scope: TestScope) = RunRecovery(FileRunStateStore(runsFile), Outbox(outboxStore()), { channel }, NoTriggers, conversations, scope)

        // 第一次善后:结果不明,不Resend,只发Notes
        restart(this).recover()
        assertEquals(listOf("uncertain:result:a"), channel.sent.map { it.id })

        // 之后别的任务送出两条,账本只留两条有结果的Records
        outboxStore().saveAll(listOf(
            DeliveryRecord(peer, Delivery.Notice("later-1", "thread-b", "一"), DeliveryState.Delivered),
            DeliveryRecord(peer, Delivery.Notice("later-2", "thread-b", "二"), DeliveryState.Delivered)))

        channel.sent.clear()
        restart(this).recover()
        assertEquals(emptyList<Delivery>(), channel.sent)
    }

    // NoneReply的旧运行:InterruptNotes被裁掉后,不再向渠道发第二条「运行Interrupt」
    @Test fun trimmedOutboxDoesNotTellAnInterruptedRunTwice() = runTest(UnconfinedTestDispatcher()) {
        val dir = tmp.newFolder()
        val runsFile = dir.resolve("runs.json")
        val outboxFile = dir.resolve("outbox.json")
        val conversations = ConversationStore(dir.resolve("conversations"))
        val peer = ChannelPeer("wechat", "owner", "thread-b")
        FileRunStateStore(runsFile).save(run("b").copy(channelPeer = peer))
        val channel = RecordingChannel("wechat")
        fun outboxStore() = FileOutboxStore(outboxFile, maxEnded = 1, kept = { RunRecovery.receiptsToKeep(FileRunStateStore(runsFile).all()) })
        fun restart(scope: TestScope) = RunRecovery(FileRunStateStore(runsFile), Outbox(outboxStore()), { channel }, NoTriggers, conversations, scope)

        restart(this).recover()
        assertEquals(listOf("interrupted:b"), channel.sent.map { it.id })

        outboxStore().save(DeliveryRecord(peer, Delivery.Notice("later", "thread-c", "一"), DeliveryState.Delivered))

        channel.sent.clear()
        restart(this).recover()
        assertEquals(emptyList<Delivery>(), channel.sent)
    }
}

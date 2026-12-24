package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.run.Channel
import com.wangzan101.vexia_zovex.core.run.ChannelInputSink
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.DeliveryState
import com.wangzan101.vexia_zovex.core.run.Outbox
import com.wangzan101.vexia_zovex.core.run.SendOutcome
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ResultDeliveryTest {
    @get:Rule val texts = EnglishTexts()
    private val peer = ChannelPeer("wechat", "owner", "thread")
    private val result = Delivery.Result("result:run", "thread", "Done")
    private fun file(name: String, id: Int) = SharedFile(name, 12L, "Download/Vexia Zovex/$name", "content://downloads/$id", "a".repeat(64))

    private class RecordingChannel(override val supportsImages: Boolean = true, val outcome: (Delivery) -> SendOutcome = { SendOutcome.Delivered }) : Channel {
        override val id = "wechat"
        override val confirms = false
        val sent = mutableListOf<Delivery>()
        override fun start(sink: ChannelInputSink) = AutoCloseable {}
        override suspend fun send(peer: ChannelPeer, delivery: Delivery): SendOutcome { sent += delivery; return outcome(delivery) }
    }

    @Test fun recordsAllPartsBeforeSendingAndOnlyIncludesExportedImages() = runTest {
        val outbox = Outbox()
        val channel = RecordingChannel { assertEquals(3, outbox.records().size); SendOutcome.Delivered }
        val image = file("screen.png", 1)
        ResultDelivery.prepare(outbox, channel, peer, result, listOf(image, file("table.csv", 3), file("photo.JPG", 2), image))
        assertTrue(channel.sent.isEmpty())
        assertEquals(DeliveryState.Delivered, ResultDelivery.send(outbox, channel, peer, result))
        assertEquals(listOf("result:run", "result:run:image:0", "result:run:image:1"), channel.sent.map { it.id })
        assertEquals(image.uri, (channel.sent[1] as Delivery.Image).uri)
        assertEquals(image.sha256, (channel.sent[1] as Delivery.Image).sha256)
    }

    @Test fun scheduledFailureStreakIsSavedBeforeSending() = runTest {
        val outbox = Outbox()
        val channel = RecordingChannel()
        val failure = TaskState.Failed("NoneOpen web page", FailKind.Environment)
        val result = TaskService.resultDelivery("result:plan", peer.threadId, failure, failureStreak = 3)

        ResultDelivery.prepare(outbox, channel, peer, result, emptyList())
        val saved = outbox.records().single { it.state == DeliveryState.Pending }.delivery as Delivery.Result
        assertEquals("Scheduled task已连续Error 3 次", saved.title)
        assertEquals("NoneOpen web page\nYou can pause or change this plan on the Scheduled tasks page.", saved.text)
        assertEquals(DeliveryState.Delivered, ResultDelivery.send(outbox, channel, peer, result))
        assertEquals(listOf(saved), channel.sent)
    }

    @Test fun uncertainImageDoesNotResendSuccessfulTextOrImages() = runTest {
        val outbox = Outbox()
        val channel = RecordingChannel { if (it.id.endsWith(":image:1")) SendOutcome.Uncertain else SendOutcome.Delivered }
        ResultDelivery.prepare(outbox, channel, peer, result, listOf(file("one.png", 1), file("two.jpg", 2)))
        assertEquals(DeliveryState.Uncertain, ResultDelivery.send(outbox, channel, peer, result))
        assertEquals(DeliveryState.Delivered, outbox.get(result.id)?.state)
        assertEquals(DeliveryState.Uncertain, outbox.get("result:run:image:1")?.state)
        assertEquals("uncertain:result:run", channel.sent.last().id)
        val sent = channel.sent.toList()
        assertEquals(DeliveryState.Uncertain, ResultDelivery.send(outbox, channel, peer, result))
        assertEquals(sent, channel.sent)
    }

    @Test fun definiteImageFailureGetsOneRecordedNotice() = runTest {
        val outbox = Outbox()
        val channel = RecordingChannel { if (it is Delivery.Image) SendOutcome.Failed else SendOutcome.Delivered }
        ResultDelivery.prepare(outbox, channel, peer, result, listOf(file("one.png", 1)))
        assertEquals(DeliveryState.Failed, ResultDelivery.send(outbox, channel, peer, result))
        ResultDelivery.send(outbox, channel, peer, result)
        assertEquals(listOf(result.id, "result:run:image:0", "failed:result:run"), channel.sent.map { it.id })
    }

    // Text已经送达", "只有Images没Send时,Speak清Text已到了", "几张图没Send,不Speak整份结果「送达Error」
    @Test fun deliveredTextWithFailedImagesSaysTheTextArrived() = runTest {
        val outbox = Outbox()
        val channel = RecordingChannel { if (it is Delivery.Image) SendOutcome.Failed else SendOutcome.Delivered }
        ResultDelivery.prepare(outbox, channel, peer, result, listOf(file("one.png", 1), file("two.jpg", 2)))
        assertEquals(DeliveryState.Failed, ResultDelivery.send(outbox, channel, peer, result))

        val notice = channel.sent.last() as Delivery.Notice
        assertEquals("failed:result:run", notice.id)
        assertEquals("Up次任务的Text结果已送达，但有 2 张Images没能Send；请在Conversations里View", notice.text)

        // 再发一次不会再补一条Notes
        val sent = channel.sent.toList()
        ResultDelivery.send(outbox, channel, peer, result)
        assertEquals(sent, channel.sent)
    }

    // Text本身没Send去时,维持「结果Notifications送达Error」
    @Test fun failedTextKeepsTheDeliveryFailureNotice() = runTest {
        val outbox = Outbox()
        val channel = RecordingChannel { if (it is Delivery.Result) SendOutcome.Failed else SendOutcome.Delivered }
        ResultDelivery.prepare(outbox, channel, peer, result, listOf(file("one.png", 1)))
        assertEquals(DeliveryState.Failed, ResultDelivery.send(outbox, channel, peer, result))

        val notice = channel.sent.last() as Delivery.Notice
        assertEquals("failed:result:run", notice.id)
        assertEquals("The last task finished, but its result notification failed. Check the chat.", notice.text)
    }

    @Test fun textOnlyChannelsDoNotReceiveImageDeliveries() = runTest {
        val outbox = Outbox()
        val channel = RecordingChannel(supportsImages = false)
        ResultDelivery.prepare(outbox, channel, peer, result, listOf(file("one.png", 1)))
        assertEquals(DeliveryState.Delivered, ResultDelivery.send(outbox, channel, peer, result))
        assertEquals(listOf(result), channel.sent)
    }
}

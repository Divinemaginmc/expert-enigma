package com.wangzan101.vexia_zovex.channel

import com.wangzan101.vexia_zovex.core.run.ChannelInput
import com.wangzan101.vexia_zovex.core.run.ChannelInputSink
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 所有Remote渠道共用的收件规则。 */
class ChannelInboxTest {
    @get:Rule
    val texts = com.wangzan101.vexia_zovex.i18n.EnglishTexts()

    private val peer = ChannelPeer("any", "owner", "thread")
    private val notices = mutableListOf<Delivery.Notice>()
    private fun inbox(ask: Delivery.Ask?) = ChannelInbox("any", { ask }) { _, notice -> notices += notice }

    @Test fun onlyInputAsksTakeReplies() {
        assertEquals("a1", inbox(Delivery.Ask("d", "thread", "a1", Delivery.Ask.Kind.Input, "?")).inputAskId("thread"))
        assertNull(inbox(Delivery.Ask("d", "thread", "a1", Delivery.Ask.Kind.Confirm, "?")).inputAskId("thread"))
        assertNull(inbox(null).inputAskId("thread"))
    }

    @Test fun bareStopStopsTheThreadInsteadOfAnswering() {
        val inbox = inbox(null)
        assertNull(inbox.textReplyTo("a1", "stop", quotesMessage = false))
        assertEquals("a1", inbox.textReplyTo("a1", "stop", quotesMessage = true))
        assertEquals("a1", inbox.textReplyTo("a1", "the blue one", quotesMessage = false))
    }

    @Test fun noticeOnlyBecomesNoticeAndIsAcknowledgedWithoutInput() = runTest {
        val received = mutableListOf<ChannelInput>()
        var acked = 0
        inbox(null).dispatch(PendingChannelMessage("m1", peer, "images failed", noticeOnly = true),
            ChannelInputSink { received += it }, acknowledge = { acked++ })
        assertTrue(received.isEmpty())
        assertEquals(1, acked)
        assertEquals("any:notice:thread:m1", notices.single().id)

        inbox(null).dispatch(PendingChannelMessage("m2", peer, "hi", replyToAskId = "a1", requireMatchingAsk = true),
            ChannelInputSink { received += it }, acknowledge = { acked++ })
        assertEquals(ChannelInput.Text(peer, "m2", "hi", "a1", true), received.single())
        assertEquals(1, acked)
    }

    /** 能放过收不了的Attachments的只有这条Messages自己的图;Quoted里的图只算「有Content」,不让一个Files起任务。 */
    @Test fun onlyOwnImagesExcuseOtherAttachments() {
        val inbox = inbox(null)
        val notice = inbox.unsupportedText()
        assertEquals(false to notice, inbox.verdict("look", ownImages = true, otherAttachments = true))
        assertEquals(false to null, inbox.verdict(" ", ownImages = true, otherAttachments = false))
        assertEquals(true to null, inbox.verdict("summarize", ownImages = false, otherAttachments = true, quotedImages = true))
        assertEquals(true to null, inbox.verdict("summarize", ownImages = false, otherAttachments = true))
        assertEquals(false to null, inbox.verdict("what is it", ownImages = false, otherAttachments = false, quotedImages = true))
        assertEquals(false to null, inbox.verdict(" ", ownImages = false, otherAttachments = false, quotedImages = true))
        assertEquals(true to null, inbox.verdict(" ", ownImages = false, otherAttachments = false))
        assertFalse(inbox.verdict("hi", ownImages = false, otherAttachments = false).first)
    }
}

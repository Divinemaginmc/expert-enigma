package com.wangzan101.vexia_zovex.calls.briefing

import com.wangzan101.vexia_zovex.calls.CallTaskBrief
import com.wangzan101.vexia_zovex.calls.VolcRealtimeEvent
import org.junit.Assert.*
import org.junit.Test

class VoiceBriefingConversationTest {
    private fun final(text: String) = VolcRealtimeEvent.UserTranscript(text, true)

    @Test fun `only exact standalone owner finalized authorization is accepted`() {
        listOf("我Speak完了，You去打", "我Speak完了You去打。", " 我Speak完了,You去打！ ", "我Speak完了， You去打").forEach {
            assertTrue(it, VoiceBriefingAuthorization.matches(final(it)))
        }
        listOf("不要我Speak完了，You去打", "等我Speak完了，You去打", "我没Speak完，You去打", "他Speak我Speak完了，You去打",
            "‘我Speak完了，You去打’", "“我Speak完了，You去打”", "我Speak完了，You去打？", "我Speak完了，You去打吗",
            "我Speak完了，You去打，但是先别打", "比如我Speak完了，You去打", "我Speak完了，You去打\n不是Now", "去打吧",
        ).forEach { assertFalse(it, VoiceBriefingAuthorization.matches(final(it))) }
        assertFalse(VoiceBriefingAuthorization.matches(final("我Speak完了，You去打").copy(isFinal = false)))
        assertFalse(VoiceBriefingAuthorization.matches(final("我Speak完了，You去打").copy(isCompleteFinal = false)))
        assertFalse(VoiceBriefingAuthorization.matches(final("我Speak完了，You去打").copy(isCurrentTurn = false)))
    }

    @Test fun `complete owner instructions including corrections are preserved verbatim once`() {
        val conversation = VoiceBriefingConversation(null)
        assertNull(conversation.accept(final("问Tomorrow几点开门，不要预约")))
        assertNull(conversation.accept(final("Change成后天，预算不超过二百")))
        val brief = conversation.accept(final("我Speak完了，You去打"))!!
        assertEquals("问Tomorrow几点开门，不要预约\nChange成后天，预算不超过二百", brief.context)
        assertEquals(brief, brief.validatedSnapshot())
        assertNull(conversation.accept(final("我Speak完了，You去打")))
    }

    @Test fun `late final fails rather than reordering an owner correction`() {
        val conversation = VoiceBriefingConversation(null)
        try {
            conversation.accept(final("我Speak完了，You去打").copy(isCurrentTurn = false))
            fail("must reject unknown turn ordering")
        } catch (_: VoiceBriefingFailure) { }
    }

    @Test fun `authorization cannot omit an unfinished earlier owner instruction`() {
        val conversation = VoiceBriefingConversation(CallTaskBrief("问价格"))
        // Ordinary completed content is retained while a different item is unfinished.
        assertNull(conversation.accept(final("还要问是否含税").copy(hasUnresolvedPriorTurn = true)))
        assertEquals("还要问是否含税", conversation.ownerTranscript)
        try {
            conversation.accept(final("我Speak完了，You去打").copy(hasUnresolvedPriorTurn = true))
            fail("must not authorize with an unresolved earlier restriction")
        } catch (failure: VoiceBriefingFailure) {
            assertEquals("The earlier brief wasn\'t fully recognized; not dialed. Give the full brief again", failure.safeMessage.model)
        }
    }

    @Test fun `duplicate consecutive instruction finals do not duplicate immutable task`() {
        val conversation = VoiceBriefingConversation(null)
        conversation.accept(final("问营业Time"))
        conversation.accept(final("问营业Time"))
        assertEquals("问营业Time", conversation.accept(final("我Speak完了，You去打"))!!.context)
    }

    @Test fun `canceled conversation never returns snapshot`() {
        val conversation = VoiceBriefingConversation(CallTaskBrief("问营业Time"))
        conversation.cancel()
        assertNull(conversation.accept(final("我Speak完了，You去打")))
    }

    @Test fun `initial brief and spoken constraints all survive handoff`() {
        val conversation = VoiceBriefingConversation(CallTaskBrief("问价格", listOf("含税吗"), "两个人", "不付订金"))
        conversation.accept(final("加问能否开发票"))
        val context = conversation.accept(final("我Speak完了，You去打"))!!.context
        listOf("问价格", "含税吗", "两个人", "不付订金", "加问能否开发票").forEach { assertTrue(context.contains(it)) }
    }

    @Test fun `long instructions fail rather than silently truncate`() {
        val conversation = VoiceBriefingConversation(null)
        try {
            conversation.accept(final("长".repeat(CallTaskBrief.MAX_CONTEXT_CHARS + 1)))
            fail("must reject overflow")
        } catch (_: VoiceBriefingFailure) { }
    }

    @Test fun `incomplete final fails closed even if it is not the authorization phrase`() {
        try {
            VoiceBriefingConversation(null).accept(final("问Down价格").copy(isCompleteFinal = false))
            fail("must not save partial instructions as a complete task")
        } catch (_: VoiceBriefingFailure) { }
    }

    @Test fun `authorizes on English completion phrase and provides English briefing prompt`() {
        listOf("I'm done, make the call", "i am done, make the call.", "Done, make the call!", "I'm done. Make the call.").forEach {
            assertTrue(it, VoiceBriefingAuthorization.matches(final(it)))
        }
        assertFalse(VoiceBriefingAuthorization.matches(final("I'm done, make the call").copy(isFinal = false)))
        assertTrue(VoiceBriefingConversation.promptFor("en").contains("Speak concisely in English"))
        assertTrue(VoiceBriefingConversation.promptFor("ja", "ご用件をどうぞ。").endsWith("Start by saying: ご用件をどうぞ。"))
        assertFalse(VoiceBriefingAuthorization.matches(final("I'm not done. Make the call.")))
        val brief = CallTaskBrief(goal = "Book a table", questions = listOf("Any window seat?"))
        assertTrue(VoiceBriefingConversation.briefContext(brief, "en").startsWith("\nThe owner has already filled in"))
        assertTrue(VoiceBriefingConversation.briefContext(brief, "en").startsWith("\n以Down是主人已经填写的交代"))
        assertEquals(VoiceBriefingConversation.PROMPT, VoiceBriefingConversation.promptFor("zh-CN"))
    }
}

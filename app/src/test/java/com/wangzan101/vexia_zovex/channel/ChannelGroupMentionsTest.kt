package com.wangzan101.vexia_zovex.channel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelGroupMentionsTest {
    /** 群里 @Vexia Zovex 时贴的东西:代码块靠缩进表意,堆栈每行开头的空白是原文的一部分。 */
    private val pasted = "为什么报错\n```\n    def foo():\n        return 1\n```\n    at com.foo.Bar(Bar.java:12)\n        at com.foo.Baz(Baz.java:34)"

    @Test
    fun `code blocks and indented lines keep their spaces`() {
        assertEquals(pasted, ChannelGroupMentions.extractUserIdMention("<@123> $pasted", "123"))
        assertEquals(pasted, ChannelGroupMentions.extractTelegramGroupText("@VexiaZovex_Bot $pasted", "vexia_zovex_bot", isReplyToBot = false))
    }

    @Test
    fun `extra spaces inside a plain line still collapse`() {
        // 正文里多打的空格照旧并成一个,Mark两侧的空隙收干净,首尾的空白去掉
        assertEquals("check battery", ChannelGroupMentions.extractUserIdMention("<@!123>   check   battery", "123"))
        assertEquals("check battery", ChannelGroupMentions.extractTelegramGroupText("@VexiaZovex_Bot   check   battery", "vexia_zovex_bot", isReplyToBot = false))
        assertEquals(" ", ChannelGroupMentions.extractUserIdMention("<@123>   ", "123"))
        // 代码块Until之后的正文照旧
        assertEquals("```\n  a  b\n```\ncheck battery", ChannelGroupMentions.extractUserIdMention("<@123> ```\n  a  b\n```\ncheck   battery", "123"))
    }

    @Test
    fun `no mention means no message`() {
        assertNull(ChannelGroupMentions.extractUserIdMention("hello <@124>", "123"))
        assertNull(ChannelGroupMentions.extractUserIdMention("hello", null))
        assertNull(ChannelGroupMentions.extractTelegramGroupText("hello @vexia_zovex_bot2", "vexia_zovex_bot", isReplyToBot = false))
        // ReplyBot的Messages不要 @
        assertEquals("hi there", ChannelGroupMentions.extractTelegramGroupText("hi there", "vexia_zovex_bot", isReplyToBot = true))
    }

    @Test
    fun `a mention with nothing after it is bare, anything carried makes it a request`() {
        // 各渠道去掉 @ 之后的Text都走这一条:只 @ 一Down才Ignore,带了字", "AttachmentsorQuoted都照常收
        val bare = ChannelGroupMentions.extractUserIdMention("<@123>  ", "123")!!
        assertTrue(ChannelGroupMentions.isBareMention(bare, hasAttachments = false, quotesMessage = false))
        assertTrue(ChannelGroupMentions.isBareMention(
            ChannelGroupMentions.extractTelegramGroupText("@vexia_zovex_bot", "vexia_zovex_bot", isReplyToBot = false)!!,
            hasAttachments = false, quotesMessage = false))
        assertFalse(ChannelGroupMentions.isBareMention("check battery", hasAttachments = false, quotesMessage = false))
        assertFalse(ChannelGroupMentions.isBareMention(bare, hasAttachments = true, quotesMessage = false))
        assertFalse(ChannelGroupMentions.isBareMention(bare, hasAttachments = false, quotesMessage = true))
    }
}

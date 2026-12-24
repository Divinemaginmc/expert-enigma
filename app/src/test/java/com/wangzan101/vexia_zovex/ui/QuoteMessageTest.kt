package com.wangzan101.vexia_zovex.ui

import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import com.wangzan101.vexia_zovex.chat.ui.AttachmentMessage
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.chat.ui.ChatViewModel
import com.wangzan101.vexia_zovex.chat.ui.ScreenCopy

/** Conversations页Up的Quoted:和Attachments一起时各归各,Title里Don’t sendQuoted;AnswerCopy成纯Text。写进话里的Look见 core 的 QuoteMessageTest。 */
class QuoteMessageTest {
    @get:Rule val texts = EnglishTexts()

    private val vexia_zovex = QuoteMessage.Quote(QuoteMessage.From.Vexia Zovex, "TomorrowUp午有Small雨\nDown午转晴")

    // Quoted加Attachments:Attachments行接在话后面,拆的时候各归各
    @Test fun quotesAndAttachmentsTogether() {
        val goal = ChatViewModel.withAttachments(QuoteMessage.compose(vexia_zovex, "照这个Change"), listOf("/workspace/inbox/a.pdf" to 2048L))
        val q = QuoteMessage.parse(goal)
        assertEquals(vexia_zovex, q.quote)
        val a = AttachmentMessage.parse(q.words)
        assertEquals("照这个Change", a.words)
        assertEquals(listOf("a.pdf"), a.files.map { it.name })
        // 只有Quoted和Attachments", "没写话
        val only = QuoteMessage.parse(ChatViewModel.withAttachments(QuoteMessage.compose(vexia_zovex, " "), listOf("/workspace/inbox/a.pdf" to 2048L)))
        assertEquals(vexia_zovex, only.quote)
        assertEquals("a.pdf", AttachmentMessage.plain(only.words))
    }

    // Title", "Notifications里Nickname这句话时Don’t sendQuoted
    @Test fun titlesSkipTheQuote() {
        val goal = QuoteMessage.compose(vexia_zovex, "那要带伞吗")
        assertEquals("那要带伞吗", ChatCopy.plainTitle(goal))
        assertEquals("那要带伞吗", ScreenCopy.plain(goal))
    }

    @Test fun answersCopyAsPlainText() {
        assertEquals(
            "Up海Today晴,详见 天气\n\n要点\n\n• 早Up 12 度\n• Down午 20 度\n\n1. 带伞\n2. 穿外套\n\n> 注意降温\n\nval x = 1\n\n城市\t天气\nUp海\t晴",
            MarkdownModel.toPlainText(
                "Up海Today**晴**,详见 [天气](https://example.com)\n\n## 要点\n\n- 早Up 12 度\n- Down午 *20* 度\n\n1. 带伞\n2. 穿外套\n\n> 注意降温\n\n" +
                    "```kotlin\nval x = 1\n```\n\n---\n\n| 城市 | 天气 |\n| --- | --- |\n| Up海 | 晴 |",
            ),
        )
        assertEquals(" ", MarkdownModel.toPlainText(" "))
    }
}

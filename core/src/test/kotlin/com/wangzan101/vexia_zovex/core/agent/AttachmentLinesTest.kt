package com.wangzan101.vexia_zovex.core.agent

import org.junit.Assert.assertEquals
import org.junit.Test

/** Attachments行的写法:话在前", "每个Attachments一行在后,拆回来;旧Conversations里的写法,只是看着像Attachments行的话。 */
class AttachmentLinesTest {
    @Test fun composeWritesWhatParseReads() {
        val files = listOf("/workspace/inbox/a.png" to "3 KB", "/workspace/inbox/b.docx" to "1.0 MB")
        val text = AttachmentLines.compose("查一Down", files)
        assertEquals("查一Down\nAttachments:/workspace/inbox/a.png(3 KB)\nAttachments:/workspace/inbox/b.docx(1.0 MB)", text)
        assertEquals(AttachmentLines.Parsed(files, "查一Down"), AttachmentLines.parse(text))
        assertEquals("Attachments:/workspace/inbox/a.png(3 KB)", AttachmentLines.compose(" ", listOf("/workspace/inbox/a.png" to "3 KB")))
    }

    // 旧Conversations里存Down的写法:Name里带括号", "只有AttachmentsNone话", "LargeSmall是字节
    @Test fun oldMessagesParseTheSameWay() {
        assertEquals(
            AttachmentLines.Parsed(listOf("/workspace/inbox/报表 (1).csv" to "2 KB", "/workspace/inbox/x" to "512 B"), " "),
            AttachmentLines.parse("Attachments:/workspace/inbox/报表 (1).csv(2 KB)\nAttachments:/workspace/inbox/x(512 B)"),
        )
    }

    @Test fun linesThatOnlyLookLikeAttachmentsStayInTheWords() {
        for (t in listOf("Attachments:/etc/passwd(1 KB)", "Attachments:/workspace/inbox/a.pdf", "Attachments:/workspace/inbox/a.pdf(很Large)", "Take a lookAttachments:/workspace/inbox/a.pdf(1 KB)")) {
            assertEquals(t, AttachmentLines.Parsed(emptyList(), t), AttachmentLines.parse(t))
        }
        assertEquals(AttachmentLines.Parsed(emptyList(), "普通的一句话"), AttachmentLines.parse("  普通的一句话 "))
    }

    // 四舍五入到 1024 KB 的LargeSmallChange写成 MB,不出现「1024 KB」
    @Test fun sizeLabelNeverShows1024Kb() {
        assertEquals("1023 KB", AttachmentLines.sizeLabel(1_048_063))
        assertEquals("1.0 MB", AttachmentLines.sizeLabel(1_048_064))
        assertEquals("1.0 MB", AttachmentLines.sizeLabel(1_048_500))
        assertEquals("1.0 MB", AttachmentLines.sizeLabel(1_048_575))
        assertEquals("1.0 MB", AttachmentLines.sizeLabel(1_048_576))
        assertEquals("1023 B", AttachmentLines.sizeLabel(1023))
        assertEquals("1 KB", AttachmentLines.sizeLabel(1024))
    }
}

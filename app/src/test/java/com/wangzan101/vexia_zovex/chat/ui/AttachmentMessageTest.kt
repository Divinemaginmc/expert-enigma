package com.wangzan101.vexia_zovex.chat.ui

import org.junit.Rule
import com.wangzan101.vexia_zovex.core.agent.AttachmentLines
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentMessageTest {
    @get:Rule val texts = EnglishTexts()

    @Test fun photosAndFilesAreSplitOutOfTheWords() {
        val text = "帮我Take a look这两张图和合同\nAttachments:/workspace/inbox/IMG_1.jpg(1.2 MB)\nAttachments:/workspace/inbox/租房合同（草稿）.pdf(48 KB)\nAttachments:/workspace/inbox/b.HEIC(900 KB)"
        val p = AttachmentMessage.parse(text)
        assertEquals("帮我Take a look这两张图和合同", p.words)
        assertEquals(listOf("IMG_1.jpg", "b.HEIC"), p.photos.map { it.name })
        assertEquals(listOf("1.2 MB", "900 KB"), p.photos.map { it.size })
        assertEquals(listOf(AttachmentMessage.Item("/workspace/inbox/租房合同（草稿）.pdf", "48 KB")), p.files)
        assertTrue(p.hasAttachments)
    }

    /** 旧Conversations里存Down的写法:Name里带括号", "只有AttachmentsNone话", "LargeSmall是字节。 */
    @Test fun oldMessagesParseTheSameWay() {
        val p = AttachmentMessage.parse("Attachments:/workspace/inbox/报表 (1).csv(2 KB)\nAttachments:/workspace/inbox/x(512 B)")
        assertEquals(" ", p.words)
        assertEquals(listOf("/workspace/inbox/报表 (1).csv", "/workspace/inbox/x"), p.files.map { it.path })
        assertEquals(listOf("2 KB", "512 B"), p.files.map { it.size })
        assertTrue(p.photos.isEmpty())
    }

    @Test fun linesThatOnlyLookLikeAttachmentsStayInTheWords() {
        for (t in listOf("Attachments:/etc/passwd(1 KB)", "Attachments:/workspace/inbox/a.pdf", "Attachments:/workspace/inbox/a.pdf(很Large)", "Take a lookAttachments:/workspace/inbox/a.pdf(1 KB)")) {
            val p = AttachmentMessage.parse(t)
            assertFalse(t, p.hasAttachments)
            assertEquals(t, p.words)
        }
        assertEquals("普通的一句话", AttachmentMessage.parse("  普通的一句话 ").words)
    }

    @Test fun composeWritesWhatParseReads() {
        val text = AttachmentLines.compose("查一Down", listOf("/workspace/inbox/a.png" to "3 KB", "/workspace/inbox/b.docx" to "1.0 MB"))
        assertEquals("查一Down\nAttachments:/workspace/inbox/a.png(3 KB)\nAttachments:/workspace/inbox/b.docx(1.0 MB)", text)
        val p = AttachmentMessage.parse(text)
        assertEquals("查一Down", p.words)
        assertEquals(1, p.photos.size)
        assertEquals(1, p.files.size)
        assertEquals("Attachments:/workspace/inbox/a.png(3 KB)", AttachmentLines.compose(" ", listOf("/workspace/inbox/a.png" to "3 KB")))
        // 交给任务的写法和以前一样
        assertEquals(text, ChatViewModel.withAttachments("查一Down", listOf("/workspace/inbox/a.png" to 3072L, "/workspace/inbox/b.docx" to 1024L * 1024)))
    }

    @Test fun plainDropsThePathLines() {
        assertEquals("查车次", AttachmentMessage.plain("查车次\nAttachments:/workspace/inbox/a.pdf(1 KB)"))
        assertEquals("Photo", AttachmentMessage.plain("Attachments:/workspace/inbox/a.jpg(1 KB)"))
        assertEquals("2 张Photo", AttachmentMessage.plain("Attachments:/workspace/inbox/a.jpg(1 KB)\nAttachments:/workspace/inbox/b.png(1 KB)"))
        assertEquals("a.pdf", AttachmentMessage.plain("Attachments:/workspace/inbox/a.pdf(1 KB)"))
        assertEquals("a.pdf 等 2 个Files", AttachmentMessage.plain("Attachments:/workspace/inbox/a.pdf(1 KB)\nAttachments:/workspace/inbox/b.zip(1 KB)"))
        assertEquals("Photos and files", AttachmentMessage.plain("Attachments:/workspace/inbox/a.jpg(1 KB)\nAttachments:/workspace/inbox/b.zip(1 KB)"))
        assertEquals("NoneAttachments\n第二行", AttachmentMessage.plain("NoneAttachments\n第二行"))
    }

    @Test fun gridColumnsByCount() {
        assertEquals(1, PhotoGrid.columns(1))
        assertEquals(2, PhotoGrid.columns(2))
        assertEquals(3, PhotoGrid.columns(3))
        assertEquals(3, PhotoGrid.columns(4))
        assertEquals(3, PhotoGrid.columns(9))
        assertEquals(listOf(0, 1, 1, 1, 2, 2, 2, 3), listOf(0, 1, 2, 3, 4, 6, 5, 9).map(PhotoGrid::rows))
    }

    @Test fun badgeByExtension() {
        assertEquals("PDF", FileBadge.text("合同.pdf"))
        assertEquals("XLSX", FileBadge.text("表.xlsx"))
        assertEquals("Files", FileBadge.text("README"))
        assertEquals(FileBadge.Kind.Pdf, FileBadge.kind("a.PDF"))
        assertEquals(FileBadge.Kind.Sheet, FileBadge.kind("a.csv"))
        assertEquals(FileBadge.Kind.Doc, FileBadge.kind("a.docx"))
        assertEquals(FileBadge.Kind.Slides, FileBadge.kind("a.pptx"))
        assertEquals(FileBadge.Kind.Archive, FileBadge.kind("a.zip"))
        assertEquals(FileBadge.Kind.Other, FileBadge.kind("a.apk"))
    }

    private fun photo(n: Int) = PendingAttachment("content://m/$n", "p$n.jpg", 1L)
    private val file = PendingAttachment("content://f/1", "a.pdf", 1L)

    @Test fun traySelectsDeselectsAndStopsAtNine() {
        var items = emptyList<PendingAttachment>()
        for (i in 0 until AttachTray.LIMIT) {
            val t = AttachTray.toggle(items, photo(i))
            assertFalse(t.full)
            items = t.items
        }
        val full = AttachTray.toggle(items, photo(99))
        assertTrue(full.full)
        assertEquals(items, full.items)
        // Cancel一张后又能选
        items = AttachTray.toggle(items, photo(3)).items
        assertEquals(AttachTray.LIMIT - 1, items.size)
        assertNull(AttachTray.order(items, "content://m/3"))
        assertEquals(4, AttachTray.order(items, "content://m/4"))
        assertFalse(AttachTray.toggle(items, photo(99)).full)
    }

    @Test fun trayAddSkipsDuplicatesAndCountsWhatDidNotFit() {
        val (items, dropped) = AttachTray.add(listOf(photo(0)), listOf(photo(0), file) + (1..9).map(::photo))
        assertEquals(AttachTray.LIMIT, items.size)
        assertEquals(listOf("content://m/0", "content://f/1"), items.take(2).map { it.uri })
        assertEquals(2, dropped)
        // Photo的序号只数Photo
        assertEquals(2, AttachTray.order(items, "content://m/1"))
        assertNull(AttachTray.order(items, "content://f/1"))
        assertFalse(file.photo)
        assertTrue(photo(1).photo)
    }

    @Test fun sendNeedsWordsOrAttachmentsAndNotWhileCopying() {
        assertFalse(AttachTray.canSend(" ", emptyList(), importing = false))
        assertFalse(AttachTray.canSend("  ", emptyList(), importing = false))
        assertTrue(AttachTray.canSend("hi", emptyList(), importing = false))
        assertTrue(AttachTray.canSend(" ", listOf(file), importing = false))
        assertFalse(AttachTray.canSend("hi", listOf(file), importing = true))
    }
}

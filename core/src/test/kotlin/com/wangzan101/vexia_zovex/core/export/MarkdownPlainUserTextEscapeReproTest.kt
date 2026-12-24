package com.wangzan101.vexia_zovex.core.export

import com.wangzan101.vexia_zovex.core.export.markdown.MarkdownExportBackend
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/**
 * User正文的字面Text整段经 [MarkdownExportBackend] 写进Export的 .md 时,
 * Line start的 -", "+", "N.", "N) 与成对 ~~", "整行 === 曾被原样放行,
 * 被渲染器解释成None序/有序列表", "Delete线和 setext Title,ExportFiles与Conversations原文不符。
 */
class MarkdownPlainUserTextEscapeReproTest {
    @Test fun userLiteralListMarkersStrikethroughAndSetextSurviveEscaped() = kotlinx.coroutines.runBlocking {
        val userText = "- Up午 9 点开会\n+ 备选Time\n1. 第一条\n2) 第二条\n~~划线Text~~\nTitle行\n===\n  - 缩进列表\n  1. 缩进有序\n   ===\n  \n- 空行后列表"
        val document = ExportDocument(
            meta = ExportMeta("c1", "Title", 1_000L, "test", "en"),
            blocks = listOf(
                ExportBlock.UserMessage(ExportIds.user(0), userText, null, null, emptyList(), emptyList(), null),
            ),
            assets = emptyList(),
        )
        val root = createTempDir()
        try {
            MarkdownExportBackend().render(document, Reader, DirectoryExportSink(root)) {}
            val text = File(root, "document.md").readText()
            assertTrue("User正文应出NowExportFiles里", text.contains("Up午 9 点开会"))
            val lines = text.lines()
            assertTrue("Line start - 应转义为 \\-,实际:$lines", lines.any { it == "\\- Up午 9 点开会" })
            assertTrue("Line start + 应转义为 \\+", lines.any { it == "\\+ 备选Time" })
            assertTrue("Line start 1. 应转义句点", lines.any { it == "1\\. 第一条" })
            assertTrue("Line start 2) 应转义Right括号", lines.any { it == "2\\) 第二条" })
            assertTrue("成对 ~~ 应转义为 \\~\\~", lines.any { it == "\\~\\~划线Text\\~\\~" })
            assertTrue("整行 ===(setext Down划线)应转义", lines.any { it == "\\===" })
            assertFalse("Line start - 不应原样写成None序列表", lines.any { it.startsWith("- Up午") })
            assertFalse("Line start + 不应原样写成None序列表", lines.any { it.startsWith("+ 备选") })
            assertFalse("N. 行不应原样写成有序列表", lines.any { it == "1. 第一条" })
            assertFalse("N) 行不应原样写成有序列表", lines.any { it == "2) 第二条" })
            assertFalse("~~ 不应原样保留", lines.any { it == "~~划线Text~~" })
            assertFalse("=== 不应原样保留", lines.any { it == "===" })
            assertTrue("1–3 空格缩进的 - 也应转义", lines.any { it == "  \\- 缩进列表" })
            assertTrue("1–3 空格缩进的 N. 也应转义", lines.any { it == "  1\\. 缩进有序" })
            assertTrue("1–3 空格缩进的 === 也应转义", lines.any { it == "   \\===" })
            assertTrue("缩进空行后仍应Speech inputNewLine start", lines.any { it == "\\- 空行后列表" })
        } finally {
            root.deleteRecursively()
        }
    }

    private object Reader : ExportAssetReader {
        override suspend fun open(asset: ExportAsset): InputStream = ByteArrayInputStream(ByteArray(0))
    }
}

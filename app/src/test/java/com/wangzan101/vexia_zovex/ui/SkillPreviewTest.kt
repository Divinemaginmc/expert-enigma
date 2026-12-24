package com.wangzan101.vexia_zovex.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import com.wangzan101.vexia_zovex.skills.ui.readingSections
import com.wangzan101.vexia_zovex.skills.ui.skillPreviewBody

class SkillPreviewTest {
    @Test fun railSkillDisplaysItsMarkdownBodyWithoutTheFileHeader() {
        val body = "## 入口\n- 用 `phone_launch_app` Open铁路 <参数>。\n\n## 步骤\n1. Choose**出发Date**。"
        val document = "\uFEFF---\nname: train-fare\ndisplay: 查车次\n---\n$body".replace("\n", "\r\n")
        assertEquals(body, skillPreviewBody(document))
        val blocks = MarkdownModel.parse(skillPreviewBody(document))
        assertEquals(listOf("入口", "步骤"), blocks.filterIsInstance<MdBlock.Heading>().map { it.text.text })
        assertEquals(listOf(null, 1), blocks.filterIsInstance<MdBlock.ListBlock>().map { it.start })
    }

    @Test fun sectionLayoutKeepsPreambleNestedHeadingsAndFencedText() {
        val blocks = MarkdownModel.parse("前言\n\n## 步骤\n3. 从第三步From\n\n### 补充\n\n```md\n## 示例Title\n```\n\n## Until")
        val sections = readingSections(blocks)
        assertEquals(listOf(null, "步骤", "Until"), sections.map { it.title?.text?.text })
        assertEquals(3, (sections[1].blocks.first() as MdBlock.ListBlock).start)
        assertEquals(blocks, sections.flatMap { listOfNotNull(it.title) + it.blocks })
    }

    @Test fun plainMarkdownAndIncompleteFilesDoNotLoseText() {
        for (text in listOf("---\n普通段落\n---\n结尾", "---\nname: train-fare", "普通段落", "---\nname: train-fare\n---")) {
            assertEquals(text, skillPreviewBody(text))
        }
    }
}

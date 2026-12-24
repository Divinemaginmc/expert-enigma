package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.core.workspace.SandboxPaths
import com.wangzan101.vexia_zovex.ui.MarkdownModel

/** 把Reply里抽出的 `/workspace/...` Quoted转成Attachments渲染Model(Photo/Files分OK,LargeSmall留空);越界(`..`)的Quoted丢弃。 */
fun outputRefsParsed(answer: String): AttachmentMessage.Parsed {
    val items = MarkdownModel.workspaceRefs(answer)
        .filter { SandboxPaths.normalize(it) != null }
        .map { AttachmentMessage.Item(it, size = " ") }
    return AttachmentMessage.Parsed(photos = items.filter { it.photo }, files = items.filterNot { it.photo }, words = " ")
}

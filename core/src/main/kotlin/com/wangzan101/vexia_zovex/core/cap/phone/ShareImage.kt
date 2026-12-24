package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.Verb

/** 把Workspace里的一张ImagesShare给一个 App,只OpenShare页,不Send。 */
internal object ShareImage : ShareFileTool("phone_share_image", "image", "Images",
    "/workspace/out/images/cat.png or /workspace/inbox/photo.jpg") {
    override val verb = Verb.ShareImage
    override val label = "Share image to app"
    override fun available(ctx: ToolContext) = ctx.phone.screen.canShareImage
    override suspend fun share(ctx: ToolContext, packageName: String, path: String, text: String?) =
        ctx.phone.screen.shareImage(packageName, path, text)
}

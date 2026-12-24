package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.Verb

/** 把WorkspaceVideoShare给一个 App,只OpenShare页,不Send。 */
internal object ShareVideo : ShareFileTool("phone_share_video", "video", "Video", "/workspace/out/video/clip.mp4") {
    override val verb = Verb.ShareVideo
    override val label = "Share video to app"
    override fun available(ctx: ToolContext) = ctx.phone.screen.canShareVideo
    override suspend fun share(ctx: ToolContext, packageName: String, path: String, text: String?) =
        ctx.phone.screen.shareVideo(packageName, path, text)
}

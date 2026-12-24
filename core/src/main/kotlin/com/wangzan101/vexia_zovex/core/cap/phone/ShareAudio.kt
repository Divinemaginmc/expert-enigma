package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.Verb

/** 把一个WorkspaceAudioShare给一个 App,只OpenShare页,不Send。 */
internal object ShareAudio : ShareFileTool("phone_share_audio", "audio", "Audio", "/workspace/out/audio/line.wav") {
    override val verb = Verb.ShareAudio
    override val label = "Share audio to app"
    override fun available(ctx: ToolContext) = ctx.phone.screen.canShareAudio
    override suspend fun share(ctx: ToolContext, packageName: String, path: String, text: String?) =
        ctx.phone.screen.shareAudio(packageName, path, text)
}

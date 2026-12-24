package com.wangzan101.vexia_zovex.core.cap.image

import com.wangzan101.vexia_zovex.core.tool.AgentTool

/** Images一组:花一次钱Generate/Change图", "把Workspace里的图存进Photos。Save的Tools只在UserAllow时提供。 */
internal object ImageGroup {
    /** All声明(不认识本任务的开关);给 knownTools", "Run records认Name用。 */
    val tools: List<AgentTool> = listOf(ImageGenerate, ImageEdit, ImageSave(ask = true))

    /** 本任务实际给的Tools:Save没Open时连声明都不发。 */
    fun forTask(saveEnabled: Boolean, askBeforeSave: Boolean): List<AgentTool> = buildList {
        add(ImageGenerate)
        add(ImageEdit)
        if (saveEnabled) add(ImageSave(askBeforeSave))
    }
}

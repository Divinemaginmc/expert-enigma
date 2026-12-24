package com.wangzan101.vexia_zovex.core.cap.video

import com.wangzan101.vexia_zovex.core.tool.AgentTool

internal object VideoGroup {
    val tools: List<AgentTool> = listOf(VideoFrames, VideoInfoTool, VideoSave, VideoGenerate)
}

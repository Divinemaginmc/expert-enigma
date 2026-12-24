package com.wangzan101.vexia_zovex.core.cap.transcribe

import com.wangzan101.vexia_zovex.core.tool.AgentTool

internal object TranscribeGroup {
    val tools: List<AgentTool> = listOf(AudioTranscribe)
}

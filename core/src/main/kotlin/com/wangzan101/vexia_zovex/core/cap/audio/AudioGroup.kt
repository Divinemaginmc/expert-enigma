package com.wangzan101.vexia_zovex.core.cap.audio

import com.wangzan101.vexia_zovex.core.tool.AgentTool

/** Audio一组:合成一段话成Files", "把WorkspaceAudio存进音乐库", "让 Vexia Zovex 主动Speak一句。Save/Talk只在UserAllow时提供。 */
internal object AudioGroup {
    val tools: List<AgentTool> = listOf(AudioGenerate, AudioSave(ask = true), Speak)

    fun forTask(saveEnabled: Boolean, askBeforeSave: Boolean, speakTool: Boolean): List<AgentTool> = buildList {
        add(AudioGenerate)
        if (speakTool) add(Speak)
        if (saveEnabled) add(AudioSave(askBeforeSave))
    }
}

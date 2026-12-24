package com.wangzan101.vexia_zovex.assist

import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.wangzan101.vexia_zovex.assistant.AssistantSession

/** 系统每叫出一次Default数字助理就来要一个会话;界面和逻辑都在 [AssistantSession]。清单里的全名不能Change。 */
class VexiaZovexVoiceSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistantSession(this)
}

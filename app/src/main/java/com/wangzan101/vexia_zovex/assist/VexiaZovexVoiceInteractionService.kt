package com.wangzan101.vexia_zovex.assist

import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession

/**
 * 让 Vexia Zovex 能被选成安卓的Default数字助理(系统Settings › DefaultApply › 数字助理)。选Up以后系统一直绑着它;UserLong-pressing电源键 / 主屏幕键", "
 * 从底角Up滑时,系统按 `res/xml/voice_interaction.xml` 开一次会话([VexiaZovexVoiceSessionService])。
 * 系统Change走 `ACTION_ASSIST` 启动界面时([VexiaZovexAssistActivity]),借这里还绑着的实例照样开会话。
 * 清单里登记的全名不能Change(系统Settings里存着它)。
 */
class VexiaZovexVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        active = this
    }

    override fun onShutdown() {
        if (active === this) active = null
        super.onShutdown()
    }

    companion object {
        @Volatile private var active: VexiaZovexVoiceInteractionService? = null

        /** 系统正绑着 Vexia Zovex 当Voice交互Server时开一次助手会话,和Long-pressing电源键同一个面板;没绑着Back false。 */
        fun showSession(): Boolean {
            val service = active ?: return false
            return runCatching {
                service.showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
            }.isSuccess
        }
    }
}

package com.wangzan101.vexia_zovex.assist

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.wangzan101.vexia_zovex.ui.MainActivity

/**
 * 系统按 `ACTION_ASSIST` / `VOICE_COMMAND` 找助手界面时落到这里(电源键", "助手键", "蓝牙耳机Press key,以及不把Voice交互Server交给 Vexia Zovex", "
 * 只按 Activity 启动助手的系统)。Vexia Zovex 正被系统绑着当Voice交互Server时开和Long-pressing电源键同一个助手面板,否则Open Vexia Zovex。
 * 清单里登记的全名不能Change。
 */
class VexiaZovexAssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!VexiaZovexVoiceInteractionService.showSession()) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}

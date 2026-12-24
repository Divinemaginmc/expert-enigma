package com.wangzan101.vexia_zovex.assist

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * 占位的Speech inputServer:安卓要求Default数字助理同时登记一个Speech inputServer,才把它列进可选的助理。Vexia Zovex 不替别的 App 做Speech input,
 * 来了请求马Up报错;Vexia Zovex 自己的Voice inputNone它(见 `voice/SystemSpeech.kt`:挑Speech inputServer时Skipped Vexia Zovex 自己)。
 * 清单里的全名不能Change。
 */
class VexiaZovexRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback) {
        runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
    }

    override fun onStopListening(listener: Callback) = Unit

    override fun onCancel(listener: Callback) = Unit
}

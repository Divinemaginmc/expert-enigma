package com.wangzan101.vexia_zovex.voice.model.adapters

import android.content.Context
import com.wangzan101.vexia_zovex.core.model.TtsCapabilities
import com.wangzan101.vexia_zovex.core.model.TtsModel
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.voice.AndroidSystemTtsEngine
import com.wangzan101.vexia_zovex.voice.SystemTtsEngine
import com.wangzan101.vexia_zovex.voice.SystemTtsModel
import com.wangzan101.vexia_zovex.voice.model.ResolvedVoiceModel
import com.wangzan101.vexia_zovex.voice.model.TtsProtocol
import com.wangzan101.vexia_zovex.voice.model.VoiceCapability
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import java.io.File

/**
 * Built in Android system TTS:一次合成一个完整 WAV,非流式,Capabilities声明不交给Cloud端or第二套Play路径。
 * 用哪个引擎看绑定里的 [com.wangzan101.vexia_zovex.voice.model.TtsBinding.engine](空 = PhoneDefault引擎)。
 */
class AndroidSystemTtsAdapter(
    private val engineFactory: (context: Context, enginePackage: String?) -> SystemTtsEngine =
        { context, enginePackage -> AndroidSystemTtsEngine(context, enginePackage) },
) : TtsAdapter {
    override val protocol = TtsProtocol.AndroidSystem

    override fun create(context: Context, model: ResolvedVoiceModel, capabilities: TtsCapabilities): TtsModel {
        val binding = model.model.tts ?: throw VoiceModelError.Unsupported(VoiceCapability.TTS)
        if (binding.protocol != protocol) throw VoiceModelError.Unsupported(VoiceCapability.TTS, binding.protocol.name)
        val app = context.applicationContext
        val engine = binding.engine.trim().ifEmpty { null }
        return SystemTtsModel(
            context = app,
            engineFactory = { engineFactory(it, engine) },
            resolvedLanguage = { AppLanguage.resolved(app) },
            outputDir = { File(app.cacheDir, "voice") },
            maxChars = capabilities.maxChars,
        )
    }
}

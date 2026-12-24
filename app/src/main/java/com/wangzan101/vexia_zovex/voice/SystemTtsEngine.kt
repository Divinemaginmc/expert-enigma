package com.wangzan101.vexia_zovex.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale

/** 按Name设Voice的结果:用Up了", "这个引擎None这个Voice(orVoiceData没装)", "引擎Error。 */
enum class SystemVoiceResult { Applied, NotOffered, Failed }

/**
 * 系统 [TextToSpeech] 的一次性门面。每个合成ActionsNew一个引擎", "用完即 [shutdown]，
 * 所以这里把引擎做成可注入的API type:JVM Test用一个假引擎驱动合成Status机,真机才碰 [TextToSpeech]。
 * API type只用 JVM 类型(Locale/File/函数),回调是普通的 lambda,不在API type里出现 Android 监Listen器。
 */
interface SystemTtsEngine {
    /** 异步初始化;Done后回调一次 [onInit](TextToSpeech.SUCCESS or TextToSpeech.ERROR)。 */
    fun init(onInit: (status: Int) -> Unit)

    /** Back TextToSpeech.LANG_AVAILABLE / LANG_MISSING_DATA / LANG_NOT_SUPPORTED。 */
    fun setLanguage(locale: Locale): Int

    fun setSpeechRate(rate: Float): Int

    /** 按 [android.speech.tts.Voice.getName] 设Voice。 */
    fun setVoice(voiceName: String): SystemVoiceResult

    /** 注册合成进度回调;[onError] 只带 utteranceId,错误码由真实引擎自行归一。 */
    fun setOnUtteranceProgressListener(onDone: (utteranceId: String) -> Unit, onError: (utteranceId: String) -> Unit)

    /** 合成到 [file];Back TextToSpeech.SUCCESS or TextToSpeech.ERROR。 */
    fun synthesizeToFile(text: String, file: File, utteranceId: String): Int

    fun stop()

    fun shutdown()
}

/**
 * 真实实现:每个实例持有自己的 [TextToSpeech],Calls方保证一次合成用完即关。
 * [enginePackage] 为空用Phone的Default引擎;指定的引擎没装时 [TextToSpeech] 自己会连Default引擎,
 * 连Up了却初始化Error时这里再退回Default引擎试一次。
 */
class AndroidSystemTtsEngine(
    context: Context,
    private val enginePackage: String? = null,
) : SystemTtsEngine {
    private val context = context.applicationContext
    private var tts: TextToSpeech? = null

    override fun init(onInit: (status: Int) -> Unit) {
        val engine = enginePackage?.takeIf { it.isNotBlank() }
        if (engine == null) {
            tts = TextToSpeech(context) { status -> onInit(status) }
            return
        }
        tts = TextToSpeech(context, { status ->
            if (status == TextToSpeech.SUCCESS) {
                onInit(status)
            } else {
                runCatching { tts?.shutdown() }
                tts = TextToSpeech(context) { fallback -> onInit(fallback) }
            }
        }, engine)
    }

    override fun setLanguage(locale: Locale): Int = tts?.setLanguage(locale) ?: TextToSpeech.ERROR

    override fun setVoice(voiceName: String): SystemVoiceResult {
        val t = tts ?: return SystemVoiceResult.Failed
        return try {
            val voice = t.voices?.firstOrNull { it.name == voiceName && !it.notInstalled() }
                ?: return SystemVoiceResult.NotOffered
            if (t.setVoice(voice) == TextToSpeech.SUCCESS) SystemVoiceResult.Applied else SystemVoiceResult.Failed
        } catch (e: RuntimeException) {
            // 引擎进程死掉时 getVoices/setVoice 可能直接抛
            SystemVoiceResult.Failed
        }
    }

    override fun setSpeechRate(rate: Float): Int = tts?.setSpeechRate(rate) ?: TextToSpeech.ERROR

    override fun setOnUtteranceProgressListener(onDone: (String) -> Unit, onError: (String) -> Unit) {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) = onDone(utteranceId)
            override fun onError(utteranceId: String) = onError(utteranceId)
            override fun onError(utteranceId: String, errorCode: Int) = onError(utteranceId)
        })
    }

    override fun synthesizeToFile(text: String, file: File, utteranceId: String): Int =
        tts?.synthesizeToFile(text, null, file, utteranceId) ?: TextToSpeech.ERROR

    override fun stop() {
        runCatching { tts?.stop() }
    }

    override fun shutdown() {
        runCatching { tts?.shutdown() }
        tts = null
    }
}

/** 引擎Speak这个Voice的Data还没Download到PhoneUp。 */
internal fun android.speech.tts.Voice.notInstalled(): Boolean =
    features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true

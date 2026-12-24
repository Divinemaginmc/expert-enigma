package com.wangzan101.vexia_zovex.voice

/**
 * None手指按着的Talk(TappingFrom,如胶囊扇形的「Talk」", "Reading the screen的「Talk」", "助手面板点Microphone)按音量判断Speak完了None。
 * PhoneSpeech input自己会断句,Speak完就给结果;本机Voice packs", "Providers整段转写", "流式Speech input都不会自己停,None这一层就会一直录到封顶。
 *
 * 喂 [SpeechEvent.Level] 的音量(0..1,和波形同一个刻度)。Listen到过Talk(音量到 [speechLevel])之后,
 * 连续 [silenceMs] 都Low于 [quietLevel] 就算Speak完;一直没Listen到Talk,[noSpeechMs] 后也停(交出去的是空的,界面Speak没Listen清)。
 * 只在主线程用。
 */
class SpeechEndDetector(
    private val speechLevel: Float = SPEECH_LEVEL,
    private val quietLevel: Float = QUIET_LEVEL,
    private val silenceMs: Long = SILENCE_MS,
    private val noSpeechMs: Long = NO_SPEECH_MS,
) {
    private var startedAt = -1L
    private var heard = false
    private var quietSince = -1L

    /** 收到一个音量;Back true 表示这段话Speak完了,该收尾。 */
    fun onLevel(level: Float, now: Long): Boolean {
        if (startedAt < 0) startedAt = now
        if (level >= speechLevel) {
            heard = true
            quietSince = -1L
            return false
        }
        if (!heard) return now - startedAt >= noSpeechMs
        if (level >= quietLevel) {
            quietSince = -1L
            return false
        }
        if (quietSince < 0) quietSince = now
        return now - quietSince >= silenceMs
    }

    companion object {
        const val SPEECH_LEVEL = 0.08f
        const val QUIET_LEVEL = 0.05f
        const val SILENCE_MS = 1_500L
        const val NO_SPEECH_MS = 8_000L
    }
}

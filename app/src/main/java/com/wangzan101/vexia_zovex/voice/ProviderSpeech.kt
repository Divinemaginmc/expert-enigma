package com.wangzan101.vexia_zovex.voice

import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 录音器的最SmallAPI type:[PcmRecorder] 实现它,TestUse成假的。 */
interface Recorder {
    val level: StateFlow<Float>
    fun start(): Boolean
    fun stop(): ShortArray
    fun cancel()
}

/**
 * Providers那条路:按着时录音", "只发 [SpeechEvent.Level];松开后发 [SpeechEvent.Converting],
 * 把整段录音交给 [transcribe](WAV 进", "Text出,Error抛 [ModelError]),给出 Final or Failed(Provider)。
 * 构造时就From录;录音不足 [MIN_MS] 当没Listen清,不去调Providers。
 * 转写最多等 [timeoutMs](Default [TRANSCRIBE_TIMEOUT_MS]),超时当网络不通给 Failed(Network),界面不会一直转圈。
 */
class ProviderSpeech(
    private val recorder: Recorder,
    private val transcribe: suspend (wav: ByteArray) -> String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val timeoutMs: Long = TRANSCRIBE_TIMEOUT_MS,
) : SpeechSession {
    private val out = SessionEvents()
    override val events: Flow<SpeechEvent> = out.flow
    override val live = false

    private var levels: Job? = null
    private var work: Job? = null
    private var released = false

    init {
        if (!recorder.start()) {
            out.finish(SpeechEvent.Failed(SpeechFailure.MicUnavailable))
        } else {
            levels = scope.launch { recorder.level.collect { out.send(SpeechEvent.Level(it)) } }
        }
    }

    @Synchronized
    override fun release() {
        if (released || out.finished || out.cancelled) return
        released = true
        levels?.cancel()
        // stop 会等读循环退出(短暂阻塞),放到Background线程,别卡住主线程
        work = scope.launch {
            val pcm = recorder.stop()
            if (pcm.size < Wav.RATE * MIN_MS / 1000) {
                out.finish(SpeechEvent.Final(" "))
                return@launch
            }
            out.send(SpeechEvent.Converting)
            val wav = Wav.encode(pcm)
            // Connection一直不回(客户端只有很长的读超时", "None整体超时):到点就不等了。
            // Error在超时块里面就接住,原样的错误交出去(不跨协程边界,不会被Use成拷贝)
            val result = withTimeoutOrNull(timeoutMs) {
                try {
                    SpeechEvent.Final(transcribe(wav))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ModelError) {
                    SpeechEvent.Failed(SpeechFailure.Provider(e))
                } catch (e: VoiceModelError) {
                    // Voice层自己的分类(本机Voice packs没装", "本机Speech inputError……)原样交给界面,不Package成「Reply解析不了」
                    SpeechEvent.Failed(SpeechFailure.Provider(e))
                } catch (e: Exception) {
                    SpeechEvent.Failed(SpeechFailure.Provider(ModelError.BadResponse(e.message.orEmpty(), e)))
                }
            } ?: SpeechEvent.Failed(SpeechFailure.Network)
            out.finish(result)
        }
    }

    @Synchronized
    override fun cancel() {
        if (!out.cancel()) return
        levels?.cancel()
        work?.cancel()
        recorder.cancel()
    }

    companion object {
        /** 比这短的录音多半是误触,直接当没Listen清。 */
        const val MIN_MS = 500

        /** 松开后等Providers转写的Up限;一段最多 60 秒的录音,Works几秒内转OK。 */
        const val TRANSCRIBE_TIMEOUT_MS = 30_000L
    }
}

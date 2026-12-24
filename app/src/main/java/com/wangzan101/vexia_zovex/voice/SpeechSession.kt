package com.wangzan101.vexia_zovex.voice

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * 一次Hold to talk的会话,两种引擎(PhoneSpeech input", "Providers转写)对界面长一个样:
 * 界面只收 [events]", "在松开时调 [release]", "在Cancel时调 [cancel],None管背后是哪种引擎。
 */
sealed interface SpeechEvent {
    /** 0..1,画波形。 */
    data class Level(val value: Float) : SpeechEvent

    /** 到此刻Listen到的全文:[tail] 是末尾还可能变的几个字,其余是 [stable]。 */
    data class Partial(val stable: String, val tail: String) : SpeechEvent

    /** Providers:松开后在转。 */
    data object Converting : SpeechEvent

    /** 最终Text;空串 = 没Listen清。 */
    data class Final(val text: String) : SpeechEvent

    data class Failed(val why: SpeechFailure) : SpeechEvent
}

sealed interface SpeechFailure {
    data object NoPermission : SpeechFailure
    data object Busy : SpeechFailure
    data object Network : SpeechFailure
    /** 本机录音器起不来(Providers转写用的录音):可能被别的Apply占着;Speech inputServer初始化Error另行Speak明。 */
    data object MicUnavailable : SpeechFailure
    /**
     * Speech inputServer报录音Error(ERROR_AUDIO):录音Permissions给了也可能录不到,例如系统的MicrophoneUse总开关关着,
     * or系统Permissions管理里单独关掉了Microphone。界面据此Speak明该去哪里看。
     */
    data object AudioError : SpeechFailure
    /**
     * Speech inputServerSpeakNonePermissions,而且查得出来是它自己(另一个Apply)None录音Permissions,不是 Vexia Zovex None(见 [SpeechServiceMic])。
     * 界面据此Speak明,并带User去那个Apply的Settings页。
     */
    data class ServiceNoPermission(val service: SpeechServiceTarget) : SpeechFailure
    data class Provider(val error: Exception) : SpeechFailure
    data class Unavailable(val why: SpeechEngineSpec.Why) : SpeechFailure
}

interface SpeechSession {
    /** 只给一个收集者;每个事件只送一次,[SpeechEvent.Final]/[SpeechEvent.Failed] 之后or [cancel] 之后流就Until。 */
    val events: Flow<SpeechEvent>

    /** 能Text as you speak(系统", "原生流式 ASR 为 true,整段Files转写为 false)。 */
    val live: Boolean

    /**
     * 按住多久都行:边Speak边传", "不攒整段录音的流式Speech input,不受Hold to talk的 60 秒封顶,也不倒数。
     * Default false(PhoneSpeech input", "整段转写和其余引擎照旧封顶)。
     */
    val unlimited: Boolean get() = false

    /** 松开:收尾并给 Final。 */
    fun release()

    /** 丢掉;幂等。 */
    fun cancel()
}

/**
 * 会话的事件出口:None界缓冲,界面晚一点From收也不丢;Until事件Send后关Up。
 * Cancel时连同还没被收走的一起丢掉——User已经不要这次了,迟到的结果不该再冒出来。
 */
internal class SessionEvents {
    private val channel = Channel<SpeechEvent>(Channel.UNLIMITED)

    @Volatile
    var cancelled = false
        private set

    @Volatile
    var finished = false
        private set

    val flow: Flow<SpeechEvent> = channel.receiveAsFlow().filter { !cancelled }

    fun send(e: SpeechEvent) {
        if (!finished && !cancelled) channel.trySend(e)
    }

    /** 发Last一个事件并关Up;已经UntilorCancel了就什么都不做。Back这次是不是真的发了。 */
    @Synchronized
    fun finish(e: SpeechEvent): Boolean {
        if (finished || cancelled) return false
        finished = true
        channel.trySend(e)
        channel.close()
        return true
    }

    /** Back这次是不是第一次Cancel。 */
    @Synchronized
    fun cancel(): Boolean {
        if (cancelled) return false
        cancelled = true
        channel.close()
        return true
    }
}

/** 一From就用不了的会话(没Permissions", "引擎Unavailable):只发一个 Failed。 */
internal class FailedSession(why: SpeechFailure) : SpeechSession {
    private val out = SessionEvents().also { it.finish(SpeechEvent.Failed(why)) }
    override val events: Flow<SpeechEvent> = out.flow
    override val live = false
    override fun release() {}
    override fun cancel() { out.cancel() }
}

package com.wangzan101.vexia_zovex.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hold to talk的Status机:按Down", "Up滑CancelorSend now送", "松开", "到点收尾", "收会话的事件,算出界面此刻该Show什么。
 * 不碰界面也不碰手势,ConversationsInput栏和Floating capsule共用;会话由Calls方开OK再交进来([press]),
 * 事件由Calls方收了转进来([onEvent]),[tick] 由Calls方按住时Scheduled调(计时", "到 [maxMs] 收尾;会话不封顶时不收尾)。
 * 手还按着时会话自己先Until了(PhoneSpeech input一段Speak完不再重开", "Medium途Error但已Listen到字):结果先留着,
 * 等手指Leave再按那时的落点处理——停在CancelUp就丢掉,否则才交出去;这样不会在UserThinkCancel时把字Send去。
 * 只在一个线程(主线程)Up调。
 */
class HoldToTalk(private val clock: () -> Long, private val maxMs: Long = 60_000, private val minMs: Long = 500) {
    sealed interface State {
        data object Idle : State

        /**
         * 按着(or刚松开", "PhoneSpeech input还在收尾):[stable] 已经定Down的字,[tail] 末尾还可能变的几个字。
         * [ended]:手还按着,会话却已经Until", "结果留着等松开。
         * [sendArmed]:手指在「Let go to send」Up(Input框的「Listening」卡片里),松开后字Send now出", "不进Input框。
         * [unlimited]:这次不封顶(见 [SpeechSession.unlimited]),不倒数。
         */
        data class Listening(
            val stable: String,
            val tail: String,
            val level: Float,
            val elapsedMs: Long,
            val cancelArmed: Boolean,
            val live: Boolean,
            val ended: Boolean = false,
            val sendArmed: Boolean = false,
            val unlimited: Boolean = false,
        ) : State

        /** Providers:松开后在转Text。 */
        data object Converting : State

        /** 界面拿去填Input框([send] 时Send now出),然后 [reset]。 */
        data class Done(val text: String, val send: Boolean = false) : State

        /** null = 没Listen清(什么都没认出来,or按得太短)。 */
        data class Problem(val why: SpeechFailure?) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var session: SpeechSession? = null
    private var startedAt = 0L
    /** 已经松开(or到点)交给会话收尾;之后再松开", "再到点都不重复调。 */
    private var released = false
    /** 手还按着时会话已经给出的结果(Done or Problem(null)),等松开再交出去。 */
    private var pending: State? = null
    /** 松开时手指在「Let go to send」Up:之后到的最终结果Send now出。 */
    private var sendOnFinal = false

    fun press(session: SpeechSession) {
        // 还有Up一段没收完(很少见,例如Up一段还在转):User这次重New按,Up一段不要了
        this.session?.cancel()
        this.session = session
        startedAt = clock()
        released = false
        pending = null
        sendOnFinal = false
        _state.value = State.Listening(" ", " ", 0f, 0, cancelArmed = false, live = session.live, unlimited = session.unlimited)
    }

    /** 手指从按Down处往Move up了 [upPx];超过 [thresholdPx] 就是「松开Cancel」,移回来又Restore。 */
    fun drag(upPx: Float, thresholdPx: Float) = armCancel(upPx > thresholdPx)

    /** 手指此刻在不在「Cancel」Up;Floating capsule的落点不是Up滑距离,由它直接告诉这里。 */
    fun armCancel(armed: Boolean) = aim(cancel = armed, send = false)

    /** 手指此刻的落点:Cancel", "Send now送,or都不是(松开填进Input框)。两个不会同时为真,Cancel优先。 */
    fun aim(cancel: Boolean, send: Boolean) {
        val s = _state.value as? State.Listening ?: return
        if (released) return
        val sending = send && !cancel
        if (cancel != s.cancelArmed || sending != s.sendArmed) _state.value = s.copy(cancelArmed = cancel, sendArmed = sending)
    }

    fun release() {
        val s = _state.value as? State.Listening ?: return
        if (released) return
        val early = pending
        val current = session
        if (current == null && early == null) return
        when {
            s.cancelArmed -> {
                current?.cancel()
                session = null
                pending = null
                _state.value = State.Idle
            }
            // 按得太短多半是误触:不去转(Providers的还要花额度),当没Listen清
            clock() - startedAt < minMs -> {
                current?.cancel()
                session = null
                pending = null
                _state.value = State.Problem(null)
            }
            // 会话在手还按着时已经Until:Now才把留着的结果交出去
            early != null -> {
                pending = null
                _state.value = if (early is State.Done) early.copy(send = s.sendArmed) else early
            }
            current != null -> {
                released = true
                sendOnFinal = s.sendArmed
                current.release()
                // Providers的:录音器Stop要一Small会儿,Converting 事件才到;松开当Down就Show在转,免得Input框先闪回占位
                if (!s.live) _state.value = State.Converting
            }
        }
    }

    /** 按着时Scheduled调:UpdateTime taken;到 [maxMs] 当松开处理——录音到点会自己停", "不另外Notifications,不收尾字就丢了。 */
    fun tick() {
        val s = _state.value as? State.Listening ?: return
        if (released || (session == null && pending == null)) return
        val elapsed = clock() - startedAt
        if (!s.unlimited && elapsed >= maxMs) {
            _state.value = s.copy(elapsedMs = maxMs)
            release()
        } else if (elapsed != s.elapsedMs) {
            _state.value = s.copy(elapsedMs = elapsed)
        }
    }

    fun onEvent(e: SpeechEvent) {
        if (session == null) return
        val now = _state.value
        when (e) {
            // 转Text以后Providers的引擎可能晚到一个音量:只Listening的时候才认
            is SpeechEvent.Level -> if (now is State.Listening) _state.value = now.copy(level = e.value)
            is SpeechEvent.Partial -> if (now is State.Listening) _state.value = now.copy(stable = e.stable, tail = e.tail)
            SpeechEvent.Converting -> _state.value = State.Converting
            is SpeechEvent.Final -> {
                session = null
                val text = e.text.trim()
                val result = if (text.isEmpty()) State.Problem(null) else State.Done(text, send = released && sendOnFinal)
                if (released || now !is State.Listening) {
                    _state.value = result
                } else {
                    // 手还按着:先留着,界面照旧ShowListen到的字;松开时停在CancelUp就丢掉,否则才交出去
                    pending = result
                    _state.value = now.copy(stable = text, tail = " ", level = 0f, ended = true)
                }
            }
            is SpeechEvent.Failed -> {
                session = null
                val result = State.Problem(e.why)
                // Error不必等松开(再按着也不会有字了);只有手停在CancelUp时先留着,松开在CancelUp就不再Notes
                if (!released && now is State.Listening && now.cancelArmed) {
                    pending = result
                    _state.value = now.copy(level = 0f, ended = true)
                } else {
                    _state.value = result
                }
            }
        }
    }

    /** Leave页面", "转屏", "App 到Background:丢掉这一段,回到平时。可以重复调。 */
    fun dispose() {
        session?.cancel()
        session = null
        released = false
        pending = null
        sendOnFinal = false
        _state.value = State.Idle
    }

    /** 界面用完了 [State.Done]/[State.Problem] 之后回到平时;还Listening", "在转时不动。 */
    fun reset() {
        val s = _state.value
        if (s is State.Done || s is State.Problem) _state.value = State.Idle
    }

    companion object {
        /**
         * Speak的话接在Input框已有的字后面:两边挨着的都是Medium日韩Textor全角标点时直接接Up,
         * 否则Medium间加一个空格(已有的字以空白结尾时不再加)。
         */
        fun join(existing: String, spoken: String): String {
            if (existing.isEmpty()) return spoken
            if (spoken.isEmpty()) return existing
            val left = existing.last()
            if (left.isWhitespace()) return existing + spoken
            return if (isCjk(left) && isCjk(spoken.first())) existing + spoken else "$existing $spoken"
        }

        private fun isCjk(ch: Char): Boolean {
            val block = Character.UnicodeBlock.of(ch)
            if (block == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION ||
                block == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
            ) return true
            return when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
                Character.UnicodeScript.HANGUL, Character.UnicodeScript.BOPOMOFO -> true
                else -> false
            }
        }
    }
}

package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.core.model.Pcm16
import android.media.MediaRecorder
import com.wangzan101.vexia_zovex.calls.CallInputPacer
import com.wangzan101.vexia_zovex.calls.CallPlaybackQueue
import com.wangzan101.vexia_zovex.calls.CallRealtimeSession
import com.wangzan101.vexia_zovex.calls.VolcRealtimeEvent
import com.wangzan101.vexia_zovex.calls.VolcRealtimeException
import com.wangzan101.vexia_zovex.calls.VolcRealtimeProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Call status机:显式枚举,任何时刻必居其一,None布尔拼接。 */
sealed interface VoiceCallState {
    data object Connecting : VoiceCallState
    data object MicCheck : VoiceCallState
    data class Active(val startedAt: Long) : VoiceCallState
    /** [idleMinutes] 只对 [EndReason.Idle] 有意义:静了几分钟挂的。 */
    data class Ended(val reason: EndReason, val idleMinutes: Int = 0) : VoiceCallState
    data class Failed(val error: VoiceCallError, val attempt: Int) : VoiceCallState
}

/**
 * 接通后这一刻轮到谁:Listen(等You开口/You在Speak)", "Think(YouSpeak完了,等Answer)", "Speak(Vexia Zovex 的Sound正在播)。
 * 只在 [VoiceCallState.Active] 里有意义;通话页据此给出「Listening / Thinking / Vexia Zovex 在Speak」。
 */
enum class VoiceCallTurn { Listening, Thinking, Speaking }

/** [Idle]:通话里OK一阵NoneNewContent(谁都没Talk", "没Type", "任务也没进展),到了Settings的时长Auto hang-up。 */
enum class EndReason { Hangup, Notification, IncomingCall, Idle, Background;

    /** 记进通话Records([com.wangzan101.vexia_zovex.chat.ConversationCall.endReason])的线UpValue。 */
    val wire: String get() = when (this) {
        Idle -> com.wangzan101.vexia_zovex.chat.ConversationCall.END_IDLE
        Hangup -> com.wangzan101.vexia_zovex.chat.ConversationCall.END_HANGUP
        else -> name.lowercase()
    }
}

enum class VoiceCallError { Auth, ModelUnavailable, ConnectTimeout, Disconnected, RateLimited, Provider, MicSilent, AudioFocus, Playback, Busy }

/**
 * Apply内RealtimeVoice call编排。一次接通的全链:等前台 RESUMED → Phone忙检测 → Audio焦点 → ConnectionRealtime会话 →
 * 开麦校验(VOICE_COMMUNICATION 初始化Error在编排层回退 MIC)→ 起播 → 本地两音Notes音 →
 * Cloud端问候语(每会话只播一次)→ Active。
 *
 * Active 后三路并行:事件消费(Down行Audio进 20 秒Up限的 [CallPlaybackQueue];barge-in 代次作废 + 硬件 flush;
 * 前台Tool calling凡带User原话的,先登记当轮转写再过安全闸)", "采集Up行(20ms 帧绝对 deadline pacing)", "静默Hang up(None总时长Up限,见 [idleMs])。
 * User插话只打断助手正在Speak的话,不碰Background任务。
 * 收尾幂等:Hang up/Until/Error统一走 finally 释放焦点", "采集", "Play与Realtime会话;外部Cancel不算Error。
 *
 * 安全闸([requestGate])每会话New", "跨Retry不Reset:callId 一次性要扛住重连重放。
 */
class VoiceCallSession(
    private val scope: CoroutineScope,
    private val audio: VoiceCallAudio,
    private val foregroundResumed: StateFlow<Boolean>,
    private val connect: suspend (attempt: Int) -> CallRealtimeSession,
    private val greeting: String,
    private val echoWindow: RingBuffer<String> = RingBuffer(ECHO_WINDOW_CAPACITY_CHARS),
    private val requestGate: VoiceCallRequest = VoiceCallRequest(echoWindow),
    /** Model调的前台Tools(带原话的已过安全闸,原话Use成放行的当轮转写);装配方执行后用同一 callId 回结果。 */
    private val onDeskCall: (callId: String, name: String, args: JsonObject) -> Unit = { _, _, _ -> },
    /** Provider cancelled calls that must not continue running or report results. */
    private val onDeskCallCancellation: (callIds: Set<String>) -> Unit = {},
    /** 打的字会话接不了(Realtime会话不收Text)时交给装配方直接派单,结果在本地Show。 */
    private val onTypedText: (text: String) -> Unit = {},
    private val onUserTranscript: (text: String, isFinal: Boolean) -> Unit = { _, _ -> },
    private val onAssistantTranscript: (text: String, isFinal: Boolean) -> Unit = { _, _ -> },
    /** 助手这一轮到目前为止的Text(逐段累积),供通话页RealtimeShow;落定仍走 [onAssistantTranscript]。 */
    private val onAssistantDraft: (text: String) -> Unit = {},
    /**
     * 通话里多久NoneNewContent就Hang up;null 不Automatic挂。NewContent:You开口(Speak到一半也算)", "Type", "Vexia Zovex Talk", "任务有进展([onActivity])。
     * 到点前 [IDLE_WARNING_MS] 先问一句还在不在:能让Model接着回话的会话交 [idleCue] 由它转述,不能的照念 [idleLine];
     * 这句提醒本身不算NewContent。
     */
    private val idleMs: Long? = DEFAULT_IDLE_MS,
    private val idleCue: String = " ",
    private val idleLine: String = " ",
    private val resumedTimeoutMs: Long = RESUMED_TIMEOUT_MS,
    private val micCheckTimeoutMs: Long = MIC_CHECK_TIMEOUT_MS,
    private val clockNanos: () -> Long = System::nanoTime,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<VoiceCallState>(VoiceCallState.Connecting)
    val state: StateFlow<VoiceCallState> = _state
    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel
    private val _speakerLevel = MutableStateFlow(0f)
    val speakerLevel: StateFlow<Float> = _speakerLevel
    private val _turn = MutableStateFlow(VoiceCallTurn.Listening)
    val turn: StateFlow<VoiceCallTurn> = _turn
    private val _muted = MutableStateFlow(false)

    /** Mute:Microphone照常采集,Up行Change送Mute帧(保持节奏,Server端只当You没Talk),电平归零。跨Retry保留。 */
    val muted: StateFlow<Boolean> = _muted

    /** Recent一次真正写进Play轨的Cloud端Audio时刻(clockNanos);PlayStop一阵后轮回到Listen。 */
    @Volatile private var lastSpokeNanos = 0L

    /** Recent一次有NewContent的时刻(clockNanos);静默计时从这里算。 */
    @Volatile private var lastActivityNanos = 0L

    /** 进入「Thinking」的时刻(clockNanos);Model每吐一个字", "出一块Audioor再调一次Tools就Reset,超过 [THINKING_TIMEOUT_MS] 没动静算断连。 */
    @Volatile private var thinkingSinceNanos = 0L

    // Standard通话收到Text后会先InterruptUp一轮播报。收到NewAudio前，旧Play不能Until这次Wait。
    private var waitingForTypedReply = false

    /** 已经问过「还在吗」", "还没等到Youor任务的New动静:这期间 Vexia Zovex 自己Speak的话不重New计时(那就是在念提醒)。 */
    @Volatile private var idleWarned = false

    private val lock = Any()
    private var runJob: Job? = null
    private var terminal = false
    private var retryScheduled = false
    private var greeted = false

    init {
        startAttempt(1)
    }

    fun hangup() = end(EndReason.Hangup)

    /** 通话外来的NewContent(派出去的任务有了进展):静默计时重来。 */
    fun onActivity() = markActivity(fromVexiaZovex = false)

    private fun markActivity(fromVexiaZovex: Boolean) {
        if (fromVexiaZovex && idleWarned) return
        if (!fromVexiaZovex) idleWarned = false
        lastActivityNanos = clockNanos()
    }

    fun setMuted(muted: Boolean) {
        _muted.value = muted
        if (muted) _micLevel.value = 0f
    }

    /**
     * Reply已在本地Show(Type请求的结果只进转写/面板,Cloud端不会播报):不会再有Play把「Thinking」带回「Listening」,
     * 由装配方Show后告诉会话。正在播报时不动,播完自然回到Listen。
     */
    fun onLocalReply() {
        synchronized(lock) {
            waitingForTypedReply = false
            _turn.compareAndSet(VoiceCallTurn.Thinking, VoiceCallTurn.Listening)
        }
    }

    /** 此刻接通的会话;没接通时为 null。 */
    @Volatile private var live: CallRealtimeSession? = null

    /**
     * 通话面板的TextInput:Type与Talk同路——登记进转写(问),也登记成当轮转写(之后Model据此调Tools照样过闸)。
     * 会话能接Text(Standard模式)就当一句话交给它回;接不了(Realtime模式)就把这段字记成User亲述的原话,
     * 交给 [onTypedText] 直接派单。仅 Active 态受理,空白Ignore。
     */
    fun sendUserText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (_state.value !is VoiceCallState.Active) return
        markActivity(fromVexiaZovex = false)
        onUserTranscript(clean, true)
        beginThinking(typed = true)
        requestGate.onUserTranscript(clean, fromProvider = false)
        if (live?.sendUserText(clean) == true) return
        requestGate.acceptTyped(clean)
        onTypedText(clean)
    }

    /**
     * 终态转Use:已终态时再调是 no-op(收尾幂等)。唯一例外是 Failed → Ended:
     * Error后User不Retry", "直接Leave时通话页负责收场,前台Server据此收工;落了 Ended 后 retry 不再有效。
     */
    fun end(reason: EndReason) {
        val job = synchronized(lock) {
            if (terminal) {
                if (_state.value is VoiceCallState.Failed) _state.value = endedFor(reason)
                return
            }
            terminal = true
            _state.value = endedFor(reason)
            runJob
        }
        job?.cancel()
    }

    /**
     * 等Current这次尝试的收尾跑完(Hang up后仍有一路 finally:关Realtime会话", "停采集与Play)。
     * 页面销毁时先等它,Last一段转写才不会丢;不能在本会话自己的协程域里调(会自等)。
     */
    suspend fun awaitFinished() {
        val job = synchronized(lock) { runJob }
        job?.join()
    }

    /** 就地Retry:仅 Failed 态有效,attempt++ 后重跑整个Connection流程;安全闸与回声窗不Reset。 */
    fun retry() {
        val oldJob: Job?
        val attempt: Int
        synchronized(lock) {
            val failed = _state.value as? VoiceCallState.Failed ?: return
            if (!terminal || retryScheduled) return
            retryScheduled = true
            oldJob = runJob
            attempt = failed.attempt
        }
        val job = scope.launch {
            oldJob?.join() // 等Up一次尝试的收尾跑完再重New占AudioDevice
            runAttempt(attempt + 1)
        }
        synchronized(lock) { runJob = job }
    }

    private fun startAttempt(attempt: Int) {
        val job = scope.launch { runAttempt(attempt) }
        synchronized(lock) { runJob = job }
    }

    private fun fail(error: VoiceCallError, attempt: Int) {
        val job = synchronized(lock) {
            if (terminal) return
            terminal = true
            _state.value = VoiceCallState.Failed(error, attempt)
            runJob
        }
        job?.cancel()
    }

    private suspend fun runAttempt(attempt: Int) {
        var realtime: CallRealtimeSession? = null
        try {
            synchronized(lock) {
                retryScheduled = false
                // 启动竞速:Up一终态已被 end/hangup 落Down时,本次尝试直接Discard
                if (terminal && _state.value !is VoiceCallState.Failed) return
                terminal = false
                waitingForTypedReply = false
            }
            _state.value = VoiceCallState.Connecting
            _turn.value = VoiceCallTurn.Listening
            if (!awaitResumed()) {
                end(EndReason.Background)
                return
            }
            if (audio.isTelephonyBusy()) throw VoiceCallFailure(VoiceCallError.Busy)
            if (!audio.requestCallAudio()) throw VoiceCallFailure(VoiceCallError.AudioFocus)
            audio.onFocusLost = { fail(VoiceCallError.AudioFocus, attempt) }
            realtime = connect(attempt)
            _state.value = VoiceCallState.MicCheck
            startCaptureWithFallback()
            checkMic()
            if (!audio.startPlayback()) throw VoiceCallFailure(VoiceCallError.Playback)
            if (!realtime.setMuted(false)) throw VoiceCallFailure(VoiceCallError.Provider)
            playTone()
            greetOnce(realtime)
            _state.value = VoiceCallState.Active(nowMillis())
            live = realtime
            runActive(realtime)
        } catch (cancelled: CancellationException) {
            throw cancelled // 外部Cancel不是Error,终态由Cancel方决定
        } catch (failure: VoiceCallFailure) {
            fail(failure.error, attempt)
        } catch (error: VolcRealtimeException) {
            fail(error.kind.toVoiceCallError(), attempt)
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            fail(VoiceCallError.Provider, attempt)
        } finally {
            audio.onFocusLost = null
            live = null
            runCatching { realtime?.close() }
            audio.stopCapture()
            audio.stopPlayback()
            audio.abandonCallAudio()
            _micLevel.value = 0f
            _speakerLevel.value = 0f
        }
    }

    private suspend fun awaitResumed(): Boolean {
        if (foregroundResumed.value) return true
        return withTimeoutOrNull(resumedTimeoutMs) {
            foregroundResumed.first { it }
            true
        } ?: false
    }

    /** VOICE_COMMUNICATION 触发平台 AEC/NS;初始化Error的回退链放在编排层,不放采集实现里。 */
    private fun startCaptureWithFallback() {
        if (audio.startCapture(MediaRecorder.AudioSource.VOICE_COMMUNICATION)) return
        if (audio.startCapture(MediaRecorder.AudioSource.MIC)) return
        throw VoiceCallFailure(VoiceCallError.MicSilent)
    }

    /**
     * 开麦校验:限时内要收到一块有Sound的Audio,且未被系统Mute。
     * 刚切进通话模式时不少Audio硬件会先给几块全零(预热),所以全零块Skipped", "只在整个窗口都没Sound时才判Error。
     */
    private suspend fun checkMic() {
        val heard = withTimeoutOrNull(micCheckTimeoutMs) {
            var chunk: ShortArray
            do {
                chunk = audio.captureChunks.receiveCatching().getOrNull()
                    ?: throw VoiceCallFailure(VoiceCallError.MicSilent)
                if (audio.micSilenced.value) throw VoiceCallFailure(VoiceCallError.MicSilent)
            } while (chunk.all { it == 0.toShort() })
            chunk
        } ?: throw VoiceCallFailure(VoiceCallError.MicSilent)
        _micLevel.value = levelOf(heard)
    }

    /** Notes音直接写Play轨,不进Play队列", "不计电平。 */
    private suspend fun playTone() {
        val tone = VoiceCallTone.connectTonePcm()
        try {
            audio.writePlayback(tone, tone.size)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            throw VoiceCallFailure(VoiceCallError.Playback)
        }
    }

    private fun greetOnce(realtime: CallRealtimeSession) {
        if (greeted || greeting.isBlank()) return
        if (!realtime.sendGreeting(greeting)) throw VoiceCallFailure(VoiceCallError.Provider)
        echoWindow.append(greeting) // 问候语也是助手已SpeakContent,进回声窗
        greeted = true
    }

    private suspend fun runActive(realtime: CallRealtimeSession) {
        val queue = CallPlaybackQueue(realtime.playbackBufferBytes)
        try {
            coroutineScope {
                launch { writeLoop(queue) }
                launch { pumpMic(realtime) }
                launch { watchSpeaking() }
                launch { watchThinking() }
                idleMs?.let { limit -> launch { watchIdle(realtime, limit) } }
                // 系统通话(Incoming/Outgoing)会顶掉我们的通话:On a call轮询Audio模式,进来就以「Incoming」收场
                launch {
                    while (true) {
                        delay(PHONE_CALL_POLL_MS)
                        if (audio.isTelephonyBusy()) {
                            end(EndReason.IncomingCall)
                            return@launch
                        }
                    }
                }
                readEvents(realtime, queue)
            }
        } finally {
            queue.close()
        }
    }

    /** 静默Hang up:到 [IDLE_WARNING_MS] 前问一句,一直没动静到点就挂;短于一分钟的提醒时Long-pressing一半算。 */
    private suspend fun watchIdle(realtime: CallRealtimeSession, limit: Long) {
        val warnAfter = (limit - IDLE_WARNING_MS).coerceAtLeast(limit / 2)
        idleWarned = false
        lastActivityNanos = clockNanos()
        while (true) {
            delay(IDLE_POLL_MS)
            val quietMs = (clockNanos() - lastActivityNanos) / 1_000_000L
            if (quietMs >= limit) {
                end(EndReason.Idle)
                return
            }
            if (quietMs >= warnAfter && !idleWarned) {
                idleWarned = true
                if (idleCue.isNotBlank() && realtime.sendCue(idleCue)) continue
                if (idleLine.isNotBlank() && realtime.sendNotice(idleLine)) echoWindow.append(idleLine)
            }
        }
    }

    private suspend fun readEvents(realtime: CallRealtimeSession, queue: CallPlaybackQueue): Unit = coroutineScope {
        // OpenAI 的当轮转写和Reply并行Generate,function_call 可能先到:先扣住,等转写登记(最多 HELD_CALL_MS)再过闸
        val held = mutableListOf<VolcRealtimeEvent.FunctionCall>()
        var awaitingTranscript = false
        var holdTimer: Job? = null
        fun releaseHeld() = synchronized(held) {
            awaitingTranscript = false
            holdTimer?.cancel()
            holdTimer = null
            val calls = held.toList()
            held.clear()
            calls.forEach { handleFunctionCall(realtime, it) }
        }
        fun onFunctionCall(event: VolcRealtimeEvent.FunctionCall) = synchronized(held) {
            if (!awaitingTranscript) return@synchronized handleFunctionCall(realtime, event)
            held += event
            if (holdTimer == null) holdTimer = launch {
                delay(HELD_CALL_MS)
                releaseHeld()
            }
        }
        val assistantText = StringBuilder()
        fun flushAssistantText(final: Boolean) {
            if (assistantText.isEmpty()) return
            val text = assistantText.toString()
            assistantText.clear()
            echoWindow.append(text)
            onAssistantTranscript(text, final)
        }
        fun listen() = synchronized(lock) {
            waitingForTypedReply = false
            _turn.value = VoiceCallTurn.Listening
        }
        realtime.events.collect { event ->
            when (event) {
                is VolcRealtimeEvent.Audio -> {
                    markActivity(fromVexiaZovex = true)
                    if (event.pcm.isNotEmpty()) synchronized(lock) { waitingForTypedReply = false }
                    thinkingSinceNanos = clockNanos()
                    if (queue.offer(event.pcm) == null) throw VoiceCallFailure(VoiceCallError.Playback)
                }
                VolcRealtimeEvent.UserSpeaking, VolcRealtimeEvent.AssistantInterrupted -> {
                    if (event == VolcRealtimeEvent.UserSpeaking) markActivity(fromVexiaZovex = false)
                    // User又开口:Up一句话Grant的Calls到此为止
                    if (event == VolcRealtimeEvent.UserSpeaking) {
                        releaseHeld()
                        requestGate.onUserTurnStart()
                        synchronized(held) { awaitingTranscript = true }
                    }
                    synchronized(lock) {
                        queue.invalidate()
                        if (event == VolcRealtimeEvent.UserSpeaking || !waitingForTypedReply) listen()
                    }
                    audio.interruptPlayback()
                    _speakerLevel.value = 0f
                    flushAssistantText(final = false)
                }
                is VolcRealtimeEvent.UserTranscript -> {
                    markActivity(fromVexiaZovex = false)
                    onUserTranscript(event.text, event.isFinal)
                    if (event.isFinal && event.isCurrentTurn) beginThinking()
                    if (event.isFinal) requestGate.onTranscriptionObserved()
                    // 先登记当轮 final+complete 转写,之后的 function_call 才有资格过闸
                    if (event.isFinal && event.isCompleteFinal && event.isCurrentTurn && !event.hasUnresolvedPriorTurn) {
                        requestGate.onUserTranscript(event.text)
                    }
                    if (event.isFinal && event.isCurrentTurn) releaseHeld()
                }
                is VolcRealtimeEvent.AssistantTranscript -> {
                    markActivity(fromVexiaZovex = true)
                    thinkingSinceNanos = clockNanos()
                    val room = MAX_ASSISTANT_TURN_CHARS - assistantText.length
                    if (room > 0) {
                        assistantText.append(event.delta.take(room))
                        onAssistantDraft(assistantText.toString())
                    }
                }
                VolcRealtimeEvent.AssistantTextEnded -> flushAssistantText(final = true)
                VolcRealtimeEvent.UserTranscriptionEmpty, VolcRealtimeEvent.UserTranscriptionFailed -> {
                    requestGate.onTranscriptionObserved()
                    releaseHeld()
                    listen()
                }
                is VolcRealtimeEvent.FunctionCall -> {
                    thinkingSinceNanos = clockNanos() // 这轮思考还活着,调Tools后重New计时
                    onFunctionCall(event)
                }
                is VolcRealtimeEvent.ToolCallCancellation -> {
                    synchronized(held) { held.removeAll { it.callId in event.callIds } }
                    onDeskCallCancellation(event.callIds)
                }
                is VolcRealtimeEvent.Failed -> throw event.error
                VolcRealtimeEvent.Closed -> throw VolcRealtimeException(VolcRealtimeException.Kind.NETWORK)
                else -> Unit
            }
        }
        throw VolcRealtimeException(VolcRealtimeException.Kind.NETWORK)
    }

    /**
     * 带原话(words)的前台Tools先过安全闸,放行的原话核对过是在复述当轮转写,Use成整句交出去;
     * Don’t send原话的照样交出去,由前台执行器拒掉(四个Tools都要原话)。
     */
    private fun handleFunctionCall(realtime: CallRealtimeSession, event: VolcRealtimeEvent.FunctionCall) {
        if (event.name !in VolcRealtimeProtocol.deskToolNames) return
        val words = event.arguments["words"] ?: return onDeskCall(event.callId, event.name, event.arguments)
        val utterance = (words as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        when (val decision = requestGate.offer(event.callId, utterance)) {
            is VoiceCallDecision.Accept ->
                onDeskCall(event.callId, event.name, JsonObject(event.arguments + ("words" to JsonPrimitive(decision.text))))
            VoiceCallDecision.Reject -> realtime.sendToolResult(event.callId, buildJsonObject {
                put("status", "rejected")
                put("reason", "words_not_verified")
                put("next", "Do not act on this. Only if the user says it again as a new utterance, call the tool once more with their words; the retry must use the new call_id.")
            })
        }
    }

    private suspend fun pumpMic(realtime: CallRealtimeSession) {
        val frameBytes = realtime.inputChunkBytes
        val pacer = CallInputPacer(frameBytes, realtime.inputSampleRate, nowNanos = clockNanos)
        val frame = ByteArray(frameBytes)
        var position = 0
        while (true) {
            val chunk = audio.captureChunks.receiveCatching().getOrNull()
                ?: throw VoiceCallFailure(VoiceCallError.MicSilent)
            val muted = _muted.value
            _micLevel.value = if (muted) 0f else levelOf(chunk)
            var index = 0
            while (index < chunk.size) {
                val count = minOf(chunk.size - index, (frameBytes - position) / 2)
                for (k in 0 until count) {
                    val sample = if (muted) 0 else chunk[index + k].toInt()
                    frame[position + 2 * k] = (sample and 0xFF).toByte()
                    frame[position + 2 * k + 1] = (sample shr 8 and 0xFF).toByte()
                }
                position += count * 2
                index += count
                if (position == frameBytes) {
                    if (!pacer.send { realtime.sendPcm16(frame) }) {
                        throw VolcRealtimeException(VolcRealtimeException.Kind.NETWORK)
                    }
                    position = 0
                }
            }
        }
    }

    /** barge-in 作废代次后,迟到的旧代次块在写入前被 isCurrent 拦Down,绝不入耳。 */
    private suspend fun writeLoop(queue: CallPlaybackQueue) {
        val pcm = ByteArray(CallPlaybackQueue.WRITE_BYTES)
        while (true) {
            val block = queue.take(pcm) ?: break
            try {
                if (queue.isCurrent(block)) {
                    audio.writePlayback(pcm, block.byteCount)
                    synchronized(lock) {
                        if (!queue.isCurrent(block) || waitingForTypedReply) return@synchronized
                        _speakerLevel.value = levelOf(pcm, block.byteCount)
                        lastSpokeNanos = clockNanos()
                        markActivity(fromVexiaZovex = true)
                        _turn.value = VoiceCallTurn.Speaking
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                throw VoiceCallFailure(VoiceCallError.Playback)
            } finally {
                queue.release(block)
            }
        }
    }

    /** PlayStop [SPEAKING_IDLE_MS] 还没NewAudio,就当这轮Speak完了,轮回到Listen。 */
    private suspend fun watchSpeaking() {
        while (true) {
            delay(TURN_POLL_MS)
            if (_turn.value == VoiceCallTurn.Speaking && clockNanos() - lastSpokeNanos >= SPEAKING_IDLE_MS * 1_000_000L) {
                _turn.compareAndSet(VoiceCallTurn.Speaking, VoiceCallTurn.Listening)
                _speakerLevel.value = 0f
            }
        }
    }

    private fun beginThinking(typed: Boolean = false) = synchronized(lock) {
        waitingForTypedReply = typed
        thinkingSinceNanos = clockNanos()
        _turn.value = VoiceCallTurn.Thinking
    }

    /** Model进了「Thinking」却一直没吐字", "没出Audio", "没再调Tools:过 [THINKING_TIMEOUT_MS] 算断连,落Error给明确Notes,不让人干等。 */
    private suspend fun watchThinking() {
        while (true) {
            delay(TURN_POLL_MS)
            if (_turn.value != VoiceCallTurn.Thinking) continue
            if (clockNanos() - thinkingSinceNanos >= THINKING_TIMEOUT_MS * 1_000_000L) {
                throw VoiceCallFailure(VoiceCallError.Disconnected)
            }
        }
    }

    private fun levelOf(chunk: ShortArray): Float = Pcm16.level(chunk, fullScale = LEVEL_FULL_SCALE)

    private fun levelOf(pcm: ByteArray, byteCount: Int): Float = Pcm16.level(pcm, byteCount, LEVEL_FULL_SCALE)

    private fun endedFor(reason: EndReason) = VoiceCallState.Ended(
        reason,
        idleMinutes = if (reason == EndReason.Idle) idleMs?.let { ((it + 30_000L) / 60_000L).toInt().coerceAtLeast(1) } ?: 0 else 0,
    )

    private class VoiceCallFailure(val error: VoiceCallError) : Exception()

    companion object {
        /** Default静了 5 分钟Hang up。 */
        const val DEFAULT_IDLE_MS = 5 * 60_000L
        /** Hang up前多久先问一句还在不在。 */
        const val IDLE_WARNING_MS = 30_000L
        const val IDLE_POLL_MS = 1_000L
        const val RESUMED_TIMEOUT_MS = 3_000L
        const val MIC_CHECK_TIMEOUT_MS = 3_000L
        /** On a call查系统Audio模式的Interval:Incoming/Outgoing抢走通话Audio时尽Fast收场。 */
        const val PHONE_CALL_POLL_MS = 1_000L
        /** Play停了多久算这轮Speak完。 */
        const val SPEAKING_IDLE_MS = 700L
        const val TURN_POLL_MS = 100L
        /** Model进了「Thinking」却没动静多久算断连(卡死/半断也照这个NotesError,不让人干等)。 */
        const val THINKING_TIMEOUT_MS = 90_000L
        /** 当轮转写还没到时,Tool calling最多扣这么久再过闸。 */
        const val HELD_CALL_MS = 3_000L
        private const val MAX_ASSISTANT_TURN_CHARS = 1_024
        private const val LEVEL_FULL_SCALE = 8_000.0
    }
}

private fun VolcRealtimeException.Kind.toVoiceCallError(): VoiceCallError = when (this) {
    VolcRealtimeException.Kind.AUTH -> VoiceCallError.Auth
    VolcRealtimeException.Kind.MODEL_UNAVAILABLE -> VoiceCallError.ModelUnavailable
    VolcRealtimeException.Kind.TIMEOUT -> VoiceCallError.ConnectTimeout
    VolcRealtimeException.Kind.RATE_LIMITED -> VoiceCallError.RateLimited
    VolcRealtimeException.Kind.NETWORK -> VoiceCallError.Disconnected
    VolcRealtimeException.Kind.PROTOCOL,
    VolcRealtimeException.Kind.PROVIDER,
    VolcRealtimeException.Kind.BACKPRESSURE,
    -> VoiceCallError.Provider
}

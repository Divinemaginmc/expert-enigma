package com.wangzan101.vexia_zovex.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import com.wangzan101.vexia_zovex.core.model.StreamingTtsModel
import com.wangzan101.vexia_zovex.core.model.TtsAudioPart
import com.wangzan101.vexia_zovex.core.model.TtsModel
import com.wangzan101.vexia_zovex.core.model.TtsRequest
import com.wangzan101.vexia_zovex.core.model.TtsResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.File

/** Vexia Zovex 此刻的Read aloudStatus。 */
sealed interface VoicePlayback {
    data object Idle : VoicePlayback
    data object Loading : VoicePlayback
    data object Playing : VoicePlayback
    data class Error(val message: String) : VoicePlayback
}

/**
 * 本机Read aloud。流式 PCM Data到达后送入 AudioTrack，已合成的Audio写Cached files交给 MediaPlayer。
 * 同一Time只播一条,New的替Use旧的:每次开播领一个代次,prepare 在路Up的回调", "旧Play器Up的回调一律不落地。
 * 申请系统Audio焦点(VoiceContent", "短暂独占),Incomingor别的 App 出声时Pause/降Low,PlayUntil", "Erroror被Stop来时释放。
 */
class VoicePlayer(private val context: Context) {
    private val _state = MutableStateFlow<VoicePlayback>(VoicePlayback.Idle)
    val state: StateFlow<VoicePlayback> = _state.asStateFlow()

    private var player: MediaPlayer? = null
    private var pcmTrack: PcmAudioTrack? = null
    private var pendingPlayback: Job? = null
    private var file: File? = null
    private var focus: AudioFocusRequest? = null
    private val tickets = PlaybackTickets()
    val reading get() = tickets.reading
    private val audioManager by lazy { context.getSystemService(AudioManager::class.java) }
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** 播一段合成OKAudio;Format从 [mime] 猜Extensions名,MediaPlayer 按FilesContent解码。 */
    suspend fun play(bytes: ByteArray, mime: String) = loadAndPlay { ticket ->
        prepareFile(ticket, bytes, mime)
    }

    /** 播一段合成OKAudio并等到播完orError;适合PreviewTest需要知道是否真出声", "并Supported随时Stop的场景。 */
    suspend fun playAndAwait(bytes: ByteArray, mime: String, onStarted: () -> Unit = {}) = loadAndPlay { ticket ->
        val completion = CompletableDeferred<VoicePlayback>(currentCoroutineContext().job)
        prepareFile(ticket, bytes, mime, onStarted, completion)
        val result = completion.await()
        if (result is VoicePlayback.Error) error(result.message)
    }

    /** 在ServerSupported时边合成边播，OtherServerorSpeedResumeUse完整Audio响应。 */
    suspend fun play(
        model: TtsModel,
        request: TtsRequest,
        streaming: Boolean,
        onStarted: () -> Unit = {},
    ) = playRequests(model, listOf(request), streaming, onStarted)

    /** 按顺序Read aloud同一条Answer的各段。 */
    internal suspend fun playRequests(
        model: TtsModel,
        requests: List<TtsRequest>,
        streaming: Boolean,
        onStarted: () -> Unit = {},
    ) = loadAndPlay(readAloud = true) { ticket ->
        if (requests.isEmpty()) return@loadAndPlay release(VoicePlayback.Idle)
        val fallback = if (streaming && model is StreamingTtsModel) {
            val response = playStreams(ticket, model, requests, onStarted)
            drainPcm(if (response == null) VoicePlayback.Idle else VoicePlayback.Loading)
            response ?: return@loadAndPlay
        } else {
            null
        }
        // 逐段合成整段Audio:播这一段的同时先合成Down一段,段和段之间None等合成。
        coroutineScope {
            var next: Deferred<Result<TtsResponse>>? = null
            for (index in (fallback?.index ?: 0)..requests.lastIndex) {
                val audio = when {
                    fallback?.index == index -> fallback.response
                    next != null -> next.await().getOrThrow()
                    // 合成可能阻塞(系统 TTS 初始化/合成", "供应商解析),放到 IO 线程,别卡主线程
                    else -> withContext(Dispatchers.IO) { model.synthesize(requests[index]) }
                }
                val hasNext = index < requests.lastIndex
                // Down一段合成Error先记着,等这一段播完再报
                next = if (hasNext) async(Dispatchers.IO) { runCatching { model.synthesize(requests[index + 1]) } } else null
                _state.value = VoicePlayback.Loading
                val completion = if (hasNext) CompletableDeferred<VoicePlayback>(currentCoroutineContext().job) else null
                prepareFile(ticket, audio.bytes, audio.mime, { if (index == 0) onStarted() }, completion, hasNext)
                val result = completion?.await()
                if (result is VoicePlayback.Error) error(result.message)
            }
        }
    }

    private suspend fun loadAndPlay(readAloud: Boolean = false, block: suspend (Long) -> Unit) = withContext(Dispatchers.Main.immediate) {
        stop()
        // 先领代次再Suspend:合成/Write file期间来了New请求,本次代次即作废,Later回调一律不落地
        val ticket = tickets.begin(readAloud)
        val job = currentCoroutineContext().job
        pendingPlayback = job
        _state.value = VoicePlayback.Loading
        try {
            block(ticket)
        } catch (e: CancellationException) {
            if (pendingPlayback === job) release(VoicePlayback.Idle)
            throw e
        } catch (e: Exception) {
            // 旧合成被Cancel后才抛出的错误，不能经Chat页的Error处理停掉New一轮。
            if (pendingPlayback !== job) throw CancellationException("playback was replaced")
            release(VoicePlayback.Error(e.message ?: "cannot play audio"))
            throw e
        } finally {
            if (pendingPlayback === job) pendingPlayback = null
        }
    }

    private sealed interface StreamEvent {
        data class Pcm(val index: Int, val part: TtsAudioPart.Pcm) : StreamEvent
        data class Fallback(val index: Int, val response: TtsResponse) : StreamEvent
        data class Failed(val error: Exception) : StreamEvent
    }

    private suspend fun playStreams(
        ticket: Long,
        model: StreamingTtsModel,
        requests: List<TtsRequest>,
        onStarted: () -> Unit,
    ): StreamEvent.Fallback? {
        var playingIndex = -1
        var fallback: StreamEvent.Fallback? = null
        streamRequests(model, requests).collect { event ->
            when (event) {
                is StreamEvent.Pcm -> {
                    val part = event.part
                    val current = pcmTrack
                    if (event.index != playingIndex && current != null) {
                        if (current.sampleRate == part.sampleRate && current.channels == part.channels) {
                            current.writeSilence(SEGMENT_PAUSE_MS)
                        } else {
                            drainPcm(VoicePlayback.Loading)
                        }
                    }
                    playPcmChunk(ticket, part) { if (event.index == 0) onStarted() }
                    playingIndex = event.index
                }
                is StreamEvent.Fallback -> fallback = event
                is StreamEvent.Failed -> {
                    pcmTrack?.drain()
                    throw event.error
                }
            }
        }
        return fallback
    }

    private fun streamRequests(model: StreamingTtsModel, requests: List<TtsRequest>): Flow<StreamEvent> =
        flow<StreamEvent> {
            for ((index, request) in requests.withIndex()) {
                var complete: TtsResponse? = null
                var receivedPcm = false
                model.streamAudio(request).collect { part ->
                    check(complete == null) { "unexpected audio after a complete response" }
                    when (part) {
                        is TtsAudioPart.Pcm -> {
                            emit(StreamEvent.Pcm(index, part))
                            receivedPcm = true
                        }
                        is TtsAudioPart.Complete -> {
                            check(!receivedPcm) { "unexpected complete audio after PCM" }
                            complete = part.response
                        }
                    }
                }
                val response = complete
                check(receivedPcm || response != null) { "empty audio stream" }
                if (response != null) {
                    emit(StreamEvent.Fallback(index, response))
                    return@flow
                }
            }
        }.catch { error ->
            // 播完已经收到的 PCM，再ReportLater合成Error。
            if (error is CancellationException || error !is Exception) throw error
            emit(StreamEvent.Failed(error))
        }.buffer(PCM_LOOKAHEAD_CHUNKS)

    private suspend fun drainPcm(nextState: VoicePlayback = VoicePlayback.Idle) {
        val audio = pcmTrack ?: return
        audio.drain()
        // 流式会话可能还在Resume(Format变化/回退到整段)，Last一段播完才作废代次。
        pcmTrack = null
        runCatching { audio.close() }
        focus?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focus = null
        if (nextState == VoicePlayback.Idle) tickets.invalidate()
        _state.value = nextState
    }

    private suspend fun playPcmChunk(ticket: Long, chunk: TtsAudioPart.Pcm, onStarted: () -> Unit) {
        val first = pcmTrack == null
        val audio = pcmTrack ?: PcmAudioTrack(attributes, chunk.sampleRate, chunk.channels).also { track ->
            pcmTrack = track
            check(requestFocus { change ->
                // 代次作废orUse了New轨道后,旧轨道Up的焦点回调一律Ignore
                if (pcmTrack === track && tickets.owns(ticket)) {
                    when (change) {
                        AudioManager.AUDIOFOCUS_LOSS -> stop()
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> track.pause()
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> track.setVolume(0.2f)
                        AudioManager.AUDIOFOCUS_GAIN -> {
                            track.setVolume(1f)
                            track.resume()
                        }
                    }
                }
            }) { "audio focus is not available" }
            track.resume()
        }
        check(audio.sampleRate == chunk.sampleRate && audio.channels == chunk.channels) { "PCM format changed during playback" }
        audio.write(chunk.bytes)
        if (first) {
            _state.value = VoicePlayback.Playing
            onStarted()
        }
    }

    private suspend fun prepareFile(
        ticket: Long,
        bytes: ByteArray,
        mime: String,
        onStarted: () -> Unit = {},
        completion: CompletableDeferred<VoicePlayback>? = null,
        hasNext: Boolean = false,
    ) {
        fun finishSegment(result: VoicePlayback) {
            // Medium间段播完只收媒体资源,同轮Later段落还要Resume用这个代次
            if (hasNext && result == VoicePlayback.Idle) {
                releaseMedia(VoicePlayback.Loading)
            } else {
                release(result)
            }
            completion?.complete(result)
        }

        val dir = File(context.cacheDir, "voice")
        val f = File(dir, "tts-${System.nanoTime()}.${extensionOf(mime)}")
        try {
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                f.writeBytes(bytes)
            }
            // Write file期间来了New请求:本次代次作废,不建Play器", "不碰Status(Files由 finally 清掉)。
            // 必须抛出Cancel而不是静默Back,否则等这个 deferred 的协程会永远挂住
            if (!tickets.owns(ticket)) throw CancellationException("playback was replaced")
            file = f
            val mp = MediaPlayer()
            // SettingsData源等抛异常时 mp 还没交给 player,不在这里释放就漏掉原生Play器
            try {
                mp.apply {
                    setAudioAttributes(attributes)
                    setDataSource(f.absolutePath)
                    setOnPreparedListener { prepared ->
                        if (!tickets.owns(ticket) || player !== prepared) return@setOnPreparedListener
                        if (requestFocus(ticket, prepared)) {
                            _state.value = VoicePlayback.Playing
                            onStarted()
                            prepared.start()
                        } else {
                            finishSegment(VoicePlayback.Error("audio focus is not available"))
                        }
                    }
                    setOnCompletionListener { if (tickets.owns(ticket) && player === it) finishSegment(VoicePlayback.Idle) }
                    setOnErrorListener { failed, what, extra ->
                        if (tickets.owns(ticket) && player === failed) finishSegment(VoicePlayback.Error("player error $what/$extra"))
                        true
                    }
                }
            } catch (e: Throwable) {
                mp.release()
                throw e
            }
            player = mp
            mp.prepareAsync()
        } catch (e: CancellationException) {
            if (tickets.owns(ticket)) release(VoicePlayback.Idle)
            throw e
        } catch (e: Exception) {
            // 代次已作废的旧请求:本轮已被顶替,同样以Cancel退出,不留Down等不到的 deferred
            if (!tickets.owns(ticket)) throw CancellationException("playback was replaced")
            finishSegment(VoicePlayback.Error(e.message ?: "cannot play audio"))
        } finally {
            // 没落地的临时Files(被New请求顶替", "Medium途Cancel)不留盘Up
            if (file !== f) f.delete()
        }
    }

    /** Stop来并释放。 */
    fun stop() = finish(VoicePlayback.Idle)

    fun fail(message: String) = finish(VoicePlayback.Error(message))

    private fun requestFocus(ticket: Long, mp: MediaPlayer): Boolean {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                // 焦点回调挂在旧Play器Up时,代次和实例都对不Up,直接Ignore
                if (!tickets.owns(ticket) || player !== mp) return@setOnAudioFocusChangeListener
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> stop()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (mp.isPlaying) mp.pause()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> mp.setVolume(0.2f, 0.2f)
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        mp.setVolume(1f, 1f)
                        if (!mp.isPlaying) runCatching { mp.start() }
                    }
                }
            }
            .build()
        focus = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun requestFocus(onFocusChange: (Int) -> Unit): Boolean {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { onFocusChange(it) }
            .build()
        focus = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun finish(state: VoicePlayback) {
        val job = pendingPlayback
        pendingPlayback = null
        job?.cancel()
        release(state)
    }

    private fun release(state: VoicePlayback) {
        // 作废Current代次:prepare 在路Up的回调", "旧Play器Up的回调此后一律丢弃
        tickets.invalidate()
        releaseMedia(state)
    }

    /** 只释放Play器", "PCM", "焦点和临时Files,不作废代次:同轮分段之间仍要Resume用。 */
    private fun releaseMedia(state: VoicePlayback) {
        val oldPlayer = player
        player = null
        runCatching { oldPlayer?.release() }
        runCatching { pcmTrack?.close() }
        pcmTrack = null
        focus?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focus = null
        file?.delete()
        file = null
        _state.value = state
    }

    private fun extensionOf(mime: String): String = when (mime.substringAfter('/', " ").lowercase()) {
        "mpeg", "mp3" -> "mp3"
        "ogg", "opus" -> "ogg"
        "aac" -> "aac"
        "flac" -> "flac"
        "wav", "x-wav" -> "wav"
        else -> "wav"
    }

    private companion object {
        // 每块最多 8 KiB，44.1 kHz 单声道Large约可预读 2.2 秒。
        const val PCM_LOOKAHEAD_CHUNKS = 24
        const val SEGMENT_PAUSE_MS = 90
    }
}

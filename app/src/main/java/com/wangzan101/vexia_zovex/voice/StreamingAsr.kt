package com.wangzan101.vexia_zovex.voice

import com.wangzan101.vexia_zovex.core.model.ModelError
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * 流式Speech input(豆Package", "Self-hosted Fun-ASR", "百炼)共用的一个 client,也就只有一个Connection池。
 * 独立于ConversationsModel的 client:不跟随重定向(Credentials只发往填的那个Address),读不设超时(Talk时可能很久None结果),不AutomaticRetry。
 */
internal val streamingAsrHttp: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(0, TimeUnit.MILLISECONDS).followRedirects(false).followSslRedirects(false)
    .retryOnConnectionFailure(false).build()

/** 连OKSpeech input WebSocket:Server端Messages进有界的 [incoming],Connection断了就关Up(异常断开时带着原因)。 */
internal class AsrWebSocket<T>(val incoming: Channel<T>, private val socket: WebSocket) {
    fun sendText(text: String) { if (!socket.send(text)) throw IOException("ASR send failed") }

    /** Send队列积压超过 256 KiB(网络卡住了)就算Error,不None限攒Audio。 */
    fun sendBinary(data: ByteArray) {
        if (socket.queueSize() > MAX_QUEUE || !socket.send(data.toByteString())) throw IOException("ASR send failed")
    }

    fun close() { socket.cancel(); incoming.cancel() }

    private companion object { const val MAX_QUEUE = 256 * 1024L }
}

/**
 * 连Up就Back;握手Error时 401/403 报 [ModelError.Auth]", "429 报 [ModelError.RateLimited],别的Status码(Other party不是这种 WebSocket Server)
 * 报 [ModelError.Server],根本没连Up算网络错误;都Don’t sendServer端原话。
 * 收到的Messages经 [fromText]/[fromBytes] 转成 [T](可以抛 IOException 拒收);单条超过 1 MiB([size] 量)or缓冲满了就断开。
 */
internal suspend fun <T> openAsrWebSocket(
    client: OkHttpClient,
    request: Request,
    capacity: Int,
    fromText: (String) -> T,
    fromBytes: (ByteString) -> T,
    size: (T) -> Int,
): AsrWebSocket<T> {
    val ready = CompletableDeferred<Unit>()
    val messages = Channel<T>(capacity)
    val socket = client.newWebSocket(request, object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { ready.complete(Unit) }
        override fun onMessage(webSocket: WebSocket, text: String) { offer(webSocket) { fromText(text) } }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) { offer(webSocket) { fromBytes(bytes) } }
        private inline fun offer(webSocket: WebSocket, read: () -> T) {
            val message = try { read() } catch (e: IOException) { messages.close(e); webSocket.cancel(); return }
            if (size(message) > MAX_MESSAGE || messages.trySend(message).isFailure) {
                messages.close(IOException("ASR response buffer exceeded")); webSocket.cancel()
            }
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            messages.close(); webSocket.close(code, null)
        }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { messages.close() }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val error = when (val code = response?.code) {
                401, 403 -> ModelError.Auth()
                429 -> ModelError.RateLimited(null)
                // 连Up了", "Other party却不肯升级成 WebSocket(Address填成了 HTTPS API type", "路径不对", "协议选错):报ServerRefuse和Status码,
                // 别Speak成网络不通,User才知道该去核对Address和协议
                null -> ModelError.Network(t)
                else -> ModelError.Server(code)
            }
            response?.close()
            ready.completeExceptionally(error)
            messages.close(error)
        }
    })
    try { ready.await() } catch (e: Throwable) { socket.cancel(); messages.cancel(); throw e }
    return AsrWebSocket(messages, socket)
}

private const val MAX_MESSAGE = 1024 * 1024

/**
 * 一种流式Speech input协议在一次会话里要做的事:Connection", "开场", "等From", "读结果", "送Audio", "收尾。每次会话一个New的实例(可以带Status)。
 * 录音", "Up传和收结果并行", "各段时限", "Error怎么报,都由 [StreamingAsrSession] 管。
 */
internal interface AsrStream {
    /** 一Package多少个采样。 */
    val packetSamples: Int

    /** 两PackageAudio之间至少隔多少毫秒;0 表示来多少送多少。 */
    val packetGapMs: Long

    /** Last一Package是空的也要发(协议靠它MarkAudioUntil);否则None剩余Audio就不发。 */
    val sendsEmptyLast: Boolean get() = false

    /** 整次会话(Connection到终结果)的Up限;null 不设。 */
    val totalTimeoutMs: Long? get() = null

    /** 读不懂Server端Reply时报的Speak法。 */
    val invalidResponse: String

    /** 协议自己的错误(Server端报的错误码)报成什么;不是这类错误Back null。 */
    fun serviceError(e: Exception): ModelError?

    suspend fun connect()

    /** 连Up后先发的Messages。 */
    fun open()

    /**
     * 等Server端确认可以送Audio(在Connection时限内);Medium途的Text经 [partial] 交出。
     * Back非 null 表示Server端已经给了终结果,不再送Audio。
     */
    suspend fun awaitStart(partial: (stable: String, tail: String) -> Unit): String?

    /** 读到Server端SpeakUntil为止,Back最终Text;Connection先断了抛 IOException。 */
    suspend fun awaitFinal(partial: (stable: String, tail: String) -> Unit): String

    /** 送 [pcm] 的前 [count] 个采样;[last] 是录音Until后的Last一Package。 */
    fun sendAudio(pcm: ShortArray, count: Int, last: Boolean)

    /** AudioAll送完之后要发的收尾Messages。 */
    fun endAudio() {}

    /** 断开;还没连Up也可以调。 */
    fun close()
}

/**
 * 一次Hold to talk:录音和Up传", "收结果同时进行;松开后送完剩Down的Audio和收尾Messages,等Server端SpeakUntil才给 Final。
 * 断开", "超时都算Error,不把没收完的Medium间结果当最终Text交出去(交出去的字会接着发给Model)。
 * Connection", "等From", "等终结果各有时限;整次会话的Up限看协议([AsrStream.totalTimeoutMs])。
 */
internal class StreamingAsrSession(
    private val recorder: StreamingRecorder,
    private val stream: AsrStream,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val connectTimeoutMs: Long = 10_000,
    private val finalTimeoutMs: Long = 10_000,
    override val unlimited: Boolean = false,
) : SpeechSession {
    private val out = SessionEvents()
    override val events: Flow<SpeechEvent> = out.flow
    override val live = true
    private var work: Job? = null
    private var levels: Job? = null
    private var stopping: Job? = null
    private var released = false

    init {
        if (!recorder.start()) out.finish(SpeechEvent.Failed(SpeechFailure.MicUnavailable))
        else {
            levels = scope.launch { recorder.level.collect { out.send(SpeechEvent.Level(it)) } }
            work = scope.launch { runSession() }
        }
    }

    private fun partial(stable: String, tail: String) = out.send(SpeechEvent.Partial(stable, tail))

    private suspend fun runSession() {
        try {
            val total = stream.totalTimeoutMs
            if (total == null) converse() else withTimeout(total) { converse() }
        } catch (e: TimeoutCancellationException) {
            out.finish(SpeechEvent.Failed(SpeechFailure.Network))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            out.finish(SpeechEvent.Failed(failure(e)))
        } finally {
            stream.close()
            levels?.cancel()
            recorder.cancel()
        }
    }

    private fun failure(e: Exception): SpeechFailure = stream.serviceError(e)?.let(SpeechFailure::Provider) ?: when (e) {
        is ModelError -> SpeechFailure.Provider(e)
        is IOException -> SpeechFailure.Network
        else -> SpeechFailure.Provider(ModelError.BadResponse(stream.invalidResponse))
    }

    private suspend fun converse() {
        withTimeout(connectTimeoutMs) { stream.connect() }
        stream.open()
        // Server端确认前不送Audio;这期间的录音留在录音器的队列里
        val early = withTimeout(connectTimeoutMs) { stream.awaitStart(::partial) }
        if (early != null) { out.finish(SpeechEvent.Final(early)); return }
        coroutineScope {
            val result = async { stream.awaitFinal(::partial) }
            val audioEnded = CompletableDeferred<Unit>()
            val sender = launch {
                val buffer = ShortArray(stream.packetSamples)
                var size = 0
                var next = 0L
                suspend fun send(count: Int, last: Boolean) {
                    val wait = next - System.nanoTime()
                    if (wait > 0) delay((wait + 999_999) / 1_000_000)
                    stream.sendAudio(buffer, count, last)
                    next = System.nanoTime() + stream.packetGapMs * 1_000_000
                }
                for (chunk in recorder.chunks) {
                    var offset = 0
                    while (offset < chunk.size) {
                        val count = minOf(buffer.size - size, chunk.size - offset)
                        chunk.copyInto(buffer, size, offset, offset + count)
                        size += count; offset += count
                        if (size == buffer.size) { send(size, last = false); size = 0 }
                    }
                }
                if (size > 0 || stream.sendsEmptyLast) send(size, last = true)
                stream.endAudio()
                audioEnded.complete(Unit)
            }
            try {
                val finalText = select<String> {
                    result.onAwait { it }
                    audioEnded.onAwait { withTimeout(finalTimeoutMs) { result.await() } }
                }
                out.finish(SpeechEvent.Final(finalText))
            } finally { sender.cancelAndJoin() }
        }
    }

    @Synchronized override fun release() {
        if (released || out.finished || out.cancelled) return
        released = true
        out.send(SpeechEvent.Converting)
        levels?.cancel()
        stopping = scope.launch { recorder.stop() }
    }

    @Synchronized override fun cancel() {
        if (!out.cancel()) return
        work?.cancel(); levels?.cancel(); stopping?.cancel()
        recorder.cancel()
    }
}

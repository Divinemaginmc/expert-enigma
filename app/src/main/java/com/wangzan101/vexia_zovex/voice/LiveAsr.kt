package com.wangzan101.vexia_zovex.voice

import com.wangzan101.vexia_zovex.core.model.withHeaders
import com.wangzan101.vexia_zovex.core.model.Pcm16
import com.wangzan101.vexia_zovex.core.model.ModelError
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Text控制帧 + 二进制 PCM Audio的流式Speech input(Self-hosted Fun-ASR", "百炼RealtimeSpeech input)。
 * 各家只在 [LiveAsrProtocol] 里不同:开场发什么", "收尾发什么", "怎么读Server端的Messages;Connection", "Up传", "等终结果在 [StreamingAsrSession]。
 */
internal interface LiveAsrProtocol {
    /** 连Up后先发的TextMessages;发完等 [LiveAsrUpdate.Started] 才From送Audio。 */
    fun opening(): List<String>

    /** 录音Until", "Last一PackageAudio送完后发的TextMessages;之后等 [LiveAsrUpdate.Ended]。 */
    fun closing(): List<String>

    /** 两PackageAudio之间至少隔多少毫秒;0 表示来多少送多少(连Up前攒Down的Audio尽Fast追Up)。 */
    val packetGapMs: Long get() = 0

    /** 读一条Server端Messages(二进制Messages按 UTF-8 Text读)。Server端报错时抛 [LiveAsrError]。 */
    fun read(message: String): LiveAsrUpdate
}

internal sealed interface LiveAsrUpdate {
    /** Server端准备OK收Audio了。 */
    data object Started : LiveAsrUpdate

    /** 到此刻的全文:[stable] 是已经定Down的句子,[tail] 是还在变的那句。每次都是整份替Use,不是增量。 */
    data class Text(val stable: String, val tail: String) : LiveAsrUpdate

    /** 这次Speech inputUntil;[text] 为 null 时用Last一次 [Text] 的全文。 */
    data class Ended(val text: String? = null) : LiveAsrUpdate

    /** 心跳", "确认之类,不ChangeText。 */
    data object None : LiveAsrUpdate
}

/** Server端报的错:只带错误码,Don’t sendServer端原话(可能回显CredentialsorSpeak的话)。[auth] 是鉴权", "额度一类,界面指Set up。 */
internal class LiveAsrError(val code: String, val auth: Boolean = false) : IOException("ASR error $code")

internal interface LiveAsrSocket {
    /** Server端的Messages;Connection断了就关Up(异常断开时带着原因)。 */
    val incoming: ReceiveChannel<String>
    fun sendText(text: String)
    fun sendAudio(pcm: ByteArray)
    fun close()
}

/** Text控制帧 + 二进制Audio的Speech inputConnection;Server端的二进制Messages按 UTF-8 Text读。 */
internal class LiveAsrTransport(private val client: OkHttpClient = streamingAsrHttp) {
    suspend fun connect(
        url: String, headers: Map<String, String> = emptyMap(), apiKey: String? = null, authHeader: String? = null,
    ): LiveAsrSocket {
        val request = Request.Builder().url(url).build().withHeaders(headers, apiKey, authHeader)
        val socket = openAsrWebSocket(client, request, 64, fromText = { it }, fromBytes = { it.utf8() }, size = String::length)
        return object : LiveAsrSocket {
            override val incoming = socket.incoming
            override fun sendText(text: String) = socket.sendText(text)
            override fun sendAudio(pcm: ByteArray) = socket.sendBinary(pcm)
            override fun close() = socket.close()
        }
    }
}

/**
 * 边Speak边转时告诉ServerSpeak的是哪种Language;[Auto] 不指定,由Server自己判断。存的是 [code](也是百炼 `language_hints` 用的Language代码),
 * 只能往后加。Self-hosted Fun-ASR Server的Notes词按ChineseLanguage名写(「Voice转写成Chinese」),所以另有 [funAsrName]。
 * Server能不能Speech input某种Language取决于它跑的Model(Fun-ASR-Nano 只有Medium", "英", "日,多语种VersionsMore)。
 */
enum class AsrLanguage(val code: String, val funAsrName: String) {
    Auto(" ", " "),
    Chinese("zh", "Chinese"),
    English("en", "英文"),
    Japanese("ja", "日文"),
    Cantonese("yue", "Cantonese"),
    Korean("ko", "韩文"),
    ;

    companion object {
        /** 读不出来", "不认识的一律当 [Auto],不让整条Choose失效。 */
        fun of(code: String?): AsrLanguage = entries.firstOrNull { it.code == code } ?: Auto
    }
}

/** 拼Text:前后两段都是拉丁字母or数字时Medium间补一个空格,Chinese直接接Up。 */
internal fun joinAsr(parts: List<String>): String = parts.filter(String::isNotEmpty).fold(" ") { acc, s ->
    if (acc.isNotEmpty() && acc.last().isLetterOrDigit() && acc.last().code < 128 && s.first().isLetterOrDigit() && s.first().code < 128) "$acc $s" else acc + s
}

/** 边Speak边转的一次Hold to talk,由 [StreamingAsrSession] 跑;按住多久都行(边Speak边传", "不攒整段录音)。 */
internal class LiveSpeech(
    recorder: StreamingRecorder,
    protocol: LiveAsrProtocol,
    connect: suspend () -> LiveAsrSocket,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    connectTimeoutMs: Long = 10_000,
    finalTimeoutMs: Long = 10_000,
    packetSamples: Int = PACKET_SAMPLES,
) : SpeechSession by StreamingAsrSession(
    recorder, LiveAsrStream(protocol, connect, packetSamples), scope, connectTimeoutMs, finalTimeoutMs, unlimited = true,
) {
    companion object {
        /** 100 ms 一Package(16 kHz 单声道)。 */
        const val PACKET_SAMPLES = 1600
    }
}

/** [LiveAsrProtocol] 接到会话Up:开场", "收尾发Text,Audio按二进制送,结果是整份替Use的全文。 */
private class LiveAsrStream(
    private val protocol: LiveAsrProtocol,
    private val connector: suspend () -> LiveAsrSocket,
    override val packetSamples: Int,
) : AsrStream {
    private var socket: LiveAsrSocket? = null
    private var text = LiveAsrUpdate.Text(" ", " ")
    override val packetGapMs get() = protocol.packetGapMs
    override val invalidResponse = "Invalid ASR response"

    override fun serviceError(e: Exception): ModelError? =
        (e as? LiveAsrError)?.let { if (it.auth) ModelError.Auth() else ModelError.BadResponse("ASR error ${it.code}") }

    override suspend fun connect() { socket = connector() }
    override fun open() { protocol.opening().forEach(socket!!::sendText) }

    override suspend fun awaitStart(partial: (String, String) -> Unit): String? {
        while (true) {
            when (val u = protocol.read(socket!!.incoming.receive())) {
                LiveAsrUpdate.Started -> return null
                is LiveAsrUpdate.Text -> text = u
                is LiveAsrUpdate.Ended -> throw IOException("ASR ended before start")
                LiveAsrUpdate.None -> Unit
            }
        }
    }

    override suspend fun awaitFinal(partial: (String, String) -> Unit): String {
        for (message in socket!!.incoming) {
            when (val u = protocol.read(message)) {
                is LiveAsrUpdate.Text -> if (u != text) {
                    text = u
                    if (u.stable.isNotEmpty() || u.tail.isNotEmpty()) partial(u.stable, u.tail)
                }
                is LiveAsrUpdate.Ended -> return (u.text ?: joinAsr(listOf(text.stable, text.tail))).trim()
                LiveAsrUpdate.Started, LiveAsrUpdate.None -> Unit
            }
        }
        throw IOException("ASR closed before final result")
    }

    override fun sendAudio(pcm: ShortArray, count: Int, last: Boolean) = socket!!.sendAudio(Pcm16.toBytes(pcm, count))
    override fun endAudio() { protocol.closing().forEach(socket!!::sendText) }
    override fun close() { socket?.close() }
}

/**
 * 不Talk只走开场:连得Up", "Server端回了「From」(Address", "鉴权", "Model都认)就算通,随后发收尾Messages", "断开。
 * Settings页Save前用,不送Audio,不产生Speech input时长;不等Server端对空Speech input的收尾回应(各家对NoneAudio的Speech input怎么收尾不一定)。
 * Error抛 [LiveAsrError]", "[ModelError] or IOException。
 */
internal suspend fun probeLiveAsr(protocol: LiveAsrProtocol, connect: suspend () -> LiveAsrSocket, timeoutMs: Long = 8_000) {
    withTimeout(timeoutMs) {
        val socket = connect()
        try {
            protocol.opening().forEach(socket::sendText)
            for (message in socket.incoming) {
                when (protocol.read(message)) {
                    LiveAsrUpdate.Started -> {
                        runCatching { protocol.closing().forEach(socket::sendText) }
                        return@withTimeout
                    }
                    is LiveAsrUpdate.Ended -> throw IOException("ASR ended before start")
                    else -> Unit
                }
            }
            throw IOException("ASR closed during probe")
        } finally { socket.close() }
    }
}

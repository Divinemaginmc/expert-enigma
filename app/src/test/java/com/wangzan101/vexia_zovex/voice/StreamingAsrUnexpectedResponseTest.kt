package com.wangzan101.vexia_zovex.voice

import com.wangzan101.vexia_zovex.core.model.ModelError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 流式Speech input(百炼", "Self-hosted Fun-ASR", "豆Package)连到的不是对应的 WebSocket Server时(#1118:把 HTTPS 的整段Speech inputAPI type填进了流式协议),
 * or连Up后回的东西读不懂:都以一个 Failed 事件Until这次Speech input,不抛到任何线程Up(不闪退)。
 * 握手被拒报ServerRefuse和Status码,不Speak成网络不通。只连本机的 MockWebServer。
 */
class StreamingAsrUnexpectedResponseTest {
    private class Capture : StreamingRecorder {
        override val level = MutableStateFlow(0f)
        override val chunks = Channel<ShortArray>(100)
        override fun start() = true
        override fun stop(): ShortArray { chunks.close(); return shortArrayOf() }
        override fun cancel() { chunks.cancel() }
    }

    private val server = MockWebServer()
    private val client = OkHttpClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val uncaught = mutableListOf<Throwable>()
    private var previous: Thread.UncaughtExceptionHandler? = null

    @Before fun watchThreads() {
        previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> synchronized(uncaught) { uncaught += e } }
    }

    @After fun stop() {
        scope.cancel()
        client.dispatcher.executorService.shutdownNow(); client.connectionPool.evictAll(); server.shutdown()
        Thread.setDefaultUncaughtExceptionHandler(previous)
    }

    private fun url() = server.url("/api/v1/services/aigc/multimodal-generation/generation").toString()

    private fun bailian() = LiveSpeech(
        Capture(), BailianProtocol("qwen-audio-3.0-asr-flash"),
        { LiveAsrTransport(client).connect(url(), mapOf("Authorization" to "Bearer test-only")) }, scope,
    )

    private fun funAsr() = LiveSpeech(Capture(), FunAsrProtocol(), { LiveAsrTransport(client).connect(url()) }, scope)

    private fun doubao() = DoubaoSpeech(
        Capture(), { DoubaoTransport(client, url()).connect(DoubaoCredentials(apiKey = "test-only"), DoubaoProtocol.DURATION) }, scope,
    )

    /** 这次Speech input交出的Last一个事件;等它之后再看有None线程Up漏出去的异常。 */
    private fun last(session: SpeechSession): SpeechEvent = runBlocking {
        val events = withTimeout(10_000) { session.events.toList() }
        Thread.sleep(300)
        synchronized(uncaught) { assertTrue("漏到线程Up的异常: $uncaught", uncaught.isEmpty()) }
        events.last()
    }

    private fun failure(session: SpeechSession): Exception {
        val event = last(session)
        assertTrue("应以ErrorUntil: $event", event is SpeechEvent.Failed)
        val why = (event as SpeechEvent.Failed).why
        assertTrue("应是Providers的错误: $why", why is SpeechFailure.Provider)
        return (why as SpeechFailure.Provider).error
    }

    @Test fun anHttpsEndpointThatRefusesTheUpgradeIsAServerRefusalForEveryStreamingProtocol() {
        for ((name, start) in listOf("bailian" to ::bailian, "funasr" to ::funAsr, "doubao" to ::doubao)) {
            for (status in listOf(200, 400, 404, 405)) {
                server.enqueue(MockResponse().setResponseCode(status).setBody(" ""{"code":"InvalidParameter","output":{"text":"x"}}" ""))
                val error = failure(start())
                assertTrue("$name $status: $error", error is ModelError.Server)
                assertEquals("$name $status", status, (error as ModelError.Server).status)
            }
        }
    }

    @Test fun messagesThatAreNotTheExpectedShapeEndTheRecognitionWithAnError() {
        val replies = listOf(
            "bailian" to "not json", "bailian" to "[1,2]", "bailian" to " ""{"header":{"event":"result-generated"},"payload":"oops"}" "",
            "funasr" to "not json", "funasr" to "[1,2]", "funasr" to " ""{"is_final":{"x":1}}" "",
        )
        for ((name, reply) in replies) {
            run {
                val start = if (name == "bailian") ::bailian else ::funAsr
                server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send(reply) }
                }))
                val error = failure(start())
                assertTrue("$name <$reply>: $error", error is ModelError.BadResponse)
            }
        }
        // 豆Package是二进制帧:随便几个字节", "or者回了Text
        for (send in listOf<(WebSocket) -> Unit>({ it.send(ByteArray(12) { 7 }.toByteString()) }, { it.send("{}") })) {
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { send(webSocket) }
            }))
            val event = last(doubao())
            assertTrue("doubao: $event", event is SpeechEvent.Failed)
        }
    }
}

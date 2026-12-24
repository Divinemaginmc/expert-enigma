package com.wangzan101.vexia_zovex.voice.vendors

import com.wangzan101.vexia_zovex.calls.OpenAiCallProtocol
import com.wangzan101.vexia_zovex.calls.VolcRealtimeException
import com.wangzan101.vexia_zovex.calls.VolcRealtimeProtocol
import com.wangzan101.vexia_zovex.calls.VolcRealtimeProtocol.string
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.StreamingTtsModel
import com.wangzan101.vexia_zovex.core.model.TtsAudioPart
import com.wangzan101.vexia_zovex.core.model.TtsCapabilities
import com.wangzan101.vexia_zovex.core.model.TtsError
import com.wangzan101.vexia_zovex.core.model.TtsRequest
import com.wangzan101.vexia_zovex.core.model.TtsResponse
import com.wangzan101.vexia_zovex.core.model.Pcm16
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream

/**
 * OpenAI Read aloud走 Realtime(Text进", "Sound出):开一条 Realtime Connection,[OpenAiCallProtocol.speechSession] 设OKSound和Speed,
 * 每段Text发一次 [OpenAiCallProtocol.readAloud],把 `response.output_audio.delta` 的 24 kHz PCM 边收边交给Play。
 * 帧Format和通话共用 [OpenAiCallProtocol];[url] 是 [OpenAiCallProtocol.url] 拼OKConnectionAddress。
 */
internal class OpenAiRealtimeSpeechModel(
    override val name: String,
    override val capabilities: TtsCapabilities,
    private val url: String,
    private val headers: Map<String, String>,
    private val defaultVoice: String,
    private val http: OkHttpClient = VendorHttp.client,
    private val apiKey: String? = null,
) : StreamingTtsModel {
    override fun streamAudio(request: TtsRequest): Flow<TtsAudioPart> = flow {
        val text = request.text.trim()
        if (text.isEmpty()) throw TtsError.Unsupported("text is empty")
        val voice = OpenAiCallProtocol.speechVoice(request.voice?.takeIf { it.isNotBlank() } ?: defaultVoice)
        val socket = VendorHttp.openSocket(url, http, headers = headers, apiKey = apiKey)
        try {
            socket.ws.send(OpenAiCallProtocol.speechSession(voice, request.speed ?: 1f))
            for (piece in VendorTts.pieces(text, PIECE_CHARS)) {
                socket.ws.send(OpenAiCallProtocol.readAloud(piece))
                while (true) {
                    val frame = VendorHttp.within(IDLE_MS, "synthesis") {
                        val next = socket.frames.receiveCatching()
                        next.getOrNull() ?: throw (next.exceptionOrNull() ?: ModelError.StreamCut())
                    }
                    when (val event = OpenAiRealtimeSpeech.event(frame)) {
                        is OpenAiRealtimeSpeech.Event.Audio ->
                            emit(TtsAudioPart.Pcm(event.pcm, OpenAiCallProtocol.SPEECH_RATE, 1))
                        OpenAiRealtimeSpeech.Event.Done -> break
                        null -> Unit
                    }
                }
            }
        } finally {
            socket.ws.close(1000, null)
        }
    }

    override suspend fun synthesize(request: TtsRequest): TtsResponse {
        val out = ByteArrayOutputStream()
        streamAudio(request).collect { (it as? TtsAudioPart.Pcm)?.let { pcm -> out.write(pcm.bytes) } }
        if (out.size() == 0) throw TtsError.BadAudio("no audio returned")
        return TtsResponse(Pcm16.wav(out.toByteArray(), OpenAiCallProtocol.SPEECH_RATE), "audio/wav", OpenAiCallProtocol.SPEECH_RATE)
    }

    private companion object {
        /** 一次Reply念的字数;太长的Reply会被OutputUp限截断,按句切开分几次念。 */
        const val PIECE_CHARS = 1000
        /** 两帧之间最多等多久。 */
        const val IDLE_MS = 30_000L
    }
}

/** Realtime Read aloud收到的Server端事件:只认Audio片段", "ReplyUntil和报错,其它(会话", "Text稿)Skipped。 */
internal object OpenAiRealtimeSpeech {
    sealed interface Event {
        class Audio(val pcm: ByteArray) : Event
        data object Done : Event
    }

    fun event(text: String): Event? {
        val frame = VolcRealtimeProtocol.parse(text, VolcRealtimeProtocol.OPENAI_MAX_FRAME_CHARS)
            ?: throw ModelError.BadResponse("not a realtime event")
        return when (frame.string("type")) {
            "response.output_audio.delta" -> Event.Audio(
                VolcRealtimeProtocol.pcm(frame, VolcRealtimeProtocol.OPENAI_MAX_OUTPUT_BYTES)
                    ?: throw TtsError.BadAudio("audio delta is not valid PCM"),
            )
            "response.done" -> {
                val response = frame["response"] as? JsonObject
                // incomplete:念到OutputUp限停了,已收到的照播
                if (response?.string("status") in setOf("completed", "incomplete")) Event.Done
                else throw error((response?.get("status_details") as? JsonObject)?.get("error") as? JsonObject)
            }
            "error" -> throw error(frame["error"] as? JsonObject)
            else -> null
        }
    }

    private fun error(error: JsonObject?): ModelError = when (OpenAiCallProtocol.errorKind(error)) {
        VolcRealtimeException.Kind.AUTH -> ModelError.Auth()
        VolcRealtimeException.Kind.RATE_LIMITED ->
            if (error?.string("code") == "insufficient_quota") ModelError.QuotaExceeded() else ModelError.RateLimited(null)
        else -> if (error?.string("code") == "model_not_found") ModelError.ModelNotFound(detail = error.string("message").orEmpty())
        else ModelError.Server(0, error?.string("message") ?: error?.string("code"))
    }
}

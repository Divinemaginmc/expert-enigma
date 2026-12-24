package com.wangzan101.vexia_zovex.core.model

import kotlinx.coroutines.flow.Flow
import java.io.ByteArrayOutputStream
import java.util.Base64

/** 把Text变成Sound的Model。和ConversationsModel分开：NoneContext", "Tool calling和思维链。 */
interface TtsModel {
    /** Model name，只用于Records。 */
    val name: String

    val capabilities: TtsCapabilities

    /** Error时抛 [ModelError] or [TtsError]。 */
    suspend fun synthesize(request: TtsRequest): TtsResponse
}

/** Supported按Audio块交付的Voice model。[synthesize] 仍Ready于Save完整Audio。 */
interface StreamingTtsModel : TtsModel {
    /** 收集时发起请求。每次合成交付 PCM 分块or一份完整Audio，Cancel收集时释放Connection。 */
    fun streamAudio(request: TtsRequest): Flow<TtsAudioPart>
}

sealed interface TtsAudioPart {
    /** PCM16LE 的完整交错帧。同一次合成的采样率", "声道数固定。 */
    data class Pcm(val bytes: ByteArray, val sampleRate: Int, val channels: Int) : TtsAudioPart

    data class Complete(val response: TtsResponse) : TtsAudioPart
}

/**
 * 一次Read aloud请求。[voice] 为空时用Model/Settings里的DefaultVoice；[speed] 为空时用ProvidersDefault；
 * [format] 是希望的OutputFormat（wav/mp3/opus/aac/flac），Providers不一定都Supported。
 */
data class TtsRequest(
    val text: String,
    val voice: String? = null,
    val speed: Float? = null,
    val format: String = "wav",
)

/** 合成OKAudio。原始 PCM 已由适配器Package成 WAV；[sampleRate] 读不出来时为 null。 */
class TtsResponse(val bytes: ByteArray, val mime: String, val sampleRate: Int? = null, val durationMs: Long? = null)

/** 已经写进Workspace的一段Audio。 */
class StoredAudio(val path: String, val bytes: Int, val mime: String, val durationMs: Long? = null)

/** 已经存进音乐库的一段Audio。 */
class SavedAudio(val savedAs: String, val uri: String, val bytes: Long)

/**
 * 一个Voice modelWhat it can do。[voices] 为 null 表示不限制/Unknown（Voice名由Providers校验）；
 * [maxChars] 是单次文本Up限；[formats] 是能Output的容器Format。
 */
data class TtsCapabilities(
    val voices: Set<String>? = null,
    val maxChars: Int = 4000,
    val formats: Set<String> = setOf("wav", "mp3"),
)

/** Voice model自己的限制：请求不合法", "Back的不是Audio", "Audio太Large。 */
sealed class TtsError(message: String) : Exception(message) {
    class Unsupported(message: String) : TtsError(message)
    class BadAudio(message: String) : TtsError(message)
    class TooLarge(val bytes: Long) : TtsError("audio is too large")
}

/** GenerateAudio的最Large字节数；超过不往Play器/Workspace交。 */
internal const val MAX_TTS_BYTES = 20 * 1024 * 1024

/** 从Files头认Audio容器；认不出为 null。只认 TTS 常见的几种。 */
internal fun sniffAudioMime(bytes: ByteArray): String? = when {
    bytes.size >= 12 && ascii(bytes, 0, 4) == "RIFF" && ascii(bytes, 8, 4) == "WAVE" -> "audio/wav"
    bytes.size >= 3 && ascii(bytes, 0, 3) == "ID3" -> "audio/mpeg"
    bytes.size >= 2 && u8(bytes, 0) == 0xFF && (u8(bytes, 1) and 0xF6) == 0xF0 -> "audio/aac"
    bytes.size >= 2 && u8(bytes, 0) == 0xFF && (u8(bytes, 1) and 0xE0) == 0xE0 -> "audio/mpeg"
    bytes.size >= 4 && ascii(bytes, 0, 4) == "OggS" -> "audio/ogg"
    bytes.size >= 4 && ascii(bytes, 0, 4) == "fLaC" -> "audio/flac"
    else -> null
}

internal fun audioMimeOrBad(bytes: ByteArray, declared: String?): String {
    sniffAudioMime(bytes)?.let { return it }
    if (bytes.size >= 4 && ascii(bytes, 0, 4) == "RIFF") {
        throw TtsError.BadAudio("response is not a complete audio file")
    }
    return declared?.substringBefore(';')?.takeIf { it.startsWith("audio/") }
        ?: throw TtsError.BadAudio("response is not a known audio format")
}

/** 完整收到 RIFF/WAVE 后，将流式响应的Unknown长度写回，以便 Android 按FilesPlay。 */
internal fun finalizeStreamingWavHeader(bytes: ByteArray) {
    if (bytes.size < 12 || ascii(bytes, 0, 4) != "RIFF" || ascii(bytes, 8, 4) != "WAVE") return
    fun sizeAt(offset: Int): Long =
        (0..3).fold(0L) { size, i -> size or ((bytes[offset + i].toLong() and 0xff) shl (8 * i)) }
    fun putSize(offset: Int, size: Int) {
        for (i in 0..3) bytes[offset + i] = (size ushr (8 * i)).toByte()
    }

    var offset = 12
    while (offset <= bytes.size - 8) {
        val length = sizeAt(offset + 4)
        val start = offset + 8
        if (ascii(bytes, offset, 4) == "data") {
            if (length == 0xffff_ffffL) putSize(offset + 4, bytes.size - start)
            if (sizeAt(4) == 0xffff_ffffL) putSize(4, bytes.size - 8)
            return
        }
        val next = start + length + (length and 1L)
        if (next > bytes.size) return
        offset = next.toInt()
    }
}

/** Gemini inlineData 的 mime 里常带 `rate=24000`；读不出来用 24000。 */
internal fun pcmRateOf(mime: String?): Int = mime?.let { Regex("rate=(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
    ?.takeIf { it in 8_000..192_000 } ?: 24_000

internal fun decodeBase64Audio(data: String, mime: String?): ByteArray = try {
    Base64.getDecoder().decode(data)
} catch (e: IllegalArgumentException) {
    throw TtsError.BadAudio("response is not valid base64")
}

internal fun checkTtsSize(bytes: ByteArray) {
    if (bytes.size > MAX_TTS_BYTES) throw TtsError.TooLarge(bytes.size.toLong())
}

private fun u8(b: ByteArray, at: Int): Int = b[at].toInt() and 0xFF
private fun ascii(b: ByteArray, at: Int, n: Int): String = String(b, at, n, Charsets.ISO_8859_1)

package com.wangzan101.vexia_zovex.voice

import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelHttp
import com.wangzan101.vexia_zovex.core.model.withHeaders
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.voice.model.RetiredVoiceModels
import com.wangzan101.vexia_zovex.voice.model.VoiceCapability
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64

/**
 * 用Providers的Model把一段录音转成Text,API type形态见 [TranscribeMethod]。
 * 报错和ConversationsModel走同一套映射([ModelHttp]),界面可以直接复用现有的Speak法。
 * [headers] 是每个请求都带的头(客户端标识等,见 ClientHeaders),Key 的头由这里按API type类型加。
 */
class Transcriber(
    private val http: OkHttpClient,
    private val headers: Map<String, String> = emptyMap(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 转一段Audio;Error抛 [ModelError](和ConversationsModel同一套)。Back的Text可能是空串(没Listen到话)。
     * [mime]/[filename] 给Providers看Files类型;Default按录音的 WAV,Files转写传原Files的类型。
     */
    suspend fun transcribe(
        p: Provider, key: String?, model: String, method: TranscribeMethod, wav: ByteArray, language: String?,
        mime: String = "audio/wav", filename: String = "audio.wav",
    ): String {
        val base = p.baseUrl.trim().trimEnd('/')
        val gemini = p.kind == ProviderConfig.Kind.Gemini
        val format = formatOf(mime)
        val request = when (method) {
            TranscribeMethod.AudioTranscriptions -> {
                // Providers已Down线的ModelUse成替代(见 RetiredVoiceModels),兜住还没迁进VoiceDirectory的旧Configuring
                val sent = RetiredVoiceModels.current(RetiredVoiceModels.hostOf(base), VoiceCapability.STT, model)
                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("file", filename, wav.toRequestBody(mime.toMediaType()))
                    .addFormDataPart("model", sent)
                    .apply { if (!language.isNullOrBlank()) addFormDataPart(languageField(sent), language) }
                    .build()
                Request.Builder().url("$base/audio/transcriptions").post(body).build()
            }
            TranscribeMethod.ChatInputAudio, TranscribeMethod.ChatInputAudioUri, TranscribeMethod.ChatInputAudioOnly -> {
                val data = if (method == TranscribeMethod.ChatInputAudio) base64(wav) else "data:$mime;base64,${base64(wav)}"
                val payload = buildJsonObject {
                    put("model", model)
                    put("stream", false)
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", buildJsonArray {
                                add(buildJsonObject {
                                    put("type", "input_audio")
                                    putJsonObject("input_audio") { put("data", data); put("format", format) }
                                })
                                // 专做转写的Model不收Text块;通用ModelNone这句Instructions会当成Chat回话
                                if (method != TranscribeMethod.ChatInputAudioOnly) {
                                    add(buildJsonObject { put("type", "text"); put("text", INSTRUCTION) })
                                }
                            })
                        })
                    })
                }
                Request.Builder().url("$base/chat/completions").post(payload.toString().toRequestBody(JSON)).build()
            }
            TranscribeMethod.GeminiInline -> {
                val payload = buildJsonObject {
                    put("contents", buildJsonArray {
                        add(buildJsonObject {
                            put("parts", buildJsonArray {
                                add(buildJsonObject {
                                    putJsonObject("inline_data") { put("mime_type", mime); put("data", base64(wav)) }
                                })
                                add(buildJsonObject { put("text", INSTRUCTION) })
                            })
                        })
                    })
                }
                // 和Conversations适配器一样:/v1beta 在这里补Up;Address末尾已带的(Voice services自带的Address)先去掉,免得重复
                Request.Builder().url("${base.removeSuffix("/v1beta")}/v1beta/models/$model:generateContent").post(payload.toString().toRequestBody(JSON)).build()
            }
        }
        val authHeader = if (gemini) "x-goog-api-key" else "Authorization"
        val reply = ModelHttp.send(http, request.withHeaders(headers, key, authHeader))
        if (!reply.ok) {
            throw if (gemini) ModelHttp.geminiError(reply.status, reply.retryAfter, reply.body, model)
            else ModelHttp.openAiError(reply.status, reply.retryAfter, reply.body, model)
        }
        return parse(method, reply.body)
    }

    private fun parse(method: TranscribeMethod, body: String): String {
        val root = try { json.parseToJsonElement(body) as? JsonObject } catch (e: Exception) { null }
            ?: throw ModelError.BadResponse("not json: ${body.take(120)}")
        val text = when (method) {
            TranscribeMethod.AudioTranscriptions -> root.str("text")
            TranscribeMethod.ChatInputAudio, TranscribeMethod.ChatInputAudioUri, TranscribeMethod.ChatInputAudioOnly -> {
                val msg = ((root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
                when (val c = msg?.get("content")) {
                    is JsonPrimitive -> c.contentOrNull
                    // Content是分块数组的:把Text块拼起来
                    is JsonArray -> c.mapNotNull { (it as? JsonObject)?.str("text") }.joinToString(" ")
                    else -> null
                }
            }
            TranscribeMethod.GeminiInline -> {
                val cand = (root["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
                val parts = (cand?.get("content") as? JsonObject)?.get("parts") as? JsonArray
                // None任何Text块(比如Mute时只回Until原因)按空串;连候选都None才算Format不对
                if (cand == null) null else parts.orEmpty().mapNotNull { (it as? JsonObject)?.str("text") }.joinToString(" ")
            }
        }
        return (text ?: throw ModelError.BadResponse("no text field: ${body.take(120)}")).trim()
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun base64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)

    /** OpenAI 的 input_audio 只认几种Format名;认不出按 wav。 */
    private fun formatOf(mime: String): String = when (mime.substringAfter('/', " ").substringBefore(';').lowercase()) {
        "mpeg", "mp3" -> "mp3"
        "mp4", "m4a", "x-m4a" -> "m4a"
        "webm" -> "webm"
        "ogg", "opus" -> "ogg"
        else -> "wav"
    }

    companion object {
        private val JSON = "application/json".toMediaType()

        /**
         * 整段转写里指定Language的字段名:gpt-transcribe 一族(含带Date的Versions)用数组 `languages[]` 代替单个 `language`,
         * 两个不能同时发(OpenAI speech-to-text 文档);其它Model照旧 `language`。
         */
        internal fun languageField(model: String): String =
            if (model.startsWith("gpt-transcribe")) "languages[]" else "language"

        /** 发给Model的Instructions:只要原话,不要解释(Model面向英文)。 */
        private const val INSTRUCTION = "Transcribe this recording word for word. Output only the transcript text."

        /** 这家能不能做Speech to text:有 Key 的 OpenAI-compatible", "Responses", "Gemini 可以;Anthropic 和AccountSign in的不行。 */
        fun supports(p: Provider): Boolean = when (p.kind) {
            ProviderConfig.Kind.OpenAiCompat, ProviderConfig.Kind.OpenAiResponses, ProviderConfig.Kind.Gemini -> p.signIn == null
            else -> false
        }
    }
}

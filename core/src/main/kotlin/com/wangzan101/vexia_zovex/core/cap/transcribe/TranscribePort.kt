package com.wangzan101.vexia_zovex.core.cap.transcribe

/** 把一个WorkspaceAudio转成Text。 */
interface TranscribePort {
    /** 路径是 `/workspace/...`；Read file", "选Providers", "发请求都由 App 侧做。 */
    suspend fun transcribe(path: String, language: String?): Transcript
}

/** 转写结果；[language] 是Providers/Settings给的Language，不知道为 null。 */
class Transcript(val text: String, val language: String? = null)

/** 转写自己的错误；Providers的 HTTP 错误仍用 [com.wangzan101.vexia_zovex.core.model.ModelError]。 */
sealed class TranscribeError(message: String) : Exception(message) {
    class Unsupported(message: String) : TranscribeError(message)
    class TooLarge(val bytes: Long) : TranscribeError("audio is too large")
    class BadAudio(message: String) : TranscribeError(message)
}

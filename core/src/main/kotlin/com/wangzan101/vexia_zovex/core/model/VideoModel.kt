package com.wangzan101.vexia_zovex.core.model

/** VideoGenerateModel:Submit一个异步任务,轮询到结果,Back可Download的Video。 */
interface VideoModel {
    val name: String
    val capabilities: VideoCapabilities

    /**
     * Submit并Wait到可Download;任务每进一步调一次 [onProgress](App 侧Use成UserLanguage的短句Show在任务卡片Up)。
     * Error抛 [ModelError](Providers HTTP)or [VideoModelError]。Waiting被Cancel时尽量把Not started yet的Providers任务也Cancel掉。
     */
    suspend fun generate(request: VideoRequest, onProgress: suspend (VideoJobStage) -> Unit = {}): VideoOutput
}

/** 异步Video任务走到了哪一步。 */
enum class VideoJobStage { Submitted, Queued, Running }

/**
 * 一个Video modelWhat it can do。由各家的 [VideoBackend.capabilities] By provider文档逐个Model声明;Tools和Settings页都只看它,不认Providers。
 * [firstFrameKeepsAspect]:带首帧时Output沿用首帧图的宽High比,请求里的宽High比不Worked(适配器不发)。
 * [supportsAudio]:能Generate与画面同步的Sound(适配器据此要Sound);不Confirm的Model为 false,交给ProvidersDefault。
 */
data class VideoCapabilities(
    val durations: IntRange = 4..15,
    val aspects: Set<String> = setOf("16:9", "9:16", "1:1"),
    val resolutions: Set<String> = setOf("480p", "720p"),
    val supportsFirstFrame: Boolean = true,
    val firstFrameKeepsAspect: Boolean = false,
    val supportsAudio: Boolean = false,
    /** 有些Model只接受离散时长，且不同分辨率可选的时长不同。未列出的分辨率沿用连续范围。 */
    val durationsByResolution: Map<String, Set<Int>> = emptyMap(),
) {
    fun durationsFor(resolution: String): Set<Int> =
        durationsByResolution[resolution] ?: durations.toSet()
}

/** 一次Generate请求;参考图由 App 侧从Workspace读成字节,核心只负责发。 */
data class VideoRequest(
    val prompt: String,
    val durationSec: Int,
    val aspect: String,
    val resolution: String,
    val firstFrame: ByteArray? = null,
    val firstFrameMime: String? = null,
)

/** Generate结果:要么是内联字节,要么是一个会过期的DownloadAddress(Calls方必须立即Download)。 */
class VideoOutput(
    val bytes: ByteArray? = null,
    val url: String? = null,
    val mime: String = "video/mp4",
    val jobId: String? = null,
    val durationMs: Long? = null,
)

/**
 * Video model自己的错误;HTTP/Providers错误仍用 [ModelError]。
 * [Failed] 是Providers明确Report任务ErrororCancelled(None产出);[Timeout] 是本地等太久orProviders报任务过期;
 * [Unconfirmed] 是Submit请求Send后Connection断了,不知道Providers有None建任务(可能仍在计费):Calls方不能当作没Submit而Retry。
 */
sealed class VideoModelError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unsupported(message: String) : VideoModelError(message)
    class BadResponse(message: String) : VideoModelError(message)
    class Timeout(message: String) : VideoModelError(message)
    class Failed(message: String) : VideoModelError(message)
    class Unconfirmed(cause: Throwable) : VideoModelError("could not confirm whether the video job was created", cause)
}

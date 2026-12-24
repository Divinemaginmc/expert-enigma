package com.wangzan101.vexia_zovex.core.cap.video

/** WorkspaceVideo的元Data。读不出来时为 0/null。 */
class VideoInfo(
    val path: String,
    val durationMs: Long?,
    val width: Int,
    val height: Int,
    val mime: String,
    val bytes: Long,
    val hasAudio: Boolean,
)

/** 从Video里取出的一帧;JPEG 已经By model能看的尺寸缩过。 */
class VideoFrame(val atMs: Long, val jpeg: ByteArray)

/** 存进影片库的一段Video。 */
class SavedVideo(val savedAs: String, val uri: String, val bytes: Long)

/**
 * VideoCapabilities的 App 侧实现:读WorkspaceVideo的元Data", "抽帧给Model看", "把Video存进影片库。
 * 路径规范化", "符号链接检查", "媒体解码都由 App 侧做;核心只认 `/workspace/...`。
 */
interface VideoPort {
    suspend fun info(path: String): VideoInfo

    /** 均匀取 [count] 帧(1-12);取不到的帧Skipped。 */
    suspend fun frames(path: String, count: Int): List<VideoFrame>

    suspend fun saveToMovies(path: String, name: String?): SavedVideo
}

/** Video自己的错误;读不到/解不开/太Large。 */
sealed class VideoError(message: String) : Exception(message) {
    class Unsupported(message: String) : VideoError(message)
    class TooLarge(val bytes: Long) : VideoError("video is too large")
    class BadVideo(message: String) : VideoError(message)
}

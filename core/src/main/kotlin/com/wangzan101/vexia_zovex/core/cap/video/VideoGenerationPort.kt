package com.wangzan101.vexia_zovex.core.cap.video

import com.wangzan101.vexia_zovex.core.model.VideoCapabilities
import com.wangzan101.vexia_zovex.core.model.VideoJobStage

/** 一段GenerateOKVideo:Workspace路径", "尺寸/时长", "封面(JPEG,可为空)。 */
class VideoTake(
    val path: String,
    val durationMs: Long?,
    val width: Int,
    val height: Int,
    val poster: ByteArray? = null,
)

/** 一次Generate请求;firstFramePath 是Workspace路径,由 App 侧读成字节后交给Model。 */
class VideoGenerationRequest(
    val prompt: String,
    val durationSec: Int,
    val aspect: String,
    val resolution: String,
    val firstFramePath: String? = null,
)

/**
 * GenerateCapabilities的 App 侧实现:调 VideoModel", "Download到Workspace", "抽一帧当封面;进度由Port自己报给任务卡片。
 * Port不认Providers:哪家", "什么协议由 [com.wangzan101.vexia_zovex.core.model.VideoBackend] 决定。
 */
interface VideoGenerationPort {
    val modelName: String
    val capabilities: VideoCapabilities

    /**
     * Submit", "等到可Download", "存进Workspace。Error抛 ModelError/VideoModelError/VideoError。
     * 任务每进一步也报给 [onStage]:Tools据 [VideoJobStage.Submitted] 知道Providers已经收Down(From计费),之后Error不退额度。
     */
    suspend fun generate(request: VideoGenerationRequest, onStage: suspend (VideoJobStage) -> Unit = {}): VideoTake
}

package com.wangzan101.vexia_zovex.core.cap.audio

import com.wangzan101.vexia_zovex.core.model.SavedAudio
import com.wangzan101.vexia_zovex.core.model.StoredAudio
import com.wangzan101.vexia_zovex.core.model.TtsCapabilities
import com.wangzan101.vexia_zovex.core.model.TtsRequest
import com.wangzan101.vexia_zovex.core.model.TtsResponse

/**
 * AudioCapabilities的 App 侧实现:调 TTS", "把合成结果写进Workspace", "把WorkspaceAudio存进音乐库。
 * 路径的规范化", "符号链接检查", "Files句柄核实都由 App 侧做;核心只认 `/workspace/...`。
 */
interface AudioPort {
    val modelName: String
    val capabilities: TtsCapabilities

    /** 合成一段话;Error抛 [com.wangzan101.vexia_zovex.core.model.ModelError] or [com.wangzan101.vexia_zovex.core.model.TtsError]。 */
    suspend fun synthesize(request: TtsRequest): TtsResponse

    /** 把合成结果写进Workspace `/workspace/out/audio/`，Back最终路径；写入经Workspace gate。 */
    suspend fun store(response: TtsResponse, nameHint: String?, text: String): StoredAudio

    /** 把Workspace里的Audio存进 `Music/Vexia Zovex`（MediaStore.Audio）。 */
    suspend fun saveToMusic(path: String, name: String?): SavedAudio

    /** 合成并在本机Play一段话（不落Workspace", "不Send）；Error时抛同样的错误。 */
    suspend fun speak(request: TtsRequest)
}

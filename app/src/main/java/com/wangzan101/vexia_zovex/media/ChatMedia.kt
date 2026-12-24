package com.wangzan101.vexia_zovex.media

import android.content.Intent
import android.graphics.Bitmap
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.web.UploadStaging
import com.wangzan101.vexia_zovex.core.workspace.SandboxPaths
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.ttsModel
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Chat页在本机放的东西:Workspace里Generate的Audio", "Video,Read replies aloud,Video卡片的封面。整个进程一份,由 [VexiaZovexApp.chatMedia] 持有。
 */
class ChatMedia(private val app: VexiaZovexApp) {

    /** PlayWorkspace里的一段Audio(Generate结果);读不到时什么都不做。 */
    suspend fun playWorkspaceAudio(conversationId: String, path: String) {
        val prefix = SandboxPaths.WORKSPACE + "/"
        if (!path.startsWith(prefix)) return
        val rel = path.removePrefix(prefix)
        if (rel.isEmpty() || rel.split('/').any { it.isEmpty() || it == "." || it == ".." }) return
        val bytes = withContext(Dispatchers.IO) {
            try {
                val dirs = SandboxDirs(app)
                val key = app.workspaceResolver.resolve(conversationId)
                dirs.tree.shared {
                    dirs.gate.openRead(dirs.workspace(key), rel).use { g ->
                        if (g.size > 20L * 1024 * 1024) null else g.read(0, g.size.toInt())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } ?: return
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(path.substringAfterLast('.', " ").lowercase())
            ?.takeIf { it.startsWith("audio/") } ?: "audio/wav"
        app.voicePlayer.play(bytes, mime)
    }

    /** 合成一句话并在本机Play;Turn offor未Configuring时Skipped,Error交给Chat页Show。 */
    suspend fun speak(
        text: String,
        synthesize: suspend (String) -> Unit = { words ->
            val voiceModels = VoiceModelEnvironment.get(app)
            if (voiceModels.tts.migrated) {
                readAloudMigrated(
                    words,
                    app.voiceSettings,
                    app,
                    voiceModels.tts,
                    play = { model, requests, streaming -> app.voicePlayer.playRequests(model, requests, streaming) },
                )
            } else {
                readAloud(
                    words,
                    app.voiceSettings,
                    model = { choice, caps -> ProviderStore.get(app).ttsModel(choice, caps) },
                    play = { model, requests, streaming -> app.voicePlayer.playRequests(model, requests, streaming) },
                )
            }
        },
    ) = synthesize(text)

    /**
     * 在系统Play器里OpenWorkspace的一段Video:经关口Copy到缓存Medium转区再交出去,Workspace本身不开放。
     * Medium转区只留Recent一次的副本(Use一段Play时删掉Up一段),其余的启动时清掉。
     */
    suspend fun playWorkspaceVideo(conversationId: String, path: String) {
        val dirs = SandboxDirs(app)
        val root = File(app.cacheDir, VIDEO_PLAY_DIR)
        val staging = UploadStaging(
            root,
            dirs.gate,
            maxFileBytes = AndroidVideoPort.MAX_BYTES,
            maxTotalBytes = AndroidVideoPort.MAX_BYTES,
        )
        val staged = dirs.tree.shared {
            withContext(Dispatchers.IO) {
                root.listFiles()?.forEach { it.deleteRecursively() }
                staging.stage(dirs.workspace(app.workspaceResolver.resolve(conversationId)), listOf(path))
            }
        }
        val file = (staged as? UploadStaging.Result.Ok)?.staged?.files?.firstOrNull() ?: return
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.videoplay", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "video/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }
    }

    /** 取Workspace一段Video的首帧当Chat卡片封面(直接在闸门句柄Up解码,不CopyVideo);读不出来Back null。 */
    suspend fun videoPoster(conversationId: String, path: String): Bitmap? =
        AndroidVideoPort(app, conversationId).poster(path, maxSide = 320)

    companion object {
        /** ChatVideo卡片点开时的Play副本Directory(cacheDir Down);和 res/xml/video_playback_files.xml 对应。 */
        const val VIDEO_PLAY_DIR = "videoplay"
    }
}

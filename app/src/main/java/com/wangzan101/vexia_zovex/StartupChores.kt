package com.wangzan101.vexia_zovex

import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.ShareExporter
import com.wangzan101.vexia_zovex.cap.web.WebFiles
import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.media.ChatMedia
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 启动时的一件Background杂务:清Up次进程留Down的东西", "做一次性的Edit。在 [dispatcher] Up跑。 */
internal class StartupChore(val dispatcher: CoroutineDispatcher, val run: suspend () -> Unit)

/** 在 [scope] 里各自起一个协程跑 [chores]:每件在自己的调度器Up", "互不Wait,一件Error不影响别的。 */
internal fun runStartupChores(scope: CoroutineScope, chores: List<StartupChore>) {
    for (chore in chores) scope.launch(chore.dispatcher) { runCatching { chore.run() } }
}

/** 启动时要跑的杂务;每件各自起一个协程。 */
internal fun VexiaZovexApp.startupChores(): List<StartupChore> {
    val io = Dispatchers.IO
    val default = Dispatchers.Default
    return listOf(
        // 这几件原来就在同一个协程里先后做,保持在一起
        StartupChore(io) {
            // Up次进程在Copyor绑定Share草稿途Medium退出时留Down的临时Files;Directory至多保留一份有效草稿。正在ImportedAttachments它会留着。
            runCatching { sharedDrafts.cleanup() }
            // Personal Assistant已退役:它的长期主Conversations搬成Sidebar里一条普通Conversations
            runCatching { com.wangzan101.vexia_zovex.chat.PersonalHistoryImport.run(filesDir, conversations, getString(R.string.personal_history_title)) }
                .onFailure { VexiaZovexLog.w("VexiaZovexImport", "Could not import personal assistant history", it) }
            runCatching { updateMirrors.ensureLoaded() }
            runCatching { com.wangzan101.vexia_zovex.task.AndroidDeviceFiles.cleanupStaging(SandboxDirs(this)) }
                .onFailure { VexiaZovexLog.w("VexiaZovexImport", "Could not clean device import staging", it) }
            // Offline voice packs:Up次没Down完的 staging", "旧Versions", "清单里已None的Package
            runCatching {
                // 和VoiceDirectory用同一份存放和清单(见 VoiceModelEnvironment)
                val voice = com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(this)
                val packs = voice.voicePacks
                if (packs != null) {
                    val catalog = voice.voicePackCatalog!!()
                    packs.cleanup(catalog)
                    // Up次在Submit和写进VoiceDirectory之间被杀:Files装着", "Directory里NoneModel,补Up
                    com.wangzan101.vexia_zovex.voice.ondevice.VoicePackInstaller.restoreInstalled(catalog, packs, voice.catalog)
                }
            }.onFailure { VexiaZovexLog.w("VexiaZovexVoice", "Could not clean voice packs", it) }
        },
        // Up次Export写到一半被杀留Down的空壳条目
        StartupChore(default) { ShareExporter(this).cleanPending() },
        // Up次存音乐库写到一半被杀留Down的空壳条目
        StartupChore(default) { com.wangzan101.vexia_zovex.cap.audio.AudioExporter(this).cleanPending() },
        StartupChore(default) { com.wangzan101.vexia_zovex.media.AudioShareExporter(this).cleanPending() },
        // Up次存Photos写到一半被杀留Down的空壳条目
        StartupChore(default) { com.wangzan101.vexia_zovex.cap.image.ImageExporter(this).cleanPending() },
        // Up次ShareImages", "VideoCopy到一半被杀留Down的空壳条目
        StartupChore(default) { com.wangzan101.vexia_zovex.media.ShareFileExporter(this).cleanPending() },
        // Up次存影片库写到一半被杀留Down的空壳条目
        StartupChore(default) { com.wangzan101.vexia_zovex.media.VideoExporter(this).cleanPending() },
        // Up次进程留Down的WebUp传副本
        StartupChore(default) { WebFiles.clearStale(this, SandboxDirs(this).gate) },
        // Up次进程留Down的VideoPlay副本
        StartupChore(io) { File(cacheDir, ChatMedia.VIDEO_PLAY_DIR).deleteRecursively() },
        // Up次进程Download到一半的Generate video
        StartupChore(io) { File(cacheDir, com.wangzan101.vexia_zovex.media.AndroidVideoGenerationPort.CACHE_DIR).deleteRecursively() },
        // Up次On a call进程被杀留Down的录音临时Files(两路原始Audio未加密)
        StartupChore(io) { com.wangzan101.vexia_zovex.calls.CallRecordings.cleanupTemp(File(filesDir, "call-recordings")) },
        // Update已经装Up后,关于页DownOK安装Package
        StartupChore(io) { apkUpdater.dropInstalled() },
    )
}

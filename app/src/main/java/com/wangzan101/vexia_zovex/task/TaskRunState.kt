package com.wangzan101.vexia_zovex.task

import android.graphics.Bitmap
import com.wangzan101.vexia_zovex.cap.phone.display.PipInput
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.GeneratedAudio
import com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto
import com.wangzan101.vexia_zovex.core.cap.image.SavedImage
import com.wangzan101.vexia_zovex.core.agent.GeneratedVideo
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppMark
import com.wangzan101.vexia_zovex.core.model.SavedAudio
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.takeover.Takeover
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 一个任务的界面可见Status：14 个 [Mirrored] Status流 + 发布锁 + Until标志。
 * 原 TaskRun 里的Status机整体搬到这里；[shownRef] 替代原 `service.taskState.shownRun === this@TaskRun` 的判断。
 * 字段用 [internal] 暴露给同模块的 TaskRun 及其拆出的子对象直接读写（这是纯移动，不引入New的封装）。
 */
internal class TaskRunState(
    private val service: TaskService,
    private val conversationId: String,
    private val env: TaskEnvironment,
    private val shownRef: () -> Boolean,
) {
    internal inner class Mirrored<T>(initial: T, private val shown: MutableStateFlow<T>) {
        private val own = MutableStateFlow(initial)
        val flow: StateFlow<T> = own.asStateFlow()
        var value: T
            get() = own.value
            set(v) {
                synchronized(service.taskState.shownLock) {
                    own.value = v
                    if (shownRef()) shown.value = v
                }
            }
        fun copyOut() { shown.value = own.value }
    }

    internal val _runId = Mirrored<String?>(null, service.taskState._runId)
    internal val _sharedFiles = Mirrored<List<SharedFile>>(emptyList(), service.taskState._sharedFiles)
    internal val _audios = Mirrored<List<GeneratedAudio>>(emptyList(), service.taskState._audios)
    internal val _photos = Mirrored<List<GeneratedPhoto>>(emptyList(), service.taskState._photos)
    internal val _videos = Mirrored<List<GeneratedVideo>>(emptyList(), service.taskState._videos)
    internal val _miniapps = Mirrored<List<MiniAppMark>>(emptyList(), service.taskState._miniapps)
    internal val _state = Mirrored<TaskState>(TaskState.Running(0, TaskService.PREPARING), service.taskState._state)
    /** 同一Status带UpConversations编号,和 [_state] 一起写:界面据此只收屏Up那个Conversations的Status。 */
    internal val _tagged = Mirrored<Pair<String, TaskState>?>(conversationId to _state.value, service.taskState._shownTask)
    internal val _takeoverStage = Mirrored(Takeover.Stage.None, service.taskState._takeoverStage)
    internal val _frames = Mirrored<Bitmap?>(null, service.taskState._frames)
    /** Personal Assistant的缩略图只收本任务获准展示的Phone画面。 */
    internal val _phoneFrames = MutableStateFlow<Bitmap?>(null)
    internal val _activities = Mirrored<List<RunEvent.Activity>>(emptyList(), service.taskState._activities)
    /** 活动只追加;发布的是前 n 条的Read only视图,每来一条不Copy已有的。 */
    internal val activityLog = ArrayList<RunEvent.Activity>()
    internal val _steers = Mirrored<List<SteerNote>>(emptyList(), service.taskState._steers)
    internal val _displayId = Mirrored(-1, env.agentDisplayId)
    /** Small窗直接Actions的口子:屏建OK才有,释放时Clear。 */
    internal val _pipInput = Mirrored<PipInput?>(null, service.taskState._pipInput)
    /** Small窗目标 App 的Sound被UserRestore过(按钮转向「Mute」);跟着真实AudioRecords走,Phone侧清掉时回到 false。 */
    internal val _pipSoundOn = Mirrored(false, service.taskState._pipSoundOn)
    /** Virtual displayUpOpen过 App:画Medium画据此才出来(只建了空屏", "没Open过 App 时None画面)。 */
    internal val _appShown = Mirrored(false, env.agentAppShown)
    /** 正In useBuilt-in browser:画Medium画ChangeShowWeb画面。 */
    internal val _webOpen = Mirrored(false, env.webScreenOpen)

    val state: StateFlow<TaskState> = _state.flow
    val runId: StateFlow<String?> = _runId.flow
    /** 本任务Export的Files;Until时随这一轮存进Conversations。 */
    val sharedFiles: StateFlow<List<SharedFile>> = _sharedFiles.flow
    /** 本任务Generate并留在Workspace里的Audio;Until时随这一轮存进Conversations。 */
    val audios: StateFlow<List<GeneratedAudio>> = _audios.flow
    /** 本任务Generate并留在Workspace里的图;Until时随这一轮存进Conversations。 */
    val photos: StateFlow<List<GeneratedPhoto>> = _photos.flow
    /** 本任务Generate并留在Workspace里的Video;Until时随这一轮存进Conversations。 */
    val videos: StateFlow<List<GeneratedVideo>> = _videos.flow
    /** 本任务存的Mini apps", "往Mini apps里写的几批;Until时随这一轮存进Conversations。 */
    val miniapps: StateFlow<List<MiniAppMark>> = _miniapps.flow
    val takeoverStage: StateFlow<Takeover.Stage> = _takeoverStage.flow
    val frames: StateFlow<Bitmap?> = _frames.flow
    val phoneFrames: StateFlow<Bitmap?> = _phoneFrames.asStateFlow()
    /** 本任务到此刻的活动(实际做过的事);Floating capsule的卡片按任务取,不只看ShowMedium的那个。 */
    val activities: StateFlow<List<RunEvent.Activity>> = _activities.flow
    /** 本任务的Virtual display编号;屏到用到System command", "事件Toolsor第一次Open app 时才建,之前和释放之后为 -1。 */
    val displayId: StateFlow<Int> = _displayId.flow
    val pipInput: StateFlow<PipInput?> = _pipInput.flow
    val pipSoundOn: StateFlow<Boolean> = _pipSoundOn.flow
    val webOpen: StateFlow<Boolean> = _webOpen.flow
    /** 本任务Running插的话和它们的去向;Floating capsule的Conversations卡片按任务取。 */
    val steers: StateFlow<List<SteerNote>> = _steers.flow

    /** 带Conversations编号的那份先写:收Don’t send编号的Status时读到的编号就已经是这个任务的。 */
    private val mirrored = listOf(_runId, _sharedFiles, _audios, _photos, _videos, _miniapps, _tagged, _state, _takeoverStage, _frames, _displayId, _pipInput, _pipSoundOn, _appShown, _webOpen, _activities, _steers)

    /** 发布与收尾互斥;[ended] 之后不再写Status,迟到的发布不能盖掉终态or重New拿锁。 */
    internal val publishLock = Any()
    internal var ended = false

    internal fun setState(s: TaskState) = synchronized(service.taskState.shownLock) {
        _tagged.value = conversationId to s
        _state.value = s
    }

    /** 成为ShowMedium的任务时,把自己的各项抄到Server对外的流。 */
    internal fun copyOut() = synchronized(service.taskState.shownLock) {
        mirrored.forEach { it.copyOut() }
    }

    /** 此刻要Show的Status;已收尾时为空,不再RedrawNotifications。 */
    internal fun shownState(): TaskState? = synchronized(publishLock) { if (ended) null else _state.value }

    internal fun logView(n: Int): List<RunEvent.Activity> = object : AbstractList<RunEvent.Activity>() {
        override val size = n
        override fun get(index: Int): RunEvent.Activity = synchronized(activityLog) { activityLog[index] }
    }

    /** SandboxExport了一个Files(share_file or `vexia_zovex share`)。 */
    fun addShared(f: SharedFile) = synchronized(service.taskState.shownLock) { _sharedFiles.value = _sharedFiles.value + f }

    /** AudioCapabilitiesGenerate了一段Audio(写进Workspace时由Port回调)。 */
    fun addAudio(a: GeneratedAudio) = synchronized(service.taskState.shownLock) {
        _audios.value = _audios.value + a
    }

    /** VideoCapabilitiesGenerate了一段Video(写进Workspace时由Port回调)。 */
    fun addVideo(v: GeneratedVideo) = synchronized(service.taskState.shownLock) {
        _videos.value = _videos.value + v
    }

    /** Mini apps存OK了", "往里写了一批(由Mini appsPort在CallsOK后回调,见 MiniApps.taskPort)。 */
    fun addMiniApp(m: MiniAppMark) = synchronized(service.taskState.shownLock) {
        _miniapps.value = _miniapps.value + m
    }

    /** AudioCapabilities把一段Audio存进了音乐库:当作这一轮Export的Files,Chat里出现卡片。 */
    fun addSavedAudio(s: SavedAudio) {
        addShared(SharedFile(s.savedAs.substringAfterLast('/'), s.bytes, s.savedAs, s.uri))
    }

    /** ImagesCapabilitiesGenerate了一张图(写进Workspace时由Port回调)。 */
    fun addPhoto(p: GeneratedPhoto) = synchronized(service.taskState.shownLock) {
        _photos.value = _photos.value + p
    }

    /** ImagesCapabilities把一张图存进了Photos:当作这一轮Export的Files,Chat里出现「已存入Photos」的卡片。 */
    fun addSaved(s: SavedImage) {
        addShared(SharedFile(s.savedAs.substringAfterLast('/'), s.bytes, s.savedAs, s.uri))
    }

    fun clearTakeoverStage() { _takeoverStage.value = Takeover.Stage.None }

    fun draftText(): String? = (_state.value as? TaskState.Running)?.preview?.takeIf(String::isNotBlank)

    fun hasStopMaterial(draft: String?): Boolean = synchronized(activityLog) { activityLog.isNotEmpty() } || !draft.isNullOrBlank()
}

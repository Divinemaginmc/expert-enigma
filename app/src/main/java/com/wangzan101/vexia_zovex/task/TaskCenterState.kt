package com.wangzan101.vexia_zovex.task

import android.graphics.Bitmap
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.remote.RemoteSteer
import com.wangzan101.vexia_zovex.takeover.Takeover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * 任务RunningUser在同一Conversations里插的话:[Pending] 刚Send", "还没送到任务,[Received] 任务的收件箱已收Down(Next就处理),
 * [Joined] 已交给Current任务的Model,[Next] 任务已收尾", "作为Down一件事,[Cancelled] StoporCurrent任务收尾时没用Up的Remote插话,[Withdrawn] User已撤回。
 */
enum class SteerState { Pending, Received, Joined, Next, Cancelled, Withdrawn }

/** 还没交给Model的插话(任务就此收尾时作为Down一件事,Stop时作废)。 */
val SteerState.unconsumed: Boolean get() = this == SteerState.Pending || this == SteerState.Received

/**
 * [interrupted] 是这句插话撤掉的那段Reply里User已经看到的字;[finished] 是这句插话交给Model之前", "已经Speak完Show出来的Reply。
 * 两者都Show在插话Up方;None时为 null。
 */
data class SteerNote(
    val id: String, val text: String, val state: SteerState, val interrupted: String? = null, val finished: String? = null,
    val remote: Boolean = false,
)

/** Computer只看到自己追加的Messages去向,Don’t sendPhoneUp插的话or正文;Remote插话撤不回(`RunInbox.withdrawSteer`),[SteerState.Withdrawn] 只为穷举,按没用Up报。 */
internal fun remoteSteers(notes: List<SteerNote>, finished: Boolean = false): List<RemoteSteer> = notes.filter { it.remote }.map {
    RemoteSteer(it.id, when (it.state) {
        SteerState.Pending, SteerState.Received -> if (finished) "not_applied" else "received"
        SteerState.Joined -> "joined"
        SteerState.Next, SteerState.Cancelled, SteerState.Withdrawn -> "not_applied"
    })
}

/**
 * 运行事件里插话交给Model的先后:`reply_interrupted`([interrupted])or `reply_finished_before_steer`([finished])先到,
 * 紧接着这一批插话逐句 `steer_received`,那段字只挂到其Medium第一句Up([joined])。
 */
class SteerJoin {
    @Volatile private var cut: String? = null
    @Volatile private var done: String? = null

    fun interrupted(text: String) { cut = text }

    fun finished(text: String) { done = text }

    /** [id] 这句已交给Model:标成 [SteerState.Joined],有刚Remember的那段字就挂Up(用过即清)。 */
    fun joined(notes: List<SteerNote>, id: String): List<SteerNote> {
        val c = cut.also { cut = null }
        val d = done.also { done = null }
        return notes.map {
            if (it.id == id) it.copy(state = SteerState.Joined, interrupted = c ?: it.interrupted, finished = d ?: it.finished) else it
        }
    }
}

/** 进程内 TaskCenter 的展示Status，由 App 容器持有，Service 只是写入它的宿主。[lowRam] 是Low内存Device，任务总数Up限按它定。 */
class TaskCenterState(lowRam: Boolean) {
    val shownLock = Any()
    @Volatile var shownRun: TaskRun? = null

    val _runs = MutableStateFlow<List<TaskRun>>(emptyList())
    val runs: StateFlow<List<TaskRun>> = _runs.asStateFlow()
    val _activeConversations = MutableStateFlow<List<String>>(emptyList())
    val activeConversations: StateFlow<List<String>> = _activeConversations.asStateFlow()
    val _shownTask = MutableStateFlow<Pair<String, TaskState>?>(null)
    val shownTask: StateFlow<Pair<String, TaskState>?> = _shownTask.asStateFlow()
    fun run(conversationId: String): TaskRun? = _runs.value.firstOrNull { it.conversationId == conversationId }
    /**
     * 渠道里 [threadId] 这段Conversations回过来的话交给谁:先找在这段Conversations里等机主Answer的任务(Scheduled task的提问发到机主私聊,
     * 和它自己的Conversations不是一个),None就按Conversations找。
     */
    fun asking(threadId: String): TaskRun? =
        _runs.value.firstOrNull { it.askThread == threadId && it.activeAsk != null } ?: run(threadId)
    fun show(conversationId: String) { run(conversationId)?.show() }

    /**
     * 任务总数Up限(不是Phone座位数):一建OK就是这台Device的Up限([TaskCapacity]),任务Server每次决定From还是Queue时照样写入;
     * 前台据此预判派出的活From还是Queue,任务Server还没登记过任务时也是这个数。
     */
    val _parallelLimit = MutableStateFlow(ParallelLimit(TaskCapacity.max(lowRam), null))
    val parallelLimit: StateFlow<ParallelLimit> = _parallelLimit.asStateFlow()

    val _state = MutableStateFlow<TaskState>(TaskState.Idle)
    val state: StateFlow<TaskState> = _state.asStateFlow()
    val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    val _takeoverStage = MutableStateFlow(Takeover.Stage.None)
    val takeoverStage: StateFlow<Takeover.Stage> = _takeoverStage.asStateFlow()
    val _conversationId = MutableStateFlow<String?>(null)
    val conversationId: StateFlow<String?> = _conversationId.asStateFlow()
    val _runId = MutableStateFlow<String?>(null)
    val _sharedFiles = MutableStateFlow<List<SharedFile>>(emptyList())
    val sharedFiles: StateFlow<List<SharedFile>> = _sharedFiles.asStateFlow()
    /** ShowMedium的任务到此刻Generate的Audio;Until时随这一轮存进Conversations。 */
    val _audios = MutableStateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedAudio>>(emptyList())
    val audios: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedAudio>> = _audios.asStateFlow()
    /** ShowMedium的任务到此刻Generate的图;Until时随这一轮存进Conversations。 */
    val _photos = MutableStateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto>>(emptyList())
    val photos: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto>> = _photos.asStateFlow()
    /** ShowMedium的任务到此刻Generate的Video;Until时随这一轮存进Conversations。 */
    val _videos = MutableStateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedVideo>>(emptyList())
    val videos: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedVideo>> = _videos.asStateFlow()
    val _miniapps = MutableStateFlow<List<com.wangzan101.vexia_zovex.core.miniapp.MiniAppMark>>(emptyList())
    val miniapps: StateFlow<List<com.wangzan101.vexia_zovex.core.miniapp.MiniAppMark>> = _miniapps.asStateFlow()
    val _endedRunId = MutableStateFlow<String?>(null)
    val endedRunId: StateFlow<String?> = _endedRunId.asStateFlow()
    val _endedRunIds = MutableStateFlow<Map<String, String?>>(emptyMap())
    val endedRunIds: StateFlow<Map<String, String?>> = _endedRunIds.asStateFlow()
    /** ShowMedium的任务到此刻的活动(实际做过的事,From运行事件)。 */
    val _activities = MutableStateFlow<List<RunEvent.Activity>>(emptyList())
    val activities: StateFlow<List<RunEvent.Activity>> = _activities.asStateFlow()
    /** ShowMedium的任务收到的插话和它们的去向。 */
    val _steers = MutableStateFlow<List<SteerNote>>(emptyList())
    val steers: StateFlow<List<SteerNote>> = _steers.asStateFlow()
    /** Stop之后正在写交代的那几次运行(运行编号);写OK记进Conversations", "or写不成,就拿掉。 */
    val _summarizing = MutableStateFlow<Set<String>>(emptySet())
    val summarizing: StateFlow<Set<String>> = _summarizing.asStateFlow()
    /**
     * 收尾后还在补写交代(Stop的交代", "Could not finish it前的进度)的会话。收尾前登记", "写OKor写不成再拿掉,
     * 前台据此等交代写OK再带回所属的Chat([com.wangzan101.vexia_zovex.frontdesk.AppDeskTaskPort.closingNote])。
     */
    val _closing = MutableStateFlow<Set<String>>(emptySet())
    val closing: StateFlow<Set<String>> = _closing.asStateFlow()
    val _frames = MutableStateFlow<Bitmap?>(null)
    val frames: StateFlow<Bitmap?> = _frames.asStateFlow()
    /** ShowMedium任务的Small窗Input口:只有建了Virtual display", "开着「直接Actions」开关时才有,屏释放后回到 null。 */
    val _pipInput = MutableStateFlow<com.wangzan101.vexia_zovex.cap.phone.display.PipInput?>(null)
    val pipInput: StateFlow<com.wangzan101.vexia_zovex.cap.phone.display.PipInput?> = _pipInput.asStateFlow()
    /** ShowMedium任务的Small窗目标Sound是否被UserRestore过:按钮据此Show「Turn sound back on」or「Mute」。 */
    val _pipSoundOn = MutableStateFlow(false)
    val pipSoundOn: StateFlow<Boolean> = _pipSoundOn.asStateFlow()
}

/** 此刻有Virtual display(or开着Web)的任务所在的会话;没人看时不跟。通话页的任务卡据此Show「View screen」。 */
@OptIn(ExperimentalCoroutinesApi::class)
fun TaskCenterState.screenConversations(scope: CoroutineScope): StateFlow<Set<String>> =
    runs.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptySet())
        else combine(list.map { run ->
            combine(run.displayId, run.webOpen) { display, web -> run.conversationId.takeIf { display >= 0 || web } }
        }) { ids -> ids.filterNotNull().toSet() }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptySet())

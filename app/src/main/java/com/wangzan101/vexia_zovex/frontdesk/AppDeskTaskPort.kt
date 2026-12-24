package com.wangzan101.vexia_zovex.frontdesk

import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.ui.deskActionSteps
import com.wangzan101.vexia_zovex.core.agent.AttachmentLines
import com.wangzan101.vexia_zovex.core.agent.Conversation
import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.RunProgress
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.frontdesk.DeskStep
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPort
import com.wangzan101.vexia_zovex.core.frontdesk.DispatchOutcome
import com.wangzan101.vexia_zovex.core.frontdesk.deskLine
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import com.wangzan101.vexia_zovex.task.ConfirmationCopy
import com.wangzan101.vexia_zovex.ui.ToolLabels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 带进子会话的前台Attachments,在Speak明里列在这一行Down面。 */
internal const val CARRIED_FILES = "User之前在Conversations里发过的Files,已放进Workspace:"

/** 接着Up一件的结果派单时,Up一件交给User的Files(文档等)放进New任务Workspace的那一行。 */
internal const val CARRIED_RESULT_FILES = "Up一件任务交给User的Files,已放进Workspace:"

/** 派出去的任务这么久还没在任务Server里登记(Server没起来", "被挡Down),当成没From。 */
const val DESK_START_TIMEOUT_MS = 60_000L

/** 收尾后等交代写OK最多这么久(写交代要调一次Model);过了就不等,当作None。 */
const val DESK_CLOSING_TIMEOUT_MS = 120_000L

/** Port眼里一件在跑orQueue的Background任务;产品里Package着 [com.wangzan101.vexia_zovex.task.TaskRun]。 */
interface DeskRun {
    val conversationId: String
    /** 这次运行在任务Server里的编号;同一个子会话里先后开的几次运行各不相同。 */
    val key: String
    val state: StateFlow<TaskState>
    val activities: Flow<List<RunEvent.Activity>> get() = emptyFlow()
    /** 这次运行记进会话那一轮的编号([Turn.runId]);None yet时为 null。 */
    val runId: String? get() = null

    /** 补一句User的话;任务收Down了Back true。 */
    fun steer(words: String): Boolean
    fun answer(words: String)
    fun cancel()
}

/**
 * 前台的任务Port:每件活开一个New的子会话(挂在前台会话Down),把User原话和前台Speak明分开交给任务Server;
 * 任务编号就是子会话编号。New子会话里一定None任务,Server收到后按New任务FromorQueue,Speak明不会被当成插话丢掉。
 *
 * 任务Server异步登记任务,所以每件活的Status由这里另持一份:先是 Idle,任务登记后跟着它的Status走,收尾即停;
 * [startTimeoutMs] 内一直没登记就记成没From。重开会话时接回的子会话,任务还在的跟着它走;任务已不在的按子会话Last一轮
 * Remember的结局给终态,连结局都没Remember(进程Medium途没了)的直接记成Interrupt([interrupted]),不等登记", "也不占并行Location。
 *
 * [runs]/[current] 是任务Server里此刻在跑和Queue的任务(Queue的按先后),[start] 交给任务Server,[parallelLimit] 是此刻能同时跑几个(任务总数Up限,不是Phone座位数)。
 */
class AppDeskTaskPort(
    private val conversations: ConversationStore,
    private val runs: Flow<List<DeskRun>>,
    private val current: () -> List<DeskRun>,
    private val start: (words: String, conversationId: String, brief: String?) -> Unit,
    private val parallelLimit: () -> Int,
    private val scope: CoroutineScope,
    private val notStarted: () -> String,
    private val interrupted: () -> String,
    private val startTimeoutMs: Long = DESK_START_TIMEOUT_MS,
    /** 把前台会话Workspace里User发过的FilesCopy进子会话,Back放OK (Sandbox路径, 字节数)。 */
    private val carryFiles: (parent: String, child: String) -> List<Pair<String, Long>> = { _, _ -> emptyList() },
    /** 把任务 resultOf 交给User的FilesCopy进子会话,Back放OK (Sandbox路径, 字节数)。 */
    private val carryResult: (resultOf: String, child: String) -> List<Pair<String, Long>> = { _, _ -> emptyList() },
    /** 任务交给User的Files(Text文档带全文)。 */
    private val documentsOf: (taskId: String) -> List<com.wangzan101.vexia_zovex.core.frontdesk.DeskDocument> = { emptyList() },
    /** 前台会话所属的Project(已绑定or草稿里选定的);子会话跟着它进同一个Project", "用同一个共享Workspace。 */
    private val projectOf: (conversation: String) -> String? = conversations::projectId,
    /** 收尾后还在补写交代的会话(见 [com.wangzan101.vexia_zovex.task.TaskCenterState.closing])。 */
    private val closing: StateFlow<Set<String>> = MutableStateFlow(emptySet()),
    private val closingTimeoutMs: Long = DESK_CLOSING_TIMEOUT_MS,
    private val appLabel: (String) -> String = { it },
) : DeskTaskPort {
    /** [adopted]:不是这里派的,是重开会话时接回的;它在不在Server里只看Server那份,不当成刚派出的占位。 */
    private class Followed(val state: MutableStateFlow<TaskState>, val queuedAt: Int?, val adopted: Boolean = false) {
        /** 任务Server里已经看到过它。 */
        @Volatile var seen = false
        /** 跟着的是哪次运行(任务Server里登记后才有);子会话里之后再开的运行不是它。 */
        @Volatile var runKey: String? = null
        /** 那次运行记进子会话那一轮的编号,收尾时Remember;交代就补在这一轮Up。 */
        @Volatile var runId: String? = null
    }

    private val followed = HashMap<String, Followed>()
    private val labels = ToolLabels()

    /** 派单时的Name记成子会话的Title(ModelMark,UserRename chat照样优先);重开Conversations时 [DeskRegistry] 按它接回。 */
    override fun named(taskId: String, title: String) {
        conversations.setTitle(taskId, title)
    }

    /** 前台会话里User早先发过的Files一并放进子会话,在Speak明后面列出来,Background任务能直接Open。 */
    override fun dispatch(words: String, note: String, parentConversation: String, resultOf: String?): DispatchOutcome {
        val child = openChild(parentConversation)
        val files = runCatching { carryFiles(parentConversation, child) }.getOrDefault(emptyList())
        val results = resultOf?.let { runCatching { carryResult(it, child) }.getOrDefault(emptyList()) }.orEmpty()
        return startIn(child, words, note, files, results)
    }

    override fun documents(taskId: String) = runCatching { documentsOf(taskId) }.getOrDefault(emptyList())

    /** Files放进子会话的Workspace期间不占这把锁(Copy可能要一会儿),放OK了才按此刻的并行情况FromorQueue。 */
    override suspend fun dispatchWithFiles(parentConversation: String, prepare: suspend (child: String) -> String?): DispatchOutcome {
        val child = openChild(parentConversation)
        val words = try {
            prepare(child)
        } catch (e: CancellationException) {
            runCatching { conversations.delete(child) }
            throw e
        } catch (e: Exception) {
            runCatching { conversations.delete(child) }
            return DispatchOutcome.Failed(e.message ?: e::class.simpleName ?: "prepare_failed")
        }
        if (words.isNullOrBlank()) {
            runCatching { conversations.delete(child) }
            return DispatchOutcome.Failed("files_not_ready")
        }
        return startIn(child, words, " ")
    }

    /**
     * 开一个New的子会话,挂在前台会话 [parentConversation] Down。前台会话在Project里时子会话也绑进这个Project(和分支一样),
     * 任务就在Project的共享Workspace里跑,Change的Files父会话直接看得到;这时CopyAttachments的两条路源和目标是同一个Workspace,只核对不Copy。
     */
    private fun openChild(parentConversation: String): String =
        conversations.newConversation().also { child ->
            conversations.setDeskParent(child, parentConversation)
            runCatching { projectOf(parentConversation) }.getOrNull()?.let { conversations.setProject(child, it) }
        }

    /** 在子会话 [child] 里From(or排Up队)这件活;没交给任务Server时删掉子会话。 */
    @Synchronized
    private fun startIn(
        child: String, words: String, note: String,
        files: List<Pair<String, Long>> = emptyList(), results: List<Pair<String, Long>> = emptyList(),
    ): DispatchOutcome {
        val outcome = predict(child)
        val entry = Followed(MutableStateFlow(TaskState.Idle), (outcome as? DispatchOutcome.Queued)?.position)
        followed[child] = entry
        try {
            val carried = if (files.isEmpty()) " " else AttachmentLines.composeBytes(CARRIED_FILES, files)
            val fromResult = if (results.isEmpty()) " " else AttachmentLines.composeBytes(CARRIED_RESULT_FILES, results)
            start(words, child, listOf(note.trim(), carried, fromResult).filter { it.isNotBlank() }.joinToString("\n\n").ifBlank { null })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            followed.remove(child)
            runCatching { conversations.delete(child) }
            return DispatchOutcome.Failed(e.message ?: e::class.simpleName ?: "start_failed")
        }
        mirror(child, entry)
        return outcome
    }

    /** 按任务Server的规则预判:在跑的(含这里刚派出", "还没登记的)不到Up限就From,否则排在已Queue的后面。 */
    private fun predict(child: String): DispatchOutcome {
        val live = current()
        val unseen = followed.values.filter { !it.adopted && !it.seen && it.state.value !is TaskState.Terminal }
        val running = live.count { !it.queued() && it.state.value !is TaskState.Terminal } + unseen.count { it.queuedAt == null }
        val queued = live.count { it.queued() } + unseen.count { it.queuedAt != null }
        return if (running < parallelLimit().coerceAtLeast(1)) DispatchOutcome.Started(child)
        else DispatchOutcome.Queued(child, queued + 1)
    }

    @Synchronized
    override fun state(taskId: String): StateFlow<TaskState>? {
        followed[taskId]?.let { return it.state.asStateFlow() }
        // 不是这里派的:只认挂在某个前台会话Down的子会话(重开会话时接回)。
        if (conversations.deskParent(taskId) == null) return null
        val live = current().firstOrNull { it.conversationId == taskId }
        val initial = live?.state?.value ?: ended(taskId) ?: TaskState.Failed(interrupted(), FailKind.Interrupted)
        val entry = Followed(MutableStateFlow(initial), null, adopted = true)
        entry.runKey = live?.key
        followed[taskId] = entry
        if (initial !is TaskState.Terminal) mirror(taskId, entry, live)
        return entry.state.asStateFlow()
    }

    @Synchronized
    override fun followedTaskOf(runKey: String): String? = followed.entries.firstOrNull { it.value.runKey == runKey }?.key

    override fun actions(taskId: String): Flow<List<DeskStep>> = flow {
        // 派单时卡片就出现了。等 mirror 认准这次运行,再订阅它到目前为止的All动作。
        state(taskId)?.first { it != TaskState.Idle }
        val run = live(taskId) ?: return@flow
        val apps = mutableMapOf<String, String>()
        run.activities.collect { activities ->
            emit(deskActionSteps(activities, labels::label) { pkg -> apps.getOrPut(pkg) { appLabel(pkg) } })
        }
    }

    override fun runningLine(state: TaskState.Running): String? {
        deskLine(state.mcpConnector)?.let { return StatusCopy.callingMcp(it) }
        val progress = state.progress
        if (progress != null && progress !is RunProgress.Task) return StatusCopy.progress(progress)
        return super.runningLine(state)
            ?: state.tool?.let { tool -> labels.label(tool).takeUnless { it == tool } }
    }

    override fun confirmationPrompt(request: ConfirmationRequest) = ConfirmationCopy.deskPrompt(request, appLabel)

    override fun queuePosition(taskId: String): Int? {
        val live = current()
        val run = live.firstOrNull { it.conversationId == taskId }
        if (run != null) {
            if (!run.queued()) return null
            return live.filter { it.queued() }.indexOfFirst { it.conversationId == taskId } + 1
        }
        val entry = synchronized(this) { followed[taskId] } ?: return null
        return entry.queuedAt?.takeIf { !entry.seen && entry.state.value !is TaskState.Terminal }
    }

    override fun steer(taskId: String, words: String): Boolean {
        val run = live(taskId) ?: return false
        if (run.state.value !is TaskState.Running) return false
        return run.steer(words)
    }

    override fun answer(taskId: String, words: String): Boolean {
        val run = live(taskId) ?: return false
        if (run.state.value !is TaskState.WaitingInput) return false
        run.answer(words)
        return true
    }

    override fun cancel(taskId: String): Boolean {
        val run = live(taskId) ?: return false
        if (run.state.value is TaskState.Terminal) return false
        run.cancel()
        return true
    }

    @Synchronized
    private fun live(taskId: String): DeskRun? {
        val entry = followed[taskId] ?: return null
        if (entry.state.value is TaskState.Terminal) return null
        val runKey = entry.runKey ?: return null
        return current().firstOrNull { it.conversationId == taskId && it.key == runKey }
    }

    /** 等任务在Server里登记,然后跟着它的Status走,收尾即停;一直没登记时按子会话Remember的结局,None就记成没From。 */
    private fun mirror(child: String, entry: Followed, adoptedRun: DeskRun? = null) {
        scope.launch {
            val run = adoptedRun ?: withTimeoutOrNull(startTimeoutMs) {
                runs.mapNotNull { list -> list.firstOrNull { it.conversationId == child } }.first()
            }
            if (run == null) {
                entry.state.value = ended(child) ?: TaskState.Failed(notStarted(), FailKind.Environment)
                return@launch
            }
            entry.runKey = run.key
            entry.seen = true
            run.state.transformWhile { emit(it); it !is TaskState.Terminal }.collect {
                // 先Remember这一轮的编号再发终态:前台收到终态就来要交代
                if (it is TaskState.Terminal) entry.runId = run.runId
                entry.state.value = it
            }
        }
    }

    /**
     * 跟着的那次运行收尾后补写的交代:等它写OK(最多 [closingTimeoutMs]),再从子会话里那一轮读出来。
     * Stop的取补Up的交代,Could not finish it的取Error原因后面补的进度;这一轮None交代", "or根本没登记要写的,为 null。
     */
    override suspend fun closingNote(taskId: String, end: TaskState.Terminal): String? {
        if (end !is TaskState.Cancelled && end !is TaskState.Failed) return null
        val runId = synchronized(this) { followed[taskId]?.runId } ?: return null
        withTimeoutOrNull(closingTimeoutMs) { closing.first { taskId !in it } }
        val turn = withContext(Dispatchers.IO) { conversations.turns(taskId).lastOrNull { it.runId == runId } } ?: return null
        return when (end) {
            TaskState.Cancelled -> Conversation.stopSummary(turn)
            is TaskState.Failed -> turn.outcome.trim().removePrefix(end.reason.trim()).trim().takeIf { it.isNotEmpty() && it != turn.outcome.trim() }
            else -> null
        }
    }

    /** 子会话Last一轮Remember的结局;None yetRemember任何一轮时为 null。轮次里不存ErrorSource,Error一律记成Runtime。 */
    private fun ended(child: String): TaskState.Terminal? {
        val last: Turn = conversations.turns(child).lastOrNull { it.userText.isNotBlank() } ?: return null
        return when (last.status) {
            "succeeded" -> TaskState.Succeeded(last.outcome)
            "unverified" -> TaskState.Succeeded(last.outcome, verified = false, note = last.note)
            "cancelled" -> TaskState.Cancelled
            else -> TaskState.Failed(last.outcome, FailKind.Environment)
        }
    }

    private fun DeskRun.queued(): Boolean = (state.value as? TaskState.Held)?.reason?.queued == true
}

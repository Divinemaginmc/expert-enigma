package com.wangzan101.vexia_zovex.core.frontdesk

import com.wangzan101.vexia_zovex.core.agent.RunProgress
import com.wangzan101.vexia_zovex.core.agent.TaskState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 前台眼里一件任务所处的阶段。 */
enum class DeskTaskPhase { Running, Queued, NeedsYou, Done, Failed, Cancelled }

/** 一件任务走过的一步。实际做过的动作带Up所在轮次 [actionStep],Error时 [text] 里有原因。 */
data class DeskStep(val text: String, val atMs: Long, val failed: Boolean = false, val actionStep: Int? = null)

/**
 * 一件任务此刻在等User做的事:[action] 为 null 时是在问一个问题([prompt],[options] 非空时是可选的几项);
 * 否则是要User动手(确认", "接管", "让前置条件满足),[prompt] 是任务给的Speak明(可能None)。[prompt] 是原文,不剥不截。
 */
data class DeskNeed(val prompt: String?, val options: List<String>? = null, val action: ActionKind? = null)

/**
 * 前台列出的一件任务:[line] 是Current一句话,[position] 是Queue时排第几(从 1 起)。
 * [goal] 是交给Background的原话;[startedAt] 是From做的时刻(Queue时为 null);[steps] 是到此刻走过的每一步
 * (一步不丢,最New的在Last);[need] 是Needs you时在等You做的事;[updatedAt] 是Recent一次Changed a little的时刻。
 */
data class DeskTaskView(
    val taskId: String,
    val title: String,
    val state: DeskTaskPhase,
    val line: String?,
    val position: Int?,
    val goal: String? = null,
    val startedAt: Long? = null,
    val steps: List<DeskStep> = emptyList(),
    val need: DeskNeed? = null,
    val updatedAt: Long = 0L,
    /** 在等Phone座位时占着Phone的那个Conversations:点这一行Skipped去;不在等座位时为 null。 */
    val jumpTo: String? = null,
    /** 卡片只列实际做过的事;任务板的 [steps] 还Package含任务自己报的进度和提问。 */
    val actions: List<DeskStep> = emptyList(),
)

/**
 * 一条会话常驻的前台:按任务编号订阅它派出的各件任务,把Value得Speak的变化(见 [DeskEvents]", "[ReportPolicy])
 * 按发生先后排成一队,一条一条交给此刻接着的入口 [DeskSurface];None入口在线时交给 [DeskSink]。
 * 前台自己不Talk", "不持有Model:怎么Speak由各入口自己定。
 *
 * 投递规则:同一时刻只送一条,Up一条送完(入口Speak完)才送Down一条;入口Speak到一半被打断时,这条Change交给之后UseUp来的入口,
 * NoneNew入口就交给 sink,每条只送达一次。
 */
class FrontDesk(
    private val conversationId: String,
    private val scope: CoroutineScope,
    private val tasks: DeskTaskPort,
    private val ledger: DeskLedger,
    private val policy: ReportPolicy,
    private val sink: DeskSink,
    /** 记每一步时刻用的钟;TestUse成假的。 */
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val reports = Channel<DeskReport>(Channel.UNLIMITED)
    private val tracked = HashSet<String>()
    private val views = MutableStateFlow<List<DeskTaskView>>(emptyList())

    private val current = MutableStateFlow<DeskSurface?>(null)
    private val surface: DeskSurface? get() = current.value

    /** 此刻接着的入口;入口断开后为 null。别的入口可据此在空出来时接Up,不去抢正In use的(比如通话)。 */
    val attached: StateFlow<DeskSurface?> = current.asStateFlow()

    /** 这次Conversations前台派过的任务及各自阶段,按派单先后;收尾了的留在列表里,标成对应终态。 */
    val active: StateFlow<List<DeskTaskView>> = views.asStateFlow()

    init {
        scope.launch { for (report in reports) deliver(report) }
    }

    /** 接Previous match入口(替Use之前接着的);关掉Back的句柄即断开,之后的汇报交给 sink。 */
    fun attach(surface: DeskSurface): AutoCloseable {
        current.value = surface
        return AutoCloseable { current.compareAndSet(surface, null) }
    }

    /** From跟一件刚派出的任务(派单时账本已由派单方记OK);同一件只跟一次,不认识的编号Ignore。 */
    fun track(taskId: String, title: String) {
        follow(taskId, title, report = true)
    }

    /** 这件任务在不在这个前台的跟进里(派出后交给它跟,or重开会话时接回过)。 */
    fun tracks(taskId: String): Boolean = synchronized(tracked) { taskId in tracked }

    /**
     * User在界面Up直接Answer这件任务在问的问题(点了问题卡Up的一个选项);不归这个前台跟的任务不认。
     * Back任务收Down了None。
     */
    fun answer(taskId: String, words: String): Boolean = tracks(taskId) && tasks.answer(taskId, words)

    /** User在界面Up点了Stop这件任务;不归这个前台跟的任务不认。BackStop了None。 */
    fun cancel(taskId: String): Boolean = tracks(taskId) && tasks.cancel(taskId)

    /**
     * 会话Open again时接回之前派过的任务:补回账本,还在跑的重New订阅", "只汇报之后的变化;
     * 已经收尾的只标出终态,不再汇报。
     */
    fun restore(entries: List<DeskTaskEntry>) {
        for (entry in entries) {
            if (ledger.get(entry.taskId) == null) ledger.add(entry)
            follow(entry.taskId, entry.title, report = false)
        }
    }

    /** [report] 为 false 时CurrentStatus只用来标阶段,不当成一次变化汇报(接回时这些早已Speak过)。 */
    private fun follow(taskId: String, title: String, report: Boolean) {
        val states = tasks.state(taskId) ?: return
        synchronized(tracked) { if (!tracked.add(taskId)) return }
        val current = states.value
        updateView(taskId, title, current)
        // 接回时已收尾的只标终态;刚派出就收尾的(很FastError)照常汇报这一条。
        if (!report && current is TaskState.Terminal) return
        scope.launch {
            var previous: TaskState? = if (report) null else current
            // 排过队才Speak「From了」:派单当场就From的,派单结果里已经告诉UserOn it了,再Speak一遍是重复。
            var queued = phaseOf(taskId, current) == DeskTaskPhase.Queued
            // 等登记", "还没做过事时也照常收Status。收到终态就Stop跟这次运行的两个流。
            val activity = tasks.actions(taskId).onStart { emit(emptyList()) }.distinctUntilChanged()
            val updates = states.combine(activity) { state, steps -> state to steps }
            updates.transformWhile { emit(it); it.first !is TaskState.Terminal }.collect { (next, actions) ->
                val classified = DeskEvents.classify(taskId, previous, next)
                updateView(taskId, title, next, previous, actions)
                previous = next
                // Stop", "Could not finish it:等任务把交代写OK,一起带回这条Chat(卡片Up的终态已经先标出来了)
                val event = when (classified) {
                    is DeskEvent.Cancelled -> classified.copy(note = tasks.closingNote(taskId, TaskState.Cancelled)?.trim()?.ifBlank { null })
                    is DeskEvent.Failed -> classified.copy(progress = (next as? TaskState.Terminal)?.let { tasks.closingNote(taskId, it) }?.trim()?.ifBlank { null })
                    else -> classified
                }
                val wasQueued = queued
                if (phaseOf(taskId, next) == DeskTaskPhase.Queued) queued = true
                // 不Speak的「From了」也照样过一遍汇报规则,进度的安静期从From时算起,不会一From就紧跟着报一句进度。
                val say = event != null && policy.shouldReport(event) && (event !is DeskEvent.Started || wasQueued)
                if (say) reports.trySend(DeskReport(event!!, title))
            }
        }
    }

    /** 刚派出", "任务Server还没接手的(Idle):不在From队列里就是正在From,不当成Queue(否则卡片先闪「Queued」,前台也照着Speak还在Queue)。 */
    private fun phaseOf(taskId: String, state: TaskState): DeskTaskPhase =
        if (state == TaskState.Idle && tasks.queuePosition(taskId) == null) DeskTaskPhase.Running else deskPhaseOf(state)

    private fun updateView(
        taskId: String, title: String, state: TaskState, previous: TaskState? = null, actions: List<DeskStep> = emptyList(),
    ) {
        val now = clock()
        val current = lineOf(state)
        val need = needOf(state)
        views.update { list ->
            val phase = phaseOf(taskId, state)
            val old = list.firstOrNull { it.taskId == taskId }
            val moving = phase == DeskTaskPhase.Running || phase == DeskTaskPhase.NeedsYou
            // 两个流先后不定:执行结果比同一轮的Tools名具体,但不能盖过Down一轮正在做的事。
            val added = actions.drop(old?.actions?.size ?: 0)
            val last = actions.lastOrNull()
            val line = when {
                state !is TaskState.Running -> current
                state.mcpConnector != null || state.progress is RunProgress.WaitingForApp -> current
                state.tool != null && last?.actionStep == state.step -> last.text
                current != null -> current
                added.isNotEmpty() -> added.last().text
                previous is TaskState.Running -> old?.line
                else -> null
            }
            val history = old?.steps.orEmpty()
            val report = history.lastOrNull()?.takeIf { it.actionStep == null }
            val recorded = when {
                added.isEmpty() -> history
                // 已经写Down的当Forward展仍然在Last,迟到的动作补在它之前。
                report != null && report.text == line && line != last?.text -> history.dropLast(1) + added + report
                // 刚报过的动作实际Done时只记一次,连续做的几个相同动作仍各自保留。
                report?.text == added.first().text -> history.dropLast(1) + added
                else -> history + added
            }
            val steps = if (moving && line != null && recorded.lastOrNull()?.text != line) recorded + DeskStep(line, now) else recorded
            val startedAt = old?.startedAt ?: now.takeIf { phase != DeskTaskPhase.Queued }
            val changed = old == null || old.state != phase || old.line != line || old.need != need || added.isNotEmpty()
            val view = DeskTaskView(
                taskId, title, phase, line, null,
                goal = old?.goal ?: ledger.get(taskId)?.words?.ifBlank { null },
                startedAt = startedAt, steps = steps, need = need,
                updatedAt = if (changed) now else old!!.updatedAt,
                jumpTo = (state as? TaskState.Held)?.reason?.takeIf { it.waitingSeat }?.ref,
                actions = actions,
            )
            val replaced = if (old != null) list.map { if (it.taskId == taskId) view else it } else list + view
            // 一件任务From会让后面Queue的往前挪,QueueLocation每次都整体重取。
            replaced.map { it.copy(position = if (it.state == DeskTaskPhase.Queued) tasks.queuePosition(it.taskId) else null) }
        }
    }

    /** Needs you时在等You做的事;不在等You时为 null。Speak明是原文(问题卡Up要看全,引号里的选项", "Name都留着)。 */
    private fun needOf(state: TaskState): DeskNeed? = when (state) {
        is TaskState.WaitingInput -> DeskNeed(state.prompt.trim().ifBlank { null }, state.options?.takeIf { it.isNotEmpty() })
        is TaskState.WaitingConfirmation -> DeskNeed(deskLine(tasks.confirmationPrompt(state.request)), action = ActionKind.Confirm)
        is TaskState.WaitingTakeover -> DeskNeed(state.message.trim().ifBlank { null }, action = ActionKind.Takeover)
        is TaskState.Held -> if (state.reason.needsYou) DeskNeed(state.reason.why.trim().ifBlank { null }, action = ActionKind.Prerequisite) else null
        else -> null
    }

    private suspend fun deliver(report: DeskReport) {
        var interrupted: DeskSurface? = null
        while (true) {
            val target = surface?.takeIf { it !== interrupted }
            if (target == null) {
                record(report)
                return
            }
            try {
                if (!target.deliver(report)) record(report)
                return
            } catch (e: CancellationException) {
                // 前台自己被收掉时照常退出;否则是入口被User打断,这条Use个去处再送。
                currentCoroutineContext().ensureActive()
                interrupted = target
            } catch (e: Exception) {
                record(report)
                return
            }
        }
    }

    private suspend fun record(report: DeskReport) {
        try {
            sink.record(conversationId, report)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 兜底写Error只丢这一条,不能让投递协程Stop", "后面的汇报全丢。
        }
    }

    private fun lineOf(state: TaskState): String? = when (state) {
        is TaskState.Running -> deskLine(tasks.runningLine(state))
        is TaskState.Held -> if (state.reason.queued) null else deskLine(state.reason.why)
        is TaskState.WaitingInput -> deskLine(state.prompt)
        is TaskState.WaitingTakeover -> deskLine(state.message)
        is TaskState.Succeeded -> deskLine(state.answer)
        is TaskState.Failed -> deskLine(state.reason)
        else -> null
    }
}

/** 任务此刻在前台眼里是哪一种(在做", "Queue", "Needs you", "做完", "没做成", "Cancel);任务板和Phone前台共用这一套。 */
fun deskPhaseOf(state: TaskState): DeskTaskPhase = when (state) {
    TaskState.Idle -> DeskTaskPhase.Queued
    is TaskState.Running -> DeskTaskPhase.Running
    is TaskState.Held -> when {
        state.reason.queued -> DeskTaskPhase.Queued
        state.reason.needsYou -> DeskTaskPhase.NeedsYou
        else -> DeskTaskPhase.Running
    }
    is TaskState.WaitingInput, is TaskState.WaitingConfirmation, is TaskState.WaitingTakeover -> DeskTaskPhase.NeedsYou
    is TaskState.Succeeded -> DeskTaskPhase.Done
    is TaskState.Failed -> DeskTaskPhase.Failed
    TaskState.Cancelled -> DeskTaskPhase.Cancelled
}

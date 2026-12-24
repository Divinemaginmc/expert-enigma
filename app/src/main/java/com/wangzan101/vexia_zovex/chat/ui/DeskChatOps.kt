package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.chat.BranchWorkspace
import com.wangzan101.vexia_zovex.chat.RetryAttachmentStatus
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.frontdesk.DeskBrain
import com.wangzan101.vexia_zovex.core.frontdesk.DeskEvent
import com.wangzan101.vexia_zovex.core.frontdesk.DeskReport
import com.wangzan101.vexia_zovex.core.frontdesk.DeskSurface
import com.wangzan101.vexia_zovex.core.frontdesk.DeskToolExecutor
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTools
import com.wangzan101.vexia_zovex.core.frontdesk.DeskWords
import com.wangzan101.vexia_zovex.core.frontdesk.FrontDesk
import com.wangzan101.vexia_zovex.frontdesk.DeskLine
import com.wangzan101.vexia_zovex.frontdesk.DeskNotifier
import com.wangzan101.vexia_zovex.frontdesk.DeskTurnSink
import com.wangzan101.vexia_zovex.frontdesk.DeskTurns
import com.wangzan101.vexia_zovex.frontdesk.TaskOutput
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.ModelChoice
import com.wangzan101.vexia_zovex.settings.Problem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Chat页接前台要的三样东西,由 app 装配,TestUse成假的。 */
class DeskChatDeps(
    /** 这条会话常驻的前台;第一次要时会读会话Records,在 io Up调。 */
    val desk: (conversationId: String) -> FrontDesk,
    /** Chat页用的前台Tools执行器;[DeskWords] 由Chat页给(核对这段确实是User在这条会话里打过的,交出所在的整句)。 */
    val executor: (conversationId: String, words: DeskWords) -> DeskToolExecutor,
    /**
     * 按此刻Settings里的ModelNew造一个这条会话的Text前台;没配Model时为 null(Send去拦Down,Steer去ModelSettings)。
     * 每一轮(回话", "汇报)都New造一个,所以Settings里Use了Model,Down一句就用New的。
     */
    val brain: (conversationId: String, mainOverride: ModelChoice?) -> DeskBrain?,
    /** 给None yetTitle", "也还没存过一轮的会话按第一句话起Title(见 [com.wangzan101.vexia_zovex.chat.ConversationTitler.ensure])。 */
    val title: suspend (conversationId: String, first: String) -> Unit = { _, _ -> },
    /** 和外部入口共用的前台一轮(同一段Conversations一个回话队列);为 null 时Chat页按Up面几样自己建一份(Test用)。 */
    val turns: DeskTurns? = null,
)

/**
 * Chat页和前台之间的一层,跟着屏Up的会话:收这条会话的任务板(卡片和「On it」条看它);
 * 页面开着时接Up这条会话的前台,Background的汇报由这里Speak;页面不在时不接,汇报交给兜底(写回会话", "发Notifications),这里不另做节流。
 */
internal class ChatDesk(private val vm: ChatViewModel, private val session: ChatSession, private val deps: DeskChatDeps) {
    private val _ui = session._ui
    private val turns = deps.turns ?: DeskTurns(vm.store, deps.executor, deps.title, vm.scope, vm.io)
    private val lines = HashMap<String, DeskChatOps>()
    private val _pendingTitles = MutableStateFlow<Map<String, String>>(emptyMap())
    val pendingTitles = _pendingTitles.asStateFlow()
    private val shown = MutableStateFlow(false)
    private val children = ConcurrentHashMap<String, Boolean>()

    /** Chat页在不在屏Up(界面按生命周期报);Default不在,汇报都交给兜底。 */
    fun pageShown(value: Boolean) {
        shown.value = value
    }

    /** 页面开着,而且屏Up就是这条会话。 */
    fun showing(conversationId: String) = shown.value && _ui.value.conversationId == conversationId

    /**
     * 这条会话由前台接。前台派出去的子任务的Conversations([com.wangzan101.vexia_zovex.chat.ConversationStore.deskParent])不另起前台:
     * 在那里打的字照旧直接对它的任务Speak(在跑时插话", "等Answer时Answer", "空着时开New的一件)。None yet编号的New chat由前台接。
     * 是不是子Conversations在派出时就定了,记一次。
     */
    fun handles(conversationId: String?): Boolean =
        conversationId == null || !children.getOrPut(conversationId) { vm.store.deskParent(conversationId) != null }

    /** 同一代会话共用一个入口。删后复用编号时,即使DeleteNotifications还没到,也不接着用旧入口。 */
    fun line(conversationId: String): DeskChatOps {
        val epoch = vm.store.epoch(conversationId)
        return synchronized(lines) {
            lines[conversationId]?.takeIf { it.epoch == epoch }
                ?: DeskChatOps(conversationId, vm, session, deps, this, turns.line(conversationId)).also {
                    lines[conversationId] = it
                    _pendingTitles.update { titles -> titles - conversationId }
                }
        }
    }

    /** Sidebar用第一条待Reply的原话认出还没落盘的Chat。旧代次的收尾不能Change它。 */
    fun pendingTitleChanged(conversationId: String, line: DeskChatOps, title: String?) = synchronized(lines) {
        if (lines[conversationId] === line) {
            _pendingTitles.update { if (title == null) it - conversationId else it + (conversationId to title) }
        }
    }

    /** 确认Delete时就丢掉等Reply的Text，批量Delete也不等轮到它ClearFiles。 */
    fun discardTextReplies(conversationId: String) {
        val line = synchronized(lines) { lines[conversationId] }
        line?.discardTextReplies()
    }

    /** 接Up还没写进历史的TextReply（含QueueMessages）；[tracked] 是屏Up其余尚未匹配到历史的行。 */
    fun withPendingReplies(conversationId: String, saved: List<Exchange>, tracked: List<Exchange> = emptyList()): List<Exchange> {
        val line = synchronized(lines) { lines[conversationId] } ?: return saved + tracked
        val pending = line.pendingReplies()
        if (pending.isEmpty() || line.epoch != vm.store.epoch(conversationId)) return saved + tracked
        // 写完后回话协程才退出，重读历史时可能同时拿到两份。
        val savedIds = saved.mapTo(HashSet()) { it.runId }
        val pendingIds = pending.mapTo(HashSet()) { it.runId }
        val merged = saved.toMutableList()
        for (reply in pending) {
            if (reply.runId in savedIds) continue
            // 和落盘一样按发言时刻插回去，同一时刻保留已在列表里的顺序。
            val after = merged.indexOfLast { (it.timeMs ?: Long.MIN_VALUE) <= reply.startedAt }
            merged.add(after + 1, reply)
        }
        return merged + tracked.filterNot { it.runId in pendingIds }
    }

    /** 问题卡Up点了一个选项:原话直接回给屏Up这条会话派出的任务 [taskId],不经前台Model。 */
    fun answer(taskId: String, words: String) {
        val id = _ui.value.conversationId ?: return
        vm.scope.launch(vm.io) { deps.desk(id).answer(taskId, words) }
    }

    /** 进度条or问题卡Up点了Stop:Stop屏Up这条会话派出的任务 [taskId]。 */
    fun cancel(taskId: String) {
        val id = _ui.value.conversationId ?: return
        vm.scope.launch(vm.io) { deps.desk(id).cancel(taskId) }
    }

    /** Input框的Stop键:Stop屏Up这条会话里前台还没回完的话,和它派出去", "还在跑的每一件。 */
    fun stopAll() {
        val id = _ui.value.conversationId ?: return
        line(id).stopReplies()
        _ui.value.deskTasks.forEach { cancel(it.taskId) }
    }

    fun start() {
        vm.scope.launch {
            combine(_ui.map { it.conversationId }.distinctUntilChanged(), shown) { id, s -> id to s }
                .distinctUntilChanged()
                .collectLatest { (id, s) -> if (id != null) follow(id, s) }
        }
        // 只丢掉旧入口,别把复用编号的New回话和它的Stop键断开。Background任务不碰。
        vm.scope.launch(vm.io) {
            vm.store.deletions.collect { id ->
                children.remove(id)
                val line = synchronized(lines) { lines[id] }
                if (line != null && line.epoch != vm.store.epoch(id)) {
                    synchronized(lines) {
                        if (lines[id] === line) {
                            lines.remove(id)
                            _pendingTitles.update { it - id }
                        }
                    }
                    line.discardTextReplies()
                }
            }
        }
    }

    private suspend fun follow(id: String, attach: Boolean) = coroutineScope {
        // 子任务的Conversations不造前台,也不接Up
        if (!withContext(vm.io) { handles(id) }) return@coroutineScope
        val desk = withContext(vm.io) { deps.desk(id) }
        val surface = line(id)
        var handle: AutoCloseable? = null
        try {
            // 页面开着才接Up前台;别的入口(比如通话)正接着时不抢,它断开", "空出来了再接回
            if (attach) launch { desk.attached.collect { if (it == null) handle = desk.attach(surface) } }
            // 和界面Status一起看:UseConversations重建界面时任务板Clear了,编号没变也要补回去
            combine(desk.active, _ui) { views, _ -> views }.collect { views ->
                _ui.update { if (it.conversationId == id && it.deskTasks != views) it.copy(deskTasks = views) else it }
            }
        } finally {
            handle?.close()
        }
    }
}

/**
 * Chat页里一条会话的前台:User打的字交给这条会话的前台一轮([DeskLine],和外部入口共用),它的回话一段一段流进那一问一答
 * ([Exchange.deskReply]),派出的任务挂成同一轮Down面的卡片([Exchange.deskTasks])。
 * Background有该Speak的变化", "页面正开着这条会话时,由前台Speak一句,存成一行 `desk_report`;页面不在时Back false,交给兜底。
 *
 * 回话和汇报一条一条来(前一句回完才回Down一句,见 [DeskLine.queue]):前台还在回的时候Input框照样能发,Send去的排在后面,派单不会因为抢话丢掉。
 * 带Attachments的一句不经前台Model,直接派成一件New任务([sendFiles])。
 */
internal class DeskChatOps(
    private val conversationId: String,
    private val vm: ChatViewModel,
    session: ChatSession,
    private val deps: DeskChatDeps,
    private val page: ChatDesk,
    private val line: DeskLine,
) : DeskSurface {
    private val _ui = session._ui

    /** 这条入口所用前台一轮的Conversations代次;删后复用编号时UseNew入口([ChatDesk.line])。 */
    val epoch: Long get() = line.epoch

    /** 还没回完的话(含汇报", "QueueReply)和Attachments派发;Input框的Stop键一起停掉。 */
    private val replies = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()
    private val textReplies = ConcurrentHashMap.newKeySet<Job>()

    /** TextSend按Send顺序留在这一代Conversations的入口，切走时Resume收Reply片段，等回话协程收尾后释放。 */
    private val pendingText = linkedMapOf<String, Exchange>()

    fun pendingReplies(): List<Exchange> = synchronized(pendingText) { pendingText.values.toList() }

    private class Stopped : CancellationException("Chat stopped")

    /** Stop这条会话的前台工作,不Cancel常驻前台的汇报投递循环。 */
    fun stopReplies() { replies.toList().forEach { it.cancel(Stopped()) } }

    /** 先让Queue轮次失效，再CancelModel；已经派出的任务仍由原来的Delete流程处理。 */
    fun discardTextReplies() {
        synchronized(pendingText) {
            pendingText.clear()
            page.pendingTitleChanged(conversationId, this, null)
        }
        // Reply可能同时收尾；toList 会在读到LargeSmall为 1 后直接取首项。
        textReplies.toTypedArray().forEach { it.cancel() }
    }

    private fun acceptsReply(runId: String): Boolean =
        synchronized(pendingText) { runId in pendingText } && epoch == vm.store.epoch(conversationId)

    private fun <T : Job> tracked(job: T): T = job.also {
        replies += job
        job.invokeOnCompletion { replies -= job }
    }

    /** Attachments还在ImportCurrent conversation", "尚未派给子任务时也属于这次Send。 */
    fun trackAttachmentImport(job: Job) { tracked(job) }

    /**
     * 把 [text](已带UpQuoted)交给前台:马Up加一行User气泡和「Thinking」,回话在Background流进来。
     * 没配Model时不发,界面Up拦Down并Steer去ModelSettings,Back false。
     * EditResend的 [beforeSend] 在找到这次用的Model后执行,截断旧轮次Error时也不发。
     */
    fun send(
        text: String,
        editHistory: List<String> = emptyList(),
        beforeSend: (() -> Boolean)? = null,
    ): Boolean {
        val brain = deps.brain(conversationId, vm.effectiveMainModelChoice(conversationId))
        if (brain == null) {
            _ui.update { it.copy(blocked = listOf(Problem.NoModel)) }
            return false
        }
        if (beforeSend?.invoke() == false) return false
        line.remember(text)
        vm.flushPendingMainModel(conversationId)
        line.name(text)
        val runId = newRunId()
        val startedAt = vm.clock()
        val row = Exchange(
            text,
            emptyList(),
            ExchangeStatus.Working,
            live = true,
            runId = runId,
            startedAt = startedAt,
            deskReply = " ",
            editHistory = editHistory,
        )
        synchronized(pendingText) {
            pendingText[runId] = row
            if (pendingText.size == 1) page.pendingTitleChanged(conversationId, this, text)
        }
        _ui.update {
            if (it.conversationId != null && it.conversationId != conversationId) it
            else it.copy(conversationId = conversationId, exchanges = it.exchanges + row, blocked = null)
        }
        val job = vm.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val replyContext = currentCoroutineContext()
            // 先按Send顺序排Up队;Stop只Cancel回话,不CancelWait落库的Location。
            withContext(NonCancellable) {
                line.queue.withLock {
                    var answering = false
                    try {
                        // Model仍在原来的可CancelContext里运行。
                        withContext(replyContext) {
                            if (acceptsReply(runId)) {
                                answering = true
                                answer(brain, text, runId, startedAt)
                            }
                        }
                    } catch (e: CancellationException) {
                        if (!answering && acceptsReply(runId)) {
                            line.persist(Turn(text, " ", DeskTurn.STATUS, runId = runId, atMs = startedAt))
                        }
                        throw e
                    }
                }
            }
        }
        replies += job
        textReplies += job
        job.invokeOnCompletion { cause ->
            replies -= job
            textReplies -= job
            // 停在Queue里", "Not started yet回的一句:这一轮也收尾,不一直转圈
            if (cause != null) update(runId) { if (it.status == ExchangeStatus.Working) it.copy(status = ExchangeStatus.Done(it.deskReply.orEmpty(), null)) else it }
            synchronized(pendingText) {
                pendingText.remove(runId)
                page.pendingTitleChanged(conversationId, this, pendingText.values.firstOrNull()?.goal)
            }
        }
        return true
    }

    /**
     * 带着Attachments发来的一句:[goal] 是 [text] 加UpFiles行,Files已在这条会话的Workspace里(气泡和「重New问」看的是这里)。
     * 不经前台Model(前台的Tools不收Files),直接派成一件New的Background任务:FilesCopy进它的子会话,卡片挂在这一轮Down面。
     * 有None任务在跑都一样,Input框不因此变忙。[title] 是卡片Up的Title。
     */
    fun sendFiles(text: String, goal: String, files: List<Pair<String, Long>>, title: String, editHistory: List<String> = emptyList()) {
        val typed = line.remember(text)
        vm.flushPendingMainModel(conversationId)
        line.name(text)
        val runId = newRunId()
        val startedAt = vm.clock()
        val row = Exchange(goal, emptyList(), ExchangeStatus.Working, live = true, runId = runId, startedAt = startedAt, deskReply = " ",
            editHistory = editHistory)
        _ui.update {
            if (it.conversationId != null && it.conversationId != conversationId) it
            else it.copy(conversationId = conversationId, exchanges = it.exchanges + row, blocked = null)
        }
        // SendBack前就进入 finally 的保护范围,紧接着点Stop也会SaveUser这一句。
        tracked(vm.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var tasks = emptyList<String>()
            var failure: String? = null
            try {
                currentCoroutineContext().ensureActive()
                val (dispatched, reason) = line.dispatchFiles(typed, title) { child -> copyFiles(child, files)?.let { ChatReduce.withAttachments(text, it) } }
                failure = reason
                tasks = dispatched
            } finally {
                withContext(NonCancellable) {
                    update(runId) { it.copy(deskTasks = tasks, status = failure?.let(ExchangeStatus::Failed) ?: ExchangeStatus.Done(" ", null)) }
                    // StopAttachments准备也要收尾;已经派出的任务编号不能因Wait回话锁而丢掉。
                    line.queue.withLock { line.persist(Turn(goal, " ", DeskTurn.STATUS, note = failure, runId = runId, atMs = startedAt, deskTasks = tasks)) }
                }
            }
        })
    }

    /**
     * 把这条会话Workspace里的FilesCopy进子会话 [child] 的Workspace;有一个没Copy成就整件不派(Back null)。
     * 这批FilesImport时已按单个Files的Up限收Down,总量至少给到它们Import时LargeSmall的合计;合计不到Default总量时,剩Down的额度照旧用来Copy其余历史Attachments。
     */
    private suspend fun copyFiles(child: String, files: List<Pair<String, Long>>): List<Pair<String, Long>>? {
        val workspace = vm.branchWorkspace ?: return null
        val maxBytes = maxOf(BranchWorkspace.DEFAULT_MAX_BYTES, files.sumOf { it.second })
        val copied = workspace.copyInboxForRetry(conversationId, child, files.map { it.first }, maxBytes)
        if (copied.size != files.size || copied.any { it.status != RetryAttachmentStatus.COPIED || it.sizeBytes == null }) return null
        return copied.map { it.path to it.sizeBytes!! }
    }

    /**
     * 页面开着这条会话时Speak一句汇报。From", "Queue", "进度在进度条里Realtime看得到,Needs you在Conversations里有问题卡,都不另Speak一句;
     * Done把Background的完整结果原文写成一行汇报,Stop的把任务补写的交代原文写成一行,都不经前台Model转述;Could not finish it由前台Speak(原因", "已做到哪", "Next),写成一行汇报。
     * 页面不在", "没配Model", "前台什么也没Speak时Back false(交给兜底);前台SpeakError时去掉这一行", "抛出,也交给兜底。
     * Stop键只停前台Speak的那一句:Speak出一部分的写Down,一个字没Speak的交给兜底;Done的结果原文不经Model,不随StopCancel。
     */
    override suspend fun deliver(report: DeskReport): Boolean {
        if (!page.showing(conversationId)) return false
        when (val event = report.event) {
            is DeskEvent.Started, is DeskEvent.Queued, is DeskEvent.Progress,
            is DeskEvent.NeedsAnswer, is DeskEvent.NeedsAction -> return true
            // 等回话锁时被停掉会让结果既不进Conversations也不交兜底,所以不进 [replies]
            is DeskEvent.Succeeded -> return line.queue.withLock { result(event.taskId, DeskNotifier.rowText(report).orEmpty()) }
            // Stop的:任务补写的交代原文写成一行,和Done一样不经前台Model转述
            is DeskEvent.Cancelled -> return event.note?.let { note -> line.queue.withLock { result(event.taskId, note) } } ?: true
            else -> Unit
        }
        return supervisorScope {
            var kept = false
            // 单条汇报独立Cancel,不能把 FrontDesk 常驻的投递协程也停掉。
            val reply = tracked(async(start = CoroutineStart.LAZY) { notice(report) { kept = true } })
            try {
                reply.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (e is Stopped) kept else throw e
            }
        }
    }

    /** Could not finish it由前台Speak一句;Stop时Speak出一部分就写Down并调 [kept]。 */
    private suspend fun notice(report: DeskReport, kept: () -> Unit): Boolean {
        val brain = deps.brain(conversationId, vm.effectiveMainModelChoice(conversationId)) ?: return false
        return line.queue.withLock {
            if (!page.showing(conversationId)) return@withLock false
            val taskId = report.event.taskId
            val runId = newRunId()
            val startedAt = vm.clock()
            _ui.update {
                if (it.conversationId != conversationId) it
                else it.copy(exchanges = it.exchanges + Exchange(" ", emptyList(), ExchangeStatus.Working, live = true, runId = runId,
                    startedAt = startedAt, deskReply = " ", deskTasks = listOf(taskId)))
            }
            val reply = StringBuilder()
            val tasks = mutableListOf(taskId)
            suspend fun finishNotice(text: String, stopped: Boolean) = withContext(NonCancellable) {
                val output = line.taskOutput(taskId)
                update(runId) { it.copy(deskReply = text, status = ExchangeStatus.Done(text, null), files = output.files, miniapps = output.miniapps,
                    photos = output.photos, videos = output.videos, audios = output.audios) }
                if (!stopped) autoRead(runId)
                line.persist(Turn(" ", text, DeskTurn.REPORT_STATUS, runId = runId, atMs = startedAt, deskTasks = tasks, miniapps = output.miniapps,
                    photos = output.photos, videos = output.videos, audios = output.audios), output.files)
            }
            try {
                line.notice(brain, noticeText(report), taskId, reply, tasks, sink(runId))
            } catch (e: CancellationException) {
                val text = reply.toString()
                if (e is Stopped && text.isNotBlank()) {
                    finishNotice(text, stopped = true)
                    kept()
                } else remove(runId)
                throw e
            } catch (e: Throwable) {
                remove(runId)
                throw e
            }
            val text = reply.toString()
            if (text.isBlank() && tasks.size == 1) {
                remove(runId)
                return@withLock false
            }
            kept()
            finishNotice(text, stopped = false)
            true
        }
    }

    /** Done的结果原文写成一行汇报(页面Use走了就不写,Back false 交给兜底)。 */
    private suspend fun result(taskId: String, text: String): Boolean {
        if (!page.showing(conversationId) || text.isBlank()) return false
        val runId = newRunId()
        val at = vm.clock()
        _ui.update {
            if (it.conversationId != conversationId) it
            else it.copy(exchanges = it.exchanges + Exchange(" ", emptyList(), ExchangeStatus.Done(text, null), live = true, runId = runId,
                startedAt = at, deskReply = text, deskTasks = listOf(taskId)))
        }
        autoRead(runId)
        withContext(NonCancellable) {
            // Files卡片", "Mini apps卡片", "Photo和音Video后补:读子会话要走 IO,不能挡在结果原文前面,也不随Stop丢掉
            val output = line.taskOutput(taskId)
            if (output != TaskOutput()) update(runId) {
                it.copy(files = output.files, miniapps = output.miniapps, photos = output.photos, videos = output.videos, audios = output.audios)
            }
            line.persist(Turn(" ", text, DeskTurn.REPORT_STATUS, runId = runId, atMs = at, deskTasks = listOf(taskId), miniapps = output.miniapps,
                photos = output.photos, videos = output.videos, audios = output.audios), output.files)
        }
        return true
    }

    private suspend fun answer(brain: DeskBrain, text: String, runId: String, startedAt: Long) {
        line.reply(brain, text, runId, startedAt, sink(runId))
    }

    /** 前台这一轮Speak到哪", "派了什么,画进 [runId] 那一问一答。 */
    private fun sink(runId: String) = object : DeskTurnSink {
        override suspend fun said(now: String) {
            update(runId) { it.copy(deskReply = now) }
        }

        override fun dispatched(taskId: String) {
            update(runId) { it.copy(deskTasks = it.deskTasks + taskId) }
        }

        override fun handled(tool: String, taskId: String?) {
            toolLabel(tool, taskId)?.let { label -> update(runId) { it.copy(deskTool = label) } }
        }

        override fun finished(spoken: String, failure: String?, stopped: Boolean) {
            update(runId) { it.copy(deskReply = spoken, status = failure?.let(ExchangeStatus::Failed) ?: ExchangeStatus.Done(spoken, null)) }
            if (!stopped) autoRead(runId)
        }
    }

    /** 给前台的一条汇报:带Up任务编号(它要接着回话", "补话时用),后面是这件任务这次的变化。 */
    private fun noticeText(report: DeskReport): String {
        val head = "task_id ${report.event.taskId} · " + tr(R.string.desk_report_line, report.title, DeskNotifier.line(report.event))
        // Could not finish it:Error前已确认做完的进度一起交给前台,它才Speak得出做到了哪一步
        val progress = (report.event as? DeskEvent.Failed)?.progress ?: return head
        return head + "\n" + progress
    }

    /** 前台给已有任务补话", "回话", "Cancel后,那一行Up的Small标签。 */
    private fun toolLabel(name: String, taskId: String?): String? {
        val title = _ui.value.deskTasks.firstOrNull { it.taskId == taskId }?.title.orEmpty()
        return when (name) {
            DeskTools.ADD -> tr(R.string.desk_tool_added, title)
            DeskTools.ANSWER -> tr(R.string.desk_tool_answered, title)
            DeskTools.CANCEL -> tr(R.string.desk_tool_cancelled, title)
            else -> null
        }
    }

    private fun update(runId: String, change: (Exchange) -> Exchange) {
        synchronized(pendingText) { pendingText[runId]?.let { pendingText[runId] = change(it) } }
        _ui.update { ui ->
            if (ui.conversationId != conversationId) ui
            else ui.copy(exchanges = ui.exchanges.map { if (it.runId == runId) change(it) else it })
        }
    }

    /**
     * WorksSpeak完的这一轮按SettingsAutomaticRead aloud;Stop的不读(任务路径Stop的一轮为 Cancelled,也不读)。
     * 只派了任务", "没Talk的一轮不读:迁移后的Read aloud入口对空文本也会先解析Read aloudModel,解析Error会报错。
     * 汇报在Background线程Up收尾;去重键和任务路径一样在 [ChatViewModel.scope] 里读写,所以切回那里再做。
     */
    private fun autoRead(runId: String) {
        vm.scope.launch {
            val ui = _ui.value
            if (ui.conversationId != conversationId) return@launch
            ui.exchanges.firstOrNull { it.runId == runId && !it.deskReply.isNullOrBlank() }?.let(vm.live::maybeAutoRead)
        }
    }

    private fun remove(runId: String) = _ui.update { ui ->
        if (ui.conversationId != conversationId) ui else ui.copy(exchanges = ui.exchanges.filterNot { it.runId == runId })
    }

    private fun newRunId() = DeskTurn.RUN_PREFIX + UUID.randomUUID()

    companion object {
        /** 前台那一轮的编号前缀(见 [DeskTurn.RUN_PREFIX]):只用来认这一轮,NoneRun records可看。 */
        const val RUN_PREFIX = DeskTurn.RUN_PREFIX
    }
}

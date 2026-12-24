package com.wangzan101.vexia_zovex.frontdesk

import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.FailureCode
import com.wangzan101.vexia_zovex.core.agent.FailureTexts
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.agent.UserWords
import com.wangzan101.vexia_zovex.core.frontdesk.DeskBrain
import com.wangzan101.vexia_zovex.core.frontdesk.DeskToolExecutor
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTools
import com.wangzan101.vexia_zovex.core.frontdesk.DeskWords
import com.wangzan101.vexia_zovex.core.frontdesk.ReplyContext
import com.wangzan101.vexia_zovex.core.model.ModelError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.CoroutineContext

/**
 * 前台的一轮里和界面None关的部分,按Conversations一条 [DeskLine]:Chat页和外部入口(别的 AI 经 MCP 交来的话)用的是同一条,
 * 所以同一段Conversations只有一个回话队列,Speak过的话", "起没起过Title也只记一份。界面Up的事(气泡", "卡片", "Stop键)由各入口自己做,
 * 经 [DeskTurnSink] 知道这一轮Speak到哪", "派了什么。
 * Conversations删掉后它的那一条一并丢掉;删后复用编号时即使DeleteNotifications还没到,也Use用New的一条。
 */
class DeskTurns(
    private val store: ConversationStore,
    /** 这条Conversations的前台Tools执行器;[DeskWords] 由这里给(核对这段确实是User在这条Conversations里Speak过的,交出所在的整句)。 */
    private val executor: (conversationId: String, words: DeskWords) -> DeskToolExecutor,
    /** 给None yetTitle", "也还没存过一轮的Conversations按第一句话起Title。 */
    private val title: suspend (conversationId: String, first: String) -> Unit,
    private val scope: CoroutineScope,
    private val io: CoroutineContext,
) {
    private val lines = HashMap<String, DeskLine>()

    init {
        scope.launch {
            store.deletions.collect { id ->
                val line = synchronized(lines) { lines[id] }
                if (line != null && line.epoch != store.epoch(id)) synchronized(lines) { if (lines[id] === line) lines.remove(id) }
            }
        }
    }

    /** 同一代会话的前台一轮共用一个。删后复用编号时,即使DeleteNotifications还没到,也不接着用旧入口。 */
    fun line(conversationId: String): DeskLine {
        val epoch = store.epoch(conversationId)
        return synchronized(lines) {
            lines[conversationId]?.takeIf { it.epoch == epoch }
                ?: DeskLine(conversationId, epoch, store, executor, title, scope, io).also { lines[conversationId] = it }
        }
    }
}

/** 前台一轮里入口要知道的事;用不着的None实现。 */
interface DeskTurnSink {
    /** 回话又Speak了一段:[now] 是到此刻Speak出的All。 */
    suspend fun said(now: String) {}

    /** 派出了一件任务。 */
    fun dispatched(taskId: String) {}

    /** 对已有的任务补话", "回话", "Cancel成了([tool] 是哪个前台Tools)。 */
    fun handled(tool: String, taskId: String?) {}

    /** 这一轮Speak完了,落库之前。[stopped]:被Stop(Speak出的那部分照样留着);[failure]:没Speak成的原因。 */
    fun finished(spoken: String, failure: String?, stopped: Boolean) {}
}

/** 一轮Speak完的结果:Speak了什么", "没Speak成的原因", "这一轮派出去的任务。 */
data class DeskTurnOutcome(val spoken: String, val failure: String?, val tasks: List<String>)

/**
 * 一条Conversations的前台一轮。回话和汇报一条一条来:都在 [queue] 里排着,前一句回完才回Down一句。
 * 前台交给Background的原话要核对:是User在这条Conversations里Speak过的话(这一句or之前的,整句or其Medium一段)才认,交给Background的是那一整句;
 * Cancel只认User正在回的这一句。汇报的一轮不是User开的口,前台的Tools一概不认原话。
 *
 * 前台跟着Conversations走:每一轮都按此刻的ModelNew造前台,用这条Conversations存Down的轮次垫Up([prepare]),
 * 所以别的入口写进来的轮次", "兜底写Down的汇报", "Settings里Use的Model,Down一句都已经算Up;别处Speak过的话也认作User的原话。
 */
class DeskLine internal constructor(
    val conversationId: String,
    /** 创建时这条Conversations的代次:删后旧入口的迟到写回带着它,由 [ConversationStore.append] 的 runEpoch 核对丢弃。 */
    val epoch: Long,
    private val store: ConversationStore,
    private val executorOf: (String, DeskWords) -> DeskToolExecutor,
    private val title: suspend (String, String) -> Unit,
    private val scope: CoroutineScope,
    private val io: CoroutineContext,
) {
    /** 回话队列:这条Conversations的每一轮回话", "汇报", "带Attachments派单的落库都排在这里。 */
    val queue = Mutex()

    private var executor: DeskToolExecutor? = null

    /** 汇报一轮用的执行器:不认任何原话(见 [DeskWords.None])。 */
    private var reportExecutor: DeskToolExecutor? = null

    /** 这条Conversations里UserSpeak过的话:存Down的(每一轮前重读,Package括别的入口Speak的)和这次进程里发的。 */
    private val said = CopyOnWriteArrayList<String>()

    /** 前台正在回的这一句(User自己Speak的部分);不在回话时为 null。Cancel只认它。 */
    @Volatile private var current: String? = null

    /** 起Title这件事做过None。 */
    @Volatile private var named = false

    /** 原话核对:落在UserSpeak过的哪一句里(先看正在回的这一句,再从近往远,按 [DeskWords.matches]),交出那一整句。 */
    val words = object : DeskWords {
        override fun said(fragment: String): String? {
            current?.takeIf { DeskWords.matches(it, fragment) }?.let { return it }
            return said.lastOrNull { DeskWords.matches(it, fragment) }
        }

        override fun saidNow(fragment: String): String? = current?.takeIf { DeskWords.matches(it, fragment) }
    }

    /**
     * RememberUser这句里他自己Speak的话([UserWords.saidToDesk]):引的 Vexia Zovex 的Answer", "屏幕和页面的Speak明", "Attachments行都不记,
     * 前台拿它们派单核对不过。BackRemember的那份(可能为空)。
     */
    fun remember(text: String): String =
        UserWords.saidToDesk(text).also { if (it.isNotBlank()) said += it }

    /**
     * 这条Conversations的第一句:请Model给Conversations起Title(已有Title", "已存过轮次的由 ensure 自己Skipped)。
     * 和回话并行,这一轮落库前就已经查过「还没存过轮次」;只试一次,后面的话不再起。
     */
    fun name(first: String) {
        if (named) return
        named = true
        scope.launch(io) {
            try {
                title(conversationId, first)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 起不出Title就不记,界面照旧用第一句话
            }
        }
    }

    /**
     * UserSpeak的一句 [text](已带UpQuoted)交给前台 [brain],回话经 [sink] 一段一段给出,Speak完存成 `status = desk` 的一轮,
     * 带这一轮派出的任务。Calls方已在 [queue] 里排到。被Stop时Speak出的那部分照样存Down,再抛出Cancel。
     * [via]:这句话是从哪个别的 AI 转来的(在 Vexia Zovex 里Speak的为 null),记进这一轮。
     */
    suspend fun reply(brain: DeskBrain, text: String, runId: String, startedAt: Long, sink: DeskTurnSink, via: String? = null): DeskTurnOutcome {
        val reply = StringBuilder()
        val tasks = mutableListOf<String>()
        var failure: String? = null
        try {
            prepare(brain)
            current = UserWords.saidToDesk(text).ifBlank { null }
            withContext(store.meter(conversationId)) {
                brain.reply(text, context(reply, tasks, executor(words), sink))
            }
        } catch (e: CancellationException) {
            current = null
            // 被Stop:已经Speak出来的留着,这一轮收尾
            val spoken = reply.toString()
            sink.finished(spoken, null, stopped = true)
            // 派出去的任务得记进这一轮,Down次Open chat才接得回来
            withContext(NonCancellable) { persist(Turn(text, spoken, DeskTurn.STATUS, runId = runId, atMs = startedAt, deskTasks = tasks, via = via)) }
            throw e
        } catch (e: Exception) {
            failure = (e as? ModelError)?.let { FailureTexts.text(FailureCode.of(it)) } ?: e.message ?: e::class.simpleName ?: "error"
        }
        current = null
        val spoken = reply.toString()
        sink.finished(spoken, failure, stopped = false)
        persist(Turn(text, spoken, DeskTurn.STATUS, note = failure, runId = runId, atMs = startedAt, deskTasks = tasks, via = via))
        return DeskTurnOutcome(spoken, failure, tasks.toList())
    }

    /**
     * 前台Speak一句汇报 [notice](关于任务 [taskId]):汇报一轮的Tools不认原话。回话经 [sink] 给出;BackSpeak出的话和这一轮涉及的任务
     * (第一件是 [taskId],前台顺手又派的排在后面)。不落库:Speak没Speak成", "存不存由入口定。Calls方已在 [queue] 里排到。
     */
    suspend fun notice(brain: DeskBrain, notice: String, taskId: String, reply: StringBuilder, tasks: MutableList<String>, sink: DeskTurnSink) {
        if (taskId !in tasks) tasks.add(0, taskId)
        prepare(brain)
        withContext(store.meter(conversationId)) {
            brain.notice(notice, context(reply, tasks, executor(DeskWords.None), sink))
        }
    }

    /**
     * 带着Attachments的一句不经前台Model,直接派成一件New的Background任务:[attach] 把Files放进子Conversations,Back交给它的那句话(放不成为 null,整件不派)。
     * Back派出的任务(没派成为空)和没派成的原因。
     */
    suspend fun dispatchFiles(typed: String, title: String, attach: suspend (child: String) -> String?): Pair<List<String>, String?> {
        val result = try {
            executor(words).dispatchWithFiles(typed, title, attach)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val status = result?.string("status")
        val taskId = result?.string("task_id")?.takeIf { status == "started" || status == "queued" }
        val failure = if (taskId == null) result?.string("reason") ?: status ?: "dispatch_error" else null
        return listOfNotNull(taskId) to failure
    }

    /** Background任务 [taskId](它的子Conversations)Recent一轮的Files和Mini apps:汇报那一行跟着出Files卡片", "Mini apps卡片。 */
    suspend fun taskOutput(taskId: String): TaskOutput = withContext(io) { DeskNotifier.taskOutput(store, taskId) }

    /**
     * Chat页已有现场Reply，存不成不抛(Down次重读时以存Down的为准)；外部入口只能读落盘的Conversations，
     * 写ErrororConversations已被删（代次过期没写进去）都要抛给Calls方，由它回报给外部 AI。
     */
    suspend fun persist(turn: Turn, files: List<SharedFile> = emptyList()) {
        // Queue的回话可能等到Delete后才From,收尾时仍用Send时的代次。
        withContext(io) {
            try {
                val saved = store.append(conversationId, turn, files, runEpoch = epoch)
                if (!saved && turn.via != null) throw java.io.IOException("Conversation was deleted before the reply could be saved")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (turn.via != null) throw e as? java.io.IOException ?: java.io.IOException("Could not save the external reply", e)
            }
        }
    }

    private fun context(reply: StringBuilder, tasks: MutableList<String>, exec: DeskToolExecutor, sink: DeskTurnSink) = object : ReplyContext {
        /** New一步From了", "这一步还没Talk:它一开口就Use掉前面几步Speak的(一轮只留一句回话,见 [ReplyContext.nextRound])。 */
        private var fresh = false

        override suspend fun nextRound() {
            fresh = reply.isNotEmpty()
        }

        override suspend fun say(delta: String) {
            if (fresh && delta.isNotBlank()) {
                reply.setLength(0)
                fresh = false
            }
            if (fresh) return
            reply.append(delta)
            sink.said(reply.toString())
        }

        override suspend fun callTool(name: String, arguments: JsonObject): JsonObject {
            val result = exec.execute(name, arguments)
            val status = result.string("status")
            val taskId = result.string("task_id")
            if (name == DeskTools.DISPATCH && taskId != null && (status == "started" || status == "queued")) {
                tasks += taskId
                sink.dispatched(taskId)
            } else if (name != DeskTools.DISPATCH && status == "ok") {
                sink.handled(name, arguments.string("task_id"))
            }
            return result
        }
    }

    /** 每一轮回话", "汇报前:重读这条Conversations存Down的轮次(别的入口写进来的也在),垫给这一轮New造的前台,Remember其MediumUserSpeak过的话。 */
    private suspend fun prepare(brain: DeskBrain) {
        val prior = withContext(io) { runCatching { store.turns(conversationId) }.getOrDefault(emptyList()) }
        said.addAllAbsent(prior.map { UserWords.saidToDesk(it.userText) }.filter { it.isNotBlank() })
        brain.seed(prior)
    }

    /** 和前台共用账本的Tools执行器:[check] 是User开口的一轮用的 [words],or汇报一轮用的 [DeskWords.None];各建一次。 */
    private suspend fun executor(check: DeskWords): DeskToolExecutor {
        val report = check === DeskWords.None
        synchronized(this) { if (report) reportExecutor else executor }?.let { return it }
        val made = withContext(io) { executorOf(conversationId, check) }
        return synchronized(this) {
            if (report) reportExecutor ?: made.also { reportExecutor = it } else executor ?: made.also { executor = it }
        }
    }

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
}

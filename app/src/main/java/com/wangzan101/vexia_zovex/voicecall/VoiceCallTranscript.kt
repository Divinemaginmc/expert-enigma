package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.chat.ConversationCall
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.Turn as ChatTurn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 一通Voice call的Text聚合:User每段完整话语开一轮([onUser]),助手在两段User话语之间
 * Speak的都并进当轮的答([onAssistant]);与Chat走同一个存储入口写回发起会话。
 * 给了 [writeScope] 时边Speak边存:User开口SpeakDown一句,Up一轮就Speak完了,当场写进会话,On a call途 App 被杀也只丢正在Speak的那一轮;
 * 会话Until([close])补写还没写的。没给时到Until才一次写完。
 *
 * 装配:会话编排的User/助手转写回调(只要 final)喂进来;[conversationId] 是发起这次通话
 * 的会话(从胶囊直开", "None发起会话时为 null,不写回);[appendTurn] 接Conversations存储的逐轮写入。
 *
 * 通话Records:接通时([onConnected])给会话记一条 [ConversationCall],Until时([close])补UpHang up时刻", "原因和有NoneSpeakUp话;
 * 写进会话的每一轮都带Up [callId],Chat页据此画通话的起止线。没接通的不记。
 */
class VoiceCallTranscript(
    private val conversationId: () -> String?,
    private val appendTurn: suspend (conversationId: String, turn: ChatTurn) -> Unit,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    /** 边Speak边存用的作用域(要比通话长寿,装配方给Apply级的);null 时只在 [close] 写。 */
    private val writeScope: CoroutineScope? = null,
    /** 这一通的编号,记在通话Records和每一轮Up。 */
    val callId: String = java.util.UUID.randomUUID().toString(),
    /** 写一条通话Records(同编号的替Use旧的)。 */
    private val recordCall: suspend (conversationId: String, call: ConversationCall) -> Unit = { _, _ -> },
) {
    /** 一轮问答:User问的", "助手答的(多段按行拼)", "问的时刻(毫秒)", "这轮前台派出的任务编号。 */
    data class Turn(val question: String, val answer: String, val at: Long, val tasks: List<String> = emptyList())

    private val lock = Any()
    private val done = mutableListOf<Turn>()
    private var open: Turn? = null
    private var closed = false

    /** 交给写入协程的已Speak完的轮次(在 [done] 里的Down标);写入协程按顺序一条条写。 */
    private val queue = Channel<Pair<String, Int>>(Channel.UNLIMITED)
    private var writer: Job? = null

    /** [done] 里前这么多条已经写过(or不Value得写", "Skipped);写入协程和 [close] 都只往后推。 */
    @Volatile private var written = 0

    /** 接通的时刻;没接通为 null。 */
    private var connectedAt: Long? = null
    private var startWrite: Job? = null

    /** 接通了:Remember接通的时刻(重连再接通不Change),给会话记一条还没Until的通话。 */
    fun onConnected(at: Long) {
        val record = synchronized(lock) {
            if (closed || connectedAt != null) return
            connectedAt = at
            ConversationCall(callId, at)
        }
        val id = conversationId() ?: return
        val scope = writeScope ?: return
        startWrite = scope.launch { withContext(NonCancellable) { recordCall(id, record) } }
    }

    /** UserSpeak了一段完整的话:闭合Up一轮,开New一轮。空白Ignore。 */
    fun onUser(text: String) {
        if (text.isBlank()) return
        synchronized(lock) {
            if (closed) return
            open?.let {
                done += it
                handOver(done.lastIndex)
            }
            open = Turn(text.trim(), " ", nowMillis())
        }
    }

    /** 助手Speak了一段话:并进当轮的答;User还没开口(如问候语)就聚成一条空问轮。空白Ignore。 */
    fun onAssistant(text: String) {
        if (text.isBlank()) return
        synchronized(lock) {
            if (closed) return
            val current = open
            open = if (current == null) Turn(" ", text.trim(), nowMillis())
            else current.copy(answer = if (current.answer.isEmpty()) text.trim() else current.answer + "\n" + text.trim())
        }
    }

    /** 这一轮前台派出了一件任务:记在当轮Up,写回后会话重开时能接回它。None当轮时Ignore。 */
    fun onTask(taskId: String) {
        synchronized(lock) {
            if (closed) return
            val current = open ?: return
            if (taskId !in current.tasks) open = current.copy(tasks = current.tasks + taskId)
        }
    }

    /** Speak完的一轮交给写入协程(在锁里调);None写入作用域orNone发起会话时留到 [close]。 */
    private fun handOver(index: Int) {
        val scope = writeScope ?: return
        val id = conversationId() ?: return
        if (writer == null) {
            writer = scope.launch {
                for ((conversation, i) in queue) {
                    val turn = synchronized(lock) { done[i] }
                    if (worthWriting(turn)) withContext(NonCancellable) { appendTurn(conversation, chatTurn(turn)) }
                    written = i + 1
                }
            }
        }
        queue.trySend(id to index)
    }

    /** 截至此刻的All轮次,含还没等来Answer的那一轮。 */
    fun turns(): List<Turn> = synchronized(lock) { done + listOfNotNull(open) }

    /**
     * 会话Until写回:把有问有答的轮次逐条写进发起会话,只写一次——
     * 重复Until不再写;收尾在通话协程域被Cancel时也照常写完(NonCancellable),
     * 装配方在通话收尾的 finally 里直接调即可。空问轮(只有助手Speak过话,如纯问候)不写;
     * 有问None答", "也没派任务的轮次(没等来Answer就挂了)也不写——空 outcome 的Chat气泡None意义;
     * 派了任务的轮次照写,带Up任务编号。
     */
    suspend fun close(endReason: String = ConversationCall.END_HANGUP) {
        val (writing, id) = synchronized(lock) {
            if (closed) return
            closed = true
            queue.close()
            writer to conversationId()
        }
        val endedAt = nowMillis()
        withContext(NonCancellable) {
            // 先等写入协程把交给它的写完(它被撤了也不要紧:没写的Down面接着写),再补其余的
            writing?.join()
            if (id == null) return@withContext
            turns().drop(written).filter(::worthWriting).forEach { appendTurn(id, chatTurn(it)) }
            // 接Pass的才记:先等接通那条写完,再补UpUntil
            val start = connectedAt ?: return@withContext
            startWrite?.join()
            recordCall(id, ConversationCall(callId, start, endedAt, endReason, spoke = turns().any(::worthWriting)))
        }
    }

    private fun worthWriting(turn: Turn) = turn.question.isNotBlank() && (turn.answer.isNotBlank() || turn.tasks.isNotEmpty())

    private fun chatTurn(turn: Turn) =
        ChatTurn(userText = turn.question, outcome = turn.answer, status = DeskTurn.STATUS, atMs = turn.at, deskTasks = turn.tasks, callId = callId)
}

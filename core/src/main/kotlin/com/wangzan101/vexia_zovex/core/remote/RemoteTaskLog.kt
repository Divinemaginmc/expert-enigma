package com.wangzan101.vexia_zovex.core.remote

import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Computer经哪条路把任务交到PhoneUp。 */
enum class RemoteTransport { Usb, Network, Relay }

/** Remote任务Records里的一条:什么时候", "经哪条路", "从哪来", "要做什么;[taskId] 用来找回这次运行的Records。 */
@Serializable
data class RemoteTaskLogEntry(
    val atMs: Long,
    val transport: RemoteTransport,
    /** 局域网/私有组网是Other party IP;经网关是网关看到的Calls方(可能为空);USB 为空。 */
    val source: String,
    val summary: String,
    val taskId: String,
)

/**
 * Remote任务Records(#241", "#315):Computer每在PhoneUp开一个任务记一条,只留Recent [max] 条。只是给人看的Records,不拦任何请求。
 * 目标Text过 [Redactor] 再截短,和Run records一样不留形如密钥的串。
 */
class RemoteTaskLog(private val file: File, private val max: Int = MAX, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(RemoteTaskLogEntry.serializer())

    /** New的在前。 */
    @Synchronized fun list(): List<RemoteTaskLogEntry> = read().asReversed()

    /** 同一个任务(Computer带同一个 request_id Resend)只记第一次。 */
    @Synchronized fun record(transport: RemoteTransport, source: String, goal: String, taskId: String) {
        val all = read()
        if (all.any { it.taskId == taskId }) return
        val entry = RemoteTaskLogEntry(clock(), transport, source, summary(goal), taskId)
        write((all + entry).takeLast(max))
    }

    @Synchronized fun clear() { file.delete() }

    private fun read(): List<RemoteTaskLogEntry> =
        if (!file.exists()) emptyList() else runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())

    private fun write(entries: List<RemoteTaskLogEntry>) {
        file.parentFile?.mkdirs()
        AtomicFiles.write(file, json.encodeToString(serializer, entries), durable = false,
            move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.DeleteAndRetry)
    }

    companion object {
        const val MAX = 100
        const val SUMMARY_CHARS = 200
        const val FILE = "remote_task_log.json"

        fun summary(goal: String): String {
            val clean = Redactor.text(goal).replace(Regex("\\s+"), " ").trim()
            return if (clean.length <= SUMMARY_CHARS) clean else clean.takeWhole(SUMMARY_CHARS) + "…"
        }

        /** 按请求认出经哪条路来:经网关的None真实对端Address(0.0.0.0),USB 归属是回环令牌,其余是局域网/私有组网。 */
        fun origin(req: HttpRequest): Pair<RemoteTransport, String> = when {
            req.remote.isAnyLocalAddress -> RemoteTransport.Relay to req.source.removePrefix("relay|")
            req.accessOwner == RemoteOwnership.USB -> RemoteTransport.Usb to " "
            else -> RemoteTransport.Network to (req.remote.hostAddress ?: " ")
        }
    }
}

/** 只在开任务OK时记一笔,其余原样交给 [delegate]。 */
internal class LoggedRemoteTasks(
    private val delegate: RemoteTasks,
    private val log: RemoteTaskLog,
    private val transport: RemoteTransport,
    private val source: String,
) : RemoteTasks by delegate {
    override fun start(goal: String, conversation: String?, requestId: String?, attachments: List<String>): StartOutcome {
        val outcome = delegate.start(goal, conversation, requestId, attachments)
        if (outcome is StartOutcome.Started) runCatching { log.record(transport, source, goal, outcome.task.id) }
        return outcome
    }
}

package com.wangzan101.vexia_zovex.core.remote

import com.wangzan101.vexia_zovex.core.agent.TaskState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.security.MessageDigest

/** From a computer的一个任务:[state] 为空表示已经交给任务Server", "还没登记Up(马Up就会有)。 */
data class RemoteTask(
    val id: String,
    val conversation: String,
    val goal: String,
    val createdAtMs: Long,
    val state: TaskState?,
    val steers: List<RemoteSteer> = emptyList(),
    val runId: String? = null,
    val files: List<TaskFile> = emptyList(),
    /** 归属:哪一个令牌位([RemoteOwnership.NETWORK] or [RemoteOwnership.USB]),不是令牌本身;从不出Now响应里。 */
    val owner: String? = null,
)

data class RemoteTaskPage(val tasks: List<RemoteTask>, val nextBefore: String? = null)

/** 只ReportComputer追加的Messages;joined 表示进入Current任务Context,不是执行OK。 */
data class RemoteSteer(val messageId: String, val state: String)

sealed interface StartOutcome {
    data class Started(val task: RemoteTask) : StartOutcome
    data class Refused(val message: String) : StartOutcome
}

/**
 * 任务归属按「哪一个令牌位」认,不按令牌的Value:局域网/私有组网和Remote网关共用的那一个令牌是 [NETWORK],
 * Via USB 的回环令牌是 [USB]。Use令牌只是Undo旧令牌的访问,不把This phone已交给Computer的任务藏起来(Use了以后 404),
 * 两个令牌位各管各的任务。旧版按令牌摘要([of])记归属,各令牌位在启动时把Current令牌的摘要迁移过来。
 */
object RemoteOwnership {
    const val UNSCOPED = "unscoped"
    /** USB 令牌位:每次开机UseNew令牌,任务照样留着。 */
    const val USB = "usb"
    /** 网络令牌位:局域网", "私有组网与Remote网关共用的Access token;Use令牌任务照样留着。 */
    const val NETWORK = "network"
    /** 旧版的归属Value(令牌的 SHA-256 摘要),只用于迁移。 */
    fun of(token: String): String = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
        .joinToString(" ") { "%02x".format(it.toInt() and 0xff) }
}

/**
 * App 一侧给Computer connection的任务出入口。[scope] 是每次已认证请求的唯一归属入口;HTTP 与 MCP 都必须Use它,
 * 使同一个 computer-access token 才能读", "Change", "Up传", "DownloadorExport自己创建的任务。
 */
interface RemoteTasks {
    val fileAccess: RemoteTaskFiles? get() = null
    fun scope(owner: String): RemoteTasks = this
    fun start(goal: String, conversation: String?, requestId: String? = null, attachments: List<String> = emptyList()): StartOutcome
    fun get(id: String): RemoteTask?
    /** New的在前。保留给原有 MCP 与直接ServerCalls。 */
    fun list(limit: Int): List<RemoteTask>
    /** 稳定的游标页;Not supported游标的旧实现仍可按原有列表工作。 */
    fun page(limit: Int, before: String? = null): RemoteTaskPage = RemoteTaskPage(list(limit))
    /** 只在任务正等着Answer追问时Calls;交给任务时Back true。 */
    fun answer(id: String, text: String): Boolean
    /** 原子确认Messages进入Current任务的收件箱;不能转成New任务。BackMessages编号,Refuse为 null。 */
    fun steer(id: String, text: String): String?
    fun cancel(id: String): Boolean
}

/** 任务Status对Computer的Speak法;Read only任务自己的Status,不另记。 */
object RemoteStatus {
    const val STARTING = "starting"
    const val RUNNING = "running"
    const val QUEUED = "queued"
    const val PAUSED = "paused"
    const val WAITING_FOR_ANSWER = "waiting_for_answer"
    const val WAITING_ON_PHONE = "waiting_on_phone"
    const val DONE = "done"
    const val FAILED = "failed"
    const val CANCELLED = "cancelled"

    const val ON_PHONE_NOTE = "This step needs the user on the phone and cannot be answered remotely. " +
        "Vexia Zovex has shown its usual notification there; keep waiting or cancel the task."

    fun of(state: TaskState?): String = when (state) {
        null, TaskState.Idle -> STARTING
        is TaskState.Running -> RUNNING
        is TaskState.Held -> when {
            state.reason.needsYou -> WAITING_ON_PHONE
            state.reason.queued -> QUEUED
            // 等Phone座位:已经From", "仍Working
            state.reason.waitingSeat -> RUNNING
            else -> PAUSED
        }
        is TaskState.WaitingInput -> WAITING_FOR_ANSWER
        is TaskState.WaitingConfirmation, is TaskState.WaitingTakeover -> WAITING_ON_PHONE
        is TaskState.Succeeded -> DONE
        is TaskState.Failed -> FAILED
        TaskState.Cancelled -> CANCELLED
    }

    fun finished(status: String) = status == DONE || status == FAILED || status == CANCELLED

    /** 一个任务此刻的Look:Status", "Recent的Progress notes", "等什么", "结果。 */
    fun describe(t: RemoteTask): JsonObject = buildJsonObject {
        val s = t.state
        val status = of(s)
        put("task_id", t.id)
        put("status", status)
        put("conversation", t.conversation)
        put("goal", t.goal)
        put("started_at_ms", t.createdAtMs)
        t.runId?.let { put("run_id", it) }
        when (s) {
            is TaskState.Running -> {
                put("step", s.step)
                (s.narration ?: s.reason ?: s.note).takeIf { it.isNotBlank() }?.let { put("progress", it) }
            }
            is TaskState.Held -> {
                put("waiting_for", s.reason.code)
                s.reason.why.takeIf { it.isNotBlank() }?.let { put("progress", it) }
                if (s.reason.needsYou) put("note", ON_PHONE_NOTE)
            }
            is TaskState.WaitingInput -> {
                put("question", s.prompt)
                s.options?.takeIf { it.isNotEmpty() }?.let { o -> putJsonArray("options") { o.forEach { add(it) } } }
                put("note", "Vexia Zovex is asking a question. Answer this question remotely or on the phone.")
            }
            is TaskState.WaitingConfirmation -> {
                put("waiting_for", "confirmation")
                put("app", s.request.app)
                put("note", ON_PHONE_NOTE)
            }
            is TaskState.WaitingTakeover -> {
                put("waiting_for", "hand_to_user")
                put("reason", s.reason)
                put("message", s.message)
                put("note", ON_PHONE_NOTE)
            }
            is TaskState.Succeeded -> {
                put("answer", s.answer)
                if (s.reviewed) put("verified", s.verified)
                s.note?.let { put("verification_note", it) }
                if (s.unconfirmed.isNotEmpty()) putJsonArray("unconfirmed") { s.unconfirmed.forEach { add(it) } }
            }
            is TaskState.Failed -> {
                put("reason", s.reason)
                put("failure_kind", s.kind.name.lowercase())
            }
            null, TaskState.Idle, TaskState.Cancelled -> Unit
        }
        if (t.files.isNotEmpty()) putJsonArray("files") {
            t.files.forEach { file -> add(buildJsonObject {
                put("id", file.id); put("name", file.name); put("size", file.size)
                file.sha256?.let { put("sha256", it) }
            }) }
        }
        put("answerable", s is TaskState.WaitingInput)
        if (t.steers.isNotEmpty()) putJsonArray("steers") {
            t.steers.forEach { add(buildJsonObject { put("message_id", it.messageId); put("state", it.state) }) }
        }
    }
}

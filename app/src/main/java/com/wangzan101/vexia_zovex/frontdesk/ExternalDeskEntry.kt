package com.wangzan101.vexia_zovex.frontdesk

import android.net.Uri
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.chat.AndroidBranchWorkspace
import com.wangzan101.vexia_zovex.chat.BranchWorkspace
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.RetryAttachmentStatus
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.cap.sandbox.ShareRules
import com.wangzan101.vexia_zovex.core.frontdesk.DeskEvent
import com.wangzan101.vexia_zovex.core.frontdesk.DeskFeed
import com.wangzan101.vexia_zovex.core.frontdesk.DeskReport
import com.wangzan101.vexia_zovex.core.frontdesk.DeskSurface
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTranscript
import com.wangzan101.vexia_zovex.core.remote.ClientHolds
import com.wangzan101.vexia_zovex.core.remote.ExternalDesk
import com.wangzan101.vexia_zovex.core.remote.RemoteUploads
import com.wangzan101.vexia_zovex.core.remote.Upload
import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.i18n.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * 别的 AI 经 MCP 交来的话([ExternalDesk])在PhoneUp的那一头:话交给Conversations的前台一轮([DeskTurns],和Chat页同一条", "同一个回话队列),
 * 回给Other party的是那段Conversations写成的Text([DeskTranscript])和游标([DeskFeed])。
 *
 * Conversations怎么接:Other party带了Conversations编号就接那段;没带时接着这个 AI RecentSpeak过话的那段,不论隔了多久;Other partySpeak开New的才开New的。
 * 接着的那段在PhoneUp被删了,开一段New的,并Speak一句之前那段已被Delete。
 *
 * Notifications:Other party在 [read] 里跟着一段Conversations时,这里替它接住前台的汇报(写进Conversations,不发Notifications,它会自己告诉User);
 * 要User在PhoneUp动手的照常交给兜底发Notifications。它没在跟时什么也不接,汇报照常写进Conversations", "发Notifications。
 */
class ExternalDeskEntry(
    private val app: VexiaZovexApp,
    /** From a computer的Files先传到这里(和任务API type同一份分块Up传);Phone不收Files时为 null。 */
    override val uploads: RemoteUploads?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : ExternalDesk {
    private val conversations: ConversationStore get() = app.conversations
    private val latest = LatestConversations(File(app.filesDir, "external-desk/latest.json"))
    private val pending = PendingDeskReplies(conversations)

    /** 每个 AI 的一次Calls攥多久:按它实际在多久时Discard学的,记在Files里。 */
    private val holds = ClientHolds(File(app.filesDir, "external-desk/holds.json"))
    private val writes = DeskWriteFailures()

    private fun saveFailed(): Nothing = throw ExternalDesk.Refused(tr(R.string.external_save_failed))

    private fun checkWrite(caller: ExternalDesk.Caller, id: String, run: String? = null) {
        if (writes.take(caller.key, id, run)) saveFailed()
    }

    override fun holdMs(caller: ExternalDesk.Caller): Long = holds.holdMs(caller.key)

    override fun gaveUp(caller: ExternalDesk.Caller, afterMs: Long) {
        holds.gaveUp(caller.key, afterMs)
    }

    override suspend fun send(
        caller: ExternalDesk.Caller, text: String, conversation: String?, new: Boolean, attachments: List<String>, waitMs: Long,
    ): ExternalDesk.Reply {
        if (text.isBlank() && attachments.isEmpty()) throw ExternalDesk.Refused(tr(R.string.external_nothing_to_send))
        val target = withContext(Dispatchers.IO) { target(caller, conversation, new) }
        val line = target.line
        val id = line.conversationId
        // 之前Wait超时后写入才Error的旧一轮还没Report：FromNew的一轮前先领取并Refuse，别让旧Error留到以后 read 才冒出来。
        checkWrite(caller, id)
        val note = target.note
        val before = target.before
        val brain = if (attachments.isEmpty()) {
            textDeskBrain(app, id, conversations.runMainChoice(id), via = caller.label)
                ?: throw ExternalDesk.Refused(tr(R.string.external_no_model))
        } else null
        latest.remember(caller.key, id)
        line.remember(text)
        line.name(text.ifBlank { attachments.joinToString() })
        val runId = DeskTurn.RUN_PREFIX + UUID.randomUUID()
        val startedAt = System.currentTimeMillis()
        val write = if (brain != null) {
            writes.launch(scope, caller.key, id, runId) {
                line.queue.withLock { line.reply(brain, text, runId, startedAt, object : DeskTurnSink {}, via = caller.label) }
            }
        } else {
            // 带Attachments的一句和 Vexia Zovex 里一样不经前台Model,直接派成一件New任务;Files先放进这段Conversations,再Copy进那件任务
            val files = withContext(Dispatchers.IO) { importUploads(id, attachments) }
            val goal = ChatReduce.withAttachments(text, files)
            writes.launch(scope, caller.key, id, runId) {
                val (tasks, failure) = line.dispatchFiles(line.remember(text), text.ifBlank { files.first().first.substringAfterLast('/') }) { child ->
                    copyInto(id, child, files)?.let { ChatReduce.withAttachments(text, it) }
                }
                line.queue.withLock {
                    line.persist(Turn(goal, " ", DeskTurn.STATUS, note = failure, runId = runId, atMs = startedAt, deskTasks = tasks, via = caller.label))
                }
            }
        }
        pending.track(id, line.epoch, write.job)
        val done = withTimeoutOrNull(waitMs) { write.job.join() } != null
        if (done) {
            if (write.failed) {
                writes.take(caller.key, id, runId)
                saveFailed()
            }
            checkWrite(caller, id, runId)
        }
        val after = withContext(Dispatchers.IO) { snapshot(id) }
        val delta = DeskFeed.since(after.rows, after.views, before.cursor)
        return ExternalDesk.Reply(id, delta.text, delta.cursor.encode(), replying = !done, note = note)
    }

    override suspend fun read(caller: ExternalDesk.Caller, conversation: String, cursor: String?, waitMs: Long): ExternalDesk.Reply {
        if (!withContext(Dispatchers.IO) { pending.available(conversation) }) {
            // 首轮写入Error也NoneConversationsFiles，优先Report真正的Error原因。
            checkWrite(caller, conversation)
            throw ExternalDesk.Refused(tr(R.string.external_conversation_gone))
        }
        val since = DeskFeed.Cursor.decode(cursor)
        val deadline = System.currentTimeMillis() + waitMs
        // 跟着的这段Time替Other party接住汇报:写进Conversations,不发Notifications;别的入口(Chat页", "通话)接着时不抢
        val surface = Follower(conversation)
        var handle: AutoCloseable? = null
        var desk: com.wangzan101.vexia_zovex.core.frontdesk.FrontDesk? = null
        try {
            while (true) {
                // 首轮Reply还没落盘", "也还没建前台时不替它建:一直写不进去会留Down没处收的常驻前台。
                if (desk == null) {
                    desk = withContext(Dispatchers.IO) {
                        app.desks.existing(conversation)
                            ?: if (conversations.exists(conversation)) app.desks.desk(conversation) else null
                    }
                }
                val currentDesk = desk
                if (handle == null && currentDesk != null && currentDesk.attached.value == null) handle = currentDesk.attach(surface)
                val now = withContext(Dispatchers.IO) { snapshot(conversation) }
                checkWrite(caller, conversation)
                val delta = DeskFeed.since(now.rows, now.views, since)
                val left = deadline - System.currentTimeMillis()
                if (delta.urgent || left <= 0) {
                    return ExternalDesk.Reply(conversation, delta.text, delta.cursor.encode(), replying = pending.replying(conversation))
                }
                // 等Conversations存进New的一轮,orOn it的事Changed a little;普通的进展攒着,到点or有要紧的再一起给
                val changes = conversations.changes.filter { it == conversation }.map { }
                val failureChanges = writes.changes(caller.key, conversation)
                if (currentDesk != null) {
                    withTimeoutOrNull(left) {
                        merge(changes, currentDesk.active.filter { it != now.views }.map { }, failureChanges).first()
                    }
                } else {
                    withTimeoutOrNull(minOf(left, DESK_RECHECK_MS)) { merge(changes, failureChanges).first() }
                }
            }
        } finally {
            handle?.close()
        }
    }

    override fun list(caller: ExternalDesk.Caller): List<ExternalDesk.Line> =
        conversations.listPage(0, LIST_SIZE).map { s ->
            val turns = runCatching { conversations.turns(s.id) }.getOrDefault(emptyList())
            ExternalDesk.Line(
                s.id, s.title, turns.firstOrNull()?.via, s.updatedAt,
                app.desks.existing(s.id)?.active?.value?.let(DeskTranscript::active),
            )
        }

    override fun file(conversation: String, id: String, offset: Long): ExternalDesk.FileChunk {
        val item = Located.items(conversation, records(conversation)).firstOrNull { it.item.id == id }
            ?: throw ExternalDesk.Refused(tr(R.string.external_file_gone))
        return item.read(app, offset)
    }

    /** 要接的Conversations", "要原样转给User的一句(之前那段已被Delete)和起始Fast照;三者属于同一代Conversations。 */
    private class Target(val line: DeskLine, val note: String?, val before: Snapshot)

    /** 选出要接的Conversations并截Down起始Fast照;检查之间Conversations被删过就Use一段New的并Speak明。在 IO UpCalls。 */
    private fun target(caller: ExternalDesk.Caller, asked: String?, new: Boolean): Target {
        val existing = when {
            asked != null -> asked.takeIf { conversations.deskParent(it) == null }
            new -> null
            else -> latest.of(caller.key)
        }
        if (existing != null) {
            existingLine(existing)?.let { line ->
                snapshotIfCurrent(line)?.let { return Target(line, null, it) }
            }
            return freshTarget(caller, tr(R.string.external_conversation_replaced))
        }
        return freshTarget(caller, if (asked != null) tr(R.string.external_conversation_replaced) else null)
    }

    /** 同一代的 [DeskLine]:先记代次再查是否存在，建OK入口后再核对一次，期间被删过就Discard。 */
    private fun existingLine(id: String): DeskLine? {
        val epoch = conversations.epoch(id)
        if (!pending.available(id)) return null
        val line = app.deskTurns.line(id)
        return line.takeIf { it.epoch == epoch && conversations.epoch(id) == epoch }
    }

    private fun snapshotIfCurrent(line: DeskLine): Snapshot? {
        val id = line.conversationId
        if (conversations.epoch(id) != line.epoch) return null
        val snap = snapshot(id)
        return snap.takeIf { conversations.epoch(id) == line.epoch }
    }

    private fun freshTarget(caller: ExternalDesk.Caller, note: String?): Target {
        val line = app.deskTurns.line(fresh(caller))
        return Target(line, note, snapshot(line.conversationId))
    }

    private fun fresh(caller: ExternalDesk.Caller): String = conversations.newConversation().also { latest.remember(caller.key, it) }

    private class Snapshot(val rows: List<DeskTranscript.Row>, val views: List<DeskTaskView>) {
        val cursor get() = DeskFeed.cursor(rows, views)
    }

    private fun snapshot(conversation: String): Snapshot {
        val records = records(conversation)
        val rows = Located.items(conversation, records).groupBy { it.turn }.let { byTurn ->
            records.mapIndexed { i, (turn, _) -> DeskTranscript.Row(turn, byTurn[i].orEmpty().map { it.item }) }
        }
        val views = app.desks.existing(conversation)?.active?.value.orEmpty()
        return Snapshot(rows, views)
    }

    private fun records(conversation: String): List<Pair<Turn, List<SharedFile>>> =
        runCatching { conversations.records(conversation) }.getOrDefault(emptyList())

    /** Conversations里的一样东西,和怎么读到它:交给User的Files按Address读,Generate的图和音Video按Workspace路径读(这段Conversations的or它派出的任务的)。 */
    internal class Located(
        val turn: Int, val item: DeskTranscript.Item, val uri: String? = null, val path: String? = null, val workspaces: List<String> = emptyList(),
    ) {
        companion object {
            /** Conversations里每一轮带的Files", "图", "Video", "Audio,编号由它在哪", "叫什么定(同一个东西每次编号一样)。 */
            fun items(conversation: String, records: List<Pair<Turn, List<SharedFile>>>): List<Located> = records.flatMapIndexed { i, (turn, files) ->
                val workspaces = listOf(conversation) + turn.deskTasks
                // 汇报行的图", "Video和AudioFrom子任务，主会话可能有同名的旧Files。
                val reportWorkspaces = if (turn.status == DeskTurn.REPORT_STATUS && turn.deskTasks.isNotEmpty()) turn.deskTasks else workspaces
                files.map { f -> Located(i, DeskTranscript.Item(idOf("f", f.uri), f.name, f.size, kindOf(f.name)), uri = f.uri) } +
                    turn.photos.map { located(i, "image", it.path, reportWorkspaces) } +
                    turn.videos.map { located(i, "video", it.path, reportWorkspaces) } +
                    turn.audios.map { located(i, "audio", it.path, reportWorkspaces) }
            }

            private fun located(turn: Int, kind: String, path: String, workspaces: List<String>) =
                Located(turn, DeskTranscript.Item(idOf(kind.take(1), path + workspaces.joinToString()), path.substringAfterLast('/'), null, kind), path = path, workspaces = workspaces)
        }

        fun read(app: VexiaZovexApp, offset: Long): ExternalDesk.FileChunk {
            val mime = mimeOf(item.name)
            val whole = mime.startsWith("image/")
            uri?.let { u ->
                val size = item.size ?: 0
                // 交给User的Files按Address读:Files被外部挪走/清掉", "or App DataClear重装后,系统可能不再放行这条
                // MediaStore Address(它不是 SAF Grant,重申请不到)。这类情况按「Files已不在了」降级,别把
                // SecurityException/FileNotFoundException 冒给Calls方(#1382)。
                val bytes = runCatching {
                    app.contentResolver.openInputStream(Uri.parse(u))?.use { input ->
                        if (whole) input.readBytes() else chunk(input, offset)
                    }
                }.getOrNull() ?: throw ExternalDesk.Refused(tr(R.string.external_file_gone))
                val from = if (whole) 0 else offset
                val next = (from + bytes.size).takeIf { !whole && it < size }
                return ExternalDesk.FileChunk(item.name, mime, size, null, from, bytes, next)
            }
            val dirs = SandboxDirs(app)
            val rel = path!!.removePrefix("/workspace/")
            workspaces.forEach { ws ->
                val read = runCatching {
                    dirs.gate.openRead(dirs.workspace(WorkspaceResolver.resolveFor(app, ws)), rel).use { f ->
                        val from = if (whole) 0 else offset
                        val len = if (whole) f.size else minOf(CHUNK.toLong(), (f.size - from).coerceAtLeast(0))
                        val bytes = f.read(from, len.toInt())
                        ExternalDesk.FileChunk(item.name, mime, f.size, null, from, bytes, (from + bytes.size).takeIf { !whole && it < f.size })
                    }
                }.getOrNull()
                if (read != null) return read
            }
            throw ExternalDesk.Refused(tr(R.string.external_file_gone))
        }
    }

    /** Up传完的Files放进这段Conversations的 /workspace/inbox/,Back (Sandbox路径, 字节数)。 */
    private fun importUploads(conversation: String, ids: List<String>): List<Pair<String, Long>> {
        val dirs = SandboxDirs(app)
        val root = dirs.workspace(WorkspaceResolver.resolveFor(app, conversation))
        return uploadsOrRefuse().consume(ids) { list: List<Upload> ->
            kotlinx.coroutines.runBlocking {
                dirs.tree.shared {
                    list.map { u ->
                        val (name, out) = dirs.gate.createNumbered(root, INBOX, ShareRules.fitName(u.name.takeIf(ShareRules::plainName) ?: "file"))
                        out.use { g -> u.path.inputStream().use { "/workspace/$INBOX/$name" to it.copyTo(g.output()) } }
                    }
                }
            }
        }
    }

    private fun uploadsOrRefuse(): RemoteUploads = uploads ?: throw ExternalDesk.Refused(tr(R.string.external_no_files))

    /** 和Chat页一样:这段Conversations inbox 里的这几个FilesCopy进New任务 [child];有一个没Copy成就整件不派(null)。 */
    private suspend fun copyInto(parent: String, child: String, files: List<Pair<String, Long>>): List<Pair<String, Long>>? {
        val maxBytes = maxOf(BranchWorkspace.DEFAULT_MAX_BYTES, files.sumOf { it.second })
        val copied = AndroidBranchWorkspace(app).copyInboxForRetry(parent, child, files.map { it.first }, maxBytes)
        if (copied.size != files.size || copied.any { it.status != RetryAttachmentStatus.COPIED || it.sizeBytes == null }) return null
        return copied.map { it.path to it.sizeBytes!! }
    }

    /**
     * Other party在 [read] 里跟着时接Up前台的入口:收尾的汇报照兜底的Look写进Conversations(不发Notifications,Other party会告诉User);
     * 要User在PhoneUp动手的交回兜底,照常发Notifications;From", "Queue", "进度", "问问题不另写,Other party从On it的事里看得到。
     */
    private inner class Follower(private val conversation: String) : DeskSurface {
        private val rows = DeskNotifier(conversations) { }

        override suspend fun deliver(report: DeskReport): Boolean {
            if (report.event is DeskEvent.NeedsAction) return false
            runCatching { rows.record(conversation, report) }.onFailure { VexiaZovexLog.w(TAG, "could not write a report row", it) }
            return true
        }
    }

    private companion object {
        const val TAG = "VexiaZovexExternalDesk"
        const val INBOX = "inbox"
        const val CHUNK = 128 * 1024
        const val LIST_SIZE = 20

        /** 首轮Reply还没落盘时多久看一眼有NoneNew前台。 */
        const val DESK_RECHECK_MS = 100L

        /** 从 [offset] 起读一段(最多 [CHUNK] 字节)。 */
        fun chunk(input: java.io.InputStream, offset: Long): ByteArray {
            var skip = offset
            while (skip > 0) {
                val n = input.skip(skip)
                if (n <= 0) { if (input.read() < 0) return ByteArray(0); skip-- } else skip -= n
            }
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (out.size() < CHUNK) {
                val n = input.read(buf, 0, minOf(buf.size, CHUNK - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        fun idOf(prefix: String, key: String): String =
            prefix + MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(6).joinToString(" ") { "%02x".format(it) }

        fun kindOf(name: String): String = when {
            mimeOf(name).startsWith("image/") -> "image"
            mimeOf(name).startsWith("video/") -> "video"
            mimeOf(name).startsWith("audio/") -> "audio"
            else -> "file"
        }

        fun mimeOf(name: String): String =
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', " ").lowercase()) ?: "application/octet-stream"
    }
}

/** 每个 AI RecentSpeak过话的那段Conversations(按 [ExternalDesk.Caller.key]),存在一个SmallFiles里,重启后照样接着。 */
private class LatestConversations(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private var map: MutableMap<String, String>? = null

    @Synchronized fun of(key: String): String? = load()[key]

    @Synchronized fun remember(key: String, conversation: String) {
        val m = load()
        if (m[key] == conversation) return
        m[key] = conversation
        try {
            file.parentFile?.mkdirs()
            com.wangzan101.vexia_zovex.core.workspace.AtomicFiles.write(file, json.encodeToString(MapSerializer(String.serializer(), String.serializer()), m), durable = false)
        } catch (_: java.io.IOException) {
            // 记不Down也照样接着这次的Conversations,只是重启后不知道接哪段
        }
    }

    private fun load(): MutableMap<String, String> = map ?: runCatching {
        json.decodeFromString<Map<String, String>>(file.readText()).toMutableMap()
    }.getOrDefault(mutableMapOf()).also { map = it }
}

package com.wangzan101.vexia_zovex.chat

import android.content.Context
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.NoticeTurn
import com.wangzan101.vexia_zovex.core.run.record.RunMetricsStore
import com.wangzan101.vexia_zovex.core.model.usage.ConversationMeter
import com.wangzan101.vexia_zovex.core.model.usage.ConversationUsage
import com.wangzan101.vexia_zovex.core.remote.RemoteTaskService
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.settings.ModelChoice
import com.wangzan101.vexia_zovex.settings.PersonaStore
import com.wangzan101.vexia_zovex.core.agent.GeneratedAudio
import com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryNote
import com.wangzan101.vexia_zovex.core.learn.memory.NoteKind
import com.wangzan101.vexia_zovex.core.learn.skills.SkillNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onStart
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

/** 每个Conversations一个Small JSON Files,放在 App 私有Directory;重启后仍在。 */
class ConversationStore private constructor(
    private val dir: File,
    private val clock: () -> Long,
    private val readConversation: (File) -> String,
    private val keptFiles: KeptFiles.History?,
) {
    constructor(dir: File, clock: () -> Long = System::currentTimeMillis, readConversation: (File) -> String = { it.readText() }) :
        this(dir, clock, readConversation, null)

    internal constructor(dir: File, keptFiles: KeptFiles.History) : this(dir, System::currentTimeMillis, { it.readText() }, keptFiles)

    constructor(context: Context) : this(File(context.filesDir, "conversations"), KeptFiles.history(context))

    fun newConversation(): String = UUID.randomUUID().toString()

    // Separate invalidation: model requests must not reload the transcript, reorder chats or reset auto-archive.
    private val usageRevision = MutableStateFlow(0L)
    private val metrics = RunMetricsStore(File(dir.parentFile, RunMetricsStore.FILE_NAME))
    private val usageJson = Json { ignoreUnknownKeys = true }

    fun observeUsage(id: String): Flow<ConversationUsage> =
        usageRevision.map { usageSnapshot(id) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    fun meter(id: String) = ConversationMeter { change -> updateUsage(id, change) }

    private fun usageFile(id: String) = File(dir, "${file(id).name}.usage")

    @Synchronized
    internal fun usageSnapshot(id: String): ConversationUsage {
        val saved = usageFile(id)
        if (saved.isFile) return usageJson.decodeFromString(ConversationUsage.serializer(), saved.readText())
        val branch = branchOrigin(id)
        val inherited = branch?.let { it.parentTurn + if (it.afterTurn) 1 else 0 } ?: 0
        val history = turns(id).drop(inherited).filterNot(NoticeTurn::isNotice)
        if (history.isEmpty()) return ConversationUsage()
        val summaries = metrics.byIds(history.mapNotNull { it.runId }.toSet()).values
        // Historical summaries lack cache-report coverage and may omit calls made after a task ended.
        return ConversationUsage(input = summaries.sumOf { it.allInputTokens ?: it.inputTokens },
            output = summaries.sumOf { it.allOutputTokens ?: it.outputTokens }, partial = true)
    }

    @Synchronized
    private fun updateUsage(id: String, change: (ConversationUsage) -> ConversationUsage) {
        var changed = applyUsageUpdate(id, change)
        // 前台派出的子任务运行在Hide子会话里,同步把用量和Latest main model request记回所属前台Conversations。
        availableDeskParent(id)?.takeIf { it != safe(id) }?.let { parent ->
            if (applyUsageUpdate(parent, change)) changed = true
        }
        if (changed) usageRevision.value++
    }

    private fun applyUsageUpdate(id: String, change: (ConversationUsage) -> ConversationUsage): Boolean {
        if (safe(id) in deleted) return false
        val old = usageSnapshot(id)
        val next = change(old)
        if (old == next) return false
        dir.mkdirs()
        AtomicFiles.write(usageFile(id), usageJson.encodeToString(ConversationUsage.serializer(), next), durable = false)
        return true
    }

    private val _changes = MutableSharedFlow<String>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * 写过的Conversations编号:存进一轮", "Change了某一轮", "去掉MemoryNotes时各发一次,不管是谁写的(Conversations页", "Floating capsule", "Scheduled task)。
     * Conversations页和Sidebar据此重读,屏Up的就是存Down的那份。
     */
    val changes: SharedFlow<String> = _changes.asSharedFlow()

    private val _deletions = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** 删掉的Conversations编号:[delete] 时发一次([changes] 也照发)。Floating capsule据此拿掉这个Conversations刚Until的任务", "卡片不再接着它。 */
    val deletions: SharedFlow<String> = _deletions.asSharedFlow()

    /**
     * User此刻在哪个Conversations,见 [CurrentChat]。存在ConversationsDirectory里的 `current` Files(不是 `.json`,不进 [list]);
     * 进程重启后照样读得回来,胶囊不必等ConversationsFiles写Down来才知道New开的是哪个。
     */
    private val _current = MutableStateFlow(readCurrent())

    val current: StateFlow<CurrentChat?> = _current.asStateFlow()

    fun currentChat(): CurrentChat? = _current.value

    /** RememberUser此刻在哪个Conversations;删掉的Conversations记不住。写进去了发一次 [current]。 */
    @Synchronized
    fun setCurrent(chat: CurrentChat?) {
        val target = when (chat) {
            is CurrentChat.Open -> if (safe(chat.id) in deleted) null else CurrentChat.Open(shownConversation(chat.id))
            else -> chat
        }
        if (target == _current.value) return
        dir.mkdirs()
        runCatching {
            when (target) {
                null -> currentFile().delete()
                CurrentChat.Fresh -> currentFile().writeText(CURRENT_FRESH)
                is CurrentChat.Open -> currentFile().writeText(safe(target.id))
            }
        }
        _current.value = target
    }

    private fun readCurrent(): CurrentChat? {
        val f = currentFile().takeIf { it.isFile } ?: return null
        val text = runCatching { f.readText().trim() }.getOrNull().orEmpty()
        return when {
            text.isEmpty() -> null
            text == CURRENT_FRESH -> CurrentChat.Fresh
            // 以前可能把子Conversations记成了CurrentConversations:启动时Use回它所属的那条Chat
            // (这时其余字段还没初始化,只看前台Conversations的Files还在不在)
            else -> safe(text).takeIf(String::isNotEmpty)?.let { id ->
                CurrentChat.Open(deskParent(id)?.takeIf { file(it).isFile } ?: id)
            }
        }
    }

    /**
     * Conversations列表,RecentChange过的在前;[ConversationSummary.title] 是Title(UserChange的or起OK),None时是第一句话;
     * [ConversationSummary.pinnedAt] 是Pin的Time;[ConversationSummary.page] 是从哪一页From的;
     * [ConversationSummary.branchOf] 是从哪个Conversations的第几轮分出来的;[ConversationSummary.archivedAt] 是Archive的Time;
     * [ConversationSummary.restoredAt] 是Recent一次手动Unarchive的Time(AutomaticArchive据此给一段宽限)。
     * NoneContent的Conversations不列;Archive的ConversationsDefault不列,见 [includeArchived]。
     */
    fun list(includeArchived: Boolean = false): List<ConversationSummary> =
        listPage(0, Int.MAX_VALUE, includeArchived = includeArchived)

    /**
     * SidebarSearch用的正文索引:Title由Calls方连同 [ConversationSummary] 一起传进来,正文按ConversationsFiles的修ChangeTime缓存。
     * Read file不占本类的锁,不挡正在收尾的任务补写。
     */
    val search: ConversationSearch = ConversationSearch(::file) { read(it)?.map { record -> record.first } }

    /** 尚未Save首轮的活动Conversations排在前面，与磁盘Up的Conversations共用一套分页。Archive的ConversationsDefault不列。 */
    fun listPage(
        offset: Int,
        limit: Int,
        pending: List<ConversationSummary> = emptyList(),
        includeArchived: Boolean = false,
    ): List<ConversationSummary> {
        ensureIndex()
        synchronized(this) {
            val idx = metas!!
            val unsaved = pending.asSequence()
                .filter { p -> idx[safe(p.id)]?.let { withBody(safe(p.id), it) }?.first == null }
                .filter { includeArchived || idx[safe(it.id)]?.archivedAt == null }
                .filterNot { hiddenIn(idx, it.id) }
            val saved = idx.entries.filter { it.value.saved }.map { it.key to it.value }
                .sortedWith(compareByDescending<Pair<String, Meta>> { it.second.updatedAt }.thenBy { "${it.first}.json" })
                .asSequence().mapNotNull { (id, stat) ->
                    // 正文摘要(首句)只在走到这一项时才读,读过记在表里;冷启动翻第一页Read only这一页
                    val m = withBody(id, stat)
                    if (m.first == null) return@mapNotNull null
                    // 前台派活开的子Conversations在前台Conversations里看,前台Conversations没了就单独列。
                    if (hiddenIn(idx, id)) return@mapNotNull null
                    if (!includeArchived && m.archivedAt != null) return@mapNotNull null
                    ConversationSummary(id, m.title ?: m.first!!, m.updatedAt, m.pinnedAt, m.page, m.branch, m.archivedAt, m.restoredAt, m.projectId,
                        via = m.firstVia)
                }
            return (unsaved + saved).drop(offset).take(limit).toList()
        }
    }

    /** Read only控制台用:Recent的Conversations(不含Archive),连同轮数一起Back。 */
    fun listForConsole(limit: Int): List<ConversationSummary> {
        val page = listPage(0, limit)
        return synchronized(this) { page.map { s -> s.copy(turnCount = metas?.get(s.id)?.let { withBody(s.id, it) }?.turnCount ?: 0) } }
    }

    /**
     * 一个Conversations在列表", "Project", "子Conversations", "ModelQuoted", "MemoryClear里要用到的一切(进程内摘要表的一项)。
     * 首次用到时全量扫一遍Directory([ensureIndex]),之后每次写入就地Update([touch]),列表Read only这张表,不再每次列Directory", "读旁挂Files。
     */
    private data class Meta(
        val saved: Boolean = false,
        /** Down面三项(首句", "轮数", "Quoted的Memory)读过正文才有;表加载时只看FilesTime,不读正文。 */
        val bodyKnown: Boolean = false,
        val first: String? = null,
        val turnCount: Int = 0,
        val updatedAt: Long = 0L,
        val memoryIds: Set<String> = emptySet(),
        val title: String? = null,
        val pinnedAt: Long? = null,
        val page: PageOrigin? = null,
        val branch: BranchOrigin? = null,
        val archivedAt: Long? = null,
        val restoredAt: Long? = null,
        val projectId: String? = null,
        val deskParent: String? = null,
        val mainConfigId: String? = null,
        /** 第一句是经哪个 AI Speak的([Turn.via]);读过正文才有。 */
        val firstVia: String? = null,
    )

    /** 摘要表;null 表示还没加载。只在本类的锁内读写。 */
    private var metas: MutableMap<String, Meta>? = null
    /** 摘要表加载期间(锁外扫描)写过的Conversations;扫完在锁内重读这几个,扫描期间的写入不丢。 */
    private var touchedWhileLoading: MutableSet<String>? = null

    private fun Meta.withRecords(records: List<Pair<Turn, List<SharedFile>>>?, modified: Long) = copy(
        saved = true, bodyKnown = true, first = records?.firstOrNull()?.first?.userText, firstVia = records?.firstOrNull()?.first?.via,
        turnCount = records?.size ?: 0, updatedAt = modified,
        memoryIds = records.orEmpty().flatMapTo(mutableSetOf()) { (t, _) -> t.memoryNotes.map { it.memoryId } + t.usedMemory },
    )

    private fun mainConfigId(id: String) = (settings(id).main as? ModelChoice.Model)?.configId

    /**
     * 补Up正文摘要(须在锁内Calls):没读过就读一次记进表,顺带RememberLastMessagesTime,AutomaticArchive不必再读一遍。
     * Read fileError照原样抛出", "不记进表,Down次再读。
     */
    private fun withBody(id: String, m: Meta): Meta {
        if (m.bodyKnown || !m.saved) return m
        val f = file(id)
        val modified = f.lastModified()
        val size = f.length()
        val records = read(f)
        records?.takeIf { it.isNotEmpty() }?.maxOf { it.first.atMs ?: modified }?.let { time ->
            messageTimes[f.name] = MessageTime(modified, size, time)
        }
        return m.withRecords(records, modified).also { next -> metas?.let { if (it.containsKey(id)) it[id] = next } }
    }

    /** 从盘Up读一个Conversations的旁挂Files和FilesTime;不读正文(见 [withBody])。 */
    private fun readMeta(id: String): Meta {
        val f = file(id)
        val base = if (f.isFile) Meta(saved = true, updatedAt = f.lastModified()) else Meta()
        return base.copy(
            title = title(id), pinnedAt = pinnedAt(id), page = pageOrigin(id), branch = branchOrigin(id),
            archivedAt = archivedAt(id), restoredAt = restoredAt(id), projectId = projectId(id),
            deskParent = deskParent(id), mainConfigId = mainConfigId(id),
        )
    }

    /** 首次用到时在锁外全量扫一遍Directory;不能在持锁时Calls(否则扫描挡住写入)。 */
    private fun ensureIndex() {
        synchronized(this) {
            if (metas != null) return
            if (touchedWhileLoading == null) touchedWhileLoading = mutableSetOf()
        }
        val ids = dir.list().orEmpty().mapNotNullTo(sortedSetOf()) { n -> n.substringBefore('.', " ").takeIf(String::isNotEmpty) }
        val built = mutableMapOf<String, Meta>()
        ids.forEach { id -> readMeta(id).takeIf { it != Meta() }?.let { built[id] = it } }
        synchronized(this) {
            if (metas != null) return
            touchedWhileLoading.orEmpty().forEach { id ->
                val m = if (id in deleted) Meta() else readMeta(id)
                if (m == Meta()) built.remove(id) else built[id] = m
            }
            touchedWhileLoading = null
            metas = built
        }
    }

    /** 写入后就地Update摘要表里这一项(须在锁内Calls);表还没加载就Remember,加载完再重读。 */
    private fun touch(id: String, change: (Meta) -> Meta) {
        val key = safe(id)
        touchedWhileLoading?.add(key)
        val map = metas ?: return
        val next = change(map[key] ?: Meta())
        if (next == Meta()) map.remove(key) else map[key] = next
    }

    /** [availableDeskParent] 的摘要表Versions,列表用。 */
    private fun hiddenIn(idx: Map<String, Meta>, id: String): Boolean {
        val parent = idx[safe(id)]?.deskParent ?: return false
        return isDeskParentAvailable(parent) { idx[parent]?.saved == true }
    }

    /** Conversations起OKTitle(见 [ConversationTitler]);None", "读不到为 null。Title放在ConversationsFiles旁边的 `.title` Files里,不动ConversationsFiles的Format。 */
    @Synchronized
    fun title(conversationId: String): String? =
        runCatching { titleFile(conversationId).takeIf { it.isFile }?.readText()?.trim() }.getOrNull()?.takeIf(String::isNotEmpty)

    /**
     * 删掉过的Conversations。删之后才到的「补写」(Background起OKTitle", "任务收尾后补的结局和交代)不再把它写回来;
     * 再往里存进一轮([append])就是重NewFrom用这个编号,从这里拿掉。只记在进程里;
     * 任务运行带代次的写回还要过 [append] 的 runEpoch 一关,过期的不算重NewFrom。
     */
    private val deleted = mutableSetOf<String>()
    // 只在本进程", "这把锁内Use，防止筛选后发生写入的Conversations被旧Fast照Archive。
    private val archiveVersions = mutableMapOf<String, Long>()
    private data class MessageTime(val modified: Long, val size: Long, val time: Long?)
    private val messageTimes = mutableMapOf<String, MessageTime>()
    private fun bumpArchiveVersion(id: String) {
        val key = safe(id)
        archiveVersions[key] = (archiveVersions[key] ?: 0L) + 1L
    }

    /**
     * 这个Conversations的持久代次:每删一次加一,进程重启后照样读得到。
     * 任务创建/入队时Remember当时的代次并随运行账本存Down,收尾和Restore写回时带Up(见 [append] 的 runEpoch);
     * 对不Up就是那之后Conversations被删过,这次写回作废。从没删过(None代次Files)为 0。
     */
    @Synchronized
    fun epoch(conversationId: String): Long = readEpoch(conversationId)

    private fun epochFile(id: String) = File(dir, "${safe(id)}.epoch")

    private fun readEpoch(conversationId: String): Long =
        runCatching { epochFile(conversationId).takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() }.getOrNull() ?: 0L

    /** 把代次落盘(Rename chat前落盘,断电也不会留Down半个);落不了盘Back false,Calls方就不能接着删历史。 */
    private fun writeEpoch(conversationId: String, value: Long): Boolean {
        dir.mkdirs()
        return runCatching {
            AtomicFiles.write(epochFile(conversationId), value.toString(), durable = true, move = AtomicFiles.Move.Atomic)
        }.getOrDefault(false)
    }

    /**
     * 删掉一个Conversations存Down的一切:ConversationsFiles", "Title", "Pin", "WebSource", "分支Source,以及写到一半的临时Files和挪到一边的损坏Files。
     * 删之前先把代次持久加一(和写入同一把锁):旧任务随后收尾orRestore补写的那一轮,因代次过期被丢弃,不会把Conversations写回来。
     * 代次写不进去就不删,不会出现「历史删了", "代次还是旧的」;代次Files本身不在Delete范围里,删完仍然留着。
     * 删完后Clear已None历史Quoted的私有Files，并Send [changes] 和 [deletions]。
     * Chat workspaces", "Scheduled task", "在跑的任务不归这里管,见 [ConversationDeleter]。
     */
    @Synchronized
    fun delete(conversationId: String) {
        // 先推进代次再删Files(同一把锁内):Files删到一半Error时主Files还在(它Last删);
        // 反过来的顺序则可能出现历史已经没了", "代次还是旧的,旧任务的补写就能把Conversations写回来
        if (!writeEpoch(conversationId, readEpoch(conversationId) + 1)) {
            throw IOException("Cannot persist conversation epoch")
        }
        bumpArchiveVersion(conversationId)
        val removedFiles = if (keptFiles == null) emptyList() else {
            runCatching { records(conversationId).flatMap { it.second } }.getOrDefault(emptyList())
        }
        val main = file(conversationId).name
        val metadata = setOf(titleFile(conversationId).name, pinFile(conversationId).name,
            pageFile(conversationId).name, branchFile(conversationId).name, branchFile(conversationId).name + ".tmp", archiveFile(conversationId).name,
            restoreFile(conversationId).name, personaFile(conversationId).name, personaFile(conversationId).name + ".tmp",
            projectFile(conversationId).name, projectFile(conversationId).name + ".tmp", deskParentFile(conversationId).name,
            settingsFile(conversationId).name, settingsFile(conversationId).name + ".tmp")
        val files = dir.listFiles { f -> f.name == main || f.name.startsWith("$main.") || f.name in metadata }
            ?: if (Files.notExists(dir.toPath())) emptyArray() else throw IOException("Cannot list conversation files")
        // Leave the history in place if any of its companion files cannot be removed.
        files.sortedBy { it.name == main }.forEach { file ->
            val path = file.toPath()
            if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw IOException("Unexpected conversation directory: ${file.name}")
            Files.deleteIfExists(path)
        }
        cleanKeptFiles(conversationId, removedFiles, deleting = true)
        usageRevision.value++
        deleted += safe(conversationId)
        liveDeskParents.remove(safe(conversationId))
        pendingSettings.remove(safe(conversationId))
        messageTimes.remove(main)
        touchedWhileLoading?.add(safe(conversationId))
        metas?.remove(safe(conversationId))
        // 删掉的正是User此刻在的那个:不再指着它,胶囊回落到Recent那个
        if (_current.value == CurrentChat.Open(safe(conversationId))) setCurrent(null)
        _changes.tryEmit(conversationId)
        _deletions.tryEmit(conversationId)
    }

    /** 先写历史，再在同一把锁内检查剩Down的Quoted；有Conversations读不到时保留候Choose file。 */
    private fun cleanKeptFiles(conversationId: String, removed: List<SharedFile>, deleting: Boolean = false) {
        val kept = keptFiles ?: return
        runCatching {
            val candidates = removed.mapNotNullTo(mutableSetOf()) {
                kept.file(it.uri)?.takeIf { file -> deleting || !kept.isOwnedBy(file, conversationId) }
            }
            if (deleting) candidates += kept.owned(conversationId)
            // Remote回执在原ConversationsDelete时才Clear；EditResend截掉的轮次不影响ComputerDownload。
            candidates.removeAll { candidate ->
                val owner = kept.ownerId(candidate)
                RemoteTaskService.isConversation(owner) && !Files.notExists(file(owner).toPath(), LinkOption.NOFOLLOW_LINKS)
            }
            if (candidates.isEmpty()) return
            val remaining = allRecords()
            if (remaining.hasReadFailures) return
            for ((_, records) in remaining.conversations) {
                for ((_, files) in records) {
                    files.forEach { kept.file(it.uri)?.let(candidates::remove) }
                }
                if (candidates.isEmpty()) return
            }
            candidates.forEach { kept.delete(it) }
        }
    }

    /**
     * 给ConversationsRemember起OKTitle(Model起的", "派单时给的Name);已经有Title(起OKorUserChange的)就不动(Title只起一次)。写进去了Back true。
     * 所以Background起Title晚到时,User先Change的Name不会被盖掉。旁边记一个 `.title_auto` Mark,和UserChange的Name分开([titleByModel])。
     */
    @Synchronized
    fun setTitle(conversationId: String, title: String): Boolean {
        if (title(conversationId) != null) return false
        val ok = writeTitle(conversationId, title)
        if (ok) runCatching { autoTitleFile(conversationId).writeText(" ") }
        return ok
    }

    /** User给ConversationsRename chat:不管有NoneTitle都Use成 [title];空的不Change。写进去了Back true。Change过就不再算Model起的。 */
    @Synchronized
    fun rename(conversationId: String, title: String): Boolean {
        val ok = writeTitle(conversationId, title)
        if (ok) autoTitleFile(conversationId).delete()
        return ok
    }

    /** 这个Title是Model起的(or派单时给的),不是UserChange的。分开记之前存Down的旧Title两样都不是。 */
    @Synchronized
    fun titleByModel(conversationId: String): Boolean = autoTitleFile(conversationId).isFile

    private fun writeTitle(conversationId: String, title: String): Boolean {
        val t = title.trim()
        if (t.isEmpty() || safe(conversationId) in deleted) return false
        dir.mkdirs()
        val ok = runCatching { titleFile(conversationId).writeText(t) }.isSuccess
        touch(conversationId) { it.copy(title = title(conversationId)) }
        if (ok) _changes.tryEmit(conversationId)
        return ok
    }

    /** ConversationsPin的Time;没Pin", "读不到为 null。放在ConversationsFiles旁边的 `.pin` Files里。 */
    @Synchronized
    fun pinnedAt(conversationId: String): Long? =
        runCatching { pinFile(conversationId).takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() }.getOrNull()

    /** Pin([pinned] 为真,RememberTime [at])orUnpin。删掉的Conversations不动。Change了Back true。 */
    @Synchronized
    fun setPinned(conversationId: String, pinned: Boolean, at: Long = System.currentTimeMillis()): Boolean {
        if (safe(conversationId) in deleted) return false
        bumpArchiveVersion(conversationId)
        val f = pinFile(conversationId)
        val ok = if (pinned) {
            dir.mkdirs()
            runCatching { f.writeText(at.toString()) }.isSuccess
        } else !f.exists() || f.delete()
        touch(conversationId) { it.copy(pinnedAt = pinnedAt(conversationId)) }
        if (ok) _changes.tryEmit(conversationId)
        return ok
    }

    /** ConversationsArchive的Time;没Archive", "读不到为 null。放在ConversationsFiles旁边的 `.archive` Files里。 */
    @Synchronized
    fun archivedAt(conversationId: String): Long? =
        runCatching { archiveFile(conversationId).takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() }.getOrNull()

    /**
     * Recent一次手动Unarchive的Time;没Cancel过", "读不到为 null。放在 `.restored` Files里。
     * AutomaticArchive据此给手动Restore的Conversations一段宽限,不会刚Restore就又被收走。
     */
    @Synchronized
    fun restoredAt(conversationId: String): Long? =
        runCatching { restoreFile(conversationId).takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() }.getOrNull()

    /** Archive([archived] 为真,RememberTime [at])orUnarchive。Unarchive时另RememberRestoreTime,见 [restoredAt]。删掉的Conversations不动。Change了Back true。 */
    @Synchronized
    fun setArchived(conversationId: String, archived: Boolean, at: Long = System.currentTimeMillis()): Boolean {
        if (safe(conversationId) in deleted) return false
        bumpArchiveVersion(conversationId)
        val f = archiveFile(conversationId)
        val ok = if (archived) {
            dir.mkdirs()
            runCatching { f.writeText(at.toString()) }.isSuccess
        } else {
            val removed = !f.exists() || f.delete()
            // 手动Restore的Time单独记着
            if (removed && dir.isDirectory) runCatching { restoreFile(conversationId).writeText(at.toString()) }
            removed
        }
        touch(conversationId) { it.copy(archivedAt = archivedAt(conversationId), restoredAt = restoredAt(conversationId)) }
        if (ok) _changes.tryEmit(conversationId)
        return ok
    }

    /** MessagesTime缺失的旧RecordsUseFilesTime；Background补写不应Change变有TimeRecords的LastMessagesTime。 */
    private fun lastMessageAt(f: File): Long? {
        val records = read(f)?.takeIf { it.isNotEmpty() } ?: return null
        return records.maxOf { it.first.atMs ?: f.lastModified() }
    }

    /**
     * Conversations是从哪一页From的(User在Browser页Up对着一页问 Vexia Zovex);不是", "读不到为 null。
     * 放在ConversationsFiles旁边的 `.page` Files里(JSON:url", "host", "title),不动ConversationsFiles的Format;旧ConversationsNone这个Files。
     */
    @Synchronized
    fun pageOrigin(conversationId: String): PageOrigin? = runCatching {
        val f = pageFile(conversationId).takeIf { it.isFile } ?: return@runCatching null
        val o = Json.parseToJsonElement(f.readText()) as? JsonObject ?: return@runCatching null
        PageOrigin(str(o, "url") ?: return@runCatching null, str(o, "host") ?: return@runCatching null, str(o, "title").orEmpty())
    }.getOrNull()

    /** RememberConversations从哪一页From(之后在同一页Up接着问时Use成最New的那一页)。删掉的Conversations不动。写进去了Back true。 */
    @Synchronized
    fun setPageOrigin(conversationId: String, origin: PageOrigin): Boolean {
        if (safe(conversationId) in deleted) return false
        dir.mkdirs()
        val json = buildJsonObject { put("url", origin.url); put("host", origin.host); put("title", origin.title) }
        val ok = runCatching { pageFile(conversationId).writeText(json.toString()) }.isSuccess
        touch(conversationId) { it.copy(page = pageOrigin(conversationId)) }
        if (ok) _changes.tryEmit(conversationId)
        return ok
    }

    /**
     * 这个Conversations用的Persona;None", "读不到", "id 不合法为 null。放在 `<id>.persona` 里(JSON:version", "current", "history)。
     * Persona被Delete后旁Files仍在:Calls方拿 [PersonaBinding.personaId] 去 PersonaStore 找不到,就当缺失处理。
     */
    @Synchronized
    fun persona(conversationId: String): PersonaBinding? = runCatching {
        val f = personaFile(conversationId).takeIf { it.isFile } ?: return@runCatching null
        val o = Json.parseToJsonElement(f.readText()) as? JsonObject ?: return@runCatching null
        val current = str(o, "current")?.takeIf(PersonaStore::isValidId) ?: return@runCatching null
        val history = objects(o, "history").mapNotNull { h ->
            val to = str(h, "to")?.takeIf(PersonaStore::isValidId) ?: return@mapNotNull null
            val at = (h["at"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
            PersonaSwitch(at, str(h, "from")?.takeIf(PersonaStore::isValidId), to)
        }
        PersonaBinding(current, history.takeLast(MAX_PERSONA_HISTORY))
    }.getOrNull()

    /**
     * Use掉这个Conversations用的Persona;null 表示回到Default(删掉旁Files)。写进去了Back true。
     * 切Use追加一条 history(最多 [MAX_PERSONA_HISTORY] 条),同一个Persona重复写不追加;先写临时Files再Rename chat。
     */
    @Synchronized
    fun setPersona(conversationId: String, personaId: String?, at: Long = System.currentTimeMillis()): Boolean {
        if (safe(conversationId) in deleted) return false
        val f = personaFile(conversationId)
        if (personaId == null) {
            val ok = !f.exists() || f.delete()
            if (ok) _changes.tryEmit(conversationId)
            return ok
        }
        if (!PersonaStore.isValidId(personaId)) return false
        val previous = persona(conversationId)
        val history = buildList {
            addAll(previous?.history.orEmpty())
            previous?.personaId?.takeIf { it != personaId }?.let { add(PersonaSwitch(at, it, personaId)) }
        }.takeLast(MAX_PERSONA_HISTORY)
        val json = buildJsonObject {
            put("version", 1)
            put("current", personaId)
            put("history", buildJsonArray {
                history.forEach { h ->
                    add(buildJsonObject {
                        put("at", h.at)
                        h.from?.let { put("from", it) }
                        put("to", h.to)
                    })
                }
            })
        }
        dir.mkdirs()
        val ok = runCatching {
            AtomicFiles.write(f, json.toString(), durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
        }.isSuccess
        if (ok) _changes.tryEmit(conversationId)
        return ok
    }

    /** 前台派活开的子Conversations [id] 属于哪个前台Conversations;不是子Conversations", "读不到为 null。放在 `<id>.desk_parent` 里。 */
    @Synchronized
    fun deskParent(id: String): String? =
        runCatching { deskParentFile(id).takeIf { it.isFile }?.readText()?.trim() }.getOrNull()?.let(::safe)?.takeIf(String::isNotEmpty)

    /**
     * 前台Conversations [parent] 派活开的子Conversations(存Down来了", "没删掉的)。删前台Conversations不连带删它们,它们回到Conversations列表里;
     * Delete确认要照实写明会留Down几个。
     */
    fun deskChildren(parent: String): List<String> {
        val p = safe(parent).ifEmpty { return emptyList() }
        ensureIndex()
        return synchronized(this) {
            metas!!.filter { (id, m) -> m.deskParent == p && m.saved && id !in deleted }.keys.sorted()
        }
    }

    /** 这个进程里派过活的前台Conversations:它的第一轮可能还没存Down来,子Conversations照样藏在它Down面。 */
    private val liveDeskParents = mutableSetOf<String>()

    /** Remember子Conversations [child] 是前台Conversations [parent] 派出去的;此后前台Conversations还在时 [child] 不进Conversations列表。删掉的Conversations不动。 */
    @Synchronized
    fun setDeskParent(child: String, parent: String) {
        if (safe(child) in deleted || safe(parent).isEmpty()) return
        dir.mkdirs()
        liveDeskParents += safe(parent)
        val ok = runCatching { deskParentFile(child).writeText(safe(parent)) }.isSuccess
        touch(child) { it.copy(deskParent = deskParent(child)) }
        if (ok) _changes.tryEmit(child)
    }

    /**
     * 给User看的是哪条Conversations:前台派活开的子Conversations(前台Conversations还在时)Use成它所属的那条Chat,其余原样。
     * Open", "切Use", "记住CurrentConversations", "Sidebar「Running」都只认这个,子Conversations不直接出Now界面Up。
     */
    fun shownConversation(id: String): String = availableDeskParent(id) ?: id

    /**
     * Savedor本进程已派活的前台Conversations。父Conversations删掉了,or重启后找不到它的Records,
     * Chat", "通话与用量都直接落在子Conversations本身。
     */
    @Synchronized
    internal fun availableDeskParent(id: String): String? =
        deskParent(id)?.takeIf { parent -> isDeskParentAvailable(parent) { exists(parent) } }

    private inline fun isDeskParentAvailable(parent: String, saved: () -> Boolean): Boolean =
        parent !in deleted && (parent in liveDeskParents || saved())

    /**
     * 这个Conversations所属的Project;None", "读不到", "id 不合法为 null。放在 `<id>.project` 里。
     * Project被删后如果旁Files意外还在,Calls方经 [WorkspaceResolver] 核对后再用。
     */
    @Synchronized
    fun projectId(conversationId: String): String? =
        runCatching { projectFile(conversationId).takeIf { it.isFile }?.readText()?.trim() }
            .getOrNull()?.takeIf(ProjectStore::isValidId)

    /** 按Project旁Files找Members，Package括Saved的Hide子Conversations", "ArchiveConversations，以及已派发但首轮还没落盘的Conversations。 */
    internal fun projectConversationIds(projectId: String, active: List<String>): List<String> {
        ensureIndex()
        return synchronized(this) {
            val saved = metas!!.filter { (id, meta) -> meta.saved && meta.projectId == projectId && id !in deleted }.keys
            (saved + active.filter { projectId(it) == projectId }).toList()
        }
    }

    /** 绑定Conversations所属的Project;null 表示Unlink(删掉旁Files)。删掉的Conversationsor非法Project编号不动。写进去了Back true。 */
    @Synchronized
    fun setProject(conversationId: String, projectId: String?): Boolean {
        if (safe(conversationId) in deleted) return false
        val f = projectFile(conversationId)
        if (projectId == null) {
            val existed = f.exists()
            val ok = !existed || f.delete()
            touch(conversationId) { it.copy(projectId = projectId(conversationId)) }
            if (existed && ok) _changes.tryEmit(conversationId)
            return ok
        }
        if (!ProjectStore.isValidId(projectId)) return false
        dir.mkdirs()
        val ok = runCatching {
            AtomicFiles.write(f, projectId, durable = false, move = AtomicFiles.Move.AtomicThenRename, fallback = AtomicFiles.Fallback.WriteDirect)
        }.isSuccess
        touch(conversationId) { it.copy(projectId = projectId(conversationId)) }
        if (ok) _changes.tryEmit(conversationId)
        return ok
    }

    /**
     * 未物化Conversations的Main modelChoose；进程内Save，null 键表示尚未编号的New chat。
     * 与旁Files同属这个进程级存储，界面重建不会丢掉，也不会把 ViewModel 生命周期带进ModelSettings。
     */
    private val pendingSettings = mutableMapOf<String?, ConversationSettings>()

    @Synchronized internal fun hasPendingMainChoice(id: String?): Boolean = pendingSettings.containsKey(id)

    @Synchronized internal fun pendingMainChoice(id: String?): ModelChoice? = pendingSettings[id]?.main

    /** 未物化Conversations暂存的整份Settings；None为 null。 */
    @Synchronized internal fun pendingSettings(id: String?): ConversationSettings? = pendingSettings[id]

    @Synchronized internal fun setPendingSettings(id: String?, settings: ConversationSettings) {
        pendingSettings[id] = settings
    }

    @Synchronized internal fun setPendingMainChoice(id: String?, choice: ModelChoice?) {
        pendingSettings[id] = (pendingSettings[id] ?: ConversationSettings()).copy(main = choice)
    }

    @Synchronized internal fun clearPendingMainChoice(id: String?) {
        pendingSettings.remove(id)
    }

    @Synchronized internal fun movePendingMainChoice(from: String?, to: String?) {
        val settings = pendingSettings.remove(from) ?: return
        pendingSettings[to] = settings
    }

    /** 全局角色", "备援or组Members变动时，Conversations直接Quoted的ModelConfiguring仍属于有效所有权。 */
    internal fun referencedModelConfigIds(): Set<String> {
        ensureIndex()
        return synchronized(this) {
            val saved = metas!!.values.mapNotNull { it.mainConfigId }
            val pending = pendingSettings.values.mapNotNull { (it.main as? ModelChoice.Model)?.configId }
            (saved + pending).toSet()
        }
    }

    /**
     * 这个ConversationsDown一次任务开局用的Main model。自己单独选过就用自己的;前台派出的子Conversations没选过时跟着所属前台Conversations,
     * Choose还没写进旁Files时先认那一份(和前台取Model时一样)。都None时为 null,Follow global。
     * 不往子Conversations写旁Files:子Conversations藏在前台ConversationsDown,写了的话这些Configuring会被 [referencedModelConfigIds] 一直算作In use。
     */
    fun runMainChoice(conversationId: String): ModelChoice? {
        settings(conversationId).main?.let { return it }
        val parent = deskParent(conversationId)?.takeIf { it != safe(conversationId) } ?: return null
        return if (hasPendingMainChoice(parent)) pendingMainChoice(parent) else settings(parent).main
    }

    /** 这个ConversationsDown一次任务Main model的思考档位，规则同 [runMainChoice]；还没写进旁Files的Choose也算。null Follow global。 */
    fun runReasoningEffort(conversationId: String): String? {
        (pendingSettings(conversationId) ?: settings(conversationId)).effort?.let { return it }
        val parent = deskParent(conversationId)?.takeIf { it != safe(conversationId) } ?: return null
        return (pendingSettings(parent) ?: settings(parent)).effort
    }

    /** 这个Conversations自己的运行Settings；None旁Filesor读不懂时AllFollow global。 */
    @Synchronized
    fun settings(conversationId: String): ConversationSettings = runCatching {
        val f = settingsFile(conversationId).takeIf { it.isFile } ?: return@runCatching ConversationSettings()
        val o = Json.parseToJsonElement(f.readText()) as? JsonObject ?: return@runCatching ConversationSettings()
        val main = (o["main"] as? JsonObject)?.let { choice ->
            val id = str(choice, "id")?.takeIf(String::isNotEmpty) ?: return@let null
            when (str(choice, "kind")) {
                "model" -> ModelChoice.Model(id)
                "group" -> ModelChoice.Group(id)
                else -> null
            }
        }
        ConversationSettings(
            main, str(o, "effort")?.takeIf(String::isNotEmpty),
            autoRead = str(o, "autoRead")?.toBooleanStrictOrNull(),
        )
    }.getOrDefault(ConversationSettings())

    /**
     * Change这个ConversationsDown一次任务的运行Settings；DefaultSettings删掉旁Files，不留Down空Files。
     * 非DefaultSettings先写临时Files再原子替Use，Error时保留此前完整的Choose。
     */
    @Synchronized
    fun setSettings(conversationId: String, settings: ConversationSettings): Boolean {
        if (safe(conversationId) in deleted) return false
        val f = settingsFile(conversationId)
        val ok = runCatching {
            if (settings == ConversationSettings()) {
                !f.exists() || Files.deleteIfExists(f.toPath()).let { true }
            } else {
                dir.mkdirs()
                val json = buildJsonObject {
                    settings.main?.let { choice ->
                        put("main", buildJsonObject {
                            put("kind", if (choice is ModelChoice.Model) "model" else "group")
                            put("id", when (choice) {
                                is ModelChoice.Model -> choice.configId
                                is ModelChoice.Group -> choice.groupId
                            })
                        })
                    }
                    settings.effort?.let { put("effort", it) }
                    settings.autoRead?.let { put("autoRead", it) }
                }
                AtomicFiles.write(f, json.toString(), durable = false)
                true
            }
        }.getOrDefault(false)
        touch(conversationId) { it.copy(mainConfigId = mainConfigId(conversationId)) }
        if (ok) _changes.tryEmit(conversationId)
        return ok
    }

    /**
     * 把 [sourceId] 的轮次Copy成New chat [targetId],Copy到 [throughTurn](0 起,含在内)为止。
     * 源不存在", "源Files损坏", "[throughTurn] 越界", "目标已存在or历史写入Error时Back false。
     * 已经丢失的私有FilesDon’t send进New chat，Files名经 [onMissingFiles] Back。
     * [title] 非空白时写成New chatTitle;[origin] 非空时写 `<targetId>.branch`。
     * Title", "WebSource", "分支Source都是旁Files,写不进去不影响Conversations本身CopiedOK。
     */
    @Synchronized
    fun branch(
        sourceId: String,
        targetId: String,
        throughTurn: Int,
        title: String? = null,
        origin: BranchOrigin? = null,
        checkActive: () -> Unit = {},
        onMissingFiles: (List<String>) -> Unit = {},
    ): Boolean = copyBranch(sourceId, targetId, throughTurn, includeTurn = true, title, origin, checkActive, onMissingFiles)

    /**
     * 把 [sourceId] 在 [beforeTurn] 之前的轮次(不含这一轮)Copy成New chat [targetId],给「从UserMessages重New问」用。
     * [beforeTurn] 为 0 时New chatNone yet轮次(和刚New开的Conversations一样,不进Sidebar列表),第一句话存进来后才算这个Conversations的第一轮。
     * 其余条件同 [branch]。
     */
    @Synchronized
    fun branchBefore(
        sourceId: String,
        targetId: String,
        beforeTurn: Int,
        title: String? = null,
        origin: BranchOrigin? = null,
        checkActive: () -> Unit = {},
        onMissingFiles: (List<String>) -> Unit = {},
    ): Boolean = copyBranch(sourceId, targetId, beforeTurn, includeTurn = false, title, origin, checkActive, onMissingFiles)

    /** [branch] 和 [branchBefore] 共用:Copy [sourceId] 的前 [turn] 轮([includeTurn] 时连这一轮),再写Title", "WebSource", "分支Source。 */
    private fun copyBranch(
        sourceId: String, targetId: String, turn: Int, includeTurn: Boolean, title: String?, origin: BranchOrigin?,
        checkActive: () -> Unit, onMissingFiles: (List<String>) -> Unit,
    ): Boolean {
        val source = file(sourceId)
        if (!source.isFile || file(targetId).exists()) return false
        val records = try { read(source) } catch (_: IOException) { null } ?: return false
        if (turn !in records.indices) return false
        val missing = mutableSetOf<String>()
        val present = mutableMapOf<String, Boolean>()
        val history = records.take(if (includeTurn) turn + 1 else turn).map { (savedTurn, files) ->
            checkActive()
            savedTurn to files.filter { shared ->
                val exists = present.getOrPut(shared.uri) {
                    // PermissionsorOther I/O 问题不能证明Files丢失；只有确认不存在才Skipped。
                    runCatching {
                        val kept = keptFiles?.file(shared.uri)
                        kept == null || !Files.notExists(kept.toPath(), LinkOption.NOFOLLOW_LINKS)
                    }.getOrDefault(true)
                }
                if (!exists) missing += shared.name
                exists
            }
        }
        checkActive()
        try { write(targetId, history, atomic = true) } catch (_: IOException) { return false }
        deleted -= safe(targetId)
        title?.let { writeTitle(targetId, it) }
        pageOrigin(sourceId)?.let { setPageOrigin(targetId, it) }
        // Persona与Project归属跟着Conversations走;切UseRecords不Copy,New chat从Current这一份From
        persona(sourceId)?.let { setPersona(targetId, it.personaId) }
        projectId(sourceId)?.let { setProject(targetId, it) }
        settings(sourceId).takeIf { it != ConversationSettings() }?.let { setSettings(targetId, it) }
        origin?.let { writeBranchOrigin(targetId, it) }
        onMissingFiles(missing.toList())
        return true
    }

    /** 分支Source:从哪个Conversations的第几轮分出来的;None", "读不到为 null。放在 `<id>.branch` 里。 */
    @Synchronized
    fun branchOrigin(conversationId: String): BranchOrigin? = runCatching {
        val f = branchFile(conversationId).takeIf { it.isFile } ?: return@runCatching null
        val o = Json.parseToJsonElement(f.readText()) as? JsonObject ?: return@runCatching null
        val parentId = str(o, "parent")?.takeIf(String::isNotEmpty) ?: return@runCatching null
        val parentTurn = (o["turn"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.takeIf { it >= 0 } ?: return@runCatching null
        val afterTurn = (o["after"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: return@runCatching null
        val at = (o["at"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return@runCatching null
        BranchOrigin(parentId, parentTurn, afterTurn, at)
    }.getOrNull()

    /** 写分支Source;先写临时Files再Rename chat,写到一半被杀不会留Down半个Files。 */
    private fun writeBranchOrigin(conversationId: String, origin: BranchOrigin) {
        dir.mkdirs()
        val json = buildJsonObject {
            put("parent", origin.parentId); put("turn", origin.parentTurn); put("after", origin.afterTurn); put("at", origin.at)
        }
        runCatching {
            AtomicFiles.write(branchFile(conversationId), json.toString(), durable = false,
                move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
        }
        touch(conversationId) { it.copy(branch = branchOrigin(conversationId)) }
    }

    /** Files损坏时当作空Conversations,不让它挡住New任务。 */
    @Synchronized
    fun turns(conversationId: String): List<Turn> = records(conversationId).map { it.first }

    private fun callsFile(id: String) = File(dir, "${file(id).name}.calls")
    private val callsJson = Json { ignoreUnknownKeys = true }

    /** 这个Conversations里的Voice call([ConversationCall]),按接通先后;没打过or读不懂时为空。 */
    fun calls(conversationId: String): List<ConversationCall> = runCatching {
        val f = callsFile(conversationId).takeIf { it.isFile } ?: return@runCatching emptyList()
        callsJson.decodeFromString(ListSerializer(ConversationCall.serializer()), f.readText())
    }.getOrDefault(emptyList())

    /** Remember(orUpdate同一编号的)一通通话;和ConversationsFiles一起删。写完发一次 [changes]。 */
    @Synchronized
    fun recordCall(conversationId: String, call: ConversationCall) {
        if (safe(conversationId) in deleted) return
        val next = calls(conversationId).upsert(call)
        dir.mkdirs()
        val ok = runCatching {
            AtomicFiles.write(callsFile(conversationId), callsJson.encodeToString(ListSerializer(ConversationCall.serializer()), next), durable = false)
        }.isSuccess
        if (ok) _changes.tryEmit(conversationId)
    }

    /** 这个Conversations的通话Records,写过就重读一次。 */
    fun observeCalls(conversationId: String): Flow<List<ConversationCall>> =
        changes.filter { it == conversationId }.map { calls(conversationId) }
            .onStart { emit(calls(conversationId)) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** 这个Conversations存过Content(有ConversationsFiles);空编号", "读不到为 false。 */
    @Synchronized
    fun exists(conversationId: String): Boolean = file(conversationId).isFile

    /** 每一轮连同这一轮Export的Files(Files卡片)。 */
    @Synchronized
    fun records(conversationId: String): List<Pair<Turn, List<SharedFile>>> {
        val f = file(conversationId)
        if (!f.isFile) return emptyList()
        return read(f).orEmpty()
    }

    internal data class RecordsSnapshot(
        val conversations: List<Pair<String, List<Pair<Turn, List<SharedFile>>>>>,
        val hasReadFailures: Boolean,
    )

    /** Read所有Saved的Conversations；单个Files读不到时保留其余结果并MarkError。 */
    @Synchronized
    internal fun allRecords(): RecordsSnapshot {
        val exists = runCatching { dir.exists() }.getOrElse { return RecordsSnapshot(emptyList(), true) }
        if (!exists) return RecordsSnapshot(emptyList(), false)
        val files = runCatching { dir.listFiles { f -> f.isFile && f.name.endsWith(".json") && !f.name.endsWith(SETTINGS_SUFFIX) } }.getOrNull()
            ?: return RecordsSnapshot(emptyList(), true)
        var failed = false
        val conversations = files.sortedBy { it.name }.mapNotNull { f ->
            val records = runCatching { read(f) }.getOrNull()
            if (records == null) {
                failed = true
                null
            } else f.nameWithoutExtension to records
        }
        return RecordsSnapshot(conversations, failed)
    }

    /** 读不懂(不是 JSON 数组)时Back null。 */
    private fun read(f: File): List<Pair<Turn, List<SharedFile>>>? = try {
        ConversationCodec.decode(readConversation(f))
    } catch (e: SerializationException) {
        null
    }

    /** 从别处搬来的一整段Conversations一次写进来([turns] 按Time排OK);这条Conversations已经有了就不动,Back false。 */
    @Synchronized
    fun import(conversationId: String, turns: List<Turn>): Boolean {
        if (file(conversationId).isFile || turns.isEmpty()) return false
        deleted -= safe(conversationId)
        write(conversationId, turns.map { it to emptyList() })
        return true
    }

    /**
     * 往Conversations里存进一轮。有New的一轮就是又有动静了,Archive的ConversationsAutomaticUnarchive(和主流Chat软件一致);
     * 只Change已有那一轮的 [updateTurn] 不算。
     *
     * 前台回话和任务运行带着Sendor入队时Remember的Conversations代次 [runEpoch],在这里(同一把锁内)和Current代次核对。
     * 对不UpSpeak明Conversations在运行Medium途被删过,静默丢弃这一轮,不解除墓碑,也不把ConversationsFiles重New写出来,Back false。
     * 删掉之后New触发的计划取到的是New代次,照旧写入;提醒等没传 [runEpoch] 的写入不受影响。
     *
     * Back是否真的把这一轮写进去了;Calls方需要知道是否被代次检查丢掉时看BackValue。
     */
    @Synchronized
    fun append(conversationId: String, turn: Turn, files: List<SharedFile> = emptyList(), runEpoch: Long? = null): Boolean {
        if (runEpoch != null && runEpoch != readEpoch(conversationId)) return false
        bumpArchiveVersion(conversationId)
        deleted -= safe(conversationId)
        // 先解除Archive再写:write Send的 changes 里读到的就是Unarchive后的Status
        archiveFile(conversationId).delete()
        touch(conversationId) { it.copy(archivedAt = null) }
        val f = file(conversationId)
        val prior = if (f.isFile) read(f) else emptyList()
        if (prior == null) {
            // 损坏的Files挪到一边留着,不拿NewContent覆盖掉
            AtomicFiles.quarantine(f, AtomicFiles.Quarantine.RenameCorrupt, dedupe = false)
        }
        // New的一轮Remember存进来的时刻;自带Time戳的照原样保留
        val pendingEdit = pendingEditMetadata.remove(conversationId)
        val withEdit = if (pendingEdit != null && pendingEdit.first == turn.userText && pendingEdit.second.isNotEmpty()) {
            turn.copy(editHistory = pendingEdit.second.takeLast(MAX_EDIT_HISTORY))
        } else turn
        val stored = if (withEdit.atMs == null) withEdit.copy(atMs = clock()) else withEdit
        write(conversationId, insertByTime(prior.orEmpty(), stored to files))
        return true
    }

    private val pendingEditMetadata = java.util.concurrent.ConcurrentHashMap<String, Pair<String, List<String>>>()

    /**
     * Edit后Resend:这条会话接Down来存进来的那一轮(User的话是 [expectedUserText])带UpChange前的Versions [history]。
     * Resend了就不再是「Edit过还没Resend」,所以只留历史,不标 [Turn.edited]。
     */
    fun carryEditHistory(conversationId: String, expectedUserText: String, history: List<String>) {
        if (history.isEmpty()) pendingEditMetadata.remove(conversationId)
        else pendingEditMetadata[conversationId] = expectedUserText to history.takeLast(MAX_EDIT_HISTORY)
    }

    /**
     * 按Talk的时刻插进会话:放在Last一条不晚于它的那一轮后面,同一时刻的按存进来的先后。
     * 寻常一轮(时刻就是Now)仍然接在Last;晚到的一轮(通话里那一轮Hang up时才写", "Chat回话Speak完才写)
     * 排回它被Speak出的Location,不跑到期间先写进来的任务汇报后面。None时刻的老Records不挡Location。
     */
    private fun insertByTime(records: List<Pair<Turn, List<SharedFile>>>, record: Pair<Turn, List<SharedFile>>): List<Pair<Turn, List<SharedFile>>> {
        val at = record.first.atMs ?: return records + record
        val after = records.indexOfLast { (it.first.atMs ?: Long.MIN_VALUE) <= at }
        if (after == records.lastIndex) return records + record
        return records.take(after + 1) + record + records.drop(after + 1)
    }

    /** Change运行编号为 [runId] 的那一轮(任务Until后补Up判的结局", "Memory与SkillsNotes);找不到就不动。 */
    @Synchronized
    fun updateTurn(conversationId: String, runId: String, transform: (Turn) -> Turn) {
        val f = file(conversationId)
        if (!f.isFile) return
        val records = read(f) ?: return
        if (records.none { it.first.runId == runId }) return
        write(conversationId, records.map { (t, fs) -> (if (t.runId == runId) transform(t) else t) to fs })
    }

    /** In-place edit of a sent user message at [turnIndex]; keeps reply and later turns intact. */
    @Synchronized
    fun editTurnUserText(conversationId: String, turnIndex: Int, newUserText: String): Boolean {
        if (safe(conversationId) in deleted) return false
        if (newUserText.isBlank()) return false
        val f = file(conversationId)
        if (!f.isFile) return false
        val records = read(f) ?: return false
        if (turnIndex !in records.indices) return false
        if (records[turnIndex].first.userText == newUserText) return true
        val updated = records.toMutableList()
        updated[turnIndex] = updated[turnIndex].let { (t, fs) ->
            val history = (t.editHistory + t.userText).takeLast(MAX_EDIT_HISTORY)
            t.copy(userText = newUserText, edited = true, editHistory = history) to fs
        }
        write(conversationId, updated)
        return true
    }

    /** Truncate [conversationId] starting at [fromTurn] (inclusive), dropping that turn and all later turns. */
    @Synchronized
    fun truncateFrom(conversationId: String, fromTurn: Int): Boolean {
        if (safe(conversationId) in deleted) return false
        val f = file(conversationId)
        if (!f.isFile) return false
        val records = read(f) ?: return false
        if (fromTurn !in records.indices) return false
        write(conversationId, records.take(fromTurn))
        cleanKeptFiles(conversationId, records.drop(fromTurn).flatMap { it.second })
        return true
    }

    /** Memory删了orAllClear时:去掉指向这些条目的Notes和「用到」Records;[ids] 为 null 时去掉All。 */
    fun stripMemory(ids: Set<String>?) {
        ensureIndex()
        synchronized(this) {
            // 摘要表记着每个Conversations指向哪些Memory:Read only写真正Quoted了它们的Conversations(没读过正文的先读一次)
            val targets = metas!!.entries.map { it.key to it.value }.filter { (id, stat) ->
                val m = runCatching { withBody(id, stat) }.getOrDefault(stat)
                m.saved && (!m.bodyKnown || m.memoryIds.isNotEmpty()) && (ids == null || !m.bodyKnown || m.memoryIds.any { it in ids })
            }.map { it.first }
            targets.forEach { id ->
                val records = read(file(id)) ?: return@forEach
                fun keep(m: String) = ids != null && m !in ids
                val stripped = records.map { (t, fs) -> t.copy(memoryNotes = t.memoryNotes.filter { keep(it.memoryId) }, usedMemory = t.usedMemory.filter(::keep)) to fs }
                if (stripped != records) write(id, stripped)
            }
        }
    }

    private fun write(conversationId: String, all: List<Pair<Turn, List<SharedFile>>>, atomic: Boolean = false) {
        bumpArchiveVersion(conversationId)
        messageTimes.remove(file(conversationId).name)
        dir.mkdirs()
        // 先写临时Files再Rename chat,写到一半被杀不会留Down半个Files
        val target = file(conversationId)
        val text = ConversationCodec.encode(all)
        if (atomic) {
            // 分支Error时不留Down半份历史。
            val temp = AtomicFiles.tempFor(target)
            try {
                AtomicFiles.write(target, text, durable = false)
            } finally {
                temp.delete()
            }
        } else {
            AtomicFiles.write(target, text, durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
        }
        touch(conversationId) { it.withRecords(all, file(conversationId).lastModified()) }
        _changes.tryEmit(conversationId)
    }

    private fun objects(o: JsonObject, k: String) = (o[k] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
    private fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull

    companion object {
        /** 每条Messages最多留Down的Change前Versions数。 */
        const val MAX_EDIT_HISTORY = 10
        /** App 进程里共用的那一份(读写都在它的锁里串行)。 */
        fun shared(context: Context): ConversationStore = (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).conversations

        /** `current` Files里表示「New开还没Talk的Conversations」的那个Value(Conversations编号只会是字母数字", "`-`", "`_`,不会撞Up)。 */
        private const val CURRENT_FRESH = "fresh"

        /** Persona切UseRecords最多留这么多条。 */
        private const val MAX_PERSONA_HISTORY = 50
        /** Conversations自己的运行Settings；不是一轮Conversations，不进入列表", "ArchiveorExport。 */
        private const val SETTINGS_SUFFIX = ".settings.json"
        private const val DESK_PARENT_SUFFIX = ".desk_parent"
    }

    // id From newConversation or外部传入,只留安全字符,免得拼出Directory外的路径
    private fun file(id: String) = File(dir, "${safe(id)}.json")
    private fun titleFile(id: String) = File(dir, "${safe(id)}.title")
    /** Title是Model起的Mark;跟在ConversationsFiles名后面,删Conversations时一起删。 */
    private fun autoTitleFile(id: String) = File(dir, "${safe(id)}.json.title_auto")
    private fun pinFile(id: String) = File(dir, "${safe(id)}.pin")
    private fun pageFile(id: String) = File(dir, "${safe(id)}.page")
    private fun branchFile(id: String) = File(dir, "${safe(id)}.branch")
    private fun archiveFile(id: String) = File(dir, "${safe(id)}.archive")
    private fun restoreFile(id: String) = File(dir, "${safe(id)}.restored")
    private fun personaFile(id: String) = File(dir, "${safe(id)}.persona")
    private fun projectFile(id: String) = File(dir, "${safe(id)}.project")
    private fun deskParentFile(id: String) = File(dir, "${safe(id)}$DESK_PARENT_SUFFIX")
    private fun settingsFile(id: String) = File(dir, "${safe(id)}$SETTINGS_SUFFIX")

    /** User此刻在哪个Conversations,见 [CurrentChat];不是 `.json`,不进 [list]。 */
    private fun currentFile() = File(dir, "current")
    private fun safe(id: String) = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
}

data class ConversationSummary(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val pinnedAt: Long? = null,
    val page: PageOrigin? = null,
    val branchOf: BranchOrigin? = null,
    val archivedAt: Long? = null,
    /** Recent一次手动Unarchive的Time;AutomaticArchive给它一段宽限。 */
    val restoredAt: Long? = null,
    /** 所属Project编号;独立Conversations为 null。 */
    val projectId: String? = null,
    /** 这个Conversations已有的轮数;Read only控制台查询时填,普通列表为 0。 */
    val turnCount: Int = 0,
    /** 第一句是经哪个 AI Speak的(别的 AI 开的Conversations);在 Vexia Zovex 里开的为 null。 */
    val via: String? = null,
) {
    /** Sidebar副Title", "「别的 AI 的Conversations」里写的Source:别的 AI 开的写「经 …」,CLI 开的(`mcp-` Conversations)写「From a computer」;都不是为 null。 */
    val origin: Origin? get() = via?.takeIf { it.isNotBlank() }?.let { Origin.Via(it) }
        ?: Origin.Computer.takeIf { com.wangzan101.vexia_zovex.core.remote.RemoteTaskService.isConversation(id) }

    sealed interface Origin {
        data class Via(val name: String) : Origin
        data object Computer : Origin
    }
}

/** Conversations用的Persona和切UseRecords;Persona本身在 PersonaStore 里,这里只存 id。 */
data class PersonaBinding(val personaId: String, val history: List<PersonaSwitch> = emptyList())

/** 一次Persona切Use:[from] 为 null 表示从DefaultUse过来。 */
data class PersonaSwitch(val at: Long, val from: String?, val to: String)

/** 分支Source:从 [parentId] 的第 [parentTurn] 轮(0 起)分出来的;[afterTurn] 为 false 时是Copy到这一轮之前(第 2 阶段从UserMessages重New问)。 */
data class BranchOrigin(val parentId: String, val parentTurn: Int, val afterTurn: Boolean, val at: Long)

/**
 * User此刻在哪个Conversations:App 里New开", "还没Speak过话的是 [Fresh],正在看的(or在Floating capsule里刚From", "接着Speak的)是 [Open];NoneRecords(没进过 Vexia Zovex", "旧Versions)为 null。
 * Floating capsule据此接着该接的那个,而不是按「哪个ConversationsFilesLast被写过」去猜——New开的ConversationsNo files yet,猜出来的会是Previous match。
 */
sealed interface CurrentChat {
    data object Fresh : CurrentChat

    data class Open(val id: String) : CurrentChat
}

/** Conversations从哪一页From:URL", "主机名", "页面Title(None为空串)。 */
data class PageOrigin(val url: String, val host: String, val title: String = " ")

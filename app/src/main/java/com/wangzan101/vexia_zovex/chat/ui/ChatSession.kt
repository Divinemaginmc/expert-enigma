package com.wangzan101.vexia_zovex.chat.ui
import com.wangzan101.vexia_zovex.cap.sandbox.AttachmentFailure
import com.wangzan101.vexia_zovex.chat.BranchCopyResult
import com.wangzan101.vexia_zovex.chat.CurrentChat
import com.wangzan101.vexia_zovex.chat.DeleteBatch
import com.wangzan101.vexia_zovex.chat.SharedDraft
import com.wangzan101.vexia_zovex.chat.SharedDraftAttachment
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.memory.RunNotes
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce.fromTurn
import com.wangzan101.vexia_zovex.files.ui.LibraryFileHandle

/** 共用Status:屏Up这个Conversations的界面Status", "各Conversations草稿", "在跟的任务", "DeleteMedium的Conversations,以及各块都要用的草稿与ConversationsSmallTools。 */
internal class ChatSession(private val vm: ChatViewModel) {
    private val store = vm.store
    private val shownTask = vm.shownTask
    private val runNotes = vm.runNotes
    private val summarizing = vm.summarizing
    private val sharedDrafts = vm.sharedDrafts
    private val sharedDraftUri = vm.sharedDraftUri
    private val projectStore = vm.projectStore
    private val workspaceResolver = vm.workspaceResolver

    /** 已经AutomaticRead aloud过的那条Answer;同一条不重复读。 */
    var autoReadKey: String? = null
    val _ui = MutableStateFlow(ChatUi())

    /** 从SearchorFiles库过来的一次性跳转;Chat页滚到目标后清掉。 */
    val _jump = MutableStateFlow<ChatJump?>(null)
    var jumpSerial = 0L
    val drafts = MutableStateFlow<Map<String, ComposerDraft>>(emptyMap())
    var draftStateChanged = false
    val libraryCopies = mutableMapOf<String, () -> Unit>()
    val librarySources = mutableMapOf<String, LibraryFileHandle>()
    val libraryImports = mutableMapOf<String, Int>()
    val deviceImports = mutableMapOf<String, kotlinx.coroutines.Job>()

    /** 只回收本进程登记的副本；ImportMediumor任何草稿QuotedMedium的 URI Resume保留。 */
    fun releaseUnusedLibraryCopies() {
        val referenced = _ui.value.attachments.map { it.uri }.toSet() +
            _ui.value.editing?.stashedDraft?.attachments?.map { it.uri }.orEmpty() +
            drafts.value.values.flatMap { it.attachments.map(PendingAttachment::uri) } + libraryImports.keys
        val unused = libraryCopies.keys.filter { it !in referenced }
        unused.forEach { uri ->
            librarySources.remove(uri)
            libraryCopies.remove(uri)?.let { runCatching { it() } }
        }
    }

    /** 每次有Share放进Current conversation就加一;异步Actions靠它分辨草稿是被NewShareUse掉了,还是User只Change了Text。 */
    var sharedDraftSerial = 0L
    var pendingSharedFailures: List<AttachmentFailure> = emptyList()
    var pendingSharedOverLimit: Int = 0

    fun draftConversation(): String {
        draftStateChanged = true
        return _ui.value.conversationId ?: store.newConversation().also { id ->
            workspaceResolver?.setDraftProject(id, _ui.value.projectId)
            vm.bindPendingMainModel(id)
            _ui.update { it.copy(conversationId = id) }
            markCurrent(CurrentChat.Open(id))
        }
    }

    fun keepDraft() {
        draftStateChanged = true
        val ui = _ui.value
        val id = ui.conversationId ?: return
        val draft = ui.editing?.stashedDraft ?: run {
            val shared = ui.sharedDraft?.copy(text = ui.input)?.takeIf { it.text.isNotBlank() || it.attachments.isNotEmpty() }
            if (ui.sharedDraft != null) {
                if (shared == null) sharedDrafts?.clear(id)
                else sharedDrafts?.save(shared)
            }
            ui.draft().copy(sharedDraft = shared)
        }
        drafts.update { if (draft.hasContent) it + (id to draft) else it - id }
    }

    fun restoreDraft(ui: ChatUi): ChatUi {
        val id = ui.conversationId ?: return ui
        val draft = drafts.value[id] ?: return ui
        drafts.update { it - id }
        return draft.applyTo(ui)
    }

    fun updateDraft(id: String, change: (ComposerDraft) -> ComposerDraft) {
        if (id in _deleted.value) return
        if (_ui.value.conversationId == id) _ui.update { change(it.draft()).applyTo(it) }
        else drafts.update { saved ->
            val draft = change(saved[id] ?: ComposerDraft())
            if (draft.hasContent) saved + (id to draft) else saved - id
        }
    }

    /** 删掉了(or正在删)的Conversations:Sidebar当场不再列出,不等删完。 */
    val _deleted = MutableStateFlow<Set<String>>(emptySet())

    /** 还没删完的。 */
    val deleting = mutableSetOf<String>()

    /** Recent一次分支CopyWorkspace的结果(超过Up限", "目标已有 inbox 等);界面Notes完调 [clearBranchCopy]。 */
    val _branchCopy = MutableStateFlow<BranchCopyResult?>(null)
    val parked = mutableMapOf<String, Parked>()
    val parkedJobs = mutableMapOf<String, Job>()

    /** 正在跟踪的任务在 exchanges 里的Location;-1 表示None。 */
    var liveIndex = -1
    var lingerJob: Job? = null

    /** 正在跟踪的任务开过屏;一旦开过,到任务Until(含Done后停留的那几秒)都Show画Medium画。 */
    var screenSeen = false

    /** User把正在跟踪的这个任务的Small画面关掉了(Use任务时清掉,见 [PipUi.closed])。 */
    var pipClosed = false

    fun attachmentUri(attachment: SharedDraftAttachment): String? =
        runCatching { sharedDraftUri(attachment) }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun sharedAttachments(draft: SharedDraft): List<PendingAttachment> = draft.attachments.mapNotNull { attachment ->
        attachmentUri(attachment)?.let { PendingAttachment(it, attachment.name, attachment.size, attachment.photo) }
    }

    /** Stop的那一轮:交代还在写时标Up「正在Edit」;写OK了", "写不成就去掉。 */
    fun withSummarizing(ex: Exchange, set: Set<String> = summarizing.value): Exchange {
        val st = ex.status as? ExchangeStatus.Cancelled ?: return ex
        val on = st.summary == null && ex.runId != null && ex.runId in set
        return if (st.summarizing == on) ex else ex.copy(status = st.copy(summarizing = on))
    }

    /** Server对外的那几项(接管进度", "有None屏", "Export的Files)此刻是不是屏Up这个Conversations的任务的:看ShowMedium的是谁。 */
    fun ownTask() = shownTask.value?.first == _ui.value.conversationId

    fun withNotes(ex: Exchange, notes: Map<String, RunNotes>): Exchange {
        val n = ex.runId?.let(notes::get) ?: return ex
        return ex.copy(memoryNotes = n.memoryNotes, usedMemory = n.usedMemory, skillNotes = n.skillNotes)
    }

    /**
     * 能不能加Attachments:接了前台时随时能加(带Attachments的一句派成一件New任务,有None任务在跑都一样);
     * 没接前台(只在Test里)时Attachments随New任务直接开,只在这条会话None任务在跑时能加。
     */
    fun canAttach(ui: ChatUi) = ui.attachEnabled && !ui.importing && (vm.deskFor(ui.conversationId) != null || ui.composer == ComposerMode.Idle)

    /**
     * Small画面什么时候给:屏得开过(其余字段照算,开屏那一刻直接用)。User关掉了这个任务的Small画面时只留Small按钮,
     * 也不再AutomaticExpand(接管From时同样不弹开,Needs you的事在Conversations卡片里,Small按钮变橙色)。
     */
    fun gated(p: PipUi) = when {
        !screenSeen -> p.copy(visible = false, expanded = false, closed = false)
        pipClosed -> p.copy(expanded = false, closed = true)
        else -> p.copy(closed = false)
    }

    /** 这个Conversations存Down的轮次,连同各轮Export的Files和此刻的Memory与SkillsNotes。 */
    fun saved(conversationId: String): List<Exchange> = saved(savedRecords(conversationId))

    /** 读盘", "解析这个Conversations存Down的轮次;可以在Background线程调(解析整份Conversations JSON 不该占主线程)。 */
    fun savedRecords(conversationId: String): List<Pair<Turn, List<SharedFile>>> =
        runCatching { store.records(conversationId) }.getOrDefault(emptyList())

    /** 把读到的轮次Use成屏Up的条目,配Up此刻的Memory备注和总结Status;在主线程调。 */
    fun saved(records: List<Pair<Turn, List<SharedFile>>>): List<Exchange> =
        records.map { (t, files) -> withSummarizing(withNotes(fromTurn(t).copy(files = files), runNotes.value)) }

    /** 这个Conversations存Down的Project id;Project不存在时回落为 null。 */
    fun projectFor(conversationId: String?): String? =
        conversationId?.let { store.projectId(it) }?.takeIf { projectStore == null || projectStore.get(it) != null }

    /**
     * 告诉Floating capsuleUser此刻在哪个Conversations([CurrentChat]):胶囊的空闲卡片接着它,而不是按ConversationsFilesLast被谁写过猜一个。
     * 写不进去不影响界面。
     */
    fun markCurrent(current: CurrentChat) {
        runCatching { store.setCurrent(current) }
    }

    /** 一次批量Delete的进度和结果;Sidebar在底部Show,Notes完调 [clearDeleteBatch]。 */
    val _deleteBatch = MutableStateFlow<DeleteBatch?>(null)

    fun busy() = _ui.value.composer != ComposerMode.Idle
}

/**
 * 并行时切走的", "任务还在跑的Conversations:那一问一答(原话", "Standard", "步骤", "Files)和开没开过屏都留着,
 * Background按它自己任务的Status接着Update步骤,切回来原样接Up。任务Until时丢掉(那一轮由Server存进Conversations)。
 */
internal class Parked(val exchange: Exchange, val screenSeen: Boolean, val pipClosed: Boolean = false)

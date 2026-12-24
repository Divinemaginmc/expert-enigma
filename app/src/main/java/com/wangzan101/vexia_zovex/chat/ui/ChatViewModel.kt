package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.chat.BranchCopyResult
import com.wangzan101.vexia_zovex.chat.BranchWorkspace
import com.wangzan101.vexia_zovex.chat.ConversationSettings
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.ConversationSummary
import com.wangzan101.vexia_zovex.chat.CurrentChat
import com.wangzan101.vexia_zovex.chat.DeleteBatch
import com.wangzan101.vexia_zovex.chat.DeleteImpact
import com.wangzan101.vexia_zovex.chat.Project
import com.wangzan101.vexia_zovex.chat.ProjectDeleteImpact
import com.wangzan101.vexia_zovex.chat.ProjectStore
import com.wangzan101.vexia_zovex.chat.SharedDraft
import com.wangzan101.vexia_zovex.chat.SharedDraftAttachment
import com.wangzan101.vexia_zovex.chat.SharedDraftStore
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.cap.sandbox.AttachmentFailure
import com.wangzan101.vexia_zovex.cap.sandbox.ImportResult
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryItem
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryNote
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.learn.skills.SkillNote
import com.wangzan101.vexia_zovex.memory.RunNotes
import com.wangzan101.vexia_zovex.settings.ModelChoice
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.takeover.Takeover
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.task.SteerState
import com.wangzan101.vexia_zovex.task.QueuedFollowUp
import com.wangzan101.vexia_zovex.task.QueuedSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce.active
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce.reduce
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce.sizeLabel
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce.where
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce.withAttachments
import com.wangzan101.vexia_zovex.files.ui.LibraryAddPlan
import com.wangzan101.vexia_zovex.files.ui.LibraryAttachmentResult
import com.wangzan101.vexia_zovex.files.ui.LibraryFileHandle
import com.wangzan101.vexia_zovex.files.ui.LibraryMergeResult
import com.wangzan101.vexia_zovex.files.ui.LibraryStaged
import com.wangzan101.vexia_zovex.settings.ui.models.refresh
import com.wangzan101.vexia_zovex.ui.ToolLabels

/**
 * Chat界面的Status。步骤列表From运行事件里实际做过的事(活动);进展那一行是Model这一步的话,
 * WaitModel时仅ShowStatus。Input框发的话交给这条会话的前台(见 [DeskChatOps]),前台派出的任务在各自的子会话里跑。
 * 整个进程只用一个实例,界面关掉再Open时正在跑的任务的步骤还在。
 */
class ChatViewModel(
    internal val scope: CoroutineScope,
    taskState: StateFlow<TaskState>,
    internal val takeoverStage: StateFlow<Takeover.Stage>,
    internal val actions: TaskActions,
    internal val store: ConversationStore,
    /** Package名Use成 App Show名(确认卡片用)。 */
    internal val appLabel: (String) -> String = { it },
    /**
     * Current任务有NoneVirtual display。屏到第一次Open app 才建,没建过屏的任务(纯Conversations", "NonePhone就能答)不出画Medium画,
     * 问答和确认都在Chat卡片里。
     */
    internal val screenOpen: StateFlow<Boolean> = MutableStateFlow(false),
    /**
     * 刚Until的那个任务的Run records编号,Server在报Until之前写OK;收到UntilStatus时挂到那一问一答Up,
     * 卡片Up就有「See how it went」。之后它再变也不Change已Until的那条。
     */
    internal val endedRunId: StateFlow<String?> = MutableStateFlow(null),
    /**
     * Conversations里正在跑的那个任务的Run records编号(任务一开头就有;还没分到时为 null)。按Conversations取,和 [endedRunIds] 一样
     * 不看Server对外的「ShowMedium的任务」:并行时那可能是别的Conversations的。在跑时挂Up它,「How it went」当场就能Open。
     */
    internal val liveRunId: (conversationId: String) -> String? = { null },
    /** 每个ConversationsRecentUntil的任务的Run records编号;给了就按卡片所在的Conversations取,NoneUp面那个(它只跟ShowMedium的任务)。 */
    internal val endedRunIds: StateFlow<Map<String, String?>>? = null,
    /** ServerShowMedium的任务:(Conversations, Status),两者一起写;界面按它带的Conversations认Status,别的Conversations的Status不进来。 */
    internal val shownTask: StateFlow<Pair<String, TaskState>?> = MutableStateFlow(null),
    /** 正在跑orQueue的任务所在的Conversations。 */
    internal val activeConversations: StateFlow<List<String>> = MutableStateFlow(emptyList()),
    /** 该Conversations正在跑的任务的原话;切过去接着Show时用。 */
    internal val runGoal: (String) -> String? = { null },
    /** 该Conversations正在跑的任务自己的Status(不论Server此刻Show的是谁);切走后靠它接着记那一问一答的步骤。 */
    internal val runState: (String) -> StateFlow<TaskState>? = { null },
    /** 该Conversations正在跑的任务自己的接管进度;主Chat的问题卡替正On it的一件事画接管按钮时用。 */
    internal val runStage: (String) -> StateFlow<Takeover.Stage>? = { null },
    /** Run records里Remember的发起方(`RunOrigin` Small写名,PhoneUp发起的为 null);Conversations页按它在气泡Up方写Source。在 IO 线程Up读。 */
    internal val runOrigin: suspend (runId: String) -> String? = { null },
    /** 任务Until后补Up的Memory与SkillsNotes,按运行编号。 */
    internal val runNotes: StateFlow<Map<String, RunNotes>> = MutableStateFlow(emptyMap()),
    internal val learning: LearningActions? = null,
    /** 此刻的Memory条目(从加密存储读出);Notes的Text和「用到」的Content从这里现取,ConversationsFiles里不存Content。 */
    internal val memoryItems: StateFlow<List<MemoryItem>> = MutableStateFlow(emptyList()),
    /** Sandbox是否就绪。 */
    internal val sandboxReady: StateFlow<Boolean> = MutableStateFlow(false),
    /** Current任务Export的Files;任务From时由ServerClear。 */
    internal val sharedFiles: StateFlow<List<SharedFile>> = MutableStateFlow(emptyList()),
    /** Current任务Generate并留在Workspace里的Audio;任务From时由ServerClear。 */
    internal val generatedAudios: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedAudio>> = MutableStateFlow(emptyList()),
    /** Current任务Generate并留在Workspace里的图;任务From时由ServerClear。 */
    internal val generatedPhotos: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedPhoto>> = MutableStateFlow(emptyList()),
    /** Current任务Generate并留在Workspace里的Video;任务From时由ServerClear。 */
    internal val generatedVideos: StateFlow<List<com.wangzan101.vexia_zovex.core.agent.GeneratedVideo>> = MutableStateFlow(emptyList()),
    /** Current任务存的Mini apps", "往Mini apps里写的几批;任务From时由ServerClear。 */
    internal val generatedMiniApps: StateFlow<List<com.wangzan101.vexia_zovex.core.miniapp.MiniAppMark>> = MutableStateFlow(emptyList()),
    /** 把选Medium的Files(Content URI 字符串)Copy进Conversation workspaces的 inbox/。 */
    internal val importAttachments: suspend (conversationId: String, uris: List<String>) -> ImportResult = { _, _ -> ImportResult(emptyList(), emptyList()) },
    /** 读出选Chinese件(Content URI 字符串)的Name", "LargeSmall和是不是Photo;读盘的活由Calls方放到Background线程。 */
    internal val describeAttachments: suspend (uris: List<String>) -> List<PendingAttachment> = { uris -> uris.map { PendingAttachment(it, it.substringAfterLast('/'), 0L) } },
    /** 步骤行里Tools的Speak法。 */
    internal val toolLabels: ToolLabels = ToolLabels(),
    /** ShowMedium的任务实际做过的事(运行事件里的活动)。 */
    internal val activities: StateFlow<List<RunEvent.Activity>> = MutableStateFlow(emptyList()),
    /** ShowMedium的任务收到的插话和去向。 */
    internal val steers: StateFlow<List<SteerNote>> = MutableStateFlow(emptyList()),
    /** 通话里在等主人回话时,这个Conversations里发的Down一句交给通话(Back true,不开任务也不插话);没在等就Back false。 */
    internal val ownerAnswer: (conversationId: String, text: String) -> Boolean = { _, _ -> false },
    /** 整个进程的Queue队列;这里只取CurrentConversations", "还没被Server取走的项。 */
    private val followUps: StateFlow<List<QueuedFollowUp>> = MutableStateFlow(emptyList()),
    /** Stop之后正在写交代的那几次运行(运行编号);那一轮Down面Show「Wrapping up what was done…」。 */
    internal val summarizing: StateFlow<Set<String>> = MutableStateFlow(emptySet()),
    /** 算Time taken的时钟(毫秒)。 */
    internal val clock: () -> Long = System::currentTimeMillis,
    /** 删掉一个Conversations会连带什么(见 `ConversationDeleter.impact`)。 */
    internal val deletionImpact: (String) -> DeleteImpact = { DeleteImpact(runningTask = false, schedules = 0) },
    /** 删掉一个Conversations和属于它的一切(见 `ConversationDeleter.delete`)。 */
    internal val removeConversation: suspend (String) -> Unit = {},
    /** 任务Until后留在Background运行的那一页(全局至多一页);Conversations页在它From的那一轮Down面Show一行,顶栏写「1 web page running in the background」。 */
    val keptPage: StateFlow<KeptPage?> = MutableStateFlow(null),
    /** 关掉留着的那一页(User点了那一行Up的「Turn off」)。 */
    private val closeKept: () -> Unit = {},
    /** 分支时Copy源Conversation workspaces的 inbox/(Attachments)和Generate的Audio", "Images", "Video(out/audio", "out/images", "out/video);没注入就只Copy轮次。 */
    internal val branchWorkspace: BranchWorkspace? = null,
    /** 分支Title:在源Titleor第一句话后面加本地化后缀(太长时截断);Default原样。 */
    internal val branchTitle: (String) -> String = { it },
    /** 系统Share草稿的持久化;内部ImagesFiles名变成本 App provider 的ContentAddress。 */
    internal val sharedDrafts: SharedDraftStore? = null,
    internal val sharedDraftUri: (SharedDraftAttachment) -> String = { it.fileName },
    /** 读写ConversationsRecords", "Copy分支在哪儿做。 */
    internal val io: CoroutineContext = Dispatchers.IO,
    /** 正在跟User学习时不另开任务，也不把这句话记成已经From。 */
    internal val teaching: () -> Boolean = { false },
    internal val onTeachingBlocked: () -> Unit = {},
    /** Read aloud一条Answer;没ConfiguringVoice model时不做。 */
    private val speakText: suspend (String) -> Unit = {},
    private val stopVoice: () -> Unit = {},
    private val voicePlayback: StateFlow<com.wangzan101.vexia_zovex.voice.VoicePlayback> =
        MutableStateFlow(com.wangzan101.vexia_zovex.voice.VoicePlayback.Idle),
    private val voiceReady: StateFlow<Boolean> = MutableStateFlow(false),
    val reading: StateFlow<Boolean> = MutableStateFlow(false),
    /** 每条Done的AnswerAutomaticRead aloud;Default关。 */
    internal val autoRead: StateFlow<Boolean> = MutableStateFlow(false),
    /** PlayWorkspace里的一段Audio(Conversations编号, 路径);Default不做。 */
    private val playAudio: suspend (String, String) -> Unit = { _, _ -> },
    /** 用系统Play器OpenWorkspace里的一段Video(Conversations编号, 路径);Default不做。 */
    private val playVideo: suspend (String, String) -> Unit = { _, _ -> },
    /** 取Workspace一段Video的首帧当封面(Conversations编号, 路径);取不到时为 null。 */
    private val videoPosterLoader: suspend (String, String) -> android.graphics.Bitmap? = { _, _ -> null },
    private val voiceFailed: (String) -> Unit = {},
    /** Project分组列表与删Project入口;为 null 时仅按普通ConversationsShow。 */
    internal val projectStore: ProjectStore? = null,
    internal val projectDeletionImpact: (String) -> ProjectDeleteImpact = { ProjectDeleteImpact(0, 0, 0) },
    internal val removeProject: suspend (String) -> Unit = {},
    internal val workspaceResolver: WorkspaceResolver? = null,
    /** ConversationsMain model的Read onlyDirectory;未注入时(旧Test/Preview)不ShowModel入口。 */
    internal val mainModels: MainModelCatalog? = null,
    /** Chat走前台:打的字交给这条会话的前台,派出的任务挂成卡片;没给时(只在Test里)照旧直接开任务。 */
    desk: DeskChatDeps? = null,
) {
    internal val session = ChatSession(this)
    internal val live = ChatLiveFollow(this, session)
    internal val chats = ChatConversationOps(this, session)
    internal val branching = ChatBranchOps(this, session)
    internal val attaching = ChatAttachmentOps(this, session)
    internal val drafting = ChatDraftOps(this, session)
    internal val sending = ChatSendOps(this, session)
    internal val noting = ChatNoteOps(this, session)
    internal val desking: ChatDesk? = desk?.let { ChatDesk(this, session, it) }
    internal val pendingReplyTitles: StateFlow<Map<String, String>> = desking?.pendingTitles ?: MutableStateFlow(emptyMap())

    /** 接这条会话的前台;没接前台", "or这是前台派出的子任务的Conversations时为 null(照旧直接对任务Speak,见 [ChatDesk.handles])。 */
    internal fun deskFor(conversationId: String?): ChatDesk? = desking?.takeIf { it.handles(conversationId) }
    private val _ui = session._ui
    private val _jump = session._jump
    private val drafts = session.drafts
    private val _deleted = session._deleted
    private val deleting = session.deleting
    private val _branchCopy = session._branchCopy
    private val _deleteBatch = session._deleteBatch

    /** Project分组列表;为空or不注入时不展示Project分组。 */
    val projects: StateFlow<List<Project>> = projectStore?.projects ?: MutableStateFlow(emptyList())
    private val _collapsedProjects = MutableStateFlow<Set<String>>(emptySet())
    val collapsedProjects: StateFlow<Set<String>> = _collapsedProjects.asStateFlow()

    fun toggleProjectCollapsed(projectId: String) {
        _collapsedProjects.update { if (projectId in it) it - projectId else it + projectId }
    }

    /** User在Conversations页Up关掉留在Background的那一页。 */
    fun closeKeptPage() = closeKept()

    /** 共享Play器的Status，含WorkspaceAudio。 */
    val voice: StateFlow<com.wangzan101.vexia_zovex.voice.VoicePlayback> get() = voicePlayback

    /** 有NoneReady的Voice model;None时不ShowRead aloud入口。 */
    val canSpeak: StateFlow<Boolean> get() = voiceReady

    fun speak(text: String) = launchPlayback { speakText(text) }

    private fun launchPlayback(play: suspend () -> Unit) {
        scope.launch {
            try {
                play()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                voiceFailed(tr(R.string.task_error, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    fun stopSpeaking() = stopVoice()

    /** Play这一轮Generate的Audio;前台汇报时从任务子会话 [owner] 的Workspace读。 */
    fun playAudio(path: String, owner: String? = null) {
        val id = owner ?: _ui.value.conversationId ?: return
        launchPlayback { playAudio.invoke(id, path) }
    }

    /** 用系统Play器Open这一轮Generate的一段Video;Files在 [owner] 那条Conversations(前台汇报时是任务子会话)的Workspace,null 为CurrentConversations。 */
    fun playVideo(path: String, owner: String? = null) {
        val id = owner ?: _ui.value.conversationId ?: return
        scope.launch { playVideo.invoke(id, path) }
    }

    /** Video卡片的封面(首帧);取不到Back null。 */
    suspend fun loadVideoPoster(path: String, owner: String? = null): android.graphics.Bitmap? {
        val id = owner ?: _ui.value.conversationId ?: return null
        return videoPosterLoader(id, path)
    }

    val ui: StateFlow<ChatUi> = _ui.asStateFlow()
    val jump: StateFlow<ChatJump?> = _jump.asStateFlow()

    /** 未物化Conversations的Choose由进程级 [ConversationStore] Save；首句被收Down时才写入旁Files。 */
    private val materializedMainChoices = mutableSetOf<String>()

    internal fun conversationSettings(): ConversationSettings {
        val id = _ui.value.conversationId
        store.pendingSettings(id)?.let { return it }
        return if (id != null && (id in materializedMainChoices || store.exists(id))) store.settings(id)
        else ConversationSettings()
    }

    fun chooseAutoRead(value: Boolean?) = updateSettings { it.copy(autoRead = value) }

    internal fun refreshMainModel() {
        val catalog = mainModels
        if (catalog == null) {
            _ui.update { it.copy(mainModel = MainModelUi()) }
            return
        }
        val settings = conversationSettings()
        val saved = settings.main
        val usable = catalog.usable(saved)
        val global = catalog.globalLabel()
        val options = catalog.options()
        val model = MainModelUi(
            available = global != null || options.isNotEmpty() || usable != null,
            override = saved,
            label = if (saved != null && usable != null) catalog.label(usable) else global,
            group = usable?.let(catalog::isGroup) == true,
            fallback = saved != null && usable == null,
            globalLabel = global,
            options = options,
            effort = settings.effort,
            globalEffort = catalog.globalReasoningEffort(),
            efforts = catalog.reasoningLevels(usable),
        )
        _ui.update { it.copy(mainModel = model) }
    }

    /** Choose只影响Down一次任务；Running的任务ResumeUse启动时冻结的ModelFast照。 */
    fun chooseMainModel(choice: ModelChoice?) {
        val catalog = mainModels ?: return
        if (choice != null && catalog.usable(choice) == null) return
        updateSettings { it.copy(main = choice) }
    }

    /** 这个ConversationsMain model的思考档位；null Follow globalSettings。同样只影响Down一次任务。 */
    fun chooseReasoningEffort(effort: String?) {
        if (mainModels == null) return
        updateSettings { it.copy(effort = effort) }
    }

    private fun updateSettings(change: (ConversationSettings) -> ConversationSettings) {
        val id = _ui.value.conversationId
        if (id != null && (id in materializedMainChoices || store.exists(id))) {
            if (!store.setSettings(id, change(store.settings(id)))) return
            store.clearPendingMainChoice(id)
        } else {
            store.setPendingSettings(id, change(store.pendingSettings(id) ?: ConversationSettings()))
        }
        refreshMainModel()
    }

    /** 前台构造Model时Read这一刻的有效Choose；未落盘的首句Choose也Package含在内。 */
    internal fun effectiveMainModelChoice(id: String?): ModelChoice? =
        if (store.hasPendingMainChoice(id)) store.pendingMainChoice(id)
        else id?.let { runCatching { store.settings(it).main }.getOrNull() }

    /** 草稿编号确Scheduled绑定Choose；前台Refuse后再移回 null 键。 */
    internal fun bindPendingMainModel(id: String) = store.movePendingMainChoice(null, id)

    internal fun unbindPendingMainModel(id: String) = store.movePendingMainChoice(id, null)

    internal fun flushPendingMainModel(id: String) {
        if (!store.hasPendingMainChoice(id)) return
        val pending = store.pendingSettings(id) ?: return
        if (store.setSettings(id, pending)) {
            store.clearPendingMainChoice(id)
            materializedMainChoices += id
        }
    }

    internal fun clearUnnumberedMainChoice() = store.clearPendingMainChoice(null)

    /** 尚未Send第一句话的草稿也能从Sidebar找回来;已有历史的Conversations由Sidebar沿用原Title。 */
    val draftConversations = combine(drafts, _ui) { saved, current ->
        val all = saved + listOfNotNull(current.conversationId?.let { it to current.draft() }).toMap()
        all.filterValues { it.hasContent }.map { (id, draft) ->
            ConversationSummary(id,
                ChatCopy.plainTitle(draft.input).takeIf { it.isNotBlank() }
                    ?: draft.attachments.firstOrNull()?.name ?: tr(R.string.chat_new), 0L,
                projectId = session.projectFor(id) ?: draft.projectId)
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val deleted: StateFlow<Set<String>> = _deleted.asStateFlow()
    val branchCopy: StateFlow<BranchCopyResult?> = _branchCopy.asStateFlow()

    /**
     * 有任务在跑orQueue的", "给User看的Conversations → 在它名Down跑的任务所在的Conversations。前台派出去的子Conversations算在它所属的那条Chat名Down,
     * 子Conversations本身不出NowSidebar和顶部Notes里(见 [ConversationStore.shownConversation])。
     */
    val runningByShown: StateFlow<Map<String, List<String>>> = activeConversations.map { active ->
        active.groupBy(store::shownConversation)
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** 屏Up这个Conversations以外", "有任务在跑orQueue的Conversations(顶部「另 n 个任务Running」)。 */
    val otherRunning: StateFlow<List<String>> = combine(runningByShown, _ui.map { it.conversationId }.distinctUntilChanged()) { byShown, current ->
        byShown.keys.filter { it != current }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch { shownTask.collect { t -> if (t != null) live.onShown(t.first, t.second) } }
        // Queue条:只ShowCurrentConversations", "明确Queue", "还没被Server取走的项;fallback 由穿插话那行 SteerState.Next 表示。
        // 和整个 ChatUi 组合(不只是 conversationId):UseConversations/重建 ChatUi 时即使编号没变,也要把队列补回去。
        scope.launch {
            combine(followUps, _ui) { list, ui ->
                val id = ui.conversationId
                if (id == null) emptyList() else list.filter {
                    it.conversationId == id && !it.claimed && it.source == QueuedSource.Explicit
                }
            }.collect { queued -> _ui.update { if (it.queued == queued) it else it.copy(queued = queued) } }
        }
        // 不论是谁存进屏Up这个Conversations的(Floating capsule", "Scheduled task", "这里),都按存Down的那份补Up
        scope.launch {
            store.changes.collect { id ->
                if (id == _ui.value.conversationId) {
                    // 任务跑着时每存一轮就来一次:整份Conversations JSON 在Background读", "解析,回主线程只做合并
                    val records = kotlinx.coroutines.withContext(io) { session.savedRecords(id) }
                    if (id == _ui.value.conversationId) {
                        live.syncSaved(id, session.saved(records))
                        refreshMainModel()
                    }
                }
                // 删掉的Conversations又有人往里存了:重New列出来
                if (id in _deleted.value && id !in deleting && store.turns(id).isNotEmpty()) _deleted.update { it - id }
            }
        }
        // 并行时只收屏Up这个Conversations的任务的接管进度
        scope.launch {
            takeoverStage.collect { s -> if (session.ownTask()) _ui.update { it.copy(takeoverStage = s) } }
        }
        // 只认任务RunningNew列出的Standard:订阅时的旧Value可能是Previous match任务的
        // 有None屏和Status一样是每个任务各自的:并行时只收屏Up这个Conversations的任务的
        scope.launch { screenOpen.collect { if (it && session.ownTask()) live.onScreenOpened() } }
        scope.launch { sandboxReady.collect { r -> _ui.update { it.copy(attachEnabled = r) } } }
        scope.launch { sharedFiles.collect { if (session.ownTask()) live.onSharedFiles(it) } }
        scope.launch { generatedAudios.collect { if (session.ownTask()) live.onAudios(it) } }
        scope.launch { generatedPhotos.collect { if (session.ownTask()) live.onPhotos(it) } }
        scope.launch { generatedVideos.collect { if (session.ownTask()) live.onVideos(it) } }
        scope.launch { generatedMiniApps.collect { if (session.ownTask()) live.onMiniApps(it) } }
        scope.launch { runNotes.collect { notes -> _ui.update { ui -> ui.copy(exchanges = ui.exchanges.map { session.withNotes(it, notes) }) } } }
        scope.launch { activities.collect { if (session.ownTask()) live.onActivities(it) } }
        scope.launch { steers.collect { if (session.ownTask()) live.onSteers(it) } }
        // 任务登记进任务列表(原话可以取了)可能晚于它的第一个Status:那时接Up的那一问一答补Up原话
        scope.launch { activeConversations.collect { live.fillGoal() } }
        scope.launch { summarizing.collect { set -> _ui.update { ui -> ui.copy(exchanges = ui.exchanges.map { session.withSummarizing(it, set) }) } } }
        mainModels?.let { catalog -> scope.launch { catalog.changes.collect { refreshMainModel() } } }
        // ShareAttachments有私有副本,可以Restore;只把CurrentConversations那份放到Input框,其余留在各自草稿里。
        sharedDrafts?.readAll()?.forEach { draft ->
            drafts.update { it + (draft.conversationId to ComposerDraft(input = draft.text,
                attachments = session.sharedAttachments(draft), sharedDraft = draft)) }
        }
        desking?.start()
        val current = store.currentChat() as? CurrentChat.Open
        val pending = sharedDrafts?.readPending()?.takeIf { current != null && it.conversationId == current.id }
        if (current != null && (current.id in drafts.value || pending != null)) {
            _ui.value = session.restoreDraft(_ui.value.rebuildForConversation(conversationId = current.id, exchanges = session.saved(current.id)))
                .copy(pendingSharedDraft = pending)
        }
        refreshMainModel()
    }

    val deleteBatch: StateFlow<DeleteBatch?> = _deleteBatch.asStateFlow()

    /** 正在Actions的 App or网站(Recent一件有对象的事);顶栏副Title「正在Actions …」用。None时为 null。 */
    fun livePlace(ex: Exchange): String? =
        ex.activities.lastOrNull { !it.target.isNullOrBlank() }?.target?.let { where(it, appLabel) }

    /** 该Conversations正在跑的任务的原话;Sidebar「Running」里还没存进Conversations列表的那条用它当Title。 */
    fun runningGoal(conversationId: String): String? = runGoal(conversationId)

    // ChatSession
    fun busy() = session.busy()

    // ChatLiveFollow
    fun refresh() = live.refresh()

    // ChatConversationOps
    fun switchTo(conversationId: String) = chats.switchTo(conversationId)
    fun openConversationAt(id: String, target: ChatTarget) = chats.openConversationAt(id, target)

    /** 这个Conversations的Voice callRecords(Chat页画通话起止线用);NoneConversations为空。 */
    fun calls(conversationId: String?): kotlinx.coroutines.flow.Flow<List<com.wangzan101.vexia_zovex.chat.ConversationCall>> =
        conversationId?.let(store::observeCalls) ?: kotlinx.coroutines.flow.flowOf(emptyList())
    /** 前台派过的几件事各自会话起OKTitle(「这个Conversations里的事」用);没起OK不在里面。 */
    suspend fun deskTaskTitles(ids: List<String>): Map<String, String> =
        kotlinx.coroutines.withContext(io) { ids.mapNotNull { id -> store.title(id)?.let { id to it } }.toMap() }
    fun consumeJump(jump: ChatJump) = chats.consumeJump(jump)
    fun createProject(name: String): Result<Project>? = chats.createProject(name)
    fun renameProject(projectId: String, name: String): Result<Project>? = chats.renameProject(projectId, name)
    fun projectDeleteImpact(projectId: String): ProjectDeleteImpact = chats.projectDeleteImpact(projectId)
    fun deleteProject(projectId: String) = chats.deleteProject(projectId)
    fun openConversation(id: String) = chats.openConversation(id)
    fun newConversation(projectId: String? = null) = chats.newConversation(projectId)
    fun currentRunning(): Boolean = chats.currentRunning()
    fun deleteImpact(id: String): DeleteImpact = chats.deleteImpact(id)
    fun deleteConversation(id: String) = chats.deleteConversation(id)
    fun clearDeleteBatch() = chats.clearDeleteBatch()
    fun deleteConversations(ids: Collection<String>) = chats.deleteConversations(ids)
    fun renameConversation(id: String, title: String) = chats.renameConversation(id, title)
    fun setPinned(id: String, pinned: Boolean) = chats.setPinned(id, pinned)
    fun archiveConversation(id: String): Boolean = chats.archiveConversation(id)
    fun unarchiveConversation(id: String) = chats.unarchiveConversation(id)
    fun unarchiveConversations(ids: Collection<String>) = chats.unarchiveConversations(ids)
    fun archiveConversations(ids: Collection<String>): Int = chats.archiveConversations(ids)

    // ChatBranchOps
    fun branchTurn(key: String): Int? = branching.branchTurn(key)
    fun retryTurn(key: String): Int? = branching.retryTurn(key)
    fun clearBranchCopy() = branching.clearBranchCopy()
    suspend fun branchFrom(throughTurn: Int): String? = branching.branchFrom(throughTurn)
    suspend fun branchBefore(turn: Int): BranchRetry? = branching.branchBefore(turn)

    // ChatAttachmentOps
    fun attach(uris: List<String>, conversationId: String? = _ui.value.conversationId) = attaching.attach(uris, conversationId)
    internal fun importDeviceAttachments(conversationId: String, paths: List<String>, copy: suspend (String, String) -> com.wangzan101.vexia_zovex.core.workspace.DeviceFileImport) = attaching.importDeviceAttachments(conversationId, paths, copy)
    fun libraryTargetConversation(): String = attaching.libraryTargetConversation()

    /** Current conversation的编号;还是空白New chat时占Down一条(Chat页停到这条Up),给通话这类要落进Current conversation的入口用。 */
    fun claimConversation(): String = session.draftConversation()
    fun planLibraryAttachments(conversationId: String, sources: List<LibraryFileHandle>): LibraryAddPlan? = attaching.planLibraryAttachments(conversationId, sources)
    fun addLibraryAttachments(conversationId: String, items: List<LibraryStaged>, overLimit: Int = 0): LibraryMergeResult = attaching.addLibraryAttachments(conversationId, items, overLimit)
    fun addLibraryAttachment(conversationId: String, item: PendingAttachment, source: LibraryFileHandle? = null, release: () -> Unit = {}): LibraryAttachmentResult = attaching.addLibraryAttachment(conversationId, item, source, release)
    fun toggleAttachment(item: PendingAttachment): Boolean = attaching.toggleAttachment(item)
    fun removeAttachment(uri: String) = attaching.removeAttachment(uri)
    fun dismissRejected() = attaching.dismissRejected()

    // ChatDraftOps
    fun withDrafts(history: List<ConversationSummary>): List<ConversationSummary> = drafting.withDrafts(history)
    fun input(text: String) = drafting.input(text)
    internal fun saveDraftTexts(): List<String> = drafting.saveDraftTexts()
    internal fun restoreDraftTexts(saved: List<String>) = drafting.restoreDraftTexts(saved)
    fun openSharedDraft(
        prepared: SharedDraft,
        inCurrentConversation: Boolean = false,
        rejected: List<AttachmentFailure> = emptyList(),
        overLimit: Int = 0,
    ): Boolean = drafting.openSharedDraft(prepared, inCurrentConversation, rejected, overLimit)
    fun confirmPendingSharedDraft(): Boolean = drafting.confirmPendingSharedDraft()
    fun cancelPendingSharedDraft() = drafting.cancelPendingSharedDraft()

    // ChatSendOps
    fun quote(from: QuoteMessage.From, text: String) = sending.quote(from, text)
    fun addAnnotated(from: QuoteMessage.From, text: String, note: String = " ") = sending.addAnnotated(from, text, note)
    fun removeQuote(index: Int) = sending.removeQuote(index)
    fun updateNote(index: Int, note: String) = sending.updateNote(index, note)
    fun clearQuote() = sending.clearQuote()
    fun send(text: String, check: Prerequisites.Check): Boolean = sending.send(text, check)
    fun startQueued() = sending.startQueued()
    fun cancelQueued(id: String): Boolean = sending.cancelQueued(id)
    fun editQueued(id: String): String? = sending.editQueued(id)
    fun withdrawSteer(messageId: String): Boolean = sending.withdrawSteer(messageId)
    fun editSteer(messageId: String): String? = sending.editSteer(messageId)
    fun editableTurn(key: String): Int? = sending.editableTurn(key)
    fun startEditMessage(turnIndex: Int): Boolean = sending.startEditMessage(turnIndex)
    fun cancelEditMessage() = sending.cancelEditMessage()
    fun hasPendingEditChanges(): Boolean = sending.hasPendingEditChanges()
    fun saveEditOnly(): Boolean = sending.saveEditOnly()
    fun saveEditAndResend(check: Prerequisites.Check): Boolean = sending.saveEditAndResend(check)
    fun resendEditedTurn(turnIndex: Int, check: Prerequisites.Check): Boolean = sending.resendEditedTurn(turnIndex, check)
    fun dismissBlocked() = sending.dismissBlocked()
    fun cancel() = sending.cancel()
    fun resume() = sending.resume()
    fun takeOver() = sending.takeOver()
    fun handBack() = sending.handBack()
    fun finishedMyself() = sending.finishedMyself()
    fun skip() = sending.skip()
    fun answer(text: String) = sending.answer(text)
    fun approve(key: Int) = sending.approve(key)
    fun approveForTask(key: Int) = sending.approveForTask(key)
    fun decline(key: Int) = sending.decline(key)
    fun expandPip() = sending.expandPip()
    fun attendPip() = sending.attendPip()
    fun collapsePip() = sending.collapsePip()
    fun closePip() = sending.closePip()
    fun reopenPip() = sending.reopenPip()
    fun togglePipSound() = sending.togglePipSound()

    /** 让ServerShow前台派出的那件任务 [taskId](它的Conversations编号就是任务编号):Small窗的画面跟着Use,屏Up的Conversations不变。 */
    fun showDeskScreen(taskId: String) = actions.show(taskId)

    /** 前台派出的那件任务Small窗里的Sound开关。 */
    fun togglePipSoundIn(taskId: String) = actions.togglePipSoundIn(taskId)

    // ChatDesk
    /** Chat页在不在屏Up:在的时候Background的汇报由前台在页面UpSpeak一句,不在时交给兜底(写回会话", "发Notifications)。 */
    fun pageShown(shown: Boolean) { desking?.pageShown(shown) }

    /** 前台派出的一件在问问题,User在问题卡Up点了 [words]。 */
    fun answerDeskTask(taskId: String, words: String) { desking?.answer(taskId, words) }

    /** Input框的Stop键:这条会话里在干的全Stop——直接跑的任务", "前台没回完的话", "前台派出去的每一件。 */
    fun stopAll() {
        if (ui.value.composer == ComposerMode.Busy) cancel()
        desking?.stopAll()
    }

    /** Stop前台派出的一件。 */
    fun cancelDeskTask(taskId: String) { desking?.cancel(taskId) }

    /** 正On it的一件事([taskId] 即它跑的那个Conversations)要You动手时,问题卡Up的按钮:只作用于这一件;Stop照样经由 Vexia Zovex。 */
    internal fun deskNeedOps(taskId: String) = NeedOps(
        cancel = { cancelDeskTask(taskId) }, resume = { actions.resumeIn(taskId) }, takeOver = { actions.takeOverIn(taskId) },
        handBack = { actions.handBackIn(taskId) }, finishedMyself = { actions.finishedMyselfIn(taskId) }, skip = { actions.skipIn(taskId) },
        approve = { actions.approveIn(taskId, it) }, decline = { actions.declineIn(taskId, it) },
        approveForTask = { actions.approveForTaskIn(taskId, it) },
    )

    // ChatNoteOps
    fun noteText(note: MemoryNote): String = noting.noteText(note)
    fun undoNote(runId: String, note: MemoryNote) = noting.undoNote(runId, note)
    fun usedMemoryTexts(ids: List<String>): List<String> = noting.usedMemoryTexts(ids)
    fun viewSkill(note: SkillNote) = noting.viewSkill(note)
    fun restoreSkill(runId: String, note: SkillNote) = noting.restoreSkill(runId, note)
    fun deleteSkill(runId: String, note: SkillNote) = noting.deleteSkill(runId, note)

    companion object {
        const val DONE_LINGER_MS = 3_000L

        internal fun reduce(ex: Exchange, s: TaskState, appLabel: (String) -> String = { it }, toolLabel: (String) -> String = { it }): Exchange =
            ChatReduce.reduce(ex, s, appLabel, toolLabel)

        internal fun withAttachments(text: String, files: List<Pair<String, Long>>): String = ChatReduce.withAttachments(text, files)

        fun sizeLabel(bytes: Long): String = ChatReduce.sizeLabel(bytes)
    }
}

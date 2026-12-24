package com.wangzan101.vexia_zovex.chat.ui
import com.wangzan101.vexia_zovex.chat.CurrentChat
import com.wangzan101.vexia_zovex.chat.DeleteBatch
import com.wangzan101.vexia_zovex.chat.DeleteImpact
import com.wangzan101.vexia_zovex.chat.Project
import com.wangzan101.vexia_zovex.chat.ProjectDeleteImpact
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.settings.ui.models.refresh

/** Conversations与Project:Open", "切Use", "New", "跳转", "Delete", "Archive", "Rename chat", "Pin。 */
internal class ChatConversationOps(private val vm: ChatViewModel, private val session: ChatSession) {
    private val _ui = session._ui
    private val _jump = session._jump
    private var jumpSerial by session::jumpSerial
    private val drafts = session.drafts
    private var draftStateChanged by session::draftStateChanged
    private val deviceImports = session.deviceImports
    private val _deleted = session._deleted
    private val deleting = session.deleting
    private var liveIndex by session::liveIndex
    private var lingerJob by session::lingerJob
    private var screenSeen by session::screenSeen
    private var pipClosed by session::pipClosed
    private val _deleteBatch = session._deleteBatch
    private val scope = vm.scope
    private val actions = vm.actions
    private val store = vm.store
    private val activeConversations = vm.activeConversations
    private val clock = vm.clock
    private val deletionImpact = vm.deletionImpact
    private val removeConversation = vm.removeConversation
    private val sharedDrafts = vm.sharedDrafts
    private val projectStore = vm.projectStore
    private val projectDeletionImpact = vm.projectDeletionImpact
    private val removeProject = vm.removeProject
    private val workspaceResolver = vm.workspaceResolver

    /**
     * 切到某个Conversations(任务在跑也能切):载入它的历史;它有任务在跑就让ServerShow那个任务,并接Up它此刻的Status。
     */
    fun switchTo(requested: String) {
        // 子Conversations不给User看:不管从哪里来的编号,都Use成它所属的那条Chat
        val conversationId = store.shownConversation(requested)
        if (conversationId == _ui.value.conversationId || conversationId in deleting) return
        if (_ui.value.conversationId == null) vm.clearUnnumberedMainChoice()
        vm.drafting.cancelPendingSharedDraft()
        session.keepDraft()
        lingerJob?.cancel()
        if (conversationId != _ui.value.conversationId) vm.live.parkLive()
        val past = session.saved(conversationId)
        val exchanges = vm.desking?.withPendingReplies(conversationId, past) ?: past
        liveIndex = -1
        // None任务的ConversationsDon’t send别的任务的接管进度;InputContent只Restore目标Conversations自己的草稿。
        _ui.update { session.restoreDraft(it.rebuildForConversation(conversationId = conversationId, exchanges = exchanges, projectId = session.projectFor(conversationId))) }
        vm.refreshMainModel()
        session.markCurrent(CurrentChat.Open(conversationId))
        if (conversationId !in activeConversations.value) { vm.live.unpark(conversationId); actions.drainFollowUps(conversationId); return }
        vm.live.follow(conversationId, vm.live.unpark(conversationId))
    }

    /**
     * Open某个Conversations并跳到指定Messages。已经在这个Conversations里时只设跳转,不重New载入;
     * 打不开时(比如Conversations正在删)跳转也不会留Down,Calls方可以用 [ChatUi.conversationId] 判断是否OK。
     */
    fun openConversationAt(requested: String, target: ChatTarget) {
        val id = store.shownConversation(requested)
        if (_ui.value.conversationId != id) openConversation(id)
        if (_ui.value.conversationId == id) _jump.value = ChatJump(id, target, ++jumpSerial)
    }

    /** Chat页滚到目标后清掉请求;期间又来了New请求时不要误清。 */
    fun consumeJump(jump: ChatJump) {
        _jump.update { if (it == jump) null else it }
    }

    /** 创建NewProject。 */
    fun createProject(name: String): Result<Project>? = projectStore?.create(name)

    /** Rename project。 */
    fun renameProject(projectId: String, name: String): Result<Project>? = projectStore?.rename(projectId, name)

    fun projectDeleteImpact(projectId: String): ProjectDeleteImpact = projectDeletionImpact(projectId)

    /** DeleteProject及其AllMembersConversations和共享Workspace `p-<projectId>`。 */
    fun deleteProject(projectId: String) {
        val members = store.projectConversationIds(projectId, activeConversations.value)
        val draftMembers = drafts.value.filterValues { it.projectId == projectId }.keys
        val openMember = _ui.value.conversationId?.takeIf {
            _ui.value.projectId == projectId || store.projectId(it) == projectId
        }
        val targets = (members + draftMembers + listOfNotNull(openMember)).distinct().filter { deleting.add(it) }
        targets.forEach { id ->
            drafts.update { it - id }
            sharedDrafts?.clear(id)
            workspaceResolver?.setDraftProject(id, null)
            _deleted.update { it + id }
            // 和删单条 / 批量一样:确认时就丢掉等Reply的Text。删Project要先等Project里的任务收尾(最长 15 秒)才删到Conversations,
            // 这段Time里Queue的Messages照旧会去请求Model", "派任务。
            vm.desking?.discardTextReplies(id)
            if (id == _ui.value.conversationId) startOver(id) else vm.live.unpark(id)
        }
        if (_ui.value.conversationId == null && _ui.value.projectId == projectId) {
            _ui.update { it.copy(projectId = null) }
        }
        session.releaseUnusedLibraryCopies()
        scope.launch {
            try {
                removeProject(projectId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _deleted.update { it - targets.toSet() }
            } finally {
                deleting.removeAll(targets.toSet())
            }
        }
    }

    /** 切到某个Conversations;任务子Conversations的前台Conversations还在时,Open它所属的那条Chat。 */
    fun openConversation(requested: String) {
        // Vexia Zovex 办一件事用的子Conversations不给User看(Notifications", "Small画面", "旧链接都可能指向它):Open它所属的那条Chat
        val id = store.shownConversation(requested)
        if (_ui.value.conversationId == id) return
        if (_ui.value.conversationId == null) vm.clearUnnumberedMainChoice()
        switchTo(id)
    }

    fun newConversation(projectId: String? = null) {
        if (_ui.value.conversationId == null) vm.clearUnnumberedMainChoice()
        val validProject = projectId?.takeIf { projectStore == null || projectStore.get(it) != null }
        vm.drafting.cancelPendingSharedDraft()
        session.keepDraft()
        // 别的任务可能还在跑:先给New chat编号,它的Status就不会被当成这个Conversations的
        lingerJob?.cancel()
        vm.live.parkLive()
        liveIndex = -1
        val fresh = store.newConversation()
        workspaceResolver?.setDraftProject(fresh, validProject)
        _ui.update { it.rebuildForConversation(conversationId = fresh, projectId = validProject) }
        vm.refreshMainModel()
        // 还没Speak过话:胶囊Up是一张New chat卡片(编号等Speak出来再定,见 begin)
        session.markCurrent(CurrentChat.Fresh)
    }

    /** 屏Up这个Conversations此刻有None任务在跑orQueue。 */
    fun currentRunning(): Boolean = _ui.value.conversationId?.let { it in activeConversations.value } == true

    /** 删掉 [id] 会连带什么:Sidebar的确认弹窗据此写明会停掉任务", "删掉Scheduled task。 */
    fun deleteImpact(id: String): DeleteImpact = deletionImpact(id)

    /**
     * 删掉Conversations [id](User在Sidebar确认过):当场从Sidebar拿掉;是屏Up这个Conversations就Use成一个New的空Conversations。
     * 停任务", "删Scheduled task", "删Files在Background做(见 `ConversationDeleter`)。
     */
    fun deleteConversation(id: String) {
        deleteConversations(listOf(id), report = false)
    }

    fun clearDeleteBatch() {
        _deleteBatch.value = null
    }

    /**
     * User在SidebarSelect后一次删掉 [ids]:当场把它们从Sidebar拿掉,再逐条在Background删。
     * 删的时候 [deleteBatch] 里写着一共几条", "删完几条", "Error几条,Sidebar据此Show进度和结果。
     */
    fun deleteConversations(ids: Collection<String>) {
        deleteConversations(ids, report = true)
    }

    private fun deleteConversations(ids: Collection<String>, report: Boolean) {
        val targets = ids.filter { deleting.add(it) }
        if (targets.isEmpty()) return
        targets.forEach { id ->
            drafts.update { it - id }
            sharedDrafts?.clear(id)
            _deleted.update { it + id }
            vm.desking?.discardTextReplies(id)
            if (id == _ui.value.conversationId) startOver(id) else vm.live.unpark(id)
        }
        session.releaseUnusedLibraryCopies()
        if (report) _deleteBatch.value = DeleteBatch(targets.size, 0, 0)
        scope.launch {
            var done = 0
            var failed = 0
            // 一条删不掉(存储读写Error等)不挡住后面的;Last照实Speak几条Error
            targets.forEach { id ->
                try {
                    deviceImports[id]?.join()
                    removeConversation(id)
                } catch (e: CancellationException) {
                    val unfinished = targets.drop(done).toSet()
                    deleting.removeAll(unfinished)
                    _deleted.update { it - unfinished }
                    throw e
                } catch (_: Exception) {
                    failed++
                    _deleted.update { it - id }
                }
                deleting -= id
                done++
                if (report) _deleteBatch.value = DeleteBatch(targets.size, done, failed)
            }
        }
    }

    /** User在Sidebar给Conversations [id] Rename chat:Use成 [title](去掉两头空白;空的不Change)。之后起OKTitle不会再盖掉它。 */
    fun renameConversation(id: String, title: String) {
        if (id in _deleted.value) return
        runCatching { store.rename(id, title) }
    }

    /** Sidebar里PinorUnpinConversations [id]。 */
    fun setPinned(id: String, pinned: Boolean) {
        if (id in _deleted.value) return
        runCatching { store.setPinned(id, pinned, clock()) }
    }

    /**
     * Sidebar里ArchiveConversations [id]:从列表Collapse,Content", "Workspace", "Scheduled task都不动。
     * Archive的是屏Up这个Conversations时,先确认Now能UseConversations,再Use成一个New的空Conversations(草稿留着,Unarchive后接着用)。
     * 跑着or排着任务的Conversations不Archive,Back false。
     */
    fun archiveConversation(id: String): Boolean {
        if (id in _deleted.value || id in deleting) return false
        if (id in activeConversations.value) return false
        val current = _ui.value.conversationId == id
        if (current && session.busy()) return false
        val ok = runCatching { store.setArchived(id, true, clock()) }.getOrDefault(false)
        // 先Archive再Use:Use到New chat时Sidebar重读,原来那个已经不在列表里了
        if (ok && current) newConversation()
        return ok
    }

    /** Sidebar里UnarchiveConversations [id];它回到原来的Location(Pin的还回Pin)。 */
    fun unarchiveConversation(id: String) {
        if (id in _deleted.value) return
        runCatching { store.setArchived(id, false) }
    }

    /** Archive视图里SelectRestore:一条条Unarchive;已经删掉的Skipped。 */
    fun unarchiveConversations(ids: Collection<String>) {
        ids.filter { it !in _deleted.value }.forEach { runCatching { store.setArchived(it, false) } }
    }

    /**
     * 普通Sidebar里Select后一次Archive [ids]:未Save首轮的草稿", "在跑的", "删掉的", "Current正在看的Skipped
     * (CurrentConversationsArchiveChangeNew chat,批量里不悄悄Use)。Back实际Archive了几个。
     */
    fun archiveConversations(ids: Collection<String>): Int {
        val current = _ui.value.conversationId
        // 与Sidebar判断SavedConversations的依据一致,不能只看 ID:未Send的草稿也有 ID。
        val savedIds = store.list(includeArchived = true).mapTo(mutableSetOf()) { it.id }
        return ids.count { id ->
            id in savedIds && id != current && id !in _deleted.value && id !in deleting && id !in activeConversations.value &&
                runCatching { store.setArchived(id, true, clock()) }.getOrDefault(false)
        }
    }

    /** 屏Up的Conversations被删了:不再跟它的任务,Use成New的空Conversations。 */
    private fun startOver(id: String) {
        draftStateChanged = true
        vm.drafting.cancelPendingSharedDraft()
        vm.drafting.discardSharedDraft()
        lingerJob?.cancel()
        vm.live.unpark(id)
        liveIndex = -1
        screenSeen = false
        pipClosed = false
        val fresh = store.newConversation()
        _ui.update { it.rebuildForConversation(conversationId = fresh) }
        vm.refreshMainModel()
        // 屏UpUse成了一个New的空Conversations:胶囊不再接着删掉的那个
        session.markCurrent(CurrentChat.Fresh)
    }
}

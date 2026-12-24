package com.wangzan101.vexia_zovex.chat.ui
import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.chat.RetryAttachmentStatus
import com.wangzan101.vexia_zovex.chat.CurrentChat
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.cap.sandbox.ImportResult
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.Problem
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.task.SteerState
import com.wangzan101.vexia_zovex.task.unconsumed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce.state
import com.wangzan101.vexia_zovex.chat.ui.ChatReduce.withAttachments

/** Send去:交给前台", "Answer", "带Attachments开任务", "Quoted,Queue条", "Stop", "接管等任务按钮和画Medium画。 */
internal class ChatSendOps(private val vm: ChatViewModel, private val session: ChatSession) {
    private val _ui = session._ui
    private val libraryImports = session.libraryImports
    private var sharedDraftSerial by session::sharedDraftSerial
    private val _deleted = session._deleted
    private var liveIndex by session::liveIndex
    private var lingerJob by session::lingerJob
    private var screenSeen by session::screenSeen
    private var pipClosed by session::pipClosed
    private val scope = vm.scope
    private val actions = vm.actions
    private val store = vm.store
    private val activeConversations = vm.activeConversations
    private val importAttachments = vm.importAttachments
    private val clock = vm.clock
    private val branchWorkspace = vm.branchWorkspace
    private val sharedDrafts = vm.sharedDrafts
    private val teaching = vm.teaching
    private val onTeachingBlocked = vm.onTeachingBlocked
    private val projectStore = vm.projectStore
    private val workspaceResolver = vm.workspaceResolver

    /** SwipeMessagesorLong-pressing选「Quoted」:引的Content追加进Input框Up方的待发列表,随Down一句话Send去。空的不引。 */
    fun quote(from: QuoteMessage.From, text: String) = addAnnotated(from, text)

    /** 选Text「Quote & annotate」:把选Medium的一段和批注追加进待发列表;空文本不追加。 */
    fun addAnnotated(from: QuoteMessage.From, text: String, note: String = " ") {
        val t = text.trim()
        if (t.isEmpty()) return
        session.draftConversation()
        _ui.update { it.copy(quote = it.quote.append(from, t, note.trim())) }
    }

    fun removeQuote(index: Int) {
        _ui.update { ui ->
            val q = ui.quote ?: return@update ui
            val items = q.items.filterIndexed { i, _ -> i != index }
            ui.copy(quote = if (items.isEmpty()) null else q.copy(items = items))
        }
    }

    /** 批注框每敲一个字都调一次:[note] 原样存——Input时就去首尾空白的话,受控的Input框会把刚敲的空格当场删掉;拼进Messages时才去(见 [QuoteMessage.compose])。 */
    fun updateNote(index: Int, note: String) {
        _ui.update { ui ->
            val q = ui.quote ?: return@update ui
            if (index !in q.items.indices) return@update ui
            ui.copy(quote = q.copy(items = q.items.mapIndexed { i, it -> if (i == index) it.withNote(note) else it }))
        }
    }

    fun clearQuote() = _ui.update { it.copy(quote = null) }

    /** 追加一段;引的和已有列表不是同一条Messages(Source不同)时,整张列表Use成NewSource的这一段。 */
    private fun QuoteMessage.Quotes?.append(from: QuoteMessage.From, text: String, note: String): QuoteMessage.Quotes =
        if (this == null || this.from != from) QuoteMessage.Quotes(from, listOf(QuoteMessage.AnnotatedQuote(text, note)))
        else copy(items = items + QuoteMessage.AnnotatedQuote(text, note))

    /**
     * SendInput框里的话;有Quoted时Quoted写在话的前面(见 [QuoteMessage]),Send去后清掉。Back false 表示没Send去(条件不满足)。
     * 去向按先后:通话在等主人回话时交给通话;任务在等Answer时是Answer;带Attachments时派成前台跟着的一件New任务(不经前台Model);
     * 其余都交给这条会话的前台(前台在回话时照样能发,不变成「任务在跑」)。正在跟User学习时一律不发。
     * 前台派出的子任务的Conversations不走前台(见 [ChatDesk.handles]):任务在跑时这句插给它,空着时开New的一件,带Attachments时随New任务开。
     */
    fun send(text: String, check: Prerequisites.Check): Boolean {
        val ui = _ui.value
        if (ui.editing != null) return false
        if (teaching()) {
            onTeachingBlocked()
            return false
        }
        if (ui.importing) return false
        // Input框里的字(打的", "Speak的", "Paste的):去掉Mini apps页面Value的Mark,见 PageValues
        val routed = route(PageValues.plain(text).trim(), ui, check)
        if (routed == Routed.Sent) {
            _ui.value.conversationId?.let(vm::flushPendingMainModel)
            clearSent(ui, text)
        }
        return routed != Routed.NotSent
    }

    private enum class Routed { NotSent, Sent, Importing }

    private fun withConversationMainModel(check: Prerequisites.Check): Prerequisites.Check {
        if (Problem.NoModel !in check.problems) return check
        val choice = vm.effectiveMainModelChoice(_ui.value.conversationId)
        if (vm.mainModels?.usable(choice) == null) return check
        return Prerequisites.Check(check.problems.filterNot { it == Problem.NoModel })
    }

    /** Quoted写在话的前面;NoneQuotedor列表为空时就是原话。 */
    private fun composeGoal(quotes: QuoteMessage.Quotes?, words: String): String =
        if (quotes == null || quotes.items.isEmpty()) words else QuoteMessage.compose(quotes, words)

    private fun route(words: String, ui: ChatUi, check: Prerequisites.Check): Routed {
        val goal = composeGoal(ui.quote, words)
        val desk = vm.deskFor(ui.conversationId)
        // 通话里在等主人回话:这句就是回话,交给通话(它会记进这个Conversations);带着Attachments也先交给通话,Attachments留在Input框
        if (words.isNotEmpty() && ui.conversationId?.let { vm.ownerAnswer(it, goal) } == true) return Routed.Sent
        // 任务在等Answer:这句就是Answer
        if (words.isNotEmpty() && ui.composer == ComposerMode.Answer) {
            act { actions.answerIn(it, goal) }
            return Routed.Sent
        }
        // 只有「没Main model」可以由本Conversations的有效Choose补足；其余前置条件原样保留。
        val check = withConversationMainModel(check)
        // 带Attachments:先Copy进这条会话的Workspace,再派成前台跟着的一件New任务(Files随它Copy进子会话),有None任务在跑都一样;
        // 不走前台时照旧随New任务直接开,任务在跑时不发
        if (ui.attachments.isNotEmpty()) {
            if (desk == null && ui.composer != ComposerMode.Idle) return Routed.NotSent
            return if (sendWithAttachments(goal, ui.attachments, check)) Routed.Importing else Routed.NotSent
        }
        // 只有Quoted", "没写话时不发
        if (words.isEmpty()) return Routed.NotSent
        if (!check.canStartTask) {
            _ui.update { it.copy(blocked = check.blockers) }
            return Routed.NotSent
        }
        val id = ui.conversationId ?: store.newConversation()
        if (ui.conversationId == null) vm.bindPendingMainModel(id)
        val accepted = deliver(id, goal, ui.composer)
        if (!accepted && desk != null && ui.conversationId == null) {
            vm.unbindPendingMainModel(id)
            vm.refreshMainModel()
        }
        return if (accepted) Routed.Sent else Routed.NotSent
    }

    /**
     * Don’t sendNewAttachments的一句 [goal] 交出去(Input框Send和Edit后Resend共用):接了前台交给前台;
     * 不走前台时任务在跑就插给它(不另开),空着时开New任务。[editHistory] 是EditResend时这句Change前的Versions。
     * Resend的 [beforeSend] 在入口确认接得Down这句后才截断旧轮次。
     */
    private fun deliver(
        id: String,
        goal: String,
        composer: ComposerMode,
        editHistory: List<String> = emptyList(),
        beforeSend: (() -> Boolean)? = null,
    ): Boolean {
        val desk = vm.deskFor(id)
        if (desk != null) {
            claim(id)
            return desk.line(id).send(goal, editHistory, beforeSend)
        }
        if (composer == ComposerMode.Busy && beforeSend == null) return steer(id, goal)
        if (composer != ComposerMode.Idle || beforeSend?.invoke() == false) return false
        begin(goal, id, editHistory = editHistory)
        return true
    }

    /**
     * 插话给这条会话正在跑的任务:挂在Running的那一问Down面(先Show「待送达」),交给Server。
     */
    private fun steer(id: String, text: String): Boolean {
        if (liveIndex !in _ui.value.exchanges.indices) return false
        val note = SteerNote(java.util.UUID.randomUUID().toString(), text, SteerState.Pending)
        _ui.update { ui ->
            if (liveIndex !in ui.exchanges.indices) return@update ui
            val exchanges = ui.exchanges.toMutableList()
            exchanges[liveIndex] = exchanges[liveIndex].let { it.copy(steers = it.steers + note) }
            ui.copy(exchanges = exchanges)
        }
        actions.steer(id, note.id, text)
        return true
    }

    /** Send去了:清掉Input框里这句话和Quoted;系统Share的草稿NoneAttachments就整份丢掉,有Attachments只清Text。 */
    private fun clearSent(ui: ChatUi, text: String) {
        val shared = ui.sharedDraft
        if (shared != null) {
            if (shared.attachments.isEmpty()) {
                vm.drafting.discardSharedDraft(shared)
            } else {
                val textCleared = shared.copy(text = " ")
                sharedDrafts?.save(textCleared)
                _ui.update { if (it.sharedDraft == shared) it.copy(sharedDraft = textCleared) else it }
            }
        }
        _ui.update {
            it.copy(input = if (it.input == text) " " else it.input, quote = null)
        }
    }

    /** 这个Conversations的编号定Down来了:绑Up草稿时选的Project,告诉Floating capsule此刻在这个Conversations(New开的Conversations到这一刻才有编号)。 */
    private fun claim(id: String) {
        val boundProject = (_ui.value.projectId ?: store.projectId(id))?.takeIf { projectStore == null || projectStore.get(it) != null }
        if (boundProject != null && store.projectId(id) != boundProject) {
            runCatching { store.setProject(id, boundProject) }
        }
        workspaceResolver?.setDraftProject(id, null)
        session.markCurrent(CurrentChat.Open(id))
    }

    /**
     * 带着AttachmentsSend去:先把AttachmentsCopy进Conversation workspaces的 inbox/(期间Input框Up方Show正在Add),
     * AllCopyOK后,把每个Attachments写成一行「Attachments:<路径>(<LargeSmall>)」接在话后面,交给前台派成一件New任务
     * (见 [DeskChatOps.sendFiles]);没接前台时照旧在这条会话里Start。
     * 有Attachments没收Down时保留草稿并列出Error项,由UserRetryorRemove后再Send。
     * Copy期间Use了Conversations", "Conversations被删orFrom了别的任务就不发了,草稿和AttachmentsChoose留着;
     * 凡是CopyOK却没Send去的路,都删掉这次New的副本([ImportResult.discard]),User再发时不会多出一份。
     * Edit后Resend([fromDraft] 为 false)走同一条路:Attachments是这条会话Workspace里已有的Files,不动Input框里的草稿;
     * 它把截掉旧轮次的 [commit] 留给这里:Confirm要发了(Attachments都收Down了", "还在这个Conversations里)才做,Back false 就不发。
     */
    private fun sendWithAttachments(
        text: String,
        items: List<PendingAttachment>,
        check: Prerequisites.Check,
        fromDraft: Boolean = true,
        editHistory: List<String> = emptyList(),
        commit: () -> Boolean = { true },
    ): Boolean {
        if (!check.canStartTask) {
            _ui.update { it.copy(blocked = check.blockers) }
            return false
        }
        val id = session.draftConversation()
        val submitted = _ui.value.draft()
        val serialBefore = sharedDraftSerial
        val importingFileNames = if (fromDraft) submitted.sharedDraft?.attachments?.map { it.fileName }.orEmpty() else emptyList()
        sharedDrafts?.setImporting(importingFileNames, true)
        val importedUris = items.map { it.uri }.distinct()
        importedUris.forEach { uri -> libraryImports[uri] = (libraryImports[uri] ?: 0) + 1 }
        _ui.update { it.copy(importing = true, rejectedAttachments = emptyList(), overLimit = 0) }
        val desk = vm.deskFor(id)
        val preparing = scope.launch(start = if (desk != null) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT) {
            val r = try {
                val workspaceItems = items.filter { it.workspacePath != null }
                val checks = if (workspaceItems.all { it.workspaceConversationId == id }) {
                    branchWorkspace?.checkInboxAttachments(id, workspaceItems.map { it.workspacePath!! }).orEmpty()
                } else emptyList()
                if (workspaceItems.isEmpty()) {
                    importAttachments(id, items.map { it.uri })
                } else if (checks.size != workspaceItems.size || checks.any { it.status != RetryAttachmentStatus.COPIED || it.sizeBytes == null }) {
                    ImportResult(emptyList(), workspaceItems.map { it.name })
                } else {
                    val uris = items.filter { it.workspacePath == null }.map { it.uri }
                    val imported = if (uris.isEmpty()) ImportResult(emptyList(), emptyList()) else importAttachments(id, uris)
                    if (imported.rejected.isNotEmpty()) {
                        imported
                    } else {
                        val checked = checks.iterator()
                        val added = imported.added.iterator()
                        imported.copy(added = items.map { item ->
                            if (item.workspacePath == null) added.next()
                            else checked.next().let { it.path to it.sizeBytes!! }
                        })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ImportResult(emptyList(), items.map { it.name })
            } finally {
                sharedDrafts?.setImporting(importingFileNames, false)
                importedUris.forEach { uri ->
                    val count = (libraryImports[uri] ?: 1) - 1
                    if (count == 0) libraryImports.remove(uri) else libraryImports[uri] = count
                }
                session.updateDraft(id) { it.copy(importing = false) }
                session.releaseUnusedLibraryCopies()
            }
            session.updateDraft(id) { it.copy(importing = false, rejected = r.failures) }
            // 没Send去的每条路都落到 sent = false:草稿留着,删掉这次New的副本
            val sent = run send@{
                if (r.rejected.isNotEmpty()) return@send false
                val goal = withAttachments(text, r.added)
                val now = _ui.value
                if (goal.isEmpty() || now.conversationId != id || id in _deleted.value) return@send false
                // 交给前台时不看有None任务在跑;不走前台时照旧:Copy期间From了别的任务就不发了,草稿和Attachments留着
                if (desk == null && now.composer != ComposerMode.Idle) return@send false
                // Edit后Resend到这里才截掉旧轮次,Edit前Input框里的草稿也在那一步放回来:Current的Attachments等它做完再读
                if (!commit()) return@send false
                val currentAttachments = _ui.value.attachments
                val draftReplaced = !fromDraft || sharedDraftSerial != serialBefore
                val keepNewerAttachments = draftReplaced || currentAttachments != submitted.attachments
                if (desk != null) {
                    if (!keepNewerAttachments) vm.drafting.discardSharedDraft()
                    claim(id)
                    desk.line(id).sendFiles(text, goal, r.added, deskTitle(text, items), editHistory)
                } else {
                    begin(goal, id, clearDraftAttachments = !keepNewerAttachments, editHistory = editHistory)
                }
                vm.flushPendingMainModel(id)
                if (!draftReplaced) vm.drafting.discardSharedDraft()
                _ui.update {
                    it.copy(
                        input = if (!draftReplaced && it.input == submitted.input) " " else it.input,
                        quote = if (!draftReplaced && it.quote == submitted.quote) null else it.quote,
                        attachments = if (keepNewerAttachments) currentAttachments else emptyList(),
                    )
                }
                session.releaseUnusedLibraryCopies()
                true
            }
            if (!sent) r.discard()
        }
        desk?.line(id)?.trackAttachmentImport(preparing)
        return true
    }

    /** 带Attachments那件任务卡片Up的Title:User的话(Don’t sendQuoted);只发了Files时是Files名。 */
    private fun deskTitle(text: String, items: List<PendingAttachment>): String =
        QuoteMessage.words(text).trim().ifBlank { items.joinToString("", "") { it.name } }

    /** 在Conversations [id] 里FromNew任务 [goal]:界面Up加一问一答,交给Server。 */
    private fun begin(
        goal: String,
        id: String,
        clearDraftAttachments: Boolean = true,
        editHistory: List<String> = emptyList(),
    ) {
        lingerJob?.cancel()
        // 真正Start后,草稿Attachments已在Workspace,可以清掉私有暂存副本。
        if (clearDraftAttachments) vm.drafting.discardSharedDraft()
        claim(id)
        // Previous match任务收尾时先撤屏再报Until,这里读到的就是New任务From前的Look;
        // 并行时那是别的Conversations的任务的屏,New任务None yet屏
        // NewMessagesFrom时不能继承Up一次运行的屏；真正建OK本次的屏后由 screenOpen OpenSmall窗。
        screenSeen = false
        pipClosed = false
        _ui.update {
            liveIndex = it.exchanges.size
            val nextAttachments = if (clearDraftAttachments) emptyList() else it.attachments
            it.copy(
                conversationId = id,
                exchanges = it.exchanges + Exchange(
                    goal,
                    emptyList(),
                    ExchangeStatus.Working,
                    live = true,
                    startedAt = clock(),
                    editHistory = editHistory,
                ),
                blocked = null,
                attachments = nextAttachments,
                pip = session.gated(PipUi(visible = true)),
                composer = ComposerMode.Busy,
                // 这一句如果本来在Queue条Up乐观挂着", "Now已经From,就不能再Show一行
                queued = it.queued.filterNot { q -> q.text == goal },
            )
        }
        // Server忙着(别的Conversations的任务在跑)也直接交给它
        actions.start(goal, id)
    }

    /** CurrentNone任务在跑时,把Queue的第一件From(Queue条Up的「Start now」)。 */
    fun startQueued() {
        val id = _ui.value.conversationId ?: return
        actions.drainFollowUps(id)
    }

    /** Cancel一条Not started yet的持久Queue;已经轮到了Back false。 */
    fun cancelQueued(id: String): Boolean {
        val conversationId = _ui.value.conversationId ?: return false
        if (!actions.cancelFollowUp(conversationId, id)) return false
        _ui.update { it.copy(queued = it.queued.filterNot { q -> q.id == id }) }
        return true
    }

    /**
     * 取回一条Queue:先Cancel,OK才把Text放回Input框(Quoted照旧解析)。带屏幕/页面Mark的只能Cancel,不能Edit。
     */
    fun editQueued(id: String): String? {
        val ui = _ui.value
        if (ui.input.isNotBlank() || ui.quote != null || ui.attachments.isNotEmpty() || ui.importing) return null
        val item = ui.queued.firstOrNull { it.id == id } ?: return null
        if (!editableSteer(item.text)) return null
        if (!cancelQueued(id)) return null
        val parsed = QuoteMessage.parseQuotes(item.text)
        _ui.update { it.copy(input = parsed.words, quote = parsed.quotes) }
        return parsed.words
    }

    fun withdrawSteer(messageId: String): Boolean {
        val ui = _ui.value
        val id = ui.conversationId ?: return false
        val note = ui.exchanges.getOrNull(liveIndex)?.steers?.firstOrNull { it.id == messageId } ?: return false
        if (!note.state.unconsumed || note.remote) return false
        if (!actions.withdrawSteer(id, messageId)) return false
        _ui.update { now -> now.copy(exchanges = now.exchanges.map { ex ->
            ex.copy(steers = ex.steers.map { if (it.id == messageId) it.copy(state = SteerState.Withdrawn) else it })
        }) }
        return true
    }

    fun editSteer(messageId: String): String? {
        val ui = _ui.value
        if (ui.input.isNotBlank() || ui.quote != null || ui.attachments.isNotEmpty() || ui.importing) return null
        val note = ui.exchanges.getOrNull(liveIndex)?.steers?.firstOrNull { it.id == messageId } ?: return null
        if (!editableSteer(note.text) || !withdrawSteer(messageId)) return null
        val parsed = QuoteMessage.parseQuotes(note.text)
        _ui.update { it.copy(input = parsed.words, quote = parsed.quotes) }
        return parsed.words
    }

    fun editBlocked(): Boolean {
        val ui = _ui.value
        val id = ui.conversationId ?: return true
        if (id in activeConversations.value || id in _deleted.value || id in session.deleting) return true
        if (session.busy() || ui.importing || ui.queued.isNotEmpty()) return true
        if (ui.deskTasks.any { it.inProgress } || ui.exchanges.any { it.deskReply != null && it.status == ExchangeStatus.Working }) return true
        return false
    }

    fun editableTurn(key: String): Int? =
        retryableTurn(_ui.value.exchanges, key, editBlocked())

    fun startEditMessage(turnIndex: Int): Boolean {
        if (editBlocked()) return false
        val ui = _ui.value
        if (!canRetryAt(ui.exchanges, turnIndex, false)) return false
        val ex = ui.exchanges[turnIndex]
        val parts = EditableMessageParts.parse(ex.goal)
        val stashed = ui.editing?.stashedDraft ?: ui.draft()
        val hasReply = when (val st = ex.status) {
            is ExchangeStatus.Done -> st.answer.isNotBlank()
            is ExchangeStatus.Failed -> true
            is ExchangeStatus.Cancelled -> st.summary != null
            else -> false
        } || ex.deskReply?.isNotBlank() == true || ex.deskTasks.isNotEmpty()
        val preview = parts.words.ifBlank { parts.quote?.items?.firstOrNull()?.text.orEmpty() }.trim()
        val editing = EditingMessage(
            turnIndex = turnIndex,
            originalGoal = ex.goal,
            previewText = preview,
            hasLaterTurns = turnIndex < ui.exchanges.lastIndex,
            hasReply = hasReply,
            hasNonTextPayload = parts.hasNonTextPayload,
            stashedDraft = stashed,
        )
        _ui.update {
            it.copy(
                editing = editing,
                input = parts.words,
                quote = parts.quote,
                attachments = emptyList(),
                sharedDraft = null,
                rejectedAttachments = emptyList(),
                overLimit = 0,
                blocked = null,
            )
        }
        return true
    }

    fun cancelEditMessage() {
        val ui = _ui.value
        val editing = ui.editing ?: return
        _ui.update {
            editing.stashedDraft.applyTo(it).copy(editing = null, blocked = null)
        }
    }

    fun hasPendingEditChanges(): Boolean {
        val ui = _ui.value
        val editing = ui.editing ?: return false
        val parts = EditableMessageParts.parse(editing.originalGoal)
        if (!parts.canSave(ui.input)) return false
        return parts.compose(ui.input, ui.quote) != editing.originalGoal
    }

    fun saveEditOnly(): Boolean {
        if (editBlocked()) return false
        val ui = _ui.value
        val id = ui.conversationId ?: return false
        val editing = ui.editing ?: return false
        if (editing.turnIndex !in ui.exchanges.indices) return false
        val parts = EditableMessageParts.parse(editing.originalGoal)
        if (!parts.canSave(ui.input)) return false
        val newGoal = parts.compose(ui.input, ui.quote)
        val changed = newGoal != editing.originalGoal
        if (changed && !store.editTurnUserText(id, editing.turnIndex, newGoal)) {
            return false
        }
        _ui.update { now ->
            val updatedExchanges = if (editing.turnIndex in now.exchanges.indices) {
                now.exchanges.toMutableList().also { list ->
                    val current = list[editing.turnIndex]
                    list[editing.turnIndex] = current.copy(
                        goal = newGoal,
                        edited = current.edited || changed,
                        editHistory = if (changed) (current.editHistory + current.goal).takeLast(ConversationStore.MAX_EDIT_HISTORY) else current.editHistory,
                    )
                }
            } else now.exchanges
            editing.stashedDraft.applyTo(now).copy(
                exchanges = updatedExchanges,
                editing = null,
                blocked = null,
            )
        }
        return true
    }

    /** 气泡Down的「Resend」:把Edit过", "还没Resend的第 [turnIndex] 轮按Now的Look重NewSend去。 */
    fun resendEditedTurn(turnIndex: Int, check: Prerequisites.Check): Boolean {
        val ex = _ui.value.exchanges.getOrNull(turnIndex) ?: return false
        return resend(turnIndex, ex.goal, ex.editHistory, check) { it }
    }

    /** Edit框里点「Save & resend」:ChangeOK话替Use这一轮,丢掉它的Reply和之后的轮次,重NewSend去。 */
    fun saveEditAndResend(check: Prerequisites.Check): Boolean {
        val ui = _ui.value
        val editing = ui.editing ?: return false
        val current = ui.exchanges.getOrNull(editing.turnIndex) ?: return false
        val parts = EditableMessageParts.parse(editing.originalGoal)
        if (!parts.canSave(ui.input)) return false
        val newGoal = parts.compose(ui.input, ui.quote)
        val history = if (newGoal != editing.originalGoal) (current.editHistory + editing.originalGoal).takeLast(ConversationStore.MAX_EDIT_HISTORY)
            else current.editHistory
        return resend(editing.turnIndex, newGoal, history, check) { editing.stashedDraft.applyTo(it) }
    }

    /**
     * 两个Resend入口共用:截掉第 [turnIndex] 轮及以后,再把 [goal] 交给和Input框Send同一套分发([dispatchResend])。
     * 截断跟着分发走:带Attachments时要等Files核对过", "Confirm要发了才截,不然Attachments已经不在Workspace时这一轮和后面的轮次就白删了。
     * Resend后这一轮不再是「Edit过还没Resend」,Change前的Versions [history] 跟着New的一轮留Down。[restore] 放回Edit前的Input框草稿。
     */
    private fun resend(turnIndex: Int, goal: String, history: List<String>, check: Prerequisites.Check, restore: (ChatUi) -> ChatUi): Boolean {
        if (teaching()) {
            onTeachingBlocked()
            return false
        }
        if (editBlocked()) return false
        val ui = _ui.value
        val id = ui.conversationId ?: return false
        if (!canRetryAt(ui.exchanges, turnIndex, false)) return false
        val effectiveCheck = withConversationMainModel(check)
        if (!effectiveCheck.canStartTask) {
            _ui.update { it.copy(blocked = effectiveCheck.blockers) }
            return false
        }
        fun commit(): Boolean {
            if (!store.truncateFrom(id, turnIndex)) return false
            store.carryEditHistory(id, goal, history)
            _ui.update { now ->
                restore(now).copy(exchanges = now.exchanges.take(turnIndex), editing = null, blocked = null)
            }
            vm.flushPendingMainModel(id)
            return true
        }
        return dispatchResend(id, goal, history, effectiveCheck, commit = ::commit)
    }

    /**
     * Resend和Input框Send走同一条分发:原话带着这条会话Workspace里的Attachments时照带AttachmentsSend([sendWithAttachments]:
     * 接了前台时派成带Files的Background任务,FilesCopy进子会话),否则照普通一句([deliver])。
     * 带Attachments时Files要先核对,截掉旧轮次的 [commit] 跟着交给 [sendWithAttachments]:Attachments已经不在Workspace时
     * 这一轮和后面的轮次都留着,不发,停在EditStatus并列出没收Down的Files。
     */
    private fun dispatchResend(id: String, goal: String, history: List<String>, check: Prerequisites.Check, commit: () -> Boolean): Boolean {
        val parts = EditableMessageParts.parse(goal)
        if (parts.files.isEmpty()) return deliver(id, goal, _ui.value.composer, history, beforeSend = commit)
        val items = parts.files.map { (path, _) ->
            PendingAttachment("workspace:$id:$path", path.substringAfterLast('/'), 0L, workspaceConversationId = id, workspacePath = path)
        }
        return sendWithAttachments(parts.withoutFiles(), items, check, fromDraft = false, editHistory = history, commit = commit)
    }

    fun dismissBlocked() = _ui.update { it.copy(blocked = null) }

    /** Stop:任务连同还没交到它手里的插话一起作废(插话不再当成Down一件事)。 */
    fun cancel() {
        _ui.update { ui ->
            val exchanges = ui.exchanges.toMutableList()
            if (liveIndex in exchanges.indices) exchanges[liveIndex] = exchanges[liveIndex].let { ex ->
                ex.copy(steers = ex.steers.map { if (it.state.unconsumed) it.copy(state = SteerState.Cancelled) else it })
            }
            ui.copy(exchanges = exchanges)
        }
        // 这个Conversations在Server里有任务(在跑or排着队)就只停它;None就不发
        act { actions.cancelIn(it) }
    }

    fun resume() = act { actions.resumeIn(it) }

    fun takeOver() = act { actions.takeOverIn(it) }

    fun handBack() = act { actions.handBackIn(it) }

    fun finishedMyself() = act { actions.finishedMyselfIn(it) }

    fun skip() = act { actions.skipIn(it) }

    fun answer(text: String) = act { actions.answerIn(it, text) }

    fun approve(key: Int) = act { actions.approveIn(it, key) }

    fun approveForTask(key: Int) = act { actions.approveForTaskIn(it, key) }

    fun decline(key: Int) = act { actions.declineIn(it, key) }

    /** Apply内的按钮:带Up按Down那一刻屏Up的Conversations,只作用于它的任务,这个ConversationsNone任务就不发。 */
    private inline fun act(scoped: (String) -> Unit) {
        val id = _ui.value.conversationId ?: return
        if (id in activeConversations.value) scoped(id)
    }

    fun expandPip() = _ui.update { if (it.pip.visible) it.copy(pip = it.pip.copy(expanded = true)) else it }

    /** Needs you时点画Medium画:Collapse它,由界面滚到Needs you的那张卡片。 */
    fun attendPip() = collapsePip()

    fun collapsePip() = _ui.update { it.copy(pip = it.pip.copy(expanded = false)) }

    /** User关掉这个任务的Small画面:只留RightDown角的Small按钮,这个任务Until前不再自己浮出来。 */
    fun closePip() {
        if (liveIndex < 0) return
        pipClosed = true
        _ui.update { it.copy(pip = session.gated(it.pip)) }
    }

    /** 点Small按钮:把这个任务的Small画面再Open。 */
    fun reopenPip() {
        pipClosed = false
        _ui.update { it.copy(pip = session.gated(it.pip)) }
    }

    /** 浮层的Sound开关:只发真实Audio动作,方向由任务里的真实Records定,不在界面伪造开关Status。 */
    fun togglePipSound() {
        val id = _ui.value.conversationId ?: return
        actions.togglePipSoundIn(id)
    }
}

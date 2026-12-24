package com.wangzan101.vexia_zovex.chat.ui
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.chat.BranchCopyResult
import com.wangzan101.vexia_zovex.chat.BranchOrigin
import com.wangzan101.vexia_zovex.chat.RetryAttachmentResult
import com.wangzan101.vexia_zovex.chat.RetryAttachmentStatus
import com.wangzan101.vexia_zovex.cap.sandbox.AttachmentFailure
import com.wangzan101.vexia_zovex.cap.sandbox.AttachmentFailureReason
import com.wangzan101.vexia_zovex.core.agent.AttachmentLines
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage

/** 从某一轮分支", "从某一句重New问。 */
internal class ChatBranchOps(private val vm: ChatViewModel, private val session: ChatSession) {
    private val _ui = session._ui
    private val deleted get() = vm.deleted
    private val deleting = session.deleting
    private val _branchCopy = session._branchCopy
    private val store = vm.store
    private val activeConversations = vm.activeConversations
    private val clock = vm.clock
    private val branchWorkspace = vm.branchWorkspace
    private val branchTitle = vm.branchTitle
    private val io = vm.io

    /** 屏Up这个Conversations此刻分不了支:还没存过", "有任务在跑orQueue", "已删or正在删", "Input框正忙。 */
    private fun branchBlocked(): Boolean {
        val ui = _ui.value
        val id = ui.conversationId ?: return true
        // 分支会带走历史里的子任务编号。刚派出时看任务板,切Back to chat还没接Up任务板时看所属Chat。
        if (ui.deskTasks.any { it.inProgress } || id in vm.runningByShown.value) return true
        return id in activeConversations.value || id in deleted.value || id in deleting || session.busy()
    }

    /** Long-pressing的Messages [key] 能「Branch from here」时Back轮次;Menu据此Show,[branchFrom] 用的是同一个判断。 */
    fun branchTurn(key: String): Int? = branchableTurn(_ui.value.exchanges, key, branchBlocked())

    /** Long-pressing的Messages [key] 能「Ask again from here」时Back轮次;Menu据此Show,[branchBefore] 用的是同一个判断。 */
    fun retryTurn(key: String): Int? = retryableTurn(_ui.value.exchanges, key, branchBlocked())

    /** 清掉Up次分支CopyWorkspace的Notes。 */
    fun clearBranchCopy() {
        _branchCopy.value = null
    }

    /**
     * 从CurrentConversations的第 [throughTurn] 轮(0 起,含这一轮)分支:Copy轮次和Title/WebSource,再CopyWorkspace inbox/,OK后切到New chat。
     * BackNew chat编号;[canBranchAt] 不成立(有任务在跑orQueue", "正在删", "Input框正忙", "轮次越界", "这一轮还没Until)orCopyError时为 null。
     * WorkspaceCopy的结果(超过Up限等)放在 [branchCopy] 里,不当作Error。
     */
    suspend fun branchFrom(throughTurn: Int): String? =
        branchInto(throughTurn, afterTurn = true, allowed = ::canBranchAt)

    /**
     * 从CurrentConversations的第 [turn] 条UserMessages「重New问」:Copy这一轮之前的轮次,BackNew chat编号和要预填的Text,不AutomaticSend。
     * 原Messages的Attachments/屏幕不会带进Input框,用 [BranchRetry.needsReattach] 告诉界面Notes重NewAdd。
     * [canRetryAt] 不成立(同 [branchFrom],另加这一轮User的话是空的)orCopyError时为 null。
     */
    suspend fun branchBefore(turn: Int): BranchRetry? {
        val exchanges = _ui.value.exchanges
        val raw = exchanges.getOrNull(turn)?.goal.orEmpty()
        fun attachmentPaths(text: String) = AttachmentLines.parse(QuoteMessage.words(AttachedPage.words(text))).files.map { it.first }
        val paths = attachmentPaths(raw).distinct()
        val historyPaths = exchanges.take(turn.coerceAtLeast(0)).flatMap { attachmentPaths(it.goal) }.filterNot { it in paths }.distinct()
        var copied = emptyList<RetryAttachmentResult>()
        val targetId = branchInto(turn, afterTurn = false, allowed = ::canRetryAt, retryPaths = paths + historyPaths) { copied = it } ?: return null
        val restored = copied.take(paths.size).filter { it.status == RetryAttachmentStatus.COPIED && it.sizeBytes != null }
        val attachments = restored.map {
            PendingAttachment("workspace:$targetId:${it.path}", it.path.substringAfterLast('/'), it.sizeBytes!!,
                workspaceConversationId = targetId, workspacePath = it.path)
        }
        val (accepted, _) = AttachTray.add(emptyList(), attachments)
        val failures = copied.filter { it.status != RetryAttachmentStatus.COPIED || it.sizeBytes == null } +
            restored.drop(accepted.size).map { it.copy(status = RetryAttachmentStatus.OVER_LIMIT) }
        val prefill = retryText(raw)
        session.updateDraft(targetId) {
            it.copy(input = prefill, attachments = accepted,
                rejected = if (_ui.value.conversationId == targetId) emptyList() else failures.map { failure ->
                    AttachmentFailure(failure.path.substringAfterLast('/'), AttachmentFailureReason.IO_ERROR)
                })
        }
        val screen = UserScreenMessage.parse(AttachmentMessage.parse(QuoteMessage.words(AttachedPage.words(raw))).words).hasScreen
        return BranchRetry(targetId, prefill, screen || failures.isNotEmpty(), failures, screenNeedsReattach = screen)
    }

    /**
     * [branchFrom] 和 [branchBefore] 共用:[allowed] 成立时NewConversations,Copy到第 [turn] 轮([afterTurn] 时含这一轮,否则只到它之前)", "
     * Title加后缀", "写分支Source,再CopyWorkspace inbox/,然后切到New chat。BackNew chat编号;不AlloworCopyError为 null,不切走。
     */
    private suspend fun branchInto(
        turn: Int, afterTurn: Boolean, allowed: (List<Exchange>, Int, Boolean) -> Boolean,
        retryPaths: List<String>? = null, onRetryCopied: (List<RetryAttachmentResult>) -> Unit = {},
    ): String? {
        _branchCopy.value = null
        val ui = _ui.value
        val sourceId = ui.conversationId ?: return null
        if (!allowed(ui.exchanges, turn, branchBlocked())) return null
        val targetId = store.newConversation()
        val base = withContext(io) { store.title(sourceId) }?.takeIf { it.isNotBlank() }
            ?: ChatCopy.title(ui.exchanges).ifBlank { tr(R.string.chat_new) }
        val origin = BranchOrigin(sourceId, turn, afterTurn, at = clock())
        var missing = emptyList<String>()
        val created = withContext(io) {
            val title = branchTitle(base)
            val checkActive = { ensureActive() }
            val onMissing: (List<String>) -> Unit = { missing = it }
            if (afterTurn) store.branch(sourceId, targetId, turn, title, origin, checkActive, onMissing)
            else store.branchBefore(sourceId, targetId, turn, title, origin, checkActive, onMissing)
        }
        if (!created) return null
        val copy = if (!retryPaths.isNullOrEmpty()) {
            val failed = retryPaths.map { RetryAttachmentResult(it, RetryAttachmentStatus.FAILED) }
            val results = try {
                branchWorkspace?.copyInboxForRetry(sourceId, targetId, retryPaths) ?: failed
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed }
            onRetryCopied(if (results.map { it.path } == retryPaths) results else failed)
            null
        } else {
            try { branchWorkspace?.copyInbox(sourceId, targetId) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        }
        _branchCopy.value = if (missing.isEmpty()) copy else (copy ?: BranchCopyResult(0)).copy(missingHistoryFiles = missing)
        if (_ui.value.conversationId == sourceId && !branchBlocked()) vm.chats.openConversation(targetId)
        return targetId
    }
}

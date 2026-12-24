package com.wangzan101.vexia_zovex.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext

/**
 * 删掉一个Conversations会连带什么:有None在跑orQueue的任务(会被停掉),绑在它Up面的Scheduled task有几条(会保留),
 * 它是前台Conversations时派活开的子Conversations有几个(会保留,删完回到Conversations列表里)。
 */
data class DeleteImpact(val runningTask: Boolean, val schedules: Int, val keptChildren: Int = 0)

/** 一次批量Delete的进度:一共 [total] 条,已经处理 [done] 条,其Medium [failed] 条没删成。 */
data class DeleteBatch(val total: Int, val done: Int, val failed: Int) {
    /** All处理完了(不论成没成)。 */
    val finished: Boolean get() = done >= total
}

/**
 * 删掉一个Conversations:停掉它在跑", "Queue的任务并等它收尾(收尾时存进的那一轮也在删的范围里),
 * 然后删ConversationsRecords，再Clear它的Workspace(Attachments", "User发来的屏幕", "任务写的Files)。
 * Scheduled task有自己的管理页,不随历史ConversationsDelete;Down次触发会在原Conversations编号Down重New留Down结果。
 * Run records(Run stats用)是全局的,不删。
 */
class ConversationDeleter(
    private val store: ConversationStore,
    /** 有任务在跑orQueue的Conversations。 */
    private val active: StateFlow<List<String>>,
    /** 停掉这个Conversations所有在跑", "Queue的任务。 */
    private val cancelTasks: (conversationId: String) -> Unit,
    /** 绑在这个ConversationsUp的Scheduled task的编号;只用于Delete前Notes,计划本身保留。 */
    private val schedulesOf: (conversationId: String) -> List<String>,
    /** 删掉这个Chat workspaces。 */
    private val deleteWorkspace: suspend (conversationId: String) -> Unit,
    /** 停任务后最多等它收尾这么久;过了照删。 */
    private val stopWaitMs: Long = 15_000,
    /** 读写Scheduled task和ConversationsRecords在哪儿做。 */
    private val io: CoroutineContext = Dispatchers.IO,
    private val forgetRemoteTasks: (String) -> Unit = {},
    private val isSharedWorkspace: (String) -> Boolean = { store.projectId(it) != null },
    private val onDeleted: suspend (String) -> Unit = {},
) {
    fun impact(conversationId: String): DeleteImpact =
        DeleteImpact(conversationId in active.value, runCatching { schedulesOf(conversationId).size }.getOrDefault(0),
            runCatching { store.deskChildren(conversationId).size }.getOrDefault(0))

    suspend fun delete(conversationId: String) {
        if (conversationId in active.value) {
            cancelTasks(conversationId)
            withTimeoutOrNull(stopWaitMs) { active.first { conversationId !in it } }
        }
        val sharedWorkspace = withContext(io) {
            val shared = isSharedWorkspace(conversationId)
            forgetRemoteTasks(conversationId)
            store.delete(conversationId)
            shared
        }
        // Only clean up standalone attachments after history is removed; shared project workspaces stay intact.
        if (!sharedWorkspace) {
            try { deleteWorkspace(conversationId) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
        }
        try { onDeleted(conversationId) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
    }
}

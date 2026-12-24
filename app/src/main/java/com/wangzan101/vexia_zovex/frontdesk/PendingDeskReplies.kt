package com.wangzan101.vexia_zovex.frontdesk

import com.wangzan101.vexia_zovex.chat.ConversationStore
import kotlinx.coroutines.Job
import java.util.concurrent.ConcurrentHashMap

/** 首轮Reply落盘前NoneConversationsFiles。Wait超时不会CancelBackground任务，跟踪到任务真正Until。 */
internal class PendingDeskReplies(private val store: ConversationStore) {
    private val counts = ConcurrentHashMap<Pair<String, Long>, Int>()

    fun track(id: String, epoch: Long, job: Job) {
        val key = id to epoch
        counts.compute(key) { _, n -> (n ?: 0) + 1 }
        job.invokeOnCompletion {
            counts.computeIfPresent(key) { _, n -> if (n == 1) null else n - 1 }
        }
    }

    fun replying(id: String): Boolean = counts.containsKey(id to store.epoch(id))

    // 先看Running task，再查Files，避免恰OK在两次检查间落盘并Until时漏掉。
    fun available(id: String): Boolean = replying(id) || store.exists(id)
}

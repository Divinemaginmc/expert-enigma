package com.wangzan101.vexia_zovex.channel

import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.RunDeliveryIds
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * Remote渠道里任务登记时发的「Thinking」占位。结果和提问另发一条NewMessages(Change旧Messages不推送Notifications,
 * 也会排在Medium途的进展", "ImagesUp面),Send后把这件任务的占位删掉。按任务([RunDeliveryIds])而不是Conversations记,
 * 同一Conversations里Queue的几件任务各删各的;结果Send即清掉这件任务的Records。[T] 是渠道自己的Messages编号。
 */
class ChannelPlaceholders<T : Any> {
    private val byRun = ConcurrentHashMap<String, T>()

    /** [delivery] 刚以 [messageId] Send;是登记确认时Remember。 */
    fun sent(delivery: Delivery, messageId: T?) {
        if (messageId == null || !RunDeliveryIds.isAccepted(delivery)) return
        RunDeliveryIds.runKey(delivery)?.let { byRun[it] = messageId }
    }

    /** 结果or提问已作为NewMessagesSend:删掉这件任务的占位,删不掉就留着。 */
    suspend fun retire(delivery: Delivery, delete: suspend (T) -> Unit) {
        if (delivery !is Delivery.Result && delivery !is Delivery.Ask) return
        val id = RunDeliveryIds.runKey(delivery)?.let(byRun::remove) ?: return
        try {
            delete(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
}

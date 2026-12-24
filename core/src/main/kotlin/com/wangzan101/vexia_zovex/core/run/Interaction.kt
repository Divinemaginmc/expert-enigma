package com.wangzan101.vexia_zovex.core.run

/** 提问从 AgentLoop Send，由Current渠道负责送达；答案仍只从 RunInbox 回来。 */
interface Interaction {
    suspend fun publish(ask: Delivery.Ask): DeliveryState
    fun resolved(askId: String)
    /** 提问发到机主的Messaging channels(不是PhoneUp的卡片):不在Phone旁的任务(Scheduled)也能经它问机主。 */
    val remote: Boolean get() = false
}

/** Today的界面与Notifications由 App Status订阅Show，发布即视作可见。 */
object LocalInteraction : Interaction {
    override suspend fun publish(ask: Delivery.Ask) = DeliveryState.Delivered
    override fun resolved(askId: String) = Unit
}

class ChannelInteraction(
    private val outbox: Outbox,
    private val channel: Channel,
    private val peer: ChannelPeer,
    /** 发问的任务([RunDeliveryIds]);带Up后渠道能把提问和这件任务的OtherMessages对Up。 */
    private val runKey: String? = null,
    override val remote: Boolean = false,
    /** 确认类提问在渠道里怎么Speak(告诉机主回「1」Approve);为 null 时原样发。 */
    private val confirmText: ((String) -> String)? = null,
) : Interaction {
    override suspend fun publish(ask: Delivery.Ask): DeliveryState {
        val worded = if (ask.kind == Delivery.Ask.Kind.Confirm && confirmText != null) ask.copy(text = confirmText.invoke(ask.text)) else ask
        return outbox.deliver(channel, peer, if (runKey == null) worded else worded.copy(id = RunDeliveryIds.ask(runKey, worded.id))).state
    }
    override fun resolved(askId: String) = Unit
}

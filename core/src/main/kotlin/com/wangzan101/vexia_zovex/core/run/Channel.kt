package com.wangzan101.vexia_zovex.core.run

import com.wangzan101.vexia_zovex.core.action.ConfirmChoice
import kotlinx.serialization.Serializable

/**
 * 渠道里的一方。私聊:[peerId] 是Other party", "[threadId] 是这段Conversations。
 * 群聊里 @Vexia Zovex 的一轮:[group] 是群(频道)的 id,Reply发到那里;[peerId] 是发言人;[threadId] 按「群 + 发言人」分开,
 * 每个人的任务", "提问", "Stop各在各的Conversations里,别人的Messages答不了", "停不了", "也Cancel不了另一个人的。私聊时 [group] 为 null。
 */
@Serializable
data class ChannelPeer(
    val channelId: String,
    val peerId: String,
    val threadId: String,
    val group: String? = null,
    /**
     * 群Messages触发任务时Confirm的ReplyLocation:Slack Messages列 ts or Discord 原Messages id。只属于这一次Reply,不是「Other party是谁」的一部分:
     * 长期Remember", "以后反复用的地方(Scheduled计划等)存 [withoutReplyReference],不然以后每次都回到当初那条MessagesDown面。
     */
    val replyReference: String? = null,
) {
    /** 只剩「Other party是谁", "在哪段Conversations」:长期Remember这一方", "or比较是不是同一方时用。 */
    fun withoutReplyReference(): ChannelPeer = if (replyReference == null) this else copy(replyReference = null)
}

sealed interface Delivery {
    val id: String
    val threadId: String

    data class Ask(
        override val id: String, override val threadId: String, val askId: String,
        val kind: Kind, val text: String,
    ) : Delivery {
        enum class Kind { Input, Confirm, Takeover }
    }

    data class Result(
        override val id: String, override val threadId: String, val text: String,
        val restored: Boolean = false, val title: String = "Vexia Zovex Task results",
    ) : Delivery
    /** A file explicitly exported by this task; hosts resolve the opaque URI, never a model-supplied path. */
    data class Image(
        override val id: String, override val threadId: String,
        val uri: String, val name: String, val size: Long, val sha256: String? = null,
    ) : Delivery
    data class Progress(override val id: String, override val threadId: String, val text: String) : Delivery
    data class Notice(override val id: String, override val threadId: String, val text: String) : Delivery
}

/**
 * 属于某个任务的送达编号:登记确认 `accepted:<任务>`", "结果 `result:<任务>`(条件没满足时 `condition:<任务>`)", "
 * 渠道里的提问 `ask:<任务>:<编号>`。渠道据此把同一任务的几条Messages对Up,不按Conversations猜。
 */
object RunDeliveryIds {
    fun accepted(runKey: String) = "accepted:$runKey"
    fun result(runKey: String) = "result:$runKey"
    fun condition(runKey: String) = "condition:$runKey"
    fun ask(runKey: String, id: String) = "ask:$runKey:$id"

    /** 这条送达所属任务的编号;不属于某个任务(or编号不是Up面的Look)时为 null。 */
    fun runKey(delivery: Delivery): String? {
        val prefixes = when (delivery) {
            is Delivery.Notice -> listOf("accepted:")
            is Delivery.Result -> listOf("result:", "condition:")
            is Delivery.Ask -> listOf("ask:")
            is Delivery.Image, is Delivery.Progress -> return null
        }
        val prefix = prefixes.firstOrNull { delivery.id.startsWith(it) } ?: return null
        return delivery.id.removePrefix(prefix).substringBefore(':').ifEmpty { null }
    }

    /** 登记确认(任务的「Thinking」占位)。 */
    fun isAccepted(delivery: Delivery) = delivery is Delivery.Notice && runKey(delivery) != null
}

sealed interface ChannelInput {
    val peer: ChannelPeer
    data class Text(
        override val peer: ChannelPeer, val messageId: String, val text: String, val replyToAskId: String? = null,
        val requireMatchingAsk: Boolean = false,
    ) : ChannelInput
    data class Confirm(override val peer: ChannelPeer, val askId: String, val choice: ConfirmChoice) : ChannelInput
    data class Stop(override val peer: ChannelPeer, val runId: RunId) : ChannelInput
}

fun interface ChannelInputSink { suspend fun receive(input: ChannelInput) }

enum class SendOutcome { Delivered, Failed, Uncertain }

/** 渠道的Server端明确回了「不收」(API type报错", "鉴权Error):Messages肯定没Send去。各渠道的API type异常实现它。 */
interface ChannelRejection

/**
 * Send时抛出的异常算哪种结局,所有渠道共用:Server端明确拒了([ChannelRejection])算Error;
 * 别的 IO 异常(Offline", "超时", "读响应Error", "HTTP Status不对)不知道Other party收没收到,算不Confirm;其余(本地Error)算Error。
 * Cancel照常抛出。
 */
fun sendOutcomeOf(e: Throwable): SendOutcome = when (e) {
    is kotlinx.coroutines.CancellationException -> throw e
    is ChannelRejection -> SendOutcome.Failed
    is java.io.IOException -> SendOutcome.Uncertain
    else -> SendOutcome.Failed
}

/** 渠道负责收发，不决定谁是主人", "谁能批准。 */
interface Channel {
    val id: String
    val supportsImages: Boolean get() = false
    /** 能在这个渠道里AnswerPay确认(只有Pay要问,只在PhoneUpApprove)。 */
    val confirms: Boolean
    fun isAlive(peer: ChannelPeer): Boolean = true
    fun start(sink: ChannelInputSink): AutoCloseable
    /** 入站Messages已持久化为任务后确认；NonePending账本的渠道None需实现。 */
    fun acknowledge(messageId: String) = Unit
    suspend fun send(peer: ChannelPeer, delivery: Delivery): SendOutcome
}

/** Pairing不等于主人；只有已绑定的 peer 才能给 Run 发Messages。 */
interface OwnerIdentity {
    fun isOwner(peer: ChannelPeer): Boolean
}

class MemoryOwnerIdentity : OwnerIdentity {
    private val owners = mutableSetOf<Pair<String, String>>()
    @Synchronized fun bind(peer: ChannelPeer) { owners += peer.channelId to peer.peerId }
    @Synchronized fun unbind(peer: ChannelPeer) { owners -= peer.channelId to peer.peerId }
    @Synchronized override fun isOwner(peer: ChannelPeer): Boolean = peer.channelId to peer.peerId in owners
}

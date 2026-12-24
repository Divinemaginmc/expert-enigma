package com.wangzan101.vexia_zovex.discord

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.channel.ChannelGroupMentions
import com.wangzan101.vexia_zovex.channel.ChannelInbox
import com.wangzan101.vexia_zovex.channel.ChannelPlaceholders
import com.wangzan101.vexia_zovex.channel.PendingChannelMessage
import com.wangzan101.vexia_zovex.core.agent.AttachmentLines
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordApi
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordMessage
import com.wangzan101.vexia_zovex.core.run.ChannelPairing
import com.wangzan101.vexia_zovex.core.run.Channel
import com.wangzan101.vexia_zovex.core.run.ChannelInputSink
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.SendOutcome
import com.wangzan101.vexia_zovex.core.run.sendOutcomeOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Discord Bot渠道:私信只收主人的;Server器频道里只收 @Vexia Zovex 的Messages,而且要群聊开关让收([DiscordStore.groups])。
 * 收件规则(提问编号", "Stop", "Images收不Down来)走共用的 [ChannelInbox],和WeChat", "Telegram 一致。
 */
class DiscordChannel(
    private val api: DiscordApi,
    private val store: DiscordStore,
    private val images: DiscordImages,
    private val imageDownloadLimit: () -> Long,
    private val imageFailureText: () -> String,
    activeAsk: (String) -> Delivery.Ask? = { null },
    reportImageFailure: (suspend (ChannelPeer, Delivery.Notice) -> Unit)? = null,
) : Channel {

    override val id: String = ID
    override val supportsImages: Boolean = true
    override val confirms: Boolean = false
    @Volatile private var sink: ChannelInputSink? = null
    private val placeholders = ChannelPlaceholders<String>()
    private val inbox = ChannelInbox(ID, activeAsk) { peer, notice ->
        reportImageFailure?.invoke(peer, notice) ?: send(peer, notice)
    }

    override fun isAlive(peer: ChannelPeer): Boolean = store.accepts(peer)

    override fun start(sink: ChannelInputSink): AutoCloseable {
        this.sink = sink
        return AutoCloseable { if (this.sink === sink) this.sink = null }
    }

    override fun acknowledge(messageId: String) = store.acknowledge(messageId)

    override suspend fun send(peer: ChannelPeer, delivery: Delivery): SendOutcome {
        if (!store.accepts(peer)) return SendOutcome.Failed
        val account = store.current() ?: return SendOutcome.Failed

        return withContext(Dispatchers.IO) {
            try {
                val replyTo = peer.replyReference ?: store.lastSource(peer)
                when (delivery) {
                    is Delivery.Image -> {
                        if (!images.verify(peer, delivery)) {
                            VexiaZovexLog.w(TAG, "Skipping unverified outbound Discord image: ${delivery.uri}")
                            return@withContext SendOutcome.Failed
                        }
                        // 本地读图Error:肯定没Send去
                        val bytes = try { images.read(peer, delivery) } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            VexiaZovexLog.w(TAG, "Failed to read outbound Discord image", e)
                            return@withContext SendOutcome.Failed
                        }
                        val fileName = delivery.name.ifBlank { delivery.uri.substringAfterLast('/') }.ifBlank { "image.jpg" }
                        // 和Text落在同一处:频道里那一轮的Images也Quoted @Vexia Zovex 的那条
                        api.sendPhoto(account.botToken, targetOf(peer), bytes, fileName, replyToMessageId = replyTo)
                    }

                    is Delivery.Progress -> {
                        runCatching { api.sendTyping(account.botToken, targetOf(peer)) }
                        sendText(account, peer, delivery.text, replyTo)
                    }

                    is Delivery.Result -> sendText(account, peer, delivery.text, replyTo)
                    is Delivery.Ask -> sendText(account, peer, delivery.text, replyTo)
                    is Delivery.Notice -> placeholders.sent(delivery, sendText(account, peer, delivery.text, replyTo))
                }
                placeholders.retire(delivery) { api.deleteMessage(account.botToken, targetOf(peer), it) }
                SendOutcome.Delivered
            } catch (e: Exception) {
                sendOutcomeOf(e).also { VexiaZovexLog.w(TAG, "Discord delivery send $it", e) }
            }
        }
    }

    private suspend fun sendText(account: DiscordAccount, peer: ChannelPeer, text: String, replyTo: String?): String? {
        val body = text.trim()
        if (body.isEmpty()) return null
        return api.sendMessage(account.botToken, targetOf(peer), body, replyTo)
    }

    /** 发到哪个 Discord 频道:群里那一轮回到那个Server器频道,私聊回到私信频道。 */
    private fun targetOf(peer: ChannelPeer): String = peer.group ?: peer.threadId

    /**
     * 网关收到的一条Messages。没From接收(还没登记到网关)时不处理,也不Mark,留给重连后的补发。
     * Server器频道里没 @Vexia Zovex", "or开关不让收的Messages直接Ignore:不落盘", "不确认", "不回话。
     */
    suspend fun handleIncoming(message: DiscordMessage) {
        val input = sink ?: return
        if (message.author.bot) return
        val peer: ChannelPeer
        val body: String
        if (message.guildId == null) {
            if (!store.isOwner(message.author.id, message.channelId)) return
            peer = ChannelPeer(ID, message.author.id, message.channelId)
            body = message.content.trim()
        } else {
            val account = store.current() ?: return
            body = ChannelGroupMentions.extractUserIdMention(message.content, account.botUserId) ?: return
            peer = store.groups.peer(ID, message.author.id, message.channelId)?.copy(replyReference = message.id) ?: return
            if (ChannelGroupMentions.isBareMention(body, hasAttachments = message.attachments.isNotEmpty(),
                    quotesMessage = message.referencedMessage != null)) return
        }
        if (!store.accepts(peer) || store.hasMessage(message.id)) return

        val text = composePromptText(message, body)
        val hasImages = message.imageAttachments().isNotEmpty()
        if (ChannelPairing.isPairingCommand(body)) {
            store.acknowledge(message.id)
            return
        }
        store.rememberSource(peer, message.id)

        val askId = inbox.inputAskId(peer.threadId)
        val ownImages = message.attachments.any { it.isImage() }
        val (unsupported, alsoNotice) = inbox.verdict(text,
            ownImages = ownImages,
            // Reply的那条带着收不了的Attachments(Files", "Voice……)时,Attachments进不了任务:这条Messages自己没带图,就和它自己带了收不了的Attachments一样回Notes,
            // 不丢DownAttachments按那句话起任务(#1535 给WeChat修的同一形态)。自己带了图时Images本身就是Content,照常起任务
            otherAttachments = message.attachments.any { !it.isImage() } ||
                (!ownImages && message.referencedMessage?.attachments.orEmpty().any { !it.isImage() }),
            quotedImages = message.referencedMessage?.attachments.orEmpty().any { it.isImage() })
        val pending = (if (unsupported) {
            store.journal(message.id, peer, inbox.unsupportedText(), noticeOnly = true)
        } else if (!hasImages) {
            store.journal(
                message.id, peer, text,
                replyToAskId = inbox.textReplyTo(askId, text, quotesMessage = message.referencedMessage != null),
                requireMatchingAsk = false,
            )
        } else {
            try {
                val saved = images.saveIncoming(message, peer, imageDownloadLimit())
                if (saved.isEmpty()) throw IOException("No Discord image could be saved")
                if (askId != null && inbox.inputAskId(peer.threadId) != askId) {
                    // 收图期间提问Use了:这条不再是那个提问的Answer,只Accept it
                    store.acknowledge(message.id)
                    return
                }
                store.journal(
                    message.id, peer, AttachmentLines.composeBytes(text, saved.map { it.workspacePath to it.bytes }),
                    replyToAskId = askId,
                    requireMatchingAsk = askId != null,
                    alsoNotice = alsoNotice,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                store.journal(message.id, peer, imageFailureText(), noticeOnly = true)
            }
        }) ?: return
        dispatch(pending, input)
    }

    /**
     * 重连后补收离线期间漏掉的主人Messages:取Up次收过的那条之后的私信历史,
     * 走和RealtimeMessages同一个入口([handleIncoming]),按Messages编号去重。
     */
    suspend fun catchUp() {
        sink ?: return
        val account = store.current()?.takeIf { it.enabled } ?: return
        val after = store.catchUpCursor() ?: return
        for (message in api.messagesAfter(account.botToken, account.dmChannelId, after)) handleIncoming(message)
    }

    /** 连Up(or续Up)网关后,把Up次没确认的Messages再交一遍。 */
    suspend fun replayPending() {
        val input = sink ?: return
        for (pending in store.pending()) {
            if (!store.accepts(pending.peer)) {
                store.acknowledge(pending.messageId)
                continue
            }
            dispatch(pending, input)
        }
    }

    private suspend fun dispatch(pending: PendingChannelMessage, input: ChannelInputSink) =
        inbox.dispatch(pending, input, acknowledge = { store.acknowledge(pending.messageId) })

    /** Server器频道里的 [body] 是去掉 @Vexia Zovex 之后的那段。 */
    private fun composePromptText(message: DiscordMessage, body: String = message.content.trim()): String {
        val quoted = message.referencedMessage?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return body
        return if (body.isEmpty()) quoted else "> $quoted\n\n$body"
    }

    companion object {
        const val ID = "discord"
        private const val TAG = "DiscordChannel"
    }
}

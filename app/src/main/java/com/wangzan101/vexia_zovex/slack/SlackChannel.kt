package com.wangzan101.vexia_zovex.slack

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.channel.ChannelGroupMentions
import com.wangzan101.vexia_zovex.channel.ChannelInbox
import com.wangzan101.vexia_zovex.channel.ChannelPlaceholders
import com.wangzan101.vexia_zovex.channel.PendingChannelMessage
import com.wangzan101.vexia_zovex.core.agent.AttachmentLines
import com.wangzan101.vexia_zovex.core.cap.slack.SLACK_MENTION
import com.wangzan101.vexia_zovex.core.cap.slack.SlackApi
import com.wangzan101.vexia_zovex.core.cap.slack.SlackApiException
import com.wangzan101.vexia_zovex.core.cap.slack.SlackAuthException
import com.wangzan101.vexia_zovex.core.cap.slack.SlackHistoryBatch
import com.wangzan101.vexia_zovex.core.cap.slack.SlackMessage
import com.wangzan101.vexia_zovex.core.cap.slack.slackTsAfter
import com.wangzan101.vexia_zovex.core.run.ChannelPairing
import com.wangzan101.vexia_zovex.core.run.Channel
import com.wangzan101.vexia_zovex.core.run.ChannelInputSink
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.SendOutcome
import com.wangzan101.vexia_zovex.core.run.sendOutcomeOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Slack 渠道:私信只收主人在和Apply的私信里发的Messages;频道里只收 @Vexia Zovex 的Messages(app_mention),而且要群聊开关让收
 * ([SlackStore.groups])。收件规则(提问编号", "Stop", "Images收不Down来)走共用的 [ChannelInbox],和WeChat", "Telegram", "Discord 一致。
 */
class SlackChannel(
    private val api: SlackApi,
    private val store: SlackStore,
    private val images: SlackImages,
    private val imageDownloadLimit: () -> Long,
    private val imageFailureText: () -> String,
    private val activeAsk: (String) -> Delivery.Ask? = { null },
    reportImageFailure: (suspend (ChannelPeer, Delivery.Notice) -> Unit)? = null,
) : Channel {

    override val id: String = ID
    override val supportsImages: Boolean = true
    override val confirms: Boolean = false
    @Volatile private var sink: ChannelInputSink? = null
    private val inboxLock = Mutex()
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
                val threadTs = peer.replyReference ?: store.lastThread(peer)
                when (delivery) {
                    is Delivery.Image -> {
                        if (!images.verify(peer, delivery)) {
                            VexiaZovexLog.w(TAG, "Skipping unverified outbound Slack image: ${delivery.uri}")
                            return@withContext SendOutcome.Failed
                        }
                        // 本地读图Error:肯定没Send去
                        val bytes = try { images.read(peer, delivery) } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            VexiaZovexLog.w(TAG, "Failed to read outbound Slack image", e)
                            return@withContext SendOutcome.Failed
                        }
                        val fileName = delivery.name.ifBlank { delivery.uri.substringAfterLast('/') }.ifBlank { "image.jpg" }
                        // 和Text落在同一处:频道里那一轮的Images也挂进Messages列
                        api.uploadImage(account.botToken, targetOf(peer), bytes, fileName, threadTs = threadTs)
                    }

                    is Delivery.Result -> sendText(account, peer, delivery.text, threadTs)
                    is Delivery.Ask -> {
                        val sentTs = sendText(account, peer, delivery.text, threadTs)
                        if (peer.group == null) {
                            val askThread = threadTs?.takeIf { it.isNotBlank() } ?: sentTs
                            if (!askThread.isNullOrBlank()) store.recordDmAskThread(delivery.askId, askThread, account)
                        }
                    }
                    is Delivery.Progress -> sendText(account, peer, delivery.text, threadTs)
                    is Delivery.Notice -> placeholders.sent(delivery, sendText(account, peer, delivery.text, threadTs))
                }
                placeholders.retire(delivery) { api.deleteMessage(account.botToken, targetOf(peer), it) }
                SendOutcome.Delivered
            } catch (e: Exception) {
                sendOutcomeOf(e).also { VexiaZovexLog.w(TAG, "Slack delivery send $it", e) }
            }
        }
    }

    private suspend fun sendText(account: SlackAccount, peer: ChannelPeer, text: String, threadTs: String?): String? {
        val body = text.trim()
        if (body.isEmpty()) return null
        return api.postMessage(account.botToken, targetOf(peer), body, threadTs)
    }

    /** 发到哪个 Slack 会话:群里那一轮回到那个频道(挂在 @Vexia Zovex 那条Messages的Messages列里),私聊回到私信。 */
    private fun targetOf(peer: ChannelPeer): String = peer.group ?: peer.threadId

    /**
     * 这条Messages是谁", "在哪Speak的,以及要办的事(频道里去掉 @Vexia Zovex 之后的那段)。私信要是主人的;
     * 频道里要 @ 到 Vexia Zovex", "开关让收,还得带了点东西(只 @ 一Down不算)。都不是时为 null,这条什么也不做。
     */
    private fun addressed(message: SlackMessage, account: SlackAccount): Pair<ChannelPeer, String>? = when (message.channelType) {
        "im" -> ChannelPeer(ID, message.userId, message.channelId) to message.text.trim()
        SLACK_MENTION -> ChannelGroupMentions.extractUserIdMention(message.text, account.botUserId)
            ?.takeUnless { ChannelGroupMentions.isBareMention(it, hasAttachments = message.files.isNotEmpty(), quotesMessage = false) }
            ?.let { body ->
                val reply = message.threadTs?.takeIf { it.isNotBlank() } ?: message.ts.takeIf { it.isNotBlank() }
                store.groups.peer(ID, message.userId, message.channelId)?.copy(replyReference = reply)?.let { it to body }
            }
        else -> null
    }

    /** 只Verify和落盘，OKBack后 Socket 才确认。Download和投递留给收件协程。 */
    internal fun stageIncoming(message: SlackMessage, account: SlackAccount) {
        if (message.userId == account.botUserId) return
        val (peer, text) = addressed(message, account) ?: return
        if (store.current() != account || !store.accepts(peer)) return
        if (ChannelPairing.isPairingCommand(text)) return
        checkNotNull(sink) { "Slack inbox is not registered" }
        store.stage(SlackIncoming(message, inbox.inputAskId(peer.threadId)), peer, account)
    }

    /**
     * 重连后补收离线期间漏掉的主人私信和相关Messages列Reply:
     * - 有顶层游标时先按游标取 `conversations.history`,收集顶层私信以及这段历史里已有Reply的Messages列;
     * - 若Current有未Until的私信追问orRecent一次私信本身在Messages列里,且对应父Messages未出Now本次历史里,
     *   再补查该Messages列的 `conversations.replies`(单次重连最多查 [MAX_CATCHUP_THREADS] 个Messages列);
     * - 顶层私信与Messages列Reply合并按 ts 去重并从旧到New交回 [stageIncoming],保持先后顺序与Realtime事件一致。
     */
    internal suspend fun catchUp(account: SlackAccount, state: SlackCatchUpState = store.catchUpState(account)) {
        val after = state.dmCursor
        val activeAskId = activeAsk(account.dmChannelId)
            ?.takeIf { it.kind == Delivery.Ask.Kind.Input || it.kind == Delivery.Ask.Kind.Confirm }
            ?.askId
        val askThreadTs = store.askThread(activeAskId) ?: state.askThread(activeAskId)
        val lastDmThread = state.lastDmThread
        if (after == null && askThreadTs == null && lastDmThread == null) return

        val collected = linkedMapOf<String, SlackMessage>()
        val history = if (after != null) {
            api.historyAfterWithThreads(account.botToken, account.dmChannelId, after)
        } else {
            SlackHistoryBatch(emptyList())
        }
        for (message in history.messages) {
            if (message.ts.isNotBlank() && message.ts !in collected) collected[message.ts] = message
        }

        val threadsToFetch = linkedSetOf<String>()
        fun addTrackedThread(threadTs: String?) {
            if (threadTs.isNullOrBlank()) return
            // 父Messages已在本次 conversations.history 里Back时,直接按其Reply元Data判断,没NewReply不多发一次请求
            if (threadTs in history.inspectedParentTs) {
                val latestReply = history.activeThreads[threadTs] ?: return
                if (hasNewerReply(threadTs, latestReply, state)) threadsToFetch += threadTs
            } else {
                threadsToFetch += threadTs
            }
        }

        addTrackedThread(askThreadTs)
        addTrackedThread(lastDmThread)
        val historyThreads = history.activeThreads.entries
            .filter { (threadTs, latestReply) -> hasNewerReply(threadTs, latestReply, state) }
            .sortedByDescending { it.value.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO }
        for ((threadTs, _) in historyThreads) {
            if (threadsToFetch.size >= MAX_CATCHUP_THREADS) break
            threadsToFetch += threadTs
        }

        val checkedThreads = hashSetOf<String>()
        var foundAskThreadReply = false
        for (threadTs in threadsToFetch) {
            if (checkedThreads.size >= MAX_CATCHUP_THREADS) break
            checkedThreads += threadTs
            val added = fetchThreadReplies(account, threadTs, threadOldest(threadTs, state), collected)
            if (threadTs == askThreadTs && added > 0) foundAskThreadReply = true
        }

        // 追问正开着且追问列本身没收到NewReply:User也可能直接点自己Up一条顶层私信开了Messages列Reply(oldest 不含该条自身)
        if (!foundAskThreadReply && activeAskId != null && after != null &&
            checkedThreads.size < MAX_CATCHUP_THREADS &&
            after !in checkedThreads && after !in history.inspectedParentTs
        ) {
            checkedThreads += after
            fetchThreadReplies(account, after, threadOldest(after, state), collected)
        }

        for (message in collected.values.sortedBy { it.ts.toBigDecimalOrNull() }) {
            stageIncoming(message, account)
        }
    }

    private fun threadOldest(threadTs: String, state: SlackCatchUpState): String {
        val base = state.threadCursor(threadTs) ?: state.dmCursor ?: threadTs
        return if (slackTsAfter(threadTs, base)) threadTs else base
    }

    private fun hasNewerReply(threadTs: String, latestReply: String, state: SlackCatchUpState): Boolean {
        if (latestReply.isBlank()) return true
        return slackTsAfter(latestReply, threadOldest(threadTs, state))
    }

    private suspend fun fetchThreadReplies(
        account: SlackAccount,
        threadTs: String,
        oldestTs: String,
        collected: MutableMap<String, SlackMessage>,
    ): Int {
        return try {
            var added = 0
            for (reply in api.repliesAfter(account.botToken, account.dmChannelId, threadTs, oldestTs)) {
                if (reply.ts.isNotBlank() && reply.ts !in collected) {
                    collected[reply.ts] = reply
                    added++
                }
            }
            added
        } catch (e: CancellationException) {
            throw e
        } catch (e: SlackAuthException) {
            throw e
        } catch (e: SlackApiException) {
            if (e.errorCode in MISSING_THREAD_ERRORS) store.clearStaleThread(threadTs, account)
            VexiaZovexLog.w(TAG, "Slack thread catch-up failed for $threadTs: ${e.errorCode}", e)
            0
        } catch (e: Exception) {
            VexiaZovexLog.w(TAG, "Slack thread catch-up failed for $threadTs", e)
            0
        }
    }

    /** 连Up后先重投未确认的Messages，再处理还没DownloadAttachments的事件；网络切Use时两个收件协程串行。 */
    internal suspend fun drainIncoming(account: SlackAccount, replayPending: Boolean = false) = inboxLock.withLock {
        val input = sink ?: return@withLock
        if (replayPending) {
            for (pending in store.pending()) {
                if (!current(account, input)) return@withLock
                if (store.accepts(pending.peer)) dispatch(pending, input)
                else store.acknowledge(pending.messageId)
            }
        }
        for (incoming in store.incoming()) {
            if (!current(account, input)) return@withLock
            finishIncoming(incoming, account, input)
        }
    }

    private suspend fun finishIncoming(incoming: SlackIncoming, account: SlackAccount, input: ChannelInputSink) {
        val message = incoming.message
        val (peer, text) = addressed(message, account)?.takeIf { store.accepts(it.first) } ?: run {
            store.discard(incoming, account)
            return
        }
        val askId = incoming.askId
        val hasImages = message.files.any { it.isImage() }
        // Slack 的事件Don’t send被QuotedMessages的Files,NoneQuoted里的图可算
        val (unsupported, alsoNotice) = inbox.verdict(text, ownImages = hasImages, otherAttachments = message.files.any { !it.isImage() })
        val pending = if (unsupported) {
            PendingChannelMessage(message.eventId, peer, inbox.unsupportedText(), noticeOnly = true)
        } else if (!hasImages) {
            PendingChannelMessage(
                message.eventId, peer, text,
                // 在Messages列里Reply,相当于Quoted了那一列的Messages
                replyToAskId = inbox.textReplyTo(askId, text, quotesMessage = message.threadTs != null),
                requireMatchingAsk = false,
            )
        } else {
            try {
                val saved = images.saveIncoming(account.botToken, message, peer, imageDownloadLimit())
                if (saved.isEmpty()) throw IOException("No Slack image could be saved")
                if (askId != null && inbox.inputAskId(peer.threadId) != askId) {
                    // 收图期间提问Use了:这条不再是那个提问的Answer,只Accept it
                    store.discard(incoming, account)
                    return
                }
                PendingChannelMessage(
                    message.eventId, peer, AttachmentLines.composeBytes(text, saved.map { it.workspacePath to it.bytes }),
                    replyToAskId = askId,
                    requireMatchingAsk = askId != null,
                    alsoNotice = alsoNotice,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PendingChannelMessage(message.eventId, peer, imageFailureText(), noticeOnly = true)
            }
        }
        if (current(account, input) && store.prepare(incoming, pending, account)) {
            dispatch(pending, input)
        }
    }

    private fun current(account: SlackAccount, input: ChannelInputSink): Boolean =
        sink === input && store.current() == account

    private suspend fun dispatch(pending: PendingChannelMessage, input: ChannelInputSink) =
        inbox.dispatch(pending, input, acknowledge = { store.acknowledge(pending.messageId) })

    companion object {
        const val ID = "slack"
        private const val TAG = "SlackChannel"
        internal const val MAX_CATCHUP_THREADS = 16
        private val MISSING_THREAD_ERRORS = setOf("thread_not_found", "message_not_found")
    }
}

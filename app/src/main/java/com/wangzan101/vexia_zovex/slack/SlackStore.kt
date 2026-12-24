package com.wangzan101.vexia_zovex.slack

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import com.wangzan101.vexia_zovex.channel.ChannelGroups
import com.wangzan101.vexia_zovex.channel.PendingChannelMessage
import com.wangzan101.vexia_zovex.core.cap.slack.SlackMessage
import com.wangzan101.vexia_zovex.core.cap.slack.slackTsAfter
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.settings.KeyCipher
import com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File

@Serializable
data class SlackAccount(
    val botToken: String,
    val appToken: String,
    val botUserId: String,
    val botName: String,
    val teamId: String,
    val teamName: String = " ",
    val ownerUserId: String,
    val dmChannelId: String,
    val enabled: Boolean = true,
)

@Serializable
internal data class SlackIncoming(val message: SlackMessage, val askId: String?)

internal data class SlackCatchUpState(
    val dmCursor: String?,
    val threadCursors: Map<String, String> = emptyMap(),
    val lastDmThread: String? = null,
    val activeAskId: String? = null,
    val activeAskThreadTs: String? = null,
) {
    fun threadCursor(threadTs: String): String? = threadCursors[threadTs]
    fun askThread(askId: String?): String? = if (askId != null && askId == activeAskId) activeAskThreadTs else null
}

@Serializable
private data class SlackState(
    /** 每个ConversationsRecent一条UserMessages所在的Messages列(thread_ts):Reply挂在同一列Down面;不在列里就为空。 */
    val recentThreads: Map<String, String> = emptyMap(),
    val pending: List<PendingChannelMessage> = emptyList(),
    val acknowledgedMessages: List<String> = emptyList(),
    val incoming: List<SlackIncoming> = emptyList(),
    /** Socket 事件和历史API type按 ts 去重。 */
    val seenTs: List<String> = emptyList(),
    /** conversations.history 只补主人的顶层私信,游标也只跟这些Messages走。 */
    val dmHistoryCursor: String? = null,
    /** 私信里各个Messages列收过的最LargeReply ts:重连补收 replies 时只取这之后的,避免反复拉旧Reply。 */
    val dmThreadCursors: Map<String, String> = emptyMap(),
    /** 私信里RecentSend追问的编号和所在Messages列(顶层追问记它自己的 ts),断线补收据此追回列里的Reply。 */
    val activeAskId: String? = null,
    val activeAskThreadTs: String? = null,
)

/** Slack Account(加密)和收件箱Records(Pending + 已确认的事件 id)。 */
class SlackStore internal constructor(
    private val dir: File,
    private val cipher: KeyCipher,
) {
    constructor(context: Context) : this(File(context.filesDir, "slack"), KeystoreKeyCipher("vexia_zovex-slack-account"))

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val accountFile get() = File(dir, "account.enc")
    private val stateFile get() = File(dir, "state.json")

    private val _account = MutableStateFlow(readAccount())
    val account: StateFlow<SlackAccount?> = _account.asStateFlow()

    private var state = readState()

    init {
        // 解锁Change由「Phone control」统一开关管，旧版单渠道GrantFiles不再Use
        runCatching { File(dir, "unlock.json").delete() }
    }

    /** 群里 @Vexia Zovex 的开关;主人是绑定的那个User。 */
    val groups = ChannelGroups(File(dir, "group_policy.json")) { _account.value?.ownerUserId }

    @Synchronized fun current(): SlackAccount? = _account.value

    /** Use了主人orApply就从空收件箱重NewFrom;同一AccountLink again保留未处理的Messages。 */
    @Synchronized fun saveAccount(account: SlackAccount) {
        val previous = _account.value
        if (previous == null || previous.ownerUserId != account.ownerUserId || previous.botUserId != account.botUserId) {
            writeState(SlackState())
        }
        dir.mkdirs()
        val raw = json.encodeToString(SlackAccount.serializer(), account).encodeToByteArray()
        AtomicFiles.write(accountFile, cipher.encrypt(raw), durable = true)
        _account.value = account
    }

    @Synchronized fun setEnabled(enabled: Boolean) {
        val current = _account.value ?: return
        if (current.enabled != enabled) saveAccount(current.copy(enabled = enabled))
    }

    @Synchronized fun isOwner(userId: String, channelId: String): Boolean {
        val acc = _account.value ?: return false
        return acc.ownerUserId == userId && acc.dmChannelId == channelId
    }

    /** 已绑定", "Open着,且是主人的私信Conversations,or群聊开关还让收的群里那一方。 */
    @Synchronized fun accepts(peer: ChannelPeer): Boolean {
        val acc = _account.value ?: return false
        if (!acc.enabled || peer.channelId != SlackChannel.ID) return false
        return if (peer.group != null) {
            groups.accepts(peer)
        } else {
            isOwner(peer.peerId, peer.threadId)
        }
    }

    /** 只有已绑定的主人在自己的私信Conversations里才行，群里的Messages不算。 */
    @Synchronized fun canUnlock(peer: ChannelPeer?): Boolean {
        if (peer == null || peer.group != null || !accepts(peer)) return false
        return isOwner(peer.peerId, peer.threadId)
    }

    @Synchronized fun hasMessage(messageId: String): Boolean =
        messageId in state.acknowledgedMessages || state.pending.any { it.messageId == messageId } ||
            state.incoming.any { it.message.eventId == messageId }

    /** 接到事件时先写Fast照。Socket 确认后重启也能从这里Download anyway和投递。 */
    @Synchronized internal fun stage(incoming: SlackIncoming, peer: ChannelPeer, account: SlackAccount): Boolean {
        if (current() != account || !accepts(peer) || hasMessage(incoming.message.eventId)) return false
        val ts = incoming.message.ts
        if (ts.isNotBlank() && ts in state.seenTs) return false
        val seen = if (ts.isBlank()) state.seenTs else (state.seenTs + ts).takeLast(MAX_ACKNOWLEDGED_MESSAGES)
        val previous = state.dmHistoryCursor
        val threadTs = incoming.message.threadTs?.takeIf { it.isNotBlank() }
        val dmCursor = if (peer.group == null && (threadTs == null || threadTs == ts) && ts.isNotBlank() &&
            (previous == null || slackTsAfter(ts, previous))) ts else previous
        val threadCursors = if (peer.group == null && threadTs != null && threadTs != ts && ts.isNotBlank()) {
            putThreadCursor(state.dmThreadCursors, threadTs, ts)
        } else {
            state.dmThreadCursors
        }
        writeState(
            state.copy(
                incoming = state.incoming + incoming,
                seenTs = seen,
                dmHistoryCursor = dmCursor,
                dmThreadCursors = threadCursors,
            ),
        )
        return true
    }

    /** 离线补收从这条之后From;还没收过Messages(刚Pairing)时为空,不补。 */
    @Synchronized internal fun catchUpCursor(): String? = state.dmHistoryCursor

    /** 重连前拍Down补Collapse点(顶层游标", "各Messages列游标", "Recent私信列和Current追问列),避免刚连Up时的Realtime事件盖掉漏收窗口。 */
    @Synchronized internal fun catchUpState(account: SlackAccount? = _account.value): SlackCatchUpState {
        val lastThread = account?.let { state.recentThreads[peerKey(ChannelPeer(SlackChannel.ID, it.ownerUserId, it.dmChannelId))] }
        return SlackCatchUpState(
            dmCursor = state.dmHistoryCursor,
            threadCursors = state.dmThreadCursors,
            lastDmThread = lastThread,
            activeAskId = state.activeAskId,
            activeAskThreadTs = state.activeAskThreadTs,
        )
    }

    /** Remember私信追问所在的父Messages ts(在列里发追问记列父 ts,顶层追问记它自己的 ts)。 */
    @Synchronized internal fun recordDmAskThread(askId: String, threadTs: String, account: SlackAccount) {
        if (current() != account || askId.isBlank() || threadTs.isBlank()) return
        if (state.activeAskId == askId && state.activeAskThreadTs == threadTs) return
        writeState(state.copy(activeAskId = askId, activeAskThreadTs = threadTs))
    }

    @Synchronized internal fun askThread(askId: String?): String? =
        if (askId != null && askId == state.activeAskId) state.activeAskThreadTs else null

    /** Slack 明确报Messages列已不存在(原Messages被删)时清掉失效Quoted与列游标,避免每次重连重复请求or残留None效键。 */
    @Synchronized internal fun clearStaleThread(threadTs: String, account: SlackAccount) {
        if (current() != account || threadTs.isBlank()) return
        val key = peerKey(ChannelPeer(SlackChannel.ID, account.ownerUserId, account.dmChannelId))
        val nextRecent = if (state.recentThreads[key] == threadTs) state.recentThreads - key else state.recentThreads
        val nextCursors = if (threadTs in state.dmThreadCursors) state.dmThreadCursors - threadTs else state.dmThreadCursors
        val clearAsk = state.activeAskThreadTs == threadTs
        if (nextRecent == state.recentThreads && nextCursors == state.dmThreadCursors && !clearAsk) return
        writeState(
            state.copy(
                recentThreads = nextRecent,
                dmThreadCursors = nextCursors,
                activeAskId = if (clearAsk) null else state.activeAskId,
                activeAskThreadTs = if (clearAsk) null else state.activeAskThreadTs,
            ),
        )
    }

    @Synchronized internal fun incoming(): List<SlackIncoming> = state.incoming

    /** 同一次写盘把原始事件Use成已准备OKMessages，重启时可以Resume投递。 */
    @Synchronized internal fun prepare(incoming: SlackIncoming, pending: PendingChannelMessage, account: SlackAccount): Boolean {
        if (current() != account || !accepts(pending.peer) || incoming !in state.incoming) return false
        val key = peerKey(pending.peer)
        // 频道里的Reply挂在 @Vexia Zovex 那条Messages的Messages列里,不刷屏
        val threadTs = incoming.message.threadTs ?: incoming.message.ts.takeIf { pending.peer.group != null && it.isNotBlank() }
        val threads = if (threadTs.isNullOrBlank()) state.recentThreads - key else state.recentThreads + (key to threadTs)
        writeState(state.copy(incoming = state.incoming - incoming, pending = state.pending + pending, recentThreads = threads))
        return true
    }

    @Synchronized fun lastThread(peer: ChannelPeer): String? = state.recentThreads[peerKey(peer)]

    @Synchronized fun pending(): List<PendingChannelMessage> = state.pending

    @Synchronized internal fun discard(incoming: SlackIncoming, account: SlackAccount) {
        if (current() == account && incoming in state.incoming) acknowledge(incoming.message.eventId)
    }

    @Synchronized fun acknowledge(messageId: String) {
        if (messageId in state.acknowledgedMessages && state.pending.none { it.messageId == messageId } &&
            state.incoming.none { it.message.eventId == messageId }
        ) return
        writeState(
            state.copy(
                pending = state.pending.filterNot { it.messageId == messageId },
                incoming = state.incoming.filterNot { it.message.eventId == messageId },
                acknowledgedMessages = (state.acknowledgedMessages.filterNot { it == messageId } + messageId)
                    .takeLast(MAX_ACKNOWLEDGED_MESSAGES),
            ),
        )
    }

    @Synchronized fun clear() {
        accountFile.delete()
        stateFile.delete()
        state = SlackState()
        _account.value = null
    }

    private fun readAccount(): SlackAccount? = runCatching {
        if (!accountFile.isFile) return@runCatching null
        json.decodeFromString(SlackAccount.serializer(), cipher.decrypt(accountFile.readBytes()).decodeToString())
    }.onFailure { VexiaZovexLog.w(TAG, "Failed to read slack account", it) }.getOrNull()

    private fun readState(): SlackState = runCatching {
        if (!stateFile.isFile) return@runCatching SlackState()
        val raw = json.parseToJsonElement(stateFile.readText()).jsonObject
        val saved = json.decodeFromJsonElement(SlackState.serializer(), raw)
        if ("dmHistoryCursor" in raw) return@runCatching saved
        val dm = saved.incoming.map { it.message }.filter {
            it.channelId == _account.value?.dmChannelId && (it.threadTs == null || it.threadTs == it.ts) && it.ts.isNotBlank()
        }.map { it.ts }.reduceOrNull { a, b -> if (slackTsAfter(b, a)) b else a }
        // 旧账本Handled的 ts 没存Source,沿用原来的补Collapse点,避免重放历史任务。
        saved.copy(dmHistoryCursor = dm ?: saved.seenTs.reduceOrNull { a, b -> if (slackTsAfter(b, a)) b else a })
    }.getOrElse { SlackState() }

    private fun writeState(next: SlackState) {
        dir.mkdirs()
        AtomicFiles.write(stateFile, json.encodeToString(SlackState.serializer(), next), durable = true)
        state = next
    }

    private fun putThreadCursor(current: Map<String, String>, threadTs: String, ts: String): Map<String, String> {
        val prev = current[threadTs]
        if (prev != null && !slackTsAfter(ts, prev)) return current
        val updated = current + (threadTs to ts)
        if (updated.size <= MAX_THREAD_CURSORS) return updated
        return updated.entries
            .sortedBy { it.value.toBigDecimalOrNull() }
            .takeLast(MAX_THREAD_CURSORS)
            .associate { it.key to it.value }
    }

    private fun peerKey(peer: ChannelPeer) = "${peer.peerId}:${peer.threadId}"

    companion object {
        private const val TAG = "SlackStore"
        internal const val MAX_ACKNOWLEDGED_MESSAGES = 512
        private const val MAX_THREAD_CURSORS = 64
    }
}

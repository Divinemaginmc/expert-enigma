package com.wangzan101.vexia_zovex.slack

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.channel.ChannelConnectionState
import com.wangzan101.vexia_zovex.channel.ChannelLinkRuntime
import com.wangzan101.vexia_zovex.core.cap.slack.SlackApi
import com.wangzan101.vexia_zovex.core.cap.slack.SlackAuthException
import com.wangzan101.vexia_zovex.core.cap.slack.SlackBotIdentity
import com.wangzan101.vexia_zovex.core.cap.slack.SlackMessage
import com.wangzan101.vexia_zovex.core.cap.slack.SlackSocket
import com.wangzan101.vexia_zovex.core.cap.slack.SlackSocketDisabledException
import com.wangzan101.vexia_zovex.core.run.ChannelPairing
import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.cap.sandbox.Attachments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class SlackPairingSession(
    val code: String,
    val dmUrl: String,
)

/**
 * 单Account", "只收主人私信的 Slack Apply运行时(Socket Mode)。长Connection由 [SlackService] 保活,
 * 任务进 TaskService;路由", "收件规则", "保活Server", "网络切Use都用 `channel/` 里各渠道共用的那一套。
 */
class SlackRuntime(
    context: Context,
    val store: SlackStore = SlackStore(context),
    client: OkHttpClient? = null,
) : ChannelLinkRuntime(context) {
    private val http = client ?: NetProxy.shared.client(
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS),
    )
    /** 同一份代理Settings和Connection池;长Connection不设读超时,靠 ping 保活。 */
    private val socketHttp = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).pingInterval(30, TimeUnit.SECONDS).build()
    private val api = SlackApi(http)
    private val socket = SlackSocket(socketHttp)

    override val channel = SlackChannel(
        api = api,
        store = store,
        images = androidSlackImages(context, api) { Attachments.MAX_BYTES },
        imageDownloadLimit = { Attachments.MAX_BYTES },
        imageFailureText = { tr(R.string.slack_image_download_failed) },
        activeAsk = ::activeAsk,
        reportImageFailure = ::reportNotice,
    )

    val account: StateFlow<SlackAccount?> = store.account

    override val service = SlackService::class.java
    override val remoteUnlock = true
    override val titleRes = R.string.slack_title
    override fun canUnlock(peer: ChannelPeer) = store.canUnlock(peer)
    override val groups get() = store.groups

    override val tag = TAG
    override val sessionRestartMs = SESSION_RESTART_MS
    override fun isBound() = store.current() != null
    override fun isEnabled() = store.current()?.enabled == true
    override fun saveEnabled(enabled: Boolean) = store.setEnabled(enabled)
    override fun ownerPeer() = store.current()?.let { ChannelPeer(SlackChannel.ID, it.ownerUserId, it.dmChannelId) }
    override fun clearBinding() = store.clear()
    override fun isRevoked(e: Exception) = e is SlackAuthException
    override fun failureMessage(e: Exception) =
        if (e is SlackSocketDisabledException) SOCKET_DISABLED else super.failureMessage(e)

    override suspend fun runSession(connected: () -> Unit) {
        val account = store.current()?.takeIf { it.enabled } ?: return
        val catchUpFrom = store.catchUpState(account)
        coroutineScope {
            val wakeInbox = Channel<Unit>(Channel.CONFLATED)
            val inbox = launch {
                var replayPending = true
                for (signal in wakeInbox) {
                    // 每次连Up的第一轮先补收离线期间的Messages;补不到不挡Realtime收件
                    if (replayPending) try { channel.catchUp(account, catchUpFrom) } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { VexiaZovexLog.w(tag, "Slack catch-up failed", e) }
                    channel.drainIncoming(account, replayPending)
                    replayPending = false
                }
            }
            try {
                // 群聊开关开着才收频道里 @Vexia Zovex 的事件;开关一变就重连(setGroupPolicy)
                socket.runSession(api.openSocketConnection(account.appToken),
                    includeMentions = groupPolicy.value.allowGroupMentions) { event ->
                    when (event) {
                        is SlackSocket.Event.Connected -> connected()
                        is SlackSocket.Event.Message -> channel.stageIncoming(event.message, account)
                    }
                    wakeInbox.trySend(Unit)
                }
            } finally {
                inbox.cancel()
            }
        }
    }

    suspend fun verifyTokens(rawBotToken: String, rawAppToken: String): SlackBotIdentity = withContext(Dispatchers.IO) {
        val identity = api.authTest(rawBotToken)
        api.openSocketConnection(rawAppToken)
        identity
    }

    fun generatePairingSession(identity: SlackBotIdentity): SlackPairingSession {
        val code = ChannelPairing.generate()
        return SlackPairingSession(
            code = code,
            dmUrl = SlackApi.dmDeepLink(identity.teamId, identity.userId),
        )
    }

    /**
     * 等User在私信里发Pairing code。Slack 随时可能Down发 disconnect 让会话WorksUntil(RefreshConnection),那就接着连,
     * 直到收到Pairing code;Connection error(token 被拒", "Socket Mode 没开等)直接抛给Calls方,不会一直卡在Wait里。
     */
    suspend fun awaitPairing(
        rawBotToken: String,
        rawAppToken: String,
        identity: SlackBotIdentity,
        code: String,
        confirmationText: String,
    ): SlackAccount = withContext(Dispatchers.IO) {
        val botToken = SlackApi.sanitizeToken(rawBotToken)
        val appToken = SlackApi.sanitizeToken(rawAppToken)
        val paired = CompletableDeferred<SlackMessage>()
        val listener = launch {
            pairingSessions(appToken) { message ->
                if (message.userId != identity.userId && ChannelPairing.matches(message.text, code)) paired.complete(message)
            }
        }
        val message = paired.await()
        listener.cancel()
        val account = SlackAccount(
            botToken = botToken,
            appToken = appToken,
            botUserId = identity.userId,
            botName = identity.user.ifBlank { "Vexia Zovex" },
            teamId = identity.teamId.ifBlank { message.teamId },
            teamName = identity.team,
            ownerUserId = message.userId,
            dmChannelId = message.channelId,
            enabled = true,
        )
        stop()
        store.saveAccount(account)
        store.acknowledge(message.eventId)
        runCatching { api.postMessage(botToken, message.channelId, confirmationText, message.threadTs) }
        ensureRunning()
        account
    }

    private suspend fun pairingSessions(appToken: String, onMessage: (SlackMessage) -> Unit) {
        while (currentCoroutineContext().isActive) {
            socket.runSession(api.openSocketConnection(appToken)) { event ->
                if (event is SlackSocket.Event.Message) onMessage(event.message)
            }
            delay(SESSION_RESTART_MS)
        }
    }

    suspend fun sendTestMessage(text: String) = withContext(Dispatchers.IO) {
        val account = checkNotNull(store.current()) { "Slack account not bound" }
        api.postMessage(account.botToken, account.dmChannelId, text)
    }

    companion object {
        private const val TAG = "VexiaZovexSlack"
        private const val SESSION_RESTART_MS = 1_000L
        /** [ChannelConnectionState.Failed] 的Speak明:Apply里 Socket Mode 被关了,Settings页NotesUserTurn on;Open后退避Retry会自己连Up。 */
        const val SOCKET_DISABLED = "socket_mode_disabled"
    }
}

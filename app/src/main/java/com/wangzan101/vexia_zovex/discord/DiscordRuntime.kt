package com.wangzan101.vexia_zovex.discord

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.channel.ChannelLinkRuntime
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordApi
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordAuthException
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordBotIdentity
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordGateway
import com.wangzan101.vexia_zovex.core.cap.discord.DiscordMessage
import com.wangzan101.vexia_zovex.core.run.ChannelPairing
import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.cap.sandbox.Attachments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class DiscordPairingSession(
    val code: String,
    val inviteUrl: String,
    val dmUrl: String,
)

/**
 * 单Account", "只收主人私信的 Discord Bot运行时。网关长Connection由 [DiscordService] 保活,
 * 任务进 TaskService;路由", "收件规则", "保活Server", "网络切Use都用 `channel/` 里和WeChat", "Telegram 共用的那一套。
 */
class DiscordRuntime(
    context: Context,
    val store: DiscordStore = DiscordStore(context),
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
    private val api = DiscordApi(http)
    private val gateway = DiscordGateway(socketHttp)

    override val channel = DiscordChannel(
        api = api,
        store = store,
        images = androidDiscordImages(context, api) { Attachments.MAX_BYTES },
        imageDownloadLimit = { Attachments.MAX_BYTES },
        imageFailureText = { tr(R.string.discord_image_download_failed) },
        activeAsk = ::activeAsk,
        reportImageFailure = ::reportNotice,
    )

    val account: StateFlow<DiscordAccount?> = store.account

    override val service = DiscordService::class.java
    override val remoteUnlock = true
    override val titleRes = R.string.discord_title
    override fun canUnlock(peer: ChannelPeer) = store.canUnlock(peer)
    override val groups get() = store.groups

    override val tag = TAG
    override val sessionRestartMs = SESSION_RESTART_MS
    override fun isBound() = store.current() != null
    override fun isEnabled() = store.current()?.enabled == true
    override fun saveEnabled(enabled: Boolean) = store.setEnabled(enabled)
    override fun ownerPeer() = store.current()?.let { ChannelPeer(DiscordChannel.ID, it.ownerUserId, it.dmChannelId) }
    override fun clearBinding() = store.clear()
    override fun isRevoked(e: Exception) = e is DiscordAuthException

    /** 网关续接信息,每次重NewFrom监Listen时Clear。 */
    @Volatile private var resume = DiscordGateway.ResumeState()
    override fun onMonitorStart() { resume = DiscordGateway.ResumeState() }

    override suspend fun runSession(connected: () -> Unit) {
        val account = store.current()?.takeIf { it.enabled } ?: return
        // 群聊开关开着才订Server器Messages;开关一变就重连(setGroupPolicy),续接Status随之清掉,按New意图Sign in again
        resume = gateway.runSession(api.getGatewayUrl(account.botToken), account.botToken, resume,
            includeGuilds = groupPolicy.value.allowGroupMentions) { event ->
            when (event) {
                is DiscordGateway.Event.Connected -> {
                    connected()
                    channel.replayPending()
                    // 补收离线期间的Messages;补不到不挡Realtime收件
                    try { channel.catchUp() } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { VexiaZovexLog.w(tag, "Discord catch-up failed", e) }
                }
                is DiscordGateway.Event.Message -> channel.handleIncoming(event.message)
            }
        }
    }

    suspend fun verifyBotToken(rawToken: String): DiscordBotIdentity = withContext(Dispatchers.IO) {
        api.verifyBot(rawToken)
    }

    fun generatePairingSession(identity: DiscordBotIdentity): DiscordPairingSession {
        val code = ChannelPairing.generate()
        return DiscordPairingSession(
            code = code,
            inviteUrl = DiscordApi.botInviteUrl(identity.application.id),
            dmUrl = DiscordApi.dmProfileUrl(identity.user.id),
        )
    }

    /**
     * 等User在私信里发Pairing code。网关随时可能让会话WorksUntil(要求重连", "会话失效),那就接着连,
     * 直到收到Pairing code;Connection error(token 被拒等)直接抛给Calls方,不会一直卡在Wait里。
     */
    suspend fun awaitPairing(
        rawToken: String,
        identity: DiscordBotIdentity,
        code: String,
        confirmationText: String,
    ): DiscordAccount = withContext(Dispatchers.IO) {
        val token = DiscordApi.sanitizeToken(rawToken)
        val paired = CompletableDeferred<DiscordMessage>()
        val listener = launch {
            pairingSessions(token) { message ->
                if (ChannelPairing.matches(message.content, code)) paired.complete(message)
            }
        }
        val message = paired.await()
        listener.cancel()
        val account = DiscordAccount(
            botToken = token,
            botUserId = identity.user.id,
            botUsername = identity.user.username,
            botDisplayName = identity.user.displayLabel(),
            applicationId = identity.application.id,
            ownerUserId = message.author.id,
            ownerUsername = message.author.displayLabel(),
            dmChannelId = message.channelId,
            enabled = true,
        )
        stop()
        store.saveAccount(account)
        store.acknowledge(message.id, privateMessage = true)
        runCatching { api.sendMessage(token, message.channelId, confirmationText, message.id) }
        ensureRunning()
        account
    }

    private suspend fun pairingSessions(token: String, onMessage: (DiscordMessage) -> Unit) {
        var resume = DiscordGateway.ResumeState()
        while (currentCoroutineContext().isActive) {
            resume = gateway.runSession(api.getGatewayUrl(token), token, resume) { event ->
                if (event is DiscordGateway.Event.Message) onMessage(event.message)
            }
            delay(SESSION_RESTART_MS)
        }
    }

    suspend fun sendTestMessage(text: String) = withContext(Dispatchers.IO) {
        val account = checkNotNull(store.current()) { "Discord account not bound" }
        api.sendMessage(account.botToken, account.dmChannelId, text)
    }

    companion object {
        private const val TAG = "VexiaZovexDiscord"
        private const val SESSION_RESTART_MS = 1_000L
    }
}

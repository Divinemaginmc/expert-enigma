package com.wangzan101.vexia_zovex.wechat

import android.content.Context
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.channel.ChannelLinkRuntime
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.cap.wechat.WechatAccount
import com.wangzan101.vexia_zovex.core.cap.wechat.WechatApi
import com.wangzan101.vexia_zovex.core.cap.wechat.WechatHttpException
import com.wangzan101.vexia_zovex.core.cap.wechat.WechatQrStart
import com.wangzan101.vexia_zovex.cap.sandbox.Attachments
import com.wangzan101.vexia_zovex.task.TaskService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** 单Account", "私聊Text和Images的WeChat运行时。监Listen存活由独立前台Server负责，任务仍只进 TaskService。 */
class WechatRuntime(
    context: Context,
    val store: WechatStore,
    client: OkHttpClient? = null,
) : ChannelLinkRuntime(context) {
    private val http = client ?: NetProxy.shared.client(OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS))
    private val api = WechatApi(http, BuildConfig.VERSION_NAME)

    override val channel = WechatChannel(store, api,
        activeAsk = ::activeAsk,
        imageFiles = androidWechatImages(context, api) { Attachments.MAX_BYTES },
        imageFailureText = { tr(R.string.wechat_image_receive_failed) },
        reportImageFailure = ::reportNotice)

    override val service = WechatService::class.java
    override val remoteUnlock = true
    override val titleRes = R.string.wechat_title
    override fun canUnlock(peer: ChannelPeer) = store.canUnlock(peer)
    fun acknowledge(messageId: String) = store.acknowledge(messageId)

    override val tag = TAG
    override fun isBound() = store.account() != null
    override fun isEnabled() = store.enabled() && store.account() != null
    override fun saveEnabled(enabled: Boolean) = store.setEnabled(enabled)
    override fun ownerPeer() = store.account()?.let { ChannelPeer(WechatChannel.ID, it.ownerId, " ") }
    override fun clearBinding() = store.clear()
    /** WeChat要有主人Recent一条Messages留Down的 context token 才能主动发。 */
    override fun ownerDeliveryPeer() = store.boundOwnerPeer()
    override fun isRevoked(e: Exception) = e is WechatHttpException && (e.httpCode == 401 || e.httpCode == 403)

    override suspend fun runSession(connected: () -> Unit) {
        channel.pollOnce()
        connected()
    }

    override fun setEnabled(enabled: Boolean) {
        if (enabled) check(store.account() != null) { "Bind WeChat before enabling it" }
        super.setEnabled(enabled)
    }

    suspend fun startLogin(): WechatQrStart = withContext(Dispatchers.IO) { api.startLogin() }

    /** Calls方Cancel时只Stop本次扫码Wait，不影响已Linked account的监Listen。 */
    suspend fun awaitLogin(qrcode: String): WechatAccount? {
        require(qrcode.isNotBlank()) { "Missing QR code key" }
        while (currentCoroutineContext().isActive) {
            val status = withContext(Dispatchers.IO) { api.pollLogin(qrcode) }
            status.account()?.let { account ->
                store.account()?.let { old -> owners.unbind(ChannelPeer(WechatChannel.ID, old.ownerId, " ")) }
                store.saveAccount(account)
                store.setEnabled(true)
                owners.bind(ChannelPeer(WechatChannel.ID, account.ownerId, " "))
                // 旧Account的长轮询必须在这里Cancel；New请求从已Clear的Account游标From。
                restartMonitor()
                ensureRunning()
                return account
            }
            if (status.status == "expired") return null
            if (status.status == "confirmed") throw IllegalStateException("Incomplete confirmed login response")
            if (status.status != "wait") delay(1_000)
        }
        return null
    }

    companion object { private const val TAG = "VexiaZovexWechat" }
}

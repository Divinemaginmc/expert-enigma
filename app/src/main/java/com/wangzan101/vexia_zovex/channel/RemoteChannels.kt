package com.wangzan101.vexia_zovex.channel

import android.app.Service
import android.content.Context
import android.content.Intent
import com.wangzan101.vexia_zovex.core.run.Channel
import com.wangzan101.vexia_zovex.core.run.ChannelPeer

/**
 * 一个Remote渠道(WeChat", "Telegram……)在 app 里的运行时:收发API type", "保活用的前台Server", "能否Remote解锁", "启停。
 * 各渠道自己管绑定", "长轮询和ConnectionStatus;任务Server", "解锁判定", "启动Restore和Turn off只经 [RemoteChannels] 找它们。
 */
interface ChannelRuntime {
    val channel: Channel
    /** 渠道名(字符串资源),给Notes文案用。 */
    val titleRes: Int
    /** 保活长Connection的前台Server;Import backup后Turn off Vexia Zovex 时按它停掉。 */
    val service: Class<out Service>
    /** 这个渠道的任务能否Automatic亮屏解锁(还要「Phone control › Wake and unlock」开着,并按 [canUnlock] 认人)。 */
    val remoteUnlock: Boolean get() = false
    /** 实际解锁时每次复核:Current绑定", "主人与私聊线程都对得Up才行。 */
    fun canUnlock(peer: ChannelPeer): Boolean = false
    /**
     * 这一方能不能让 Vexia Zovex 用Phone和主人的资料(Memory", "资料卡", "Skills……)办事。私聊的主人一律能;
     * 群里别人 @Vexia Zovex 而主人没Open「别人也能用Phone」时不能,那一轮只Chat(见 RunSpec.guest)。
     */
    fun allowsPhoneTasks(peer: ChannelPeer): Boolean = peer.group == null
    /** 发这条Messages的是不是主人:私聊一律是;群里看发言人是不是绑定的那个人。 */
    fun isOwnerSender(peer: ChannelPeer): Boolean = peer.group == null
    /** 已绑定并Open时拉起保活Server。 */
    fun ensureRunning()
    /** 保活Server每次启动时调:已绑定且Open就From(orResume)监Listen并Back true,否则Back false 让ServerStop。 */
    fun sync(): Boolean
    /** User的接收开关(Settings页", "NotificationsUp的「Turn off」)。关掉时停监Listen", "停Server。 */
    fun setEnabled(enabled: Boolean)
    /** Stop监Listen", "拆掉网关登记;不ChangeUser的绑定与开关。 */
    fun stop()
    /** 主动发给主人(推送结果", "提醒", "通话总结)的目标;没绑定", "没Openor还没法发时为 null。 */
    fun ownerDeliveryPeer(): ChannelPeer? = null
}

/** 登记表里的一项。运行时按需创建:只查 id 不会把别的渠道的运行时也建起来。 */
class RemoteChannel(val id: String, runtime: () -> ChannelRuntime) {
    val runtime: ChannelRuntime by lazy(runtime)
}

/**
 * app 里AllRemote渠道的登记表(`VexiaZovexApp.channels`)。New增渠道只在登记处加一行,
 * 按渠道 id 找收发API type", "问能否解锁", "启动时拉起", "Turn off时Stop都遍历这里,不再逐个写死。
 */
class RemoteChannels(val all: List<RemoteChannel>) {
    private fun find(id: String) = all.firstOrNull { it.id == id }

    fun channelFor(id: String): Channel? = find(id)?.runtime?.channel

    fun runtimeFor(id: String): ChannelRuntime? = find(id)?.runtime

    /**
     * 这个渠道能Remote解锁时,Back按它复核某个 peer Grant的判定;Not supported解锁or不认识的渠道Back null,
     * 也不会去读任何渠道的Grant。
     */
    fun unlockCheck(channelId: String): ((ChannelPeer) -> Boolean)? =
        find(channelId)?.runtime?.takeIf { it.remoteUnlock }?.let { runtime -> runtime::canUnlock }

    /** 每个渠道各自拉起;一个Error不挡后面的。 */
    fun ensureRunning() = all.forEach { runCatching { it.runtime.ensureRunning() } }

    /** Import backup后Turn off Vexia Zovex:每个渠道Stop监Listen,再停掉它的前台Server。 */
    fun stopAll(stopService: (Class<out Service>) -> Unit) = all.forEach {
        runCatching { it.runtime.stop() }
        runCatching { stopService(it.runtime.service) }
    }
}

/**
 * 渠道保活Server统一从这里拉起。Android 12+ 不AllowBackground拉起前台Server,会抛异常:
 * 这里接住交给 [onFailure](渠道据此把StatusChange成Error),不让异常冒到启动orSettings页。
 */
fun Context.startChannelService(service: Class<out Service>, onFailure: (Throwable) -> Unit) {
    runCatching { startForegroundService(Intent(this, service)) }
        .onSuccess { if (it == null) onFailure(IllegalStateException("startForegroundService returned null")) }
        .onFailure(onFailure)
}

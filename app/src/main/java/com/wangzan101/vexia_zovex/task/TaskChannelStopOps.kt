package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.run.Channel
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.Outbox
import com.wangzan101.vexia_zovex.i18n.tr
import kotlinx.coroutines.CancellationException

// 任务Server:渠道主人的StopInstructions

/**
 * 渠道主人发了StopInstructions(#861):Stop这个渠道Conversations里在跑和排着的任务。只看同一渠道", "同一Conversations的任务,
 * PhoneUp", "From a computer的和别的Conversations的任务都不碰;等人到PhoneUp处理的任务也照常走Cancel收尾。
 */
internal fun TaskService.stopChannelThread(channelId: String, threadId: String) {
    for (run in center.runs()) {
        val peer = run.channelPeer ?: continue
        if (peer.channelId != channelId || peer.threadId != threadId) continue
        if (center.cancelIfQueued(run)) cancelQueued(run) else run.cancel()
    }
    // 卡住的任务后面排着的同一ConversationsMessages也撤掉,不然Stop后它们接着跑起来
    for (item in center.followUps.pendingFor(threadId)) {
        if (item.channelPeer?.channelId == channelId) center.followUps.cancel(item.id)
    }
}

internal fun ChannelPeer?.sameThread(peer: ChannelPeer) =
    this != null && channelId == peer.channelId && threadId == peer.threadId

/** StopInstructions的Reply:Stop了几个就SpeakStop了,一个都None就照实Speak。经可靠送达账本发,同一条Instructions只回一次,发不出去就算了。 */
internal suspend fun replyStopped(outbox: Outbox, channel: Channel, peer: ChannelPeer, messageId: String, stopped: Int) {
    val text = if (stopped > 0) tr(R.string.channel_stop_reply, stopped) else tr(R.string.channel_stop_none)
    try {
        outbox.deliver(channel, peer, Delivery.Notice("stopped:${peer.channelId}:$messageId", peer.threadId, text))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
    }
}

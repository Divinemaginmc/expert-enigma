package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.RunOrigin

/**
 * 开跑时决定这个任务锁屏时能不能自己解锁:Scheduled task总能;界面任务", "Computer和Web版 AI 交来的任务(MCP)", "
 * Chat软件交来的任务都跟着「Phone control › 锁屏时 › Wake and unlock」这一个开关([unlockEnabled])。实际解锁时仍重NewRead。
 * 子任务永远拿不到解锁Grant。
 *
 * 渠道任务另要渠道认得这个人:[channelUnlock] 按渠道 id Back该渠道复核 peer 的判定(只认绑定的本人在私聊里),
 * 渠道Not supported解锁(or不认识)时Back null。不按渠道 id 逐个写死。
 */
internal fun taskUnlockAuthorization(
    origin: RunOrigin,
    peer: ChannelPeer?,
    unlockEnabled: () -> Boolean = { false },
    channelUnlock: (channelId: String) -> ((ChannelPeer) -> Boolean)?,
): (() -> Boolean)? = when {
    origin == RunOrigin.Trigger -> ({ true })
    origin == RunOrigin.Channel -> peer?.takeIf { unlockEnabled() }?.let { p ->
        channelUnlock(p.channelId)?.takeIf { it(p) }?.let { canUnlock -> { unlockEnabled() && canUnlock(p) } }
    }
    (origin == RunOrigin.Ui || origin == RunOrigin.Mcp) && unlockEnabled() -> ({ unlockEnabled() })
    else -> null
}

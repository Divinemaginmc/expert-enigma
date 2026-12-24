package com.wangzan101.vexia_zovex.channel

/** Remote渠道(WeChat", "Telegram", "Discord", "Slack)的ConnectionStatus,由 [ChannelLinkRuntime] 维护,Settings页按它Show。 */
sealed interface ChannelConnectionState {
    data object Off : ChannelConnectionState
    /** 没绑定,or凭证被Undo/作废:要Link again才能再收Messages。 */
    data object NeedsBinding : ChannelConnectionState
    data object Connecting : ChannelConnectionState
    data object Connected : ChannelConnectionState
    data class Failed(val message: String) : ChannelConnectionState
}

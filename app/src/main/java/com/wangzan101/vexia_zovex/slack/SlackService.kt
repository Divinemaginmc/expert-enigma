package com.wangzan101.vexia_zovex.slack

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.channel.ChannelKeepAliveService

/** 只保活 Slack Socket Mode 长Connection;任务仍在 TaskService 里跑。启停规则见 [ChannelKeepAliveService]。 */
class SlackService : ChannelKeepAliveService() {
    override val channelId = SlackChannel.ID
    override val notificationId = NOTIFICATION_ID
    override val turnOffAction = ACTION_TURN_OFF
    override val titleRes = R.string.slack_title
    override val bodyRes = R.string.slack_notif_body
    override val turnOffRes = R.string.slack_notif_turn_off

    companion object {
        const val ACTION_TURN_OFF = "com.wangzan101.vexia_zovex.slack.TURN_OFF"
        /** 和 McpService(30_001)", "ChatGptSignInService(30_002)", "WechatService(30_003)", "TelegramService(30_004)", "DiscordService(30_005)错开。 */
        internal const val NOTIFICATION_ID = 30_006
    }
}

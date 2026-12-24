package com.wangzan101.vexia_zovex.wechat

import com.wangzan101.vexia_zovex.settings.ChatGptSignInService
import org.junit.Assert.assertEquals
import org.junit.Test

class WechatNotificationIdTest {
    /** 同一编号的Notifications后发的顶掉先发的:能同时开着的前台Server各用各的编号。 */
    @Test fun foregroundServicesUseTheirOwnIds() {
        val ids = mapOf(
            "WechatService" to WechatService.NOTIFICATION_ID,
            "ChatGptSignInService" to ChatGptSignInService.NOTIFICATION_ID,
            "TelegramService" to com.wangzan101.vexia_zovex.telegram.TelegramService.NOTIFICATION_ID,
            "DiscordService" to com.wangzan101.vexia_zovex.discord.DiscordService.NOTIFICATION_ID,
            "SlackService" to com.wangzan101.vexia_zovex.slack.SlackService.NOTIFICATION_ID,
        )
        assertEquals(ids.toString(), ids.size, ids.values.toSet().size)
    }
}

package com.wangzan101.vexia_zovex.settings.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.channel.ChannelConnectionState
import com.wangzan101.vexia_zovex.discord.DiscordRuntime
import com.wangzan101.vexia_zovex.discord.ui.DiscordEntryStatus
import com.wangzan101.vexia_zovex.slack.SlackRuntime
import com.wangzan101.vexia_zovex.slack.ui.SlackEntryStatus
import com.wangzan101.vexia_zovex.telegram.ui.TelegramEntryStatus
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.StatusPill
import com.wangzan101.vexia_zovex.ui.components.PageIntro
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.wechat.ui.WechatEntryStatus

/**
 * Hub screen grouping all remote messaging channels (WeChat, Telegram, Discord, Slack)
 * with live connection badges and one-tap navigation into each platform's settings.
 */
@Composable
internal fun MessagingChannelsScreen(
    wechatState: ChannelConnectionState,
    wechatBound: Boolean,
    onOpenWechat: () -> Unit,
    telegramState: ChannelConnectionState,
    telegramBound: Boolean,
    onOpenTelegram: () -> Unit,
    discord: DiscordRuntime?,
    onOpenDiscord: () -> Unit,
    slack: SlackRuntime?,
    onOpenSlack: () -> Unit,
    onBack: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
) {
    PageScaffold(
        stringResource(R.string.messaging_channels_title),
        onBack = onBack,
        scrollState = scrollState,
    ) {
        PageIntro(stringResource(R.string.messaging_channels_intro))

        GroupLabel(stringResource(R.string.messaging_channels_section))
        GroupCard {
            ListRow(
                VexiaZovexIcons.Chats,
                stringResource(R.string.wechat_title),
                subtitle = stringResource(R.string.messaging_wechat_subtitle),
                first = true,
                onClick = onOpenWechat,
            ) {
                WechatEntryStatus(wechatState, wechatBound)
                RowChevron()
            }
            ListRow(
                VexiaZovexIcons.Message,
                stringResource(R.string.telegram_title),
                subtitle = stringResource(R.string.messaging_telegram_subtitle),
                onClick = onOpenTelegram,
            ) {
                TelegramEntryStatus(telegramState, telegramBound)
                RowChevron()
            }
            if (discord != null) {
                ListRow(
                    VexiaZovexIcons.Message,
                    stringResource(R.string.discord_title),
                    subtitle = stringResource(R.string.discord_entry_subtitle),
                    onClick = onOpenDiscord,
                ) {
                    StatusPill(DiscordEntryStatus(discord))
                    RowChevron()
                }
            }
            if (slack != null) {
                ListRow(
                    VexiaZovexIcons.Message,
                    stringResource(R.string.slack_title),
                    subtitle = stringResource(R.string.slack_entry_subtitle),
                    onClick = onOpenSlack,
                ) {
                    StatusPill(SlackEntryStatus(slack))
                    RowChevron()
                }
            }
        }
    }
}

/** Concise live status summary shown on the Settings Home "Messaging channels" row. */
@Composable
internal fun RowScope.MessagingChannelsSummary(
    wechatState: ChannelConnectionState,
    telegramState: ChannelConnectionState,
    discord: DiscordRuntime?,
    slack: SlackRuntime?,
) {
    val discordState = discord?.state?.collectAsState()?.value
    val slackState = slack?.state?.collectAsState()?.value
    val connectedCount = countConnectedChannels(
        wechatConnected = wechatState is ChannelConnectionState.Connected,
        telegramConnected = telegramState is ChannelConnectionState.Connected,
        discordConnected = discordState is ChannelConnectionState.Connected,
        slackConnected = slackState is ChannelConnectionState.Connected,
    )
    // 和Settings首页Other行一样用 RowValue:字号", "颜色", "放不Down时省略都跟着Line end的统一规则走
    RowValue(
        if (connectedCount > 0) stringResource(R.string.messaging_channels_connected_count, connectedCount)
        else stringResource(R.string.messaging_channels_none_connected),
    )
}

internal fun countConnectedChannels(
    wechatConnected: Boolean,
    telegramConnected: Boolean,
    discordConnected: Boolean,
    slackConnected: Boolean,
): Int = listOf(wechatConnected, telegramConnected, discordConnected, slackConnected).count { it }

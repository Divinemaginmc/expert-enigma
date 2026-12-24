package com.wangzan101.vexia_zovex.core.run

import com.wangzan101.vexia_zovex.core.action.ConfirmChoice

/**
 * 渠道入站在这里验主人", "问题编号与确认Permissions；普通NewMessages始终New开任务,StopInstructions([ChannelCommands])和
 * 等Approve时的Reply(回「1」Approve,别的都算Decline)除外。
 */
class ChannelGateway(
    private val owners: OwnerIdentity,
    private val activeAsk: (String) -> Delivery.Ask?,
    private val route: Route,
) {
    interface Route {
        suspend fun newTask(peer: ChannelPeer, messageId: String, text: String)
        suspend fun answer(threadId: String, askId: String, text: String): Boolean
        suspend fun confirm(threadId: String, askId: String, choice: ConfirmChoice): Boolean
        suspend fun stop(runId: RunId)
        suspend fun cancelAsk(threadId: String)
        /**
         * 主人发了StopInstructions([ChannelCommands.isStop]):停掉这个Conversations里正在跑和排着的任务,并尽力回一句。
         * Not supported的渠道照旧当New任务。
         */
        suspend fun stopThread(peer: ChannelPeer, messageId: String, text: String) = newTask(peer, messageId, text)
    }

    fun start(channel: Channel): AutoCloseable = channel.start(ChannelInputSink { input ->
        if (input.peer.channelId != channel.id || !owners.isOwner(input.peer)) return@ChannelInputSink
        when (input) {
            is ChannelInput.Stop -> route.stop(input.runId)
            is ChannelInput.Text -> {
                // StopInstructions不排在卡住的任务后面(#861);明确Reply Vexia Zovex 提问的仍按Answer处理
                if (input.replyToAskId == null && ChannelCommands.isStop(input.text)) {
                    route.stopThread(input.peer, input.messageId, input.text)
                    channel.acknowledge(input.messageId)
                    return@ChannelInputSink
                }
                val ask = activeAsk(input.peer.threadId)
                // 在等机主Approve(拨号", "ResetClear):回「1」是Approve,别的Reply都是Decline,不另开任务
                if (ask?.kind == Delivery.Ask.Kind.Confirm && (input.replyToAskId == null || input.replyToAskId == ask.askId)) {
                    val approve = ChannelCommands.isApproval(input.text)
                    // 那次提问刚OKUntil了:「1」就此作罢,别的话照常当New任务
                    if (route.confirm(input.peer.threadId, ask.askId, if (approve) ConfirmChoice.Once else ConfirmChoice.Deny) || approve) {
                        channel.acknowledge(input.messageId)
                    } else route.newTask(input.peer, input.messageId, input.text)
                    return@ChannelInputSink
                }
                if (input.replyToAskId != null && ask?.askId == input.replyToAskId && ask.kind == Delivery.Ask.Kind.Input) {
                    if (route.answer(input.peer.threadId, ask.askId, input.text)) channel.acknowledge(input.messageId)
                } else if (input.replyToAskId != null && input.requireMatchingAsk) {
                    channel.acknowledge(input.messageId)
                } else {
                    if (ask != null) route.cancelAsk(input.peer.threadId)
                    route.newTask(input.peer, input.messageId, input.text)
                }
            }
            is ChannelInput.Confirm -> {
                val ask = activeAsk(input.peer.threadId)
                if (ask?.askId == input.askId && ask.kind == Delivery.Ask.Kind.Confirm && channel.confirms) {
                    route.confirm(input.peer.threadId, ask.askId, input.choice)
                }
            }
        }
    })
}

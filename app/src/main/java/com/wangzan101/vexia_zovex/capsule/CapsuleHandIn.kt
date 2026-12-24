package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.chat.UserScreenSend
import com.wangzan101.vexia_zovex.core.screen.user.CapturedScreen
import kotlinx.coroutines.launch

/**
 * 别处(Default数字助理)交来的一句话 [words] 和此刻的屏幕 [shot](None时只发字):和胶囊Up的「Send屏幕」一样,发给 [expand] 会Expand的那张卡片里的Conversations,
 * 空闲时接着User此刻在的那个Conversations(见 [loadIdle]);之后卡片跟着那个Conversations看Answer。那张卡片NoneInput框(要You接管", "Approve)时,
 * 发进空闲卡片接着的那个Conversations。胶囊关着时也照样发(卡片挑哪件只看任务Status,不看胶囊显不Show)。
 * 教学Medium不发,Notes一句", "Back false;Send后用这句话交给了谁调 [sent]。在主线程调,跑在胶囊的协程里(助手面板Collapse也不打断)。
 */
internal fun CapsuleController.handIn(shot: CapturedScreen?, words: String, sent: (CardInputKind) -> Unit): Boolean {
    if (sendBlocked()) return false
    scope.launch {
        val chat = loadIdle()
        val card = CapsuleCards.of(model.cardRuns(), follow, chat)
        val input = card?.let(CapsuleCards::input)?.kind
        val (target, kind) = if (card != null && input != null) card to input else chat to CardInputKind.Start
        if (shot == null) {
            submit(target, kind, words, CapsuleCards.conversationOf(target))
            refresh()
            sent(kind)
            return@launch
        }
        UserScreenSend.send(
            context, scope, shot, words,
            conversationId = { CapsuleCards.conversationOf(target) ?: com.wangzan101.vexia_zovex.chat.ConversationStore.shared(context).newConversation() },
            onExpired = {},
        ) { text, conversationId ->
            submit(target, kind, text, conversationId)
            refresh()
            sent(kind)
        }
    }
    return true
}

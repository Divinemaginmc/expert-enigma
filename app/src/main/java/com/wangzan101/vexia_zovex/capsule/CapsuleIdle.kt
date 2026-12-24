package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.CurrentChat

/**
 * 点开空闲图标时卡片接着哪个Conversations(纯逻辑):User此刻在的那个([current],见 [CurrentChat];在胶囊里Speak过的也算,见 [started]);NoneRecords时接着
 * Calls方读出来的Recent那个([recent],进程刚起来", "旧VersionsNoneRecords时才有);两个都None就是一张New chat卡片。
 *
 * [title] 给出Conversations [CurrentChat.Open.id] 的Title(User起的or第一句话),None yet时Back null。
 */
object CapsuleIdle {
    fun chat(current: CurrentChat?, recent: CardView.Chat?, title: (String) -> String? = { null }): CardView.Chat = when (current) {
        null -> recent ?: CardView.Chat(null)
        CurrentChat.Fresh -> CardView.Chat(null, fresh = true)
        // 记着它是「User此刻在的那个」:别的Conversations里已Until", "还挂着的结果不把卡片抢过去(见 [CapsuleCards.of])
        is CurrentChat.Open -> CardView.Chat(current.id, title = title(current.id), current = true)
    }

    /**
     * 在胶囊里Fromor接着SpeakConversations [conversationId] 时,把它记为User此刻在的Conversations:Down次点开空闲图标接着它,
     * 不回到 App 里Up次Open的那个。写不进去不影响Send。
     */
    fun started(store: ConversationStore, conversationId: String) {
        runCatching { store.setCurrent(CurrentChat.Open(conversationId)) }
    }
}

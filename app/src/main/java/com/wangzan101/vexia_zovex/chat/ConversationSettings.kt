package com.wangzan101.vexia_zovex.chat

import com.wangzan101.vexia_zovex.settings.ModelChoice

/**
 * 一个Conversations自己的运行Settings，存在ConversationsDirectory的 `<id>.settings.json` 里。
 * [main] 和 [effort] 在Down一次任务Worked，[autoRead] 在AnswerDone时Worked。各项为 null 时Follow globalSettings。
 */
data class ConversationSettings(
    val main: ModelChoice? = null,
    val effort: String? = null,
    val autoRead: Boolean? = null,
) {
    fun shouldAutoRead(voiceReady: Boolean, global: Boolean): Boolean = voiceReady && (autoRead ?: global)
}

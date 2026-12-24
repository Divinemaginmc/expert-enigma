package com.wangzan101.vexia_zovex.chat.ui

/** Chat页里一个可定位的MessagesLocation。轮次从 0 From;steerIndex 是这一轮插话的序号。 */
sealed interface ChatTarget {
    /** User气泡;steerIndex 为 null 表示这一轮的第一条UserMessages。 */
    data class Message(val turnIndex: Int, val steerIndex: Int?) : ChatTarget

    /** 插话之后Doneor被打断的Answer。 */
    data class Reply(val turnIndex: Int, val steerIndex: Int, val interrupted: Boolean) : ChatTarget

    /** 这一轮的Files卡片。 */
    data class Files(val turnIndex: Int) : ChatTarget

    /** 这一轮的结果卡片。前台汇报有轮次编号时按编号找，Generating的Reply可能排在它前面。 */
    data class Status(val turnIndex: Int, val runId: String? = null) : ChatTarget

    /** 一通Voice call开头那行(从通话页的「通话Records」Skipped来)。 */
    data class Call(val callId: String) : ChatTarget
}

/** 一次性的跳转请求。serial 让连续两次跳到同一处也算New请求。 */
data class ChatJump(val conversationId: String, val target: ChatTarget, val serial: Long)

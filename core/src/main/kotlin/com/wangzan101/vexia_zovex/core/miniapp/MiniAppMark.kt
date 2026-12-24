package com.wangzan101.vexia_zovex.core.miniapp

/**
 * 一轮Conversations里 Vexia Zovex Use mini app做成的一件事，Conversations页在AnswerDown面画出来（设计稿 §8.4）：
 * [batch] 为 null 是存了这个Mini apps（建了orChange了，画成Mini apps卡片），不为 null 是往里写了一批（画成「已记进<Name> · Undo」）。
 * [name] 是当时的Name（Mini apps后来Rename chat", "删了，Records里照旧是当时的）。只给界面看，不进给Model的Up文。
 */
@kotlinx.serialization.Serializable
data class MiniAppMark(val id: String, val name: String, val batch: Long? = null)

package com.wangzan101.vexia_zovex.chat

import kotlinx.serialization.Serializable

/**
 * Conversations里的一通Voice call:接通的时刻", "Hang up的时刻和原因", "有NoneSpeakUp话。
 * 通话里Speak的每一轮照常存进Conversations([com.wangzan101.vexia_zovex.core.agent.Turn.callId] 指回这里的 [id]),
 * 这份Records只给界面用:Chat页在那几轮前后画「Voice call · 9:41」「通话Until · 3:12」,
 * 通话页RightUp角的「通话Records」列出它们。一句话没Speak的通话也记一条,Chat页画成一行。
 *
 * [endMs] 为 null:还在通话里,orOn a call途 App 被杀没来得及RememberHang up。
 * [endReason] 是 [END_IDLE] 这类线UpValue;不认识的当普通Hang up。
 */
@Serializable
data class ConversationCall(
    val id: String,
    val startMs: Long,
    val endMs: Long? = null,
    val endReason: String? = null,
    /** 这一通里有None存进Conversations的轮次;None的在Chat页只画一行「Nothing said」。 */
    val spoke: Boolean = false,
) {
    val durationMs: Long? get() = endMs?.let { (it - startMs).coerceAtLeast(0) }

    companion object {
        const val END_HANGUP = "hangup"
        const val END_IDLE = "idle"
    }
}

/** Records按接通时刻排;同一编号的NewRecords替Use旧的(接通时记一条,Hang up时补UpUntil)。 */
internal fun List<ConversationCall>.upsert(call: ConversationCall): List<ConversationCall> =
    (filterNot { it.id == call.id } + call).sortedBy { it.startMs }

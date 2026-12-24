package com.wangzan101.vexia_zovex.core.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 「Content被拒」的统一认法:各家Speak法不同,流式", "非流式", "整份Reply", "错误帧都按这里认,一律交成 [ModelError.ContentRefused]。
 * 被拒的Reply即使带了一截TextorCalls也不收:那是被掐断的半截,当Answer交出去or执行都不对;空Reply也不能当成「没Talk」去再问一遍。
 *
 * - Gemini:`promptFeedback.blockReason`,or候选的 `finishReason` 是 [GEMINI_FINISHES] 之一(Conversations", "生图", "Read aloud同一组)。
 * - Chat Completions:`finish_reason = content_filter`,orMessages / 增量里有 `refusal`;HTTP 报错or错误帧的代码是 [ERROR_CODES] 之一。
 * - Anthropic:`stop_reason = refusal`。
 * - Responses:Output里有 `refusal` 块,or `incomplete_details.reason = content_filter`。
 */
object Refusal {
    val GEMINI_FINISHES = setOf("SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "IMAGE_SAFETY")
    const val CHAT_FINISH = "content_filter"
    const val ANTHROPIC_STOP = "refusal"
    /** OpenAI-compatibleAPI type(含 Azure)用 HTTP 400 or错误帧报Content被拒时的错误代码。 */
    val ERROR_CODES = setOf("content_filter", "content_policy_violation")

    /** Gemini Reply(整份or一帧)里Notes词被拦:`promptFeedback.blockReason`。 */
    fun geminiBlocked(root: JsonObject): Boolean =
        ((root["promptFeedback"] as? JsonObject)?.get("blockReason") as? JsonPrimitive)?.contentOrNull != null

    /** [refused] 为真就抛 [ModelError.ContentRefused]。 */
    fun check(refused: Boolean) {
        if (refused) throw ModelError.ContentRefused()
    }
}

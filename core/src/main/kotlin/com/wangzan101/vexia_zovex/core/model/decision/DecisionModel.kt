package com.wangzan101.vexia_zovex.core.model.decision

import kotlinx.serialization.json.JsonElement

/** A bounded judgment over options supplied by the caller; it never generates or executes actions. */
fun interface DecisionModel {
    suspend fun choose(
        state: JsonElement,
        instructions: String,
        options: Map<String, String>,
        applicability: String?,
    ): DecisionChoice
}

/** [probability] is the chosen option's probability, not the distribution's confidence statistic. */
data class DecisionChoice(val choice: String, val probability: Double, val applicable: Double? = null)

object DecisionPolicy {
    const val MIN_PROBABILITY = 0.85
    const val MIN_APPLICABLE = 0.85
}

/** Fixed messages only: provider replies and transport exceptions can contain request content or keys. */
sealed class DecisionError(message: String) : Exception(message) {
    class InvalidRequest : DecisionError("决策请求ConfiguringNone效")
    class InvalidResponse : DecisionError("Decision modelBack了None效的Chooseor概率")
    class Network : DecisionError("Decision model网络Connection failedor请求超时")
    class Http(val status: Int) : DecisionError("Decision model请求Error(HTTP $status)")
}

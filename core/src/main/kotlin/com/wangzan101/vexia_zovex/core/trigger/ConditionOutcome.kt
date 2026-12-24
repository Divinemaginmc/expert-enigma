package com.wangzan101.vexia_zovex.core.trigger

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** 条件检查的机器结果；None法解析和执行Error都不能当成条件不成立。 */
sealed interface ConditionOutcome {
    /** [value] 是Down次拿来比的关键Value(如「最Low ¥620」),检查没给时为 null。 */
    data class Checked(val met: Boolean, val evidence: String?, val value: String? = null) : ConditionOutcome
    data class Error(val reason: String) : ConditionOutcome

    companion object {
        const val VALUE_MAX = 80
        private const val EVIDENCE_MAX = 500

        fun parse(answer: String): ConditionOutcome {
            val raw = answer.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val body = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                ?: return Error("条件检查NoneBack可Read的结果")
            val met = (body["met"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
                ?: return Error("条件检查结果缺少 met Status")
            val evidence = text(body["evidence"])?.let { cut(it, EVIDENCE_MAX) }
            val value = text(body["value"])?.let(::normalize)?.ifEmpty { null }
            return Checked(met, evidence, value)
        }

        /** 字符串", "数字", "布尔照原样取;JSON null", "对象", "数组当作None。 */
        private fun text(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

        private val FORMAT = Regex("\\p{Cf}")
        // 安卓的正则(ICU)不认 (?U) 这类内联Mark;用 \p{Z} 收全角空格", "不Use行空格和行/段分隔符
        private val BLANK = Regex("[\\s\\p{Cc}\\p{Z}]+")

        /** 观测Value会进计划页和Down一次的检查Instructions:去掉Format字符,空白与控制字符合成一个空格,按字符(码点)截到 [VALUE_MAX]。 */
        private fun normalize(raw: String): String {
            val flat = raw.replace(FORMAT, " ").replace(BLANK, " ").trim()
            return cut(flat, VALUE_MAX).trimEnd()
        }

        /** 按字符(码点)截到 [max],emoji 等代理对不会被切成半个。 */
        private fun cut(s: String, max: Int): String =
            if (s.codePointCount(0, s.length) <= max) s else s.substring(0, s.offsetByCodePoints(0, max))
    }
}

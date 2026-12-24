package com.wangzan101.vexia_zovex.core.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 字段是 JSON 字符串时取出来;数字", "布尔", "null", "对象", "数组都算None。 */
internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** 字段是任意 JSON 原始Value时取它的文本(数字", "布尔也算,不查是不是字符串);null", "对象", "数组算None。 */
internal fun JsonObject.scalar(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** 用这份 [Json] Configuring解析成 JSON 对象;不是合法 JSON", "or者顶层不是对象,都Back null。 */
internal fun Json.jsonObjectOrNull(text: String): JsonObject? =
    try { parseToJsonElement(text) as? JsonObject } catch (e: Exception) { null }

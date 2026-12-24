package com.wangzan101.vexia_zovex.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * 历史里Tool calling的参数回传给Model时统一走这里。Model给出的参数可能不是合法 JSON 对象(截断", "多余Text", "数组……),
 * 原样回传会让Down一轮请求被Server端 400 拒掉,任务卡死;四家适配器一律Use成空对象 `{}` 再发。
 * Invalid arguments这件事已经在这一步的Tools结果里告诉过Model了。
 */
internal object ToolArgs {
    /** 参数作为 JSON 对象(Anthropic `input`", "Gemini `args`)。 */
    fun obj(argsJson: String): JsonObject =
        runCatching { Json.parseToJsonElement(argsJson).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    /** 参数作为 JSON 字符串(OpenAI-compatible", "Responses 的 `arguments`):合法对象原样发,否则 `{}`。 */
    fun wire(argsJson: String): String =
        if (runCatching { Json.parseToJsonElement(argsJson).jsonObject }.isSuccess) argsJson else "{}"
}

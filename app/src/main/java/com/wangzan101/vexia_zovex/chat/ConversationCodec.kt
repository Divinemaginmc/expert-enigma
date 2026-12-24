package com.wangzan101.vexia_zovex.chat

import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.core.agent.Turn
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * ConversationsFiles的唯一编解码:一个 JSON 数组,一轮一个对象,字段就是 [Turn] 的属性(@Serializable Generate,不再手写字段表),
 * 另加这一轮Export的Files `files`。取DefaultValue的字段不写(空列表", "null", "false),和原先手写的Format一致,旧Files照常读出。
 * 单独一轮读不懂(缺 userText/status 之类)就Skipped这一轮,其余照读。
 */
internal object ConversationCodec {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
    private val files = ListSerializer(SharedFile.serializer())

    fun encode(records: List<Pair<Turn, List<SharedFile>>>): String = JsonArray(records.map { (turn, fs) ->
        val o = json.encodeToJsonElement(Turn.serializer(), turn).jsonObject
        if (fs.isEmpty()) o else JsonObject(o + ("files" to json.encodeToJsonElement(files, fs)))
    }).toString()

    /** 不是 JSON 数组时Back null(损坏的Files);抛 SerializationException 表示根本不是 JSON。 */
    fun decode(text: String): List<Pair<Turn, List<SharedFile>>>? {
        val array = Json.parseToJsonElement(text) as? JsonArray ?: return null
        return array.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val turn = runCatching { json.decodeFromJsonElement(Turn.serializer(), o) }.getOrNull() ?: return@mapNotNull null
            turn to (o["files"] as? JsonArray).orEmpty().mapNotNull { f ->
                runCatching { json.decodeFromJsonElement(SharedFile.serializer(), f) }.getOrNull()
            }
        }
    }
}

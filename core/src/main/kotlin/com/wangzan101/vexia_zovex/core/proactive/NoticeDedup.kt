package com.wangzan101.vexia_zovex.core.proactive

import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * 去重:每个Notifications键Remember见过的SendTime和见过的最New一条Messages的Time,按RecentUse留 [capacity] 个键。
 * 普通Notifications按(键, SendTime)判断;会话样式的Notifications只有比Up次见过的Update的Messages才算New。
 * 只记Time,不记NotificationsContent;键也不原样记:键里带着发Notifications的 App 自定的 tag(可能含会话标识),
 * 内存里和 [encode] 写出去的都只是键的 SHA-256 取前 [ID_HEX] 位十六进制([idOf]),落盘的东西倒推不出原来的键。
 *
 * Messages的Time是发Notifications的 App 填的,不能全信([trusted]):只看Time的话,填到将来的被原样记成水位,之后真的NewMessages永远比它「旧」;
 * 都填 0", "几条挤在同一毫秒的,后面的也永远不算New。所以信不过的Time不进水位,而且有Up回的Content可比时就比Content:
 * 这回的Messages里有NoneUp回没见过的。每条Messages的指纹只在内存里(不落盘:落盘的那份SpeakOK了只有Time),
 * 所以进程重启后头一回没得比,只能看Time——那一回Time又信不过的,算见过。
 */
class NoticeDedup(private val capacity: Int = DEFAULT_CAPACITY) {
    /** [sigs] 是Up次见到的那几条Messages各自的指纹(只在内存里,读回来的None)。 */
    private data class Seen(val postedAtMs: Long, val lastMessageAtMs: Long, val sigs: Set<Long>? = null)

    /** 收Down的一条Notifications里这回才见到的Messages(由旧到New);不是会话样式的为空。 */
    class Admitted(val newMessages: List<NoticeMessage>)

    private val seen = object : LinkedHashMap<String, Seen>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Seen>) = size > capacity
    }

    /** [record] 有NoneNewContent;有就Remember,Back true。 */
    fun accept(record: NoticeRecord): Boolean = admit(record) != null

    /** [record] 有NewContent就Remember,并Speak出里面哪几条Messages是这回才见到的;NoneNewContent为 null。 */
    @Synchronized fun admit(record: NoticeRecord): Admitted? {
        val id = idOf(record.key)
        val before = seen[id]
        if (!record.conversation || record.messages.isEmpty()) {
            val fresh = before == null || record.postedAtMs != before.postedAtMs
            // Up回Messages的指纹留着:这一回只是没带Messages(or都是空的),Down回带了还要有得比
            if (fresh) seen[id] = Seen(record.postedAtMs, before?.lastMessageAtMs ?: Long.MIN_VALUE, before?.sigs)
            return if (fresh) Admitted(emptyList()) else null
        }
        // 记着的水位比这条Notifications的SendTime还晚:不可能是真的,当None
        val mark = before?.lastMessageAtMs?.takeIf { trusted(it, record.postedAtMs) || it < 1 } ?: Long.MIN_VALUE
        val sigs = record.messages.map(::fingerprint)
        val known = before?.sigs
        val new = when {
            before == null -> record.messages
            // 有Up回的Content可比:这回的Messages里Up回没见过的(App 只是把最旧的几条挤出列表", "Time填得不对,都不会算错)
            known != null -> record.messages.filterIndexed { i, _ -> sigs[i] !in known }
            // 重启后头一回:只能看Time,而且只认信得过的Time
            else -> record.messages.filter { trusted(it.atMs, record.postedAtMs) && it.atMs > mark }
        }
        val newest = record.messages.filter { trusted(it.atMs, record.postedAtMs) }.maxOfOrNull { it.atMs }
        val fresh = before == null || new.isNotEmpty()
        // 不算New的也把这回的ContentRemember:Down回才有得比
        seen[id] = Seen(if (fresh) record.postedAtMs else before!!.postedAtMs, maxOf(newest ?: Long.MIN_VALUE, mark), sigs.toSet())
        return if (fresh) Admitted(new) else null
    }

    @Synchronized fun clear() = seen.clear()

    @Synchronized fun size(): Int = seen.size

    /** `{"v":2,"seen":[[键的 id, SendTime, 最NewMessagesTime], …]}`,由旧到New。 */
    @Synchronized fun encode(): String = JsonObject(mapOf(
        "v" to JsonPrimitive(FORMAT),
        "seen" to JsonArray(seen.map { (id, v) ->
            JsonArray(listOf(JsonPrimitive(id), JsonPrimitive(v.postedAtMs), JsonPrimitive(v.lastMessageAtMs)))
        }),
    )).toString()

    companion object {
        const val DEFAULT_CAPACITY = 500
        /** 存Down来的FormatVersions;不是这个Versions的读到就当空的。 */
        const val FORMAT = 2
        const val ID_HEX = 16
        private const val HEX = "0123456789abcdef"

        /** Notifications键的 id:UTF-8 的 SHA-256 取前 [ID_HEX] 位Small写十六进制。手写十六进制,None安卓 34 才有的 HexFormat。 */
        fun idOf(key: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            return buildString(ID_HEX) {
                for (i in 0 until ID_HEX / 2) {
                    val b = digest[i].toInt() and 0xff
                    append(HEX[b ushr 4]); append(HEX[b and 0x0f])
                }
            }
        }

        private fun isId(s: String) = s.length == ID_HEX && s.all { it in HEX }

        /** Messages的Time可以比Notifications的SendTime晚这么多:发Messages的Server器的钟比PhoneFast一点是常事。 */
        const val CLOCK_SKEW_MS = 2 * 60_000L

        /**
         * Messages自己带的Time([atMs],发Notifications的 App 填的)信不信得过:得在 1 和系统Remember的SendTime([postedAtMs])之间,
         * 晚一点点([CLOCK_SKEW_MS])也算。没填的", "填 0 的", "比NotificationsSend晚得多的(填错", "故意填到将来)都信不过。
         * Notifications日志给条目定Time也用这一条。
         */
        fun trusted(atMs: Long, postedAtMs: Long): Boolean = atMs in 1..postedAtMs + CLOCK_SKEW_MS

        /** 一条Messages的指纹(谁Speak的", "Speak了什么", "几点):SHA-256 的前 8 个字节。只用来在内存里比「Up回见没见过」。 */
        private fun fingerprint(m: NoticeMessage): Long {
            val d = MessageDigest.getInstance("SHA-256").digest((m.sender.orEmpty() + "\u0000" + m.text + "\u0000" + m.atMs).toByteArray(Charsets.UTF_8))
            var out = 0L
            for (i in 0 until 8) out = (out shl 8) or (d[i].toLong() and 0xff)
            return out
        }

        /** 读回 [encode] 的结果;读不懂的(损坏", "别的FormatVersions", "id 不像 id)当空的。 */
        fun decode(text: String?, capacity: Int = DEFAULT_CAPACITY): NoticeDedup {
            val d = NoticeDedup(capacity)
            if (text.isNullOrBlank()) return d
            runCatching {
                val o = Json.parseToJsonElement(text).jsonObject
                require(o.getValue("v").jsonPrimitive.int == FORMAT)
                val entries = o.getValue("seen").jsonArray.map { e ->
                    val a = e.jsonArray
                    val id = a[0].jsonPrimitive.content
                    require(a[0].jsonPrimitive.isString && isId(id))
                    id to Seen(a[1].jsonPrimitive.long, a[2].jsonPrimitive.long)
                }
                entries.forEach { (k, v) -> d.seen[k] = v }
            }.onFailure { d.seen.clear() }
            return d
        }
    }
}

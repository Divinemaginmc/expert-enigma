package com.wangzan101.vexia_zovex.core.remote

import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * 别的 AI 的一次Calls,Phone最多攥着多久不回(等 Vexia Zovex 回话", "等有要紧的New进展):由Phone定,按每个客户端实际学。
 * 各家客户端等一次Calls的Up限不同", "它的Model也不知道,所以不让Other party猜:没见过它Discard时用 [START_MS];
 * 见过它在多久时Discard(Connection被关掉),之后就攥到那之前的 3/4,留出网络和转发的余量。Discard了也不丢东西:Vexia Zovex 照常做,
 * Down一次看从游标接Up。记在 [file] 里,Use进程None再学一遍;[file] 为 null 时只记在内存。
 */
class ClientHolds(private val file: File? = null) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), Long.serializer())
    private val gaveUpAfter: MutableMap<String, Long> by lazy {
        file?.takeIf { it.isFile }?.let { runCatching { json.decodeFromString(serializer, it.readText()).toMutableMap() }.getOrNull() } ?: mutableMapOf()
    }

    /** 这个客户端([key] 认是谁)的一次Calls最多攥多久。 */
    @Synchronized fun holdMs(key: String): Long = gaveUpAfter[key]?.let { minOf(START_MS, it * 3 / 4) } ?: START_MS

    /** 这个客户端在一次Calls等了 [afterMs] 时Discard了:RememberRecent这次,之后攥得比它短。 */
    @Synchronized fun gaveUp(key: String, afterMs: Long) {
        if (afterMs <= 0) return
        gaveUpAfter[key] = afterMs
        val f = file ?: return
        try {
            f.parentFile?.mkdirs()
            AtomicFiles.write(f, json.encodeToString(serializer, gaveUpAfter), durable = false)
        } catch (_: IOException) {
        }
    }

    companion object {
        /** 还没见过一个客户端Discard时攥多久:比常见客户端(30 秒起)的Up限短,又够前台Speak完一句。 */
        const val START_MS = 20_000L
    }
}

package com.wangzan101.vexia_zovex.frontdesk

import com.wangzan101.vexia_zovex.core.learn.memory.MemoryIndex
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryItem
import com.wangzan101.vexia_zovex.core.model.takeWhole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** 放进前台Context的相关Memory总共最多这么多字。 */
const val DESK_MEMORY_MAX_CHARS = 1_500

/** 每句话最多取这么多条相关Memory。 */
private const val DESK_MEMORY_ITEMS = 5

/** 查一次Memory最多等这么久;读MemoryFiles卡住时只少这一段,前台照常Talk。 */
const val DESK_MEMORY_TIMEOUT_MS = 3_000L

/**
 * 前台每句User原话的相关Memory:按这句话检索,一条一行,总长不超过 [DESK_MEMORY_MAX_CHARS];
 * 没检索到", "or超过 [timeoutMs] 还没读出来时为 null。Read only本机Memory,Offline。
 */
class AppDeskMemory(
    private val items: () -> List<MemoryItem>,
    private val timeoutMs: Long = DESK_MEMORY_TIMEOUT_MS,
) {
    suspend fun recall(text: String): String? {
        return withTimeoutOrNull(timeoutMs) {
            runInterruptible(Dispatchers.IO) { render(MemoryIndex(items()).search(text, DESK_MEMORY_ITEMS).map { it.first }) }
        }
    }

    private fun render(found: List<MemoryItem>): String? {
        val out = StringBuilder()
        for (item in found) {
            val line = "- " + item.content
            val next = if (out.isEmpty()) line else "\n$line"
            if (out.length + next.length > DESK_MEMORY_MAX_CHARS) {
                // 第一条就超长时截短放进去,别的放不Down就不放了。
                if (out.isEmpty()) out.append(line.takeWhole(DESK_MEMORY_MAX_CHARS))
                break
            }
            out.append(next)
        }
        return out.toString().ifBlank { null }
    }
}

package com.wangzan101.vexia_zovex.memory.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStatus
import com.wangzan101.vexia_zovex.memory.MemoryRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings首页「Memory」「Skills」两行Line end的数:记了几条(About you", "Preferences", "How-tos),有几个Skills。 */
data class MemorySummary(val memories: Int, val skills: Int)

/** 进页面时(和 [refresh] 变了时)在Background读一次;读出之前是 null。 */
@Composable
fun rememberMemorySummary(runtime: MemoryRuntime, refresh: Any? = null): State<MemorySummary?> = produceState<MemorySummary?>(null, runtime, refresh) {
    value = withContext(Dispatchers.IO) { runCatching { runtime.summary() }.getOrNull() }
}

private fun MemoryRuntime.summary(): MemorySummary {
    val items = store().items.value
    return MemorySummary(
        memories = items.count { it.status == MemoryStatus.active },
        skills = skills().list().size,
    )
}

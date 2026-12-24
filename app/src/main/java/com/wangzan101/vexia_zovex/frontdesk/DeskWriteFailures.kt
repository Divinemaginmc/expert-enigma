package com.wangzan101.vexia_zovex.frontdesk

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 外部入口的写入ErrorRecords。Error按 (Calls方, Conversations, runId) 记；只保留Recent 64 条编号，不记正文和异常Details。
 *
 * 语义：
 * - send 等到了自己的任务Until：Error的 run 由 [Write.failed] 直接Report，并从共享表里清掉同 runId 的Records。
 * - send Wait超时后任务才Error：Error留在共享表里。Down一次 read 领取该Conversations任一条，orDown一次 send 在FromNew
 *   run 前领取旧 run，谁先拿到谁Report；Read方发现Error就Refuse，不再把一轮没存Down的Conversations当成SaveOK。
 * - 同一Conversations的New send From前先领取旧Error并Refuse，避免旧Error留到New chatOK之后才在 read 里冒出。
 */
internal class DeskWriteFailures {
    private data class Failure(val caller: String, val conversation: String, val run: String)
    private val failures = MutableStateFlow<List<Failure>>(emptyList())

    /** 一次写入任务：[job] 等它Until，[failed] 是它自己的ErrorMark（不受共享表被OtherCalls先领取影响）。 */
    class Write internal constructor(val job: Job, private val failedFlag: AtomicBoolean) {
        val failed: Boolean get() = failedFlag.get()
    }

    fun launch(scope: CoroutineScope, caller: String, conversation: String, run: String, block: suspend () -> Unit): Write {
        val failed = AtomicBoolean(false)
        val job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed.set(true)
                failures.update { (it + Failure(caller, conversation, run)).takeLast(64) }
            }
        }
        return Write(job, failed)
    }

    /** 领取一条ErrorRecords；[run] 为 null 时领取该Calls方在该Conversations里的任意一条（按Records先后）。 */
    fun take(caller: String, conversation: String, run: String? = null): Boolean {
        var taken = false
        failures.update { current ->
            val index = current.indexOfFirst {
                it.caller == caller && it.conversation == conversation && (run == null || it.run == run)
            }
            if (index < 0) {
                taken = false
                current
            } else {
                taken = true
                current - current[index]
            }
        }
        return taken
    }

    fun changes(caller: String, conversation: String) =
        failures.filter { list -> list.any { it.caller == caller && it.conversation == conversation } }.map { }
}

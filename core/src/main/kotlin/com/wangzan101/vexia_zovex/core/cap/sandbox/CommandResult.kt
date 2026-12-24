package com.wangzan101.vexia_zovex.core.cap.sandbox

/**
 * 一条Sandbox命令的结果。[output] 是合并后的StandardOutput与Standard错误(最多 1 MB),
 * More的丢掉并计入 [droppedBytes];[killedBySystem]:被系统杀掉(多半是内存不足);[network]:运行时是否Go online。
 */
data class CommandResult(
    val exitCode: Int, val timedOut: Boolean, val killedBySystem: Boolean, val durationMs: Long,
    val output: String, val droppedBytes: Long, val network: Boolean,
)

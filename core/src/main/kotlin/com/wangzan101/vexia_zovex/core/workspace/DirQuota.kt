package com.wangzan101.vexia_zovex.core.workspace

import java.io.File

/**
 * 一组按次存放的Directory(每次运行一个)的字节配额:量出各DirectoryLargeSmall,超了从最旧的删起,删到腾出所需空间为止。
 * Detailed追踪(TraceDisk)和Run records(RunStore)共用这一套。
 */
object DirQuota {
    fun sizeOf(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** 按 [oldestFirst] 的顺序删,直到腾出 [need] 字节;[sizes] 是各Directory的LargeSmall。Back实际腾出的字节数。 */
    fun evict(oldestFirst: List<File>, sizes: Map<File, Long>, need: Long): Long {
        var freed = 0L
        for (dir in oldestFirst) {
            if (freed >= need) break
            if (dir.deleteRecursively()) freed += sizes[dir] ?: 0L
        }
        return freed
    }
}

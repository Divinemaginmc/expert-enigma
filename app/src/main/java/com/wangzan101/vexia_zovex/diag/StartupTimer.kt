package com.wangzan101.vexia_zovex.diag

/**
 * 冷启动度量:[com.wangzan101.vexia_zovex.VexiaZovexApp.onCreate] 主线程Up的每一步记一次耗时,Until时留一份 [StartupReport]
 * 给Diagnostics(总耗时和最慢的几步)。只量不Change:哪一步该挪到Background,等有了真机Up的Data再定。
 *
 * [nanoTime] 是计时用的时钟,TestUse成可控的。
 */
class StartupTimer(private val nanoTime: () -> Long = System::nanoTime) {
    private val began = nanoTime()
    private val steps = mutableListOf<StartupReport.Step>()

    /** 量一步;Error照样Remember耗时再抛。 */
    fun <T> step(name: String, block: () -> T): T {
        val start = nanoTime()
        try {
            return block()
        } finally {
            steps += StartupReport.Step(name, (nanoTime() - start) / 1_000_000)
        }
    }

    /** 收尾:[sinceProcessStartMs] 是进程起来到Now的时长(拿不到为 null)。 */
    fun finish(sinceProcessStartMs: Long? = null): StartupReport =
        StartupReport((nanoTime() - began) / 1_000_000, sinceProcessStartMs, steps.toList())
}

/** 一次冷启动:onCreate 总耗时", "进程起来到 onCreate Until的时长", "按先后的各步。 */
data class StartupReport(val onCreateMs: Long, val sinceProcessStartMs: Long?, val steps: List<Step>) {
    data class Step(val name: String, val ms: Long)

    /** 最慢的 [n] 步,慢的在前。 */
    fun slowest(n: Int = SLOWEST): List<Step> = steps.sortedByDescending { it.ms }.take(n)

    /** 一行概要(进日志用)。 */
    fun summary(): String = "cold start: onCreate ${onCreateMs} ms" +
        (sinceProcessStartMs?.let { ", since process start $it ms" } ?: " ") +
        "; slowest: " + slowest().joinToString { "${it.name} ${it.ms} ms" }

    companion object {
        const val SLOWEST = 5

        /** 这个进程的那一次;onCreate 走完之前为 null。 */
        @Volatile var last: StartupReport? = null
    }
}

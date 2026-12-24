package com.wangzan101.vexia_zovex.diag

import java.io.File
import java.time.Instant

/**
 * `files/crash/` Down的崩溃Records:一次崩溃一个Files `<毫秒Time>-<类别>.txt`,最多留 [MAX_FILES] 个。
 * Source有两处:进程里没接住的异常(全局 handler 当场写),和系统Remember的Up次进程怎么退出的(ANR", "native 崩溃", "Low内存被杀,
 * 启动时补记;[importExits] 按Time记到哪了,同一次退出只记一次)。
 * 同一份Records也用来数「短Time里连着崩」([inCrashLoop]):连着崩时启动不Automatic拉起渠道", "主动Capabilities这些Background活。
 */
class CrashRecords(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {

    enum class Kind(val id: String, val countsAsLoop: Boolean) {
        Crash("crash", true),
        Anr("anr", true),
        Native("native", true),
        /** 系统内存紧被杀:不是 Vexia Zovex 自己Error,只Remember来,不算连着崩。 */
        LowMemory("lowmemory", false),
    }

    data class Entry(val atMs: Long, val kind: Kind, val process: String, val headline: String, val file: File)

    /** 系统Remember的一次进程退出(只收要记的几类);[trace] 读得到时是 ANR 当时的线程堆栈。 */
    data class Exit(val atMs: Long, val kind: Kind, val process: String, val description: String, val details: String, val trace: () -> String? = { null })

    fun record(kind: Kind, atMs: Long, process: String, headline: String, body: String): File? = runCatching {
        dir.mkdirs()
        var f = File(dir, "$atMs-${kind.id}.txt")
        if (f.exists()) f = File(dir, "$atMs-${kind.id}-${System.nanoTime() % 1000}.txt")
        f.writeText(
            "kind: ${kind.id}\nprocess: $process\nat: ${Instant.ofEpochMilli(atMs)}\nheadline: ${headline.lineSequence().firstOrNull().orEmpty().take(MAX_HEADLINE)}\n\n$body",
        )
        prune()
        f
    }.getOrNull()

    /** 没接住的异常:类名和Messages(加Up最里层的原因)作一行Title,整段堆栈作正文。 */
    fun recordUncaught(thread: Thread, error: Throwable, process: String): File? =
        record(Kind.Crash, clock(), process, headline(error), "thread: ${thread.name}\n\n${error.stackTraceToString()}")

    /** New的在前。 */
    fun list(): List<Entry> = files().mapNotNull(::parse).sortedByDescending { it.atMs }

    /** Recent [LOOP_WINDOW_MS] 里算作Error的崩溃到了 [LOOP_THRESHOLD] 次。 */
    fun inCrashLoop(): Boolean {
        val now = clock()
        return list().count { it.kind.countsAsLoop && now - it.atMs in 0..LOOP_WINDOW_MS } >= LOOP_THRESHOLD
    }

    /** 把系统Remember的退出补进Records:只记Up次补到的Time之后的,补完把Time往前推。BackNew记了几条。 */
    fun importExits(exits: List<Exit>): Int {
        if (exits.isEmpty()) return 0
        val mark = File(dir, SEEN_FILE)
        val seen = runCatching { mark.readText().trim().toLong() }.getOrDefault(0L)
        val fresh = exits.filter { it.atMs > seen }.sortedBy { it.atMs }
        fresh.forEach { e ->
            val trace = runCatching { e.trace() }.getOrNull()
            record(e.kind, e.atMs, e.process, e.description.ifBlank { e.kind.id }, e.details + (trace?.let { "\n\n$it" }.orEmpty()))
        }
        runCatching {
            dir.mkdirs()
            mark.writeText(maxOf(seen, exits.maxOf { it.atMs }).toString())
        }
        return fresh.size
    }

    private fun files(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }.orEmpty().toList()

    private fun prune() {
        files().sortedByDescending { it.name.substringBefore('-').toLongOrNull() ?: 0L }.drop(MAX_FILES).forEach { it.delete() }
    }

    private fun parse(f: File): Entry? = runCatching {
        val at = f.name.substringBefore('-').toLong()
        val kindId = f.name.removeSuffix(".txt").split('-').getOrNull(1)
        val kind = Kind.entries.firstOrNull { it.id == kindId } ?: return null
        val head = f.bufferedReader().useLines { lines -> lines.take(5).toList() }
        fun field(name: String) = head.firstOrNull { it.startsWith("$name: ") }?.substringAfter(": ").orEmpty()
        Entry(at, kind, field("process"), field("headline"), f)
    }.getOrNull()

    companion object {
        const val MAX_FILES = 20
        const val LOOP_WINDOW_MS = 10 * 60_000L
        const val LOOP_THRESHOLD = 3
        private const val MAX_HEADLINE = 300
        private const val SEEN_FILE = "exits-seen"

        fun headline(error: Throwable): String {
            val root = generateSequence(error) { it.cause.takeIf { c -> c !== it } }.take(20).last()
            fun one(t: Throwable) = t.javaClass.name + (t.message?.lineSequence()?.firstOrNull()?.let { ": $it" }.orEmpty())
            return one(error) + if (root !== error) " (caused by ${one(root)})" else " "
        }
    }
}

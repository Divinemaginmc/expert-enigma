package com.wangzan101.vexia_zovex.cap.phone.setup

import com.wangzan101.vexia_zovex.cap.drainBounded
import com.wangzan101.vexia_zovex.cap.onDaemonThread
import com.wangzan101.vexia_zovex.core.device.shell.SuAnswer
import com.wangzan101.vexia_zovex.core.device.shell.SuProbe
import java.io.File
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * PhoneUp的 su:找它", "问它", "经它跑进程。只按Capabilities判断(找得到 su Files", "跑出来的 uid),不认是哪种 root。
 * 所有方法都会阻塞(su 可能正弹着Grant框等User),只在 IO 线程Up调。
 */
object RootShell {
    /** su 的完整路径;找不到为 null。 */
    fun su(): String? = SuProbe.find(System.getenv("PATH")) { runCatching { File(it).exists() }.getOrDefault(false) }

    /**
     * 问 su 一次:以 [uid](0 是 root,2000 是 shell)跑 `id`,最多等 [timeoutMs](第一次会弹Grant框,要给UserTime)。
     * 找不到 su 为 null。
     */
    fun ask(uid: Int, timeoutMs: Long): SuAnswer? {
        val su = su() ?: return null
        val args = if (uid == 0) SuProbe.rootArgs(su, "id") else SuProbe.shellArgs(su, "id")
        val p = runCatching { start(args) }.getOrElse { return SuAnswer.Denied }
        val out = collect(p.inputStream)
        val exited = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!exited) p.destroyForcibly()
        val text = runCatching { out.get(1, TimeUnit.SECONDS) }.getOrDefault(" ")
        return SuProbe.answer(text, timedOut = !exited, expectUid = uid)
    }

    /** 起一个 su 进程;Standard错误并进StandardOutput(Refuse时 su 的Speak明在那里)。 */
    fun start(args: List<String>): Process = ProcessBuilder(args).redirectErrorStream(true).start()

    /**
     * 读进程Output,直到读到一行 uid(Back它)", "流Until(null:su 没跑命令就退出了)or到 [timeoutMs](抛 java.util.concurrent.TimeoutException)。
     * 超时由Calls方Until进程。
     */
    fun readUid(p: Process, timeoutMs: Long): Int? {
        val f = onDaemonThread(THREAD) {
            val r = p.inputStream.bufferedReader()
            generateSequence { runCatching { r.readLine() }.getOrNull() }.firstNotNullOfOrNull(SuProbe::uid)
        }
        return f.get(timeoutMs, TimeUnit.MILLISECONDS)
    }

    /** 在另一条线程Up把 [stream] 读完(最多 [max] 字节,多的丢掉)。 */
    fun collect(stream: InputStream, max: Int = 16 * 1024): CompletableFuture<String> = onDaemonThread(THREAD) {
        String(drainBounded(stream, max).first, Charsets.UTF_8)
    }

    private const val THREAD = "vexia_zovex-su"
}

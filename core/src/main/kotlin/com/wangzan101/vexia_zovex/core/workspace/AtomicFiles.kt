package com.wangzan101.vexia_zovex.core.workspace

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * SmallFiles的「先写临时Files", "再Use到目标」和读不出来时的「坏Files留现场」。
 *
 * 各Calls点原来的落盘Strategy并不相同，这里只把写法收成一处，**Strategy由Calls点照原样传参**：
 * - [durable]：Rename chat前 fsync（断电后不会留DownChange了名却是空的Files）。不传就不落盘。
 * - [Move]：临时Files怎么Use到目标Up。`renameTo` Error只Back false，`Files.move` Error抛异常。
 * - [Fallback]：Use不过去时怎么办（报给Calls方 / 直接覆盖写目标 / 删掉目标再Rename chat一次）。
 *
 * 不建父Directory：要建的Calls点自己建（原来没建的，父Directory不在就照旧Error）。
 */
object AtomicFiles {
    enum class Move {
        /** `File.renameTo`；ErrorBack false。 */
        Rename,
        /** `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)`；Error抛异常。 */
        Atomic,
        /** 先 `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)`，抛异常就Try again `renameTo`。 */
        AtomicThenRename,
    }

    enum class Fallback {
        /** 不补救：Back false，临时Files留着由Calls方处理。 */
        None,
        /** 直接覆盖写目标（退回非原子写），再删临时Files。 */
        WriteDirect,
        /** 删掉目标再Rename chat一次；这次的结果就是BackValue。 */
        DeleteAndRetry,
    }

    /** Default的临时Files：目标旁边的 `<Name>.tmp`。 */
    fun tempFor(target: File): File = File(target.parentFile, target.name + ".tmp")

    /**
     * 把 [bytes] 写到 [temp]，再按 [move] Use到 [target]；Use不过去时按 [fallback] 处理。
     * BackContent是否已经在 [target] Up。写临时FilesError", "[Move.Atomic] Use不过去时照常抛出。
     */
    fun write(
        target: File,
        bytes: ByteArray,
        durable: Boolean,
        move: Move = Move.Atomic,
        fallback: Fallback = Fallback.None,
        temp: File = tempFor(target),
    ): Boolean {
        if (durable) FileOutputStream(temp).use { out -> out.write(bytes); out.fd.sync() }
        else temp.writeBytes(bytes)
        if (replace(temp, target, move)) return true
        return when (fallback) {
            Fallback.None -> false
            Fallback.WriteDirect -> { target.writeBytes(bytes); temp.delete(); true }
            Fallback.DeleteAndRetry -> { target.delete(); temp.renameTo(target) }
        }
    }

    /** 文本按 UTF-8 写，其余同 [write]。 */
    fun write(
        target: File,
        text: String,
        durable: Boolean,
        move: Move = Move.Atomic,
        fallback: Fallback = Fallback.None,
        temp: File = tempFor(target),
    ): Boolean = write(target, text.toByteArray(Charsets.UTF_8), durable, move, fallback, temp)

    private fun replace(temp: File, target: File, move: Move): Boolean = when (move) {
        Move.Rename -> temp.renameTo(target)
        Move.Atomic -> {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            true
        }
        Move.AtomicThenRename -> try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            true
        } catch (_: Exception) {
            temp.renameTo(target)
        }
    }

    /** 坏Files怎么留现场。Name都是 `<原名>.<标签>-<Time>`，[dedupe] 时同名已存在就加 `-1`", "`-2`…… */
    enum class Quarantine(internal val tag: String) {
        /** Make a copy `.corrupt-<毫秒>`，原Files留在原处（随后照常被重写）。CopyError抛异常。 */
        CopyCorrupt("corrupt"),
        /** Rename chat成 `.corrupt-<毫秒>`。Rename chatErrorBack null。 */
        RenameCorrupt("corrupt"),
        /** Rename chat成 `.bad-<毫秒>`。Rename chatErrorBack null。 */
        RenameBad("bad"),
        /** `Files.move(ATOMIC_MOVE)` 挪成 `.broken-<yyyyMMddHHmmss>`（本地Time zone）。挪不动抛异常。 */
        MoveBroken("broken"),
    }

    /**
     * 按 [style] 把 [file] 留成现场，Back留Down的那份；[Quarantine.RenameCorrupt]", "[Quarantine.RenameBad] Rename chatError时Back null。
     * [dedupe] 为 false 时不查重名（同名已存在时由 `renameTo` 照系统行为处理），用于原来就不查的Calls点。
     */
    fun quarantine(file: File, style: Quarantine, now: Long = System.currentTimeMillis(), dedupe: Boolean = true): File? {
        val stamp = if (style == Quarantine.MoveBroken) SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(now) else now.toString()
        val base = "${file.name}.${style.tag}-$stamp"
        var backup = File(file.parentFile, base)
        var n = 1
        if (dedupe) while (backup.exists()) backup = File(file.parentFile, "$base-${n++}")
        return when (style) {
            Quarantine.CopyCorrupt -> { file.copyTo(backup); backup }
            Quarantine.RenameCorrupt, Quarantine.RenameBad -> backup.takeIf { file.renameTo(it) }
            Quarantine.MoveBroken -> { Files.move(file.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE); backup }
        }
    }
}

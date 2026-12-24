package com.wangzan101.vexia_zovex.cap.sandbox

import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate
import java.io.File

/**
 * PRoot 里能看到的 /dev。不绑整个 /dev:`/dev/socket/`(比如 dnsproxyd,经它能让系统替Sandbox做域名解析)
 * 和 binder Device(`/dev/binder`", "`/dev/hwbinder`", "`/dev/vndbinder`,经系统Server能把Data带出去)
 * 都能绕过Offline,所以只绑Down面这些字符Device;`/dev/fd`", "`/dev/stdin` 等在根Files系统里建成指向 /proc 的符号链接。
 */
object ProotDevices {
    /** 宿主Up存在才绑;同一路径绑到Sandbox里同一Location。 */
    val DEVICE_BINDS = listOf(
        "/dev/null",
        "/dev/zero",
        "/dev/random",
        "/dev/urandom",
        "/dev/tty",
        "/dev/ptmx",
        "/dev/pts",
    )

    /** 根Files系统 /dev 里的符号链接:Name → 目标。 */
    val DEV_SYMLINKS = linkedMapOf(
        "fd" to "/proc/self/fd",
        "stdin" to "/proc/self/fd/0",
        "stdout" to "/proc/self/fd/1",
        "stderr" to "/proc/self/fd/2",
    )

    /** PRoot 的 `-b` 参数(只含宿主Up存在的Device)。 */
    fun bindArgs(exists: (String) -> Boolean = { File(it).exists() }): List<String> =
        DEVICE_BINDS.filter(exists).flatMap { listOf("-b", it) }

    /** 在根Files系统里建 /dev Directory和 [DEV_SYMLINKS];已是对的不动。经关口:dev 被Use成链接时不会建到外面去。 */
    fun prepareRootfsDev(rootfs: File, gate: WorkspaceFileGate) {
        for ((name, target) in DEV_SYMLINKS) gate.symlink(rootfs, "dev/$name", target)
    }
}

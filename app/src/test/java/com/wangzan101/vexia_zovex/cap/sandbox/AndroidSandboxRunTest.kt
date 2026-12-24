package com.wangzan101.vexia_zovex.cap.sandbox

import com.wangzan101.vexia_zovex.core.workspace.SandboxTree
import com.wangzan101.vexia_zovex.core.workspace.SandboxError
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
class AndroidSandboxRunTest {
    private val tmp: File = Files.createTempDirectory("android-sandbox-run").toFile()
    private val sb = AndroidSandbox(SandboxDirs(File(tmp, "files/sandbox"), File(tmp, "cache"), File(tmp, "lib"), JVM_GATE, SandboxTree()), { SandboxStatus.Ready(false) }, { emptyList() })

    @Test fun cwdOutsideWorkspaceRejected() = runBlocking {
        for (cwd in listOf("../..", "/etc", "/opt/vexia_zovex/skills/x", "a/../../b")) {
            try {
                sb.run("c1", listOf("true"), cwd, 1_000) {}
                fail("cwd $cwd was accepted")
            } catch (e: SandboxError) {
                assertEquals(cwd, "path_outside_workspace", e.code)
            }
        }
    }

    /** SkillsDirectory还没同步也先建OK再绑:源Directory缺了 PRoot 会往命令Output里写警告。 */
    @Test fun bindSourcesExistBeforeLaunch() = runBlocking {
        val dirs = SandboxDirs(File(tmp, "s3/files/sandbox"), File(tmp, "s3/cache"), File(tmp, "s3/lib"), JVM_GATE, SandboxTree())
        val sb = AndroidSandbox(dirs, { SandboxStatus.Ready(false) }, { emptyList() })
        assertFalse(dirs.skills.exists())
        runCatching { sb.run("c1", listOf("true"), null, 1_000) {} } // JVM UpNone启动器,启动本身会Error
        assertTrue(dirs.skills.isDirectory)
        assertTrue(dirs.workspace(WorkspaceKey.Conversation("c1")).isDirectory)
        assertTrue(dirs.tmp.isDirectory)
    }

    @Test fun existingSandboxGetsUpdatedClientScript() = runBlocking {
        val dirs = SandboxDirs(File(tmp, "client/files/sandbox"), File(tmp, "client/cache"), File(tmp, "client/lib"), JVM_GATE, SandboxTree())
        val client = File(dirs.rootfs, "usr/local/bin/vexia_zovex")
        client.parentFile!!.mkdirs()
        client.writeText("old bridge")
        val sb = AndroidSandbox(dirs, { SandboxStatus.Ready(false) }, { emptyList() },
            clientScript = { "new bridge".toByteArray() })
        runCatching { sb.run("c1", listOf("true"), null, 1_000) {} } // JVM Up不启动 PRoot
        assertEquals("new bridge", client.readText())
        assertTrue(client.canExecute())
    }

    /** Tool calling时Runtime还没OK:From准备并等它;准备Done就就绪,超时Back当时的Status,Not supported不等。 */
    @Test fun awaitReadyStartsPreparationAndWaits() = runBlocking {
        var status: SandboxStatus = SandboxStatus.NotInstalled
        var starts = 0
        val dirs = SandboxDirs(File(tmp, "s4/files/sandbox"), File(tmp, "s4/cache"), File(tmp, "s4/lib"), JVM_GATE, SandboxTree())
        val sb = AndroidSandbox(dirs, { status }, { emptyList() }, startPreparing = {
            starts++
            kotlinx.coroutines.GlobalScope.launch { kotlinx.coroutines.delay(50); status = SandboxStatus.Ready(false) }
        })
        assertEquals(SandboxStatus.Ready(false), sb.awaitReady(5_000))
        assertEquals(1, starts)
        assertEquals(SandboxStatus.Ready(false), sb.awaitReady(5_000))
        assertEquals(1, starts) // Ready不再准备

        status = SandboxStatus.Installing(10, "Unpacking")
        val slow = AndroidSandbox(dirs, { status }, { emptyList() }, startPreparing = { kotlinx.coroutines.GlobalScope.launch { kotlinx.coroutines.delay(60_000) } })
        assertEquals(SandboxStatus.Installing(10, "Unpacking"), slow.awaitReady(100))

        status = SandboxStatus.Unsupported("x86")
        assertEquals(SandboxStatus.Unsupported("x86"), AndroidSandbox(dirs, { status }, { emptyList() }, startPreparing = { fail("must not prepare"); null }).awaitReady(100))
        status = SandboxStatus.Broken("坏了")
        assertEquals(SandboxStatus.Broken("坏了"), AndroidSandbox(dirs, { status }, { emptyList() }).awaitReady(100))
    }

    @Test fun preparerNeedsWork() {
        assertTrue(RuntimePreparer.needsWork(SandboxStatus.NotInstalled, null, "v2", skipBroken = false))
        assertTrue(RuntimePreparer.needsWork(SandboxStatus.Ready(false), "v1", "v2", skipBroken = false)) // Vexia Zovex 升级了
        assertFalse(RuntimePreparer.needsWork(SandboxStatus.Ready(true), "v2", "v2", skipBroken = false))
        assertFalse(RuntimePreparer.needsWork(SandboxStatus.Ready(false), "v2", "v2", skipBroken = false, pendingPackages = true))
        assertTrue(RuntimePreparer.needsWork(SandboxStatus.Ready(true), "v2", "v2", skipBroken = false, pendingPackages = true))
        assertTrue(RuntimePreparer.needsWork(SandboxStatus.Broken("x"), "v2", "v2", skipBroken = false))
        assertFalse(RuntimePreparer.needsWork(SandboxStatus.Broken("x"), "v2", "v2", skipBroken = true))
        assertFalse(RuntimePreparer.needsWork(SandboxStatus.Installing(5, "Unpacking"), null, "v2", skipBroken = false))
        assertFalse(RuntimePreparer.needsWork(SandboxStatus.Unsupported("x86"), null, "v2", skipBroken = false))
    }

    @Test fun exit124OnlyCountsAsTimeoutAtTheLimit() {
        assertFalse(sb.launcherTimedOut(124, 200, 60))
        assertTrue(sb.launcherTimedOut(124, 59_600, 60))
        assertFalse(sb.launcherTimedOut(1, 60_000, 60))
    }

    /** 255 且NoneOutput = 启动器没能把命令跑起来(见 #1429);命令自己 exit 255 但带Output", "or别的退出码都不算。 */
    @Test fun exit255WithNoOutputIsLauncherFailure() {
        assertTrue(sb.launcherFailedToStart(255, " "))
        assertTrue(sb.launcherFailedToStart(255, "\n"))
        assertFalse(sb.launcherFailedToStart(255, "proot error: something"))
        assertFalse(sb.launcherFailedToStart(1, " "))
        assertFalse(sb.launcherFailedToStart(0, " "))
    }

    /** WorkspaceUp限Default 4 GB(与SettingsDefault档一致),注入档位后逐次现取。 */
    @Test fun workspaceMaxComesFromTheConfiguredTier() {
        assertEquals(com.wangzan101.vexia_zovex.core.cap.sandbox.SANDBOX_WORKSPACE_MAX_BYTES, sb.workspaceMaxBytes())
        var mb = 4L shl 30
        val tiered = AndroidSandbox(
            SandboxDirs(File(tmp, "tier/files/sandbox"), File(tmp, "tier/cache"), File(tmp, "tier/lib"), JVM_GATE, SandboxTree()),
            { SandboxStatus.Ready(false) }, { emptyList() }, workspaceMax = { mb },
        )
        assertEquals(4L shl 30, tiered.workspaceMaxBytes())
        mb = 32L shl 30
        assertEquals(32L shl 30, tiered.workspaceMaxBytes())
    }

    /** 渠道Images", "Computer传来的Files判断Workspace余量都走 hasRoom:跟Current档位,不是写死的DefaultValue。 */
    @Test fun hasRoomFollowsTheConfiguredTier() {
        val dirs = SandboxDirs(File(tmp, "room/files/sandbox"), File(tmp, "room/cache"), File(tmp, "room/lib"), JVM_GATE, SandboxTree())
        val key = WorkspaceKey.Conversation("c1")
        dirs.workspace(key).apply { mkdirs() }.resolve("a.bin").writeBytes(ByteArray(4096))
        fun sandbox(max: Long) = AndroidSandbox(dirs, { SandboxStatus.Ready(false) }, { emptyList() }, workspaceMax = { max })
        assertFalse(sandbox(2048).hasRoom(key))
        assertTrue(sandbox(8192).hasRoom(key))
        assertTrue(sandbox(8192).hasRoom(key, incoming = 4096))
        assertFalse(sandbox(8192).hasRoom(key, incoming = 4097))
    }

    @Test fun shareGoesToExporterWithItsOwnWorkspace() = runBlocking {
        val dirs = SandboxDirs(File(tmp, "s2/files/sandbox"), File(tmp, "s2/cache"), File(tmp, "s2/lib"), JVM_GATE, SandboxTree())
        val calls = mutableListOf<Pair<String, String>>()
        var fail: Exception? = null
        val sb = AndroidSandbox(dirs, { SandboxStatus.Ready(false) }, { emptyList() }, exporter = { g, n ->
            // 交给Export的是过了关口的句柄:Content从它读
            calls += String(g.read(0, 100)) to n; fail?.let { throw it }; com.wangzan101.vexia_zovex.cap.sandbox.SharedFile(n, g.size, "Download/Vexia Zovex/$n", "content://x")
        })
        val f = sb.hostPath("c1", "out/a.txt", forWrite = true)!!.apply { parentFile?.mkdirs(); writeText("a") }
        assertEquals("Download/Vexia Zovex/a.txt", sb.share(f, "a.txt"))
        assertEquals("a" to "a.txt", calls.single())
        // Workspace里的硬链接(可能链着 Vexia Zovex 的私有Files)不Export
        val private = File(tmp, "s2/private.db").apply { writeText("secret") }
        val linked = File(f.parentFile, "linked.db")
        Files.createLink(linked.toPath(), private.toPath())
        assertEquals("linked_file", runCatching { sb.share(linked, "linked.db") }.exceptionOrNull().let { (it as SandboxError).code })
        assertEquals(1, calls.size)
        fail = FileTooLarge(1L shl 30)
        assertEquals("file_too_large", runCatching { sb.share(f, "a.txt") }.exceptionOrNull().let { (it as SandboxError).code })
        val outside = File(tmp, "elsewhere.txt").apply { writeText("x") }
        assertEquals("path_outside_workspace", runCatching { sb.share(outside, "x.txt") }.exceptionOrNull().let { (it as SandboxError).code })
        val none = AndroidSandbox(dirs, { SandboxStatus.Ready(false) }, { emptyList() })
        assertEquals("share_unavailable", runCatching { none.share(f, "a.txt") }.exceptionOrNull().let { (it as SandboxError).code })
    }

    // WebUp传与Sandbox同一套路径规则:只认本Conversation workspaces里的普通Files
    @Test fun uploadCheckUsesWorkspaceRules() {
        val ok = sb.hostPath("c1", "in/a.pdf", forWrite = true)!!.apply { parentFile?.mkdirs(); writeText("a") }
        assertEquals(com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck.Ok, sb.uploadCheck("c1", "/workspace/in/a.pdf"))
        assertEquals(com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck.NotFound, sb.uploadCheck("c1", "/workspace/in/none.pdf"))
        assertEquals(com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck.NotFound, sb.uploadCheck("c1", "/workspace/in"))
        assertEquals(com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck.Outside, sb.uploadCheck("c1", "/opt/vexia_zovex/skills/skills/x/SKILL.md"))
        assertEquals(com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck.Outside, sb.uploadCheck("c1", "/workspace/../etc/passwd"))
        assertEquals(com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck.NotFound, sb.uploadCheck("c2", "/workspace/in/a.pdf")) // 别的Conversations看不到
        // 指向Workspace外的链接不跟过去
        val outside = File(tmp, "secret.txt").apply { writeText("s") }
        Files.createSymbolicLink(File(ok.parentFile, "link.txt").toPath(), outside.toPath())
        assertTrue(sb.uploadCheck("c1", "/workspace/in/link.txt") != com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck.Ok)
    }

    @Test fun projectWorkspaceWireMapsToPDirAndSharesMetrics() {
        val dirs = SandboxDirs(File(tmp, "proj/files/sandbox"), File(tmp, "proj/cache"), File(tmp, "proj/lib"), JVM_GATE, SandboxTree())
        val sb = AndroidSandbox(dirs, { SandboxStatus.Ready(false) }, { emptyList() })
        val projectKey = WorkspaceKey.Project("proj-alpha")
        val ws = dirs.workspace(projectKey)
        assertEquals("p-proj-alpha", ws.name)

        val file = sb.hostPath(projectKey.wire, "notes/plan.md", forWrite = true)!!
            .apply { parentFile?.mkdirs(); writeText("hello") }
        assertTrue(file.canonicalPath.startsWith(ws.canonicalPath))
        assertEquals(com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck.Ok, sb.uploadCheck(projectKey, "/workspace/notes/plan.md"))
        assertEquals(5L, sb.workspaceBytes(projectKey))
        val outPath = sb.saveOutput(projectKey.wire, "saved")
        assertTrue(File(ws, outPath.removePrefix("/workspace/")).isFile)
    }
}

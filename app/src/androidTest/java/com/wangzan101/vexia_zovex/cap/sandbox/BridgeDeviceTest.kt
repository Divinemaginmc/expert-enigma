package com.wangzan101.vexia_zovex.cap.sandbox

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.core.cap.sandbox.CommandResult
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.Collections
import java.util.UUID

/**
 * 桥的真机用例:Sandbox里的 `vexia_zovex` 命令经抽象套接字回调 Vexia Zovex。用装OKSandbox(python3 与 vexia_zovex 客户端都是安装时放的);
 * 没装OK就Skipped。
 */
@RunWith(AndroidJUnit4::class)
class BridgeDeviceTest {
    private val shared = Collections.synchronizedList(mutableListOf<SharedFile>())
    private val sb = AndroidSandbox(context, SandboxState.get(context)) { shared += it }
    private val progress = Collections.synchronizedList(mutableListOf<String>())

    private fun sh(command: String): CommandResult =
        runBlocking { sb.run("bridge-ws", listOf("/bin/sh", "-lc", command), null, 30_000) { progress += it } }

    // 用装OKSandbox(装的时候装了 python3 和 vexia_zovex 客户端);没装OK就Skipped,Test不自己解根Files系统
    @Before fun needsInstalledSandbox() {
        assumeTrue("sandbox not installed", SandboxState.get(context).status.value is SandboxStatus.Ready)
        assumeTrue("python3 not installed in the rootfs",
            Files.exists(File(SandboxDirs(context).rootfs, "usr/bin/python3").toPath(), LinkOption.NOFOLLOW_LINKS))
    }

    // Export到「Download/Vexia Zovex」的TestFiles删掉,不留在User的DownloadDirectory里
    @After fun deleteExported() {
        for (f in shared) runCatching { context.contentResolver.delete(Uri.parse(f.uri), null, null) }
        SandboxDirs(context).workspace(WorkspaceKey.Conversation("bridge-ws")).deleteRecursively()
    }

    @Test fun progressReachesCallback() {
        val r = sh("vexia_zovex progress 第1步")
        assertEquals(r.output, 0, r.exitCode)
        assertEquals(listOf("第1步"), progress.toList())
    }

    @Test fun shareCallsExporter() {
        // Name带随机串,DownloadDirectory里不会撞名;Workspace外的Files先被路径规则拒掉
        val name = "vexia_zovex-bridge-test-${UUID.randomUUID().toString().take(8)}.txt"
        val r = sh("echo hi > $name; vexia_zovex share $name; echo rc=$?; vexia_zovex share /etc/passwd; echo rc=$?")
        assertTrue(r.output, r.output.contains("\"savedAs\":\"Download/Vexia Zovex/$name\" "))
        assertTrue(r.output, r.output.contains("rc=0"))
        assertTrue(r.output, r.output.contains("path_outside_workspace"))
        assertEquals(r.output, 1, Regex("rc=1").findAll(r.output).count())
        assertEquals(listOf("Download/Vexia Zovex/$name"), shared.map { it.savedAs })
    }

    @Test fun bridgeWorksWithNetOff() {
        val r = sh("vexia_zovex info")
        assertEquals(r.output, 0, r.exitCode)
        assertTrue(r.output, r.output.contains("\"network\":false"))
        assertTrue(r.output, r.output.contains("\"workspace\":\"/workspace\" "))
    }

    @Test fun sessionClosedAfterCommand() {
        val name = sh("echo \$VEXIA_ZOVEX_BRIDGE").output.trim()
        assertTrue(name, name.startsWith("vexia_zovex-bridge-"))
        val refused = try {
            LocalSocket().use { it.connect(LocalSocketAddress(name)) }
            false
        } catch (e: IOException) {
            true
        }
        assertTrue("old bridge name still accepts connections", refused)
    }

    @Test fun wrongTokenIsRejected() {
        val r = sh("VEXIA_ZOVEX_TOKEN=forged vexia_zovex info")
        assertEquals(r.output, 1, r.exitCode)
        assertTrue(r.output, r.output.contains("bad_token"))
    }

    companion object {
        private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    }
}

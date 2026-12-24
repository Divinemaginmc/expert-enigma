package com.wangzan101.vexia_zovex.cap.sandbox

import com.wangzan101.vexia_zovex.core.workspace.SandboxTree
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Space used:LargeSmall不跟进链接;Clear按句柄删", "不跟进链接;有任务在跑的Conversations不清。 */
class SandboxUsageReaderTest {
    private val tmp: File = Files.createTempDirectory("usage").toFile()
    private val dirs = SandboxDirs(File(tmp, "files/sandbox"), File(tmp, "cache"), File(tmp, "lib"), JVM_GATE, SandboxTree())
    private val active = mutableListOf<String>()
    private val reader = SandboxUsageReader(dirs, { listOf(WorkspaceConversation("a", "查Delivery"), WorkspaceConversation("b", "Edit表格")) }, { active })

    /** Workspace外面一个LargeFiles,Workspace里有指向它(和它所在Directory)的链接。 */
    private val outside = File(tmp, "outside").apply { mkdirs() }
    private val big = File(outside, "big.bin").apply { writeBytes(ByteArray(50_000)) }

    private fun workspace(id: String, bytes: Int): File = dirs.workspace(WorkspaceKey.Conversation(id)).apply {
        mkdirs()
        File(this, "inbox").mkdirs()
        File(this, "inbox/a.txt").writeBytes(ByteArray(bytes))
        Files.createSymbolicLink(File(this, "link-file").toPath(), big.toPath())
        Files.createSymbolicLink(File(this, "link-dir").toPath(), outside.toPath())
    }

    @Test fun sizesDoNotFollowLinksAndNameTheChat() {
        workspace("a", 300)
        workspace("b", 1_000)
        File(dirs.work, "c-gone").apply { mkdirs(); File(this, "x").writeBytes(ByteArray(10)) }
        File(dirs.rootfs, "bin").apply { mkdirs(); File(this, "sh").writeBytes(ByteArray(70)) }
        active += "a"
        val u = reader.read()
        assertEquals(listOf(1_000L, 300L, 10L), u.workspaces.map { it.bytes })
        assertEquals(listOf("Edit表格", "查Delivery", null), u.workspaces.map { it.title })
        assertEquals(listOf(false, true, false), u.workspaces.map { it.busy })
        assertNull("Conversations删掉了的认不出来", u.workspaces.last().conversationId)
        assertEquals(70L, u.runtime)
        assertEquals(70L + 1_310L, u.total)
    }

    @Test fun clearingDeletesOnlyTheWorkspaceNotWhatLinksPointTo() = runBlocking {
        val b = workspace("b", 1_000)
        assertTrue(reader.clear(b.name))
        assertFalse(b.exists())
        assertTrue("链接指向的Files还在", big.isFile)
        assertEquals(50_000L, big.length())
    }

    @Test fun aChatWithARunningTaskIsNotCleared() = runBlocking {
        val a = workspace("a", 300)
        val b = workspace("b", 1_000)
        active += "a"
        assertFalse(reader.clear(a.name))
        assertTrue(File(a, "inbox/a.txt").isFile)
        assertEquals("留Down了一个在跑的", 1, reader.clearAll())
        assertTrue(a.exists())
        assertFalse(b.exists())
        assertTrue(big.isFile)
    }

    @Test fun projectWorkspacesShowProjectNameAndBusyAcrossMemberChats() = runBlocking {
        val proj = WorkspaceProject(id = "proj-1", name = "科研Project")
        val projDir = dirs.workspace(WorkspaceKey.Project(proj.id)).apply {
            mkdirs()
            File(this, "data.bin").writeBytes(ByteArray(400))
        }
        val soloDir = dirs.workspace(WorkspaceKey.Conversation("solo")).apply {
            mkdirs()
            File(this, "note.txt").writeBytes(ByteArray(120))
        }
        val activeMembers = mutableListOf("c1")
        val readerWithProjects = SandboxUsageReader(
            dirs,
            conversations = {
                listOf(
                    WorkspaceConversation("c1", "检索", projectId = proj.id),
                    WorkspaceConversation("c2", "总结", projectId = proj.id),
                    WorkspaceConversation("solo", "独立Conversations"),
                )
            },
            active = { activeMembers },
            projects = { listOf(proj) },
        )

        val u = readerWithProjects.read()
        assertEquals(listOf("科研Project", "独立Conversations"), u.workspaces.map { it.title })
        assertEquals(listOf(proj.id, null), u.workspaces.map { it.projectId })
        assertEquals(listOf(null, "solo"), u.workspaces.map { it.conversationId })
        assertEquals(listOf(true, false), u.workspaces.map { it.busy })
        assertFalse(readerWithProjects.clear(projDir.name))

        activeMembers.clear()
        assertTrue(readerWithProjects.clear(projDir.name))
        assertFalse(projDir.exists())
        assertTrue(soloDir.exists())
    }
}

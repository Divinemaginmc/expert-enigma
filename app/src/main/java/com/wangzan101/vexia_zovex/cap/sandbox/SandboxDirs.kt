package com.wangzan101.vexia_zovex.cap.sandbox

import android.content.Context
import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate
import java.io.File
import java.io.IOException
import java.nio.file.StandardCopyOption
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import com.wangzan101.vexia_zovex.core.workspace.SandboxTree
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Sandbox在宿主Up的Directory:`files/sandbox/` Down的根Files系统", "Workspace", "Skills", "/proc 替身;PRoot 的临时Directory在缓存里;
 * 可执行Files只在 [nativeDir](安卓 10 起DataDirectory里的Files不能 execve)。
 */
class SandboxDirs internal constructor(
    val root: File, val tmp: File, val nativeDir: File,
    /** 宿主侧读写这些Directory(Sandbox碰得到)都过它;PhoneUp是 [AndroidFdSys.gate],JVM Test传按路径的那份。 */
    val gate: WorkspaceFileGate,
    /** 往这棵树里写都先拿它的License;PhoneUp是进程里那一份([SandboxOwner]),Test自己给一份。不设Default:私有的一份锁不住别人。 */
    val tree: SandboxTree,
) {
    constructor(context: Context) : this(
        File(context.filesDir, "sandbox"), File(context.cacheDir, "proot-tmp"), File(context.applicationInfo.nativeLibraryDir),
        AndroidFdSys.gate, SandboxOwner.of(context).sandboxTree,
    )

    val rootfs: File get() = File(root, "rootfs")
    val work: File get() = File(root, "work")
    val skills: File get() = File(root, "skills")
    val procStandIns: File get() = File(root, "proc")
    /** 各Workspace共享", "Sandbox可写的 MCP Package缓存(装OK npm/pypi Package,非UserData)。 */
    val mcpCache: File get() = File(root, "mcp-cache")
    /** User家Directory(Sandbox里的 /root):放在根Files系统之外,UseRuntime时不动;Reset时随 `files/sandbox/` 一起删。 */
    val home: File get() = File(root, "home")

    /** 一个Workspace对应一个Directory:Project为 `p-<ID>`,Conversations为 `c-<ID>` or `h-<哈希>`(与 `p-` 永不撞名)。 */
    fun workspace(key: WorkspaceKey): File = File(work, dirName(key))

    fun lib(name: String): File = File(nativeDir, name)

    /**
     * 删", "UseSandbox里的命令写得到的整棵Directory(Workspace", "Runtime)都经这里:拿着 [tree] 的独占License在 IO 线程里做,
     * 等在跑的命令和别的写入都Until才From,做完之前New的命令", "Import也等着,免得一边删一边有人往里写。
     * 代价:删一个LargeDirectory要多久,所有Conversations的Sandbox命令就要等多久。等License时情况可能变了(比如Conversations又有了任务),
     * 要看的条件在 [block] 里拿到License后再查。
     */
    suspend fun <T> exclusiveWrite(block: suspend () -> T): T = tree.exclusive { withContext(Dispatchers.IO) { block() } }

    /** 删掉 [key] 对应的整个Workspace(按句柄删", "不跟进链接,见 [exclusiveWrite])。 */
    suspend fun deleteWorkspace(key: WorkspaceKey) = deleteWorkDir(workspace(key).name)

    /**
     * 删掉 `work/` Down名为 [dirName] 的Workspace。本来就None(没往里写过东西)时直接Back,不拿独占License:
     * 拿独占License要收回所有租约([SandboxTree.lease]),别的Conversations开着的Terminal", "在跑的 stdio MCP server 都会被停掉,而这里什么也None删。
     * 这一查在License之外:已经拿到共享License", "还没建出Directory的写入(命令", "ImportAttachments", "存屏幕)不再等它做完,
     * 它建出的Workspace会留Down来,在Settings的「Space used」里列成「Deleted chat」,可以清掉。
     */
    suspend fun deleteWorkDir(dirName: String) {
        if (withContext(Dispatchers.IO) { !Files.exists(File(work, dirName).toPath(), LinkOption.NOFOLLOW_LINKS) }) return
        exclusiveWrite { gate.deleteTree(work, dirName) }
    }

    /**
     * 绑定前把要绑的Directory都建OK:源Directory不存在时 PRoot 会往Standard错误写一句警告,
     * 而Standard错误并进了命令Output,Model会看到。SkillsDirectory还没同步时就是空Directory。
     */
    fun ensureBindSources(workspace: File) {
        for (d in listOf(workspace, skills, tmp, mcpCache)) d.mkdirs()
        ensureHome()
    }

    /**
     * None yet [home] 时建出来:根Files系统里原有的 /root 整个搬过去(同一分区Rename chat,只搬这一次),原处留一个空Directory作挂载点。
     * 搬不动就保留原状", "不挡命令:[home] 不存在时 [ProcRunner.argv] 不绑,命令照旧用根Files系统里的 /root。
     */
    internal fun ensureHome() {
        if (Files.isDirectory(home.toPath(), LinkOption.NOFOLLOW_LINKS) || !rootfs.isDirectory) return
        val inRootfs = File(rootfs, "root").toPath()
        try {
            if (Files.isDirectory(inRootfs, LinkOption.NOFOLLOW_LINKS)) {
                Files.move(inRootfs, home.toPath(), StandardCopyOption.ATOMIC_MOVE)
                Files.createDirectory(inRootfs)
            } else {
                Files.createDirectory(home.toPath())
            }
        } catch (_: IOException) {
            // 并发的另一条命令先搬了,or者搬不动:都按当时盘Up的Look走
        }
    }

    private fun dirName(key: WorkspaceKey): String = when (key) {
        is WorkspaceKey.Project -> "p-${key.id}"
        is WorkspaceKey.Conversation -> conversationDirName(key.id)
    }

    private fun conversationDirName(id: String): String =
        if (SAFE_ID.matches(id)) "c-$id"
        else "h-" + MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString(" ") { "%02x".format(it) }.take(32)

    private companion object {
        val SAFE_ID = Regex("^[A-Za-z0-9_-]{1,100}$")
    }
}

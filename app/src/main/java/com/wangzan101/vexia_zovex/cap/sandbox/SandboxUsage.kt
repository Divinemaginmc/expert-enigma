package com.wangzan101.vexia_zovex.cap.sandbox

import java.nio.file.Files

/**
 * 一个Workspace(ConversationsorProject)占了多少:[dirName] 是它在 `work/` Down的Directory名;[conversationId]", "[projectId]", "[title]
 * 标识它所属的ConversationsorProject(都已删掉", "认不出来时为 null);[busy] 为 true 时有任务在跑orQueue,不能清。
 */
data class WorkspaceUsage(
    val dirName: String,
    val conversationId: String?,
    val title: String?,
    val bytes: Long,
    val busy: Boolean,
    val projectId: String? = null,
)

/** Workspace所属的Conversations:编号", "Title", "所属Project(独立Conversations为 null)。 */
data class WorkspaceConversation(val id: String, val title: String, val projectId: String? = null)

/** Workspace所属的Project:编号和Name。 */
data class WorkspaceProject(val id: String, val name: String)

/** Files与计算环境占的空间:Runtime", "Skills", "各Workspace(Large的在前)。 */
data class SandboxUsage(val runtime: Long, val skills: Long, val workspaces: List<WorkspaceUsage>) {
    val workspacesTotal: Long get() = workspaces.sumOf { it.bytes }
    val total: Long get() = runtime + skills + workspacesTotal
}

/**
 * 读", "清各Conversations/Project的Workspace。LargeSmall按Directory树里的普通Files算,不跟进链接(Workspace里的命令能建链接,指到哪都不算进来);
 * 清的时候经Files闸门按句柄删", "不跟进链接,拿着树锁的独占License([SandboxDirs.exclusiveWrite])", "和命令及Other写入互斥;
 * 所属ConversationsorProject有任务在跑orQueue时不清([active]),免得删掉任务正In use的Files。Runtime和Skills随 App 自带,不在这里清。
 */
class SandboxUsageReader(
    private val dirs: SandboxDirs,
    /** 存着的Conversations(编号", "Title和所属Project)。 */
    private val conversations: () -> List<WorkspaceConversation>,
    /** 有任务在跑orQueue的Conversations。 */
    private val active: () -> Collection<String>,
    /** 存着的Project列表(编号和Name)。 */
    private val projects: () -> List<WorkspaceProject> = { emptyList() },
    private val resolveWorkspace: ((String) -> WorkspaceKey)? = null,
) {
    /** 读一遍磁盘;Workspace可能有很多Files,要在Background线程调。 */
    fun read(): SandboxUsage {
        val projList = projects()
        val projIds = projList.map { it.id }.toSet()
        val projByDir = projList.associateBy { dirs.workspace(WorkspaceKey.Project(it.id)).name }
        val convList = conversations()
        val convByDir = convList
            .filter { it.projectId == null || it.projectId !in projIds }
            .associateBy { dirs.workspace(WorkspaceKey.Conversation(it.id)).name }
        val busy = busyDirs(convList, projIds)
        val workspaces = dirs.work.listFiles().orEmpty().filter { !Files.isSymbolicLink(it.toPath()) && it.isDirectory }.map { dir ->
            val p = projByDir[dir.name]
            if (p != null) {
                WorkspaceUsage(dir.name, conversationId = null, p.name, AndroidSandbox.treeBytes(dir.toPath()), dir.name in busy, projectId = p.id)
            } else {
                val c = convByDir[dir.name]
                WorkspaceUsage(dir.name, c?.id, c?.title, AndroidSandbox.treeBytes(dir.toPath()), dir.name in busy)
            }
        }.sortedByDescending { it.bytes }
        return SandboxUsage(AndroidSandbox.treeBytes(dirs.rootfs.toPath()), AndroidSandbox.treeBytes(dirs.skills.toPath()), workspaces)
    }

    /** 清掉 `work/` Down名为 [dirName] 的Workspace;有任务在跑时不清,Back false。 */
    suspend fun clear(dirName: String): Boolean = dirs.exclusiveWrite {
        // 等树License和切到 IO 都可能Suspend:拿到以后再查,Don’t useWait前的忙碌Fast照。
        if (dirName in busyDirs()) return@exclusiveWrite false
        dirs.deleteWorkDir(dirName)
        true
    }

    /** 清掉所有没In use的Workspace;Back因为有任务在跑而留Down的个数。 */
    suspend fun clearAll(): Int = dirs.exclusiveWrite {
        val names = dirs.work.listFiles().orEmpty().map { it.name }
        var busy = 0
        for (name in names) {
            // 前面的Workspace可能删很久:每个WorkspaceDelete前都重New查。
            if (name in busyDirs()) busy++
            else runCatching { dirs.deleteWorkDir(name) }
        }
        busy
    }

    private fun busyDirs(
        convList: List<WorkspaceConversation> = conversations(),
        projIds: Set<String> = projects().map { it.id }.toSet(),
    ): Set<String> {
        val resolver = resolveWorkspace
        if (resolver != null) {
            return active().map { dirs.workspace(resolver(it)).name }.toSet()
        }
        val projectOfConv = convList.associate { it.id to it.projectId }
        return active().map { convId ->
            val key = projectOfConv[convId]?.takeIf { it in projIds }?.let(WorkspaceKey::Project)
                ?: WorkspaceKey.Conversation(convId)
            dirs.workspace(key).name
        }.toSet()
    }
}

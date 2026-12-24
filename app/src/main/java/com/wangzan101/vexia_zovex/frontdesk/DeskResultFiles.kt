package com.wangzan101.vexia_zovex.frontdesk

import android.content.Context
import android.net.Uri
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.core.cap.sandbox.ShareRules
import com.wangzan101.vexia_zovex.core.frontdesk.DeskDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 一件任务交给User的Files(它的子会话Recent一轮Remember的,见 [DeskNotifier.taskOutput]),前台用到的两处:
 * User追问结果细节时前台整篇读Text文档([documents]);接着这件的结果派New任务时,把这些Files放进New任务的Workspace([carry])。
 */
internal object DeskResultFiles {
    /** 按Text读给前台的文档;别的(Images", "表格Files", "压缩Package……)只给Name。 */
    private val TEXT = setOf("md", "markdown", "txt", "csv", "tsv", "json", "html", "htm", "xml", "yaml", "yml", "log")

    fun documents(context: Context, conversations: ConversationStore, taskId: String): List<DeskDocument> =
        DeskNotifier.taskOutput(conversations, taskId).files.map { f ->
            val text = if (f.name.substringAfterLast('.', " ").lowercase() in TEXT) {
                runCatching { context.contentResolver.openInputStream(Uri.parse(f.uri))?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            } else null
            DeskDocument(f.name, text)
        }

    /** 把任务 [sourceTask] 交给User的FilesCopy进 [child] 的 /workspace/inbox/,Back放OK (Sandbox路径, 字节数);读不到的Skipped。 */
    suspend fun carry(context: Context, conversations: ConversationStore, sourceTask: String, child: String): List<Pair<String, Long>> {
        val files = DeskNotifier.taskOutput(conversations, sourceTask).files
        if (files.isEmpty()) return emptyList()
        val dirs = SandboxDirs(context)
        val root = dirs.workspace(WorkspaceResolver.resolveFor(context, child))
        return dirs.tree.shared {
            withContext(Dispatchers.IO) {
                files.mapNotNull { f ->
                    runCatching {
                        val input = context.contentResolver.openInputStream(Uri.parse(f.uri)) ?: return@runCatching null
                        input.use {
                            val (name, out) = dirs.gate.createNumbered(root, INBOX, ShareRules.fitName(f.name.takeIf(ShareRules::plainName) ?: "file"))
                            out.use { g -> "/workspace/$INBOX/$name" to it.copyTo(g.output()) }
                        }
                    }.getOrNull()
                }
            }
        }
    }

    private const val INBOX = "inbox"
}

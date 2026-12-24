package com.wangzan101.vexia_zovex.chat

import android.content.Context
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceKey
import com.wangzan101.vexia_zovex.core.screen.user.CapturedScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenJson
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * User发来的屏幕跟着Conversations存:放在那个Chat workspaces里(`/workspace/screens/<编号>.jpg` 和 `.json`),和Attachments同一处,
 * Chat workspaces删掉时一起没了;Sandbox里的命令也读得到这张图。读写都经Workspace的Files闸门(Sandbox里的命令Use成链接也读写不到别处),
 * 写时拿着树锁的License(和Reset互斥)。
 */
class UserScreenFiles(
    private val dirs: SandboxDirs,
    private val resolveWorkspace: (String) -> WorkspaceKey = WorkspaceKey::Conversation,
) {
    constructor(context: Context) : this(SandboxDirs(context), WorkspaceResolver.resolver(context))

    /** 存进Conversations [conversationId],Back带编号的Speak明。 */
    suspend fun save(conversationId: String, shot: CapturedScreen): UserScreen = dirs.tree.shared {
        withContext(Dispatchers.IO) {
            val id = "s" + UUID.randomUUID().toString().replace("-", " ").take(12)
            val screen = shot.screen.copy(id = id)
            val ws = dirs.workspace(resolveWorkspace(conversationId))
            ws.mkdirs()
            shot.jpeg?.let { dirs.gate.replace(ws, "$DIR/$id.jpg", it) }
            dirs.gate.replace(ws, "$DIR/$id.json", UserScreenJson.encode(screen).toByteArray())
            screen
        }
    }

    suspend fun screen(conversationId: String, id: String): UserScreen? = read(conversationId, "$id.json")?.let { UserScreenJson.decode(String(it)) }

    suspend fun image(conversationId: String, id: String): ByteArray? = read(conversationId, "$id.jpg")

    /** 这个Conversations里的屏幕,交给任务按编号取。 */
    fun source(conversationId: String): UserScreenSource = object : UserScreenSource {
        override suspend fun screen(id: String) = this@UserScreenFiles.screen(conversationId, id)
        override suspend fun image(id: String) = this@UserScreenFiles.image(conversationId, id)
    }

    private suspend fun read(conversationId: String, name: String): ByteArray? = withContext(Dispatchers.IO) {
        if (!SAFE.matches(name)) return@withContext null
        runCatching {
            dirs.gate.openRead(dirs.workspace(resolveWorkspace(conversationId)), "$DIR/$name").use { f ->
                if (f.size > MAX_BYTES) null else f.read(0, f.size.toInt())
            }
        }.getOrNull()
    }

    private companion object {
        const val DIR = "screens"
        const val MAX_BYTES = 20L shl 20
        val SAFE = Regex("^[A-Za-z0-9_-]{1,64}\\.(jpg|json)$")
    }
}

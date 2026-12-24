package com.wangzan101.vexia_zovex.cap.sandbox

/**
 * SandboxWorkspace标识:要么归属单条Conversations([Conversation]),要么归属整个Project([Project])。
 *
 * Conversations与Built in固定Workspace(`self-check`", "`mcp-settings`)沿用原 ID 作为传输标识([wire]),
 * 宿主Directory为 `c-<id>`(or `h-<hash>`);ProjectWorkspaceUse `p:<id>` 作为传输标识,宿主Directory为 `p-<id>`。
 * 合法Conversations编号不含 `:`,两者在磁盘Directory和序列化键Up不会撞名。
 */
sealed interface WorkspaceKey {
    val wire: String

    data class Conversation(val id: String) : WorkspaceKey {
        override val wire: String get() = id
    }

    data class Project(val id: String) : WorkspaceKey {
        init {
            require(isValidProjectId(id)) { "invalid project workspace id: $id" }
        }

        override val wire: String get() = "$PROJECT_PREFIX$id"
    }

    companion object {
        private const val PROJECT_PREFIX = "p:"
        private val PROJECT_ID = Regex("[A-Za-z0-9_-]{1,64}")

        /** Project编号的写法:只用字母", "数字", "`-`", "`_`,不超过 64 个字;同时是ProjectWorkspace的Directory名,不含 `:` 和路径分隔符。 */
        fun isValidProjectId(id: String?): Boolean = id != null && PROJECT_ID.matches(id)

        fun parse(wire: String): WorkspaceKey =
            if (wire.startsWith(PROJECT_PREFIX)) {
                val id = wire.removePrefix(PROJECT_PREFIX)
                if (isValidProjectId(id)) Project(id) else Conversation(wire)
            } else {
                Conversation(wire)
            }
    }
}

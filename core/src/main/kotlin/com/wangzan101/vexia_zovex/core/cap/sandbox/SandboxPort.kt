package com.wangzan101.vexia_zovex.core.cap.sandbox

import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import com.wangzan101.vexia_zovex.core.learn.knowledge.ScriptEntry
import com.wangzan101.vexia_zovex.core.workspace.SandboxError
import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate
import com.wangzan101.vexia_zovex.core.workspace.SandboxTree
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject

/** Sandbox命令请求PhoneTools时,交回本任务的动作执行入口。 */
fun interface PhoneCommandHandler {
    suspend fun call(tool: String, args: JsonObject): JsonObject
}

sealed interface SandboxStatus {
    data class Unsupported(val reason: String) : SandboxStatus
    data object NotInstalled : SandboxStatus
    data class Installing(val percent: Int, val step: String) : SandboxStatus
    data class Ready(val network: Boolean) : SandboxStatus
    data class Broken(val reason: String) : SandboxStatus
}

/** 单个WorkspaceUp限的Default档(4 GiB);Settings里的Default档位", "AttachmentsImportedDefaultUp限都取这一个Value。 */
const val SANDBOX_WORKSPACE_MAX_BYTES = 4L shl 30

/** Agent 接触 Linux Sandbox的唯一入口;路径都是Sandbox里的路径([SandboxPaths])。 */
interface SandboxPort {
    val folderFiles: FolderFiles? get() = null

    /** SandboxDirectory的树锁:往Workspace写的都在它的License里写。 */
    val tree: SandboxTree

    fun status(): SandboxStatus

    /** User是否AllowSandboxGo online(Runtime还没准备OK时也知道);Default按就绪Status里的。 */
    fun networkAllowed(): Boolean = (status() as? SandboxStatus.Ready)?.network == true

    /** [cwd]:`/workspace` Down的相对路径,null 为 `/workspace` 本身。 */
    suspend fun run(workspace: String, argv: List<String>, cwd: String?, timeoutMs: Long, onProgress: (String) -> Unit): CommandResult

    /**
     * 启动一条长驻命令(stdio MCP server),stdin/stdout/stderr 直接接到进程。DefaultNot supported;
     * 实现必须把进程关在Sandbox里,不能让它拿到 App 私有Directory。[environment] 是显式追加的环境
     * (秘密经这里进进程,不进 argv),实现按 allowlist 合并,不继承宿主/App 环境。
     */
    suspend fun openProcess(workspace: String, argv: List<String>, cwd: String? = null, environment: Map<String, String> = emptyMap()): SandboxProcess =
        throw SandboxError("sandbox_stdio_unsupported", "This device cannot run stdio MCP servers.", recoverable = true)

    /**
     * User自己Open的Terminal:在 [workspace] 里起一个带伪Terminal的 shell。它不属于任何任务,不经过Model,
     * 也不写Run records;和 [run] 一样按当时的Go onlineSettings执行。DefaultNot supported。
     */
    suspend fun openShell(workspace: String, cols: Int = 80, rows: Int = 24): SandboxShell =
        throw SandboxError("sandbox_shell_unsupported", "This device cannot open a terminal.", recoverable = true)

    /** Current任务提供PhoneTools入口时，命令可Pass桥接Calls；旧实现仍可只实现 [run]。 */
    suspend fun runWithPhone(workspace: String, argv: List<String>, cwd: String?, timeoutMs: Long,
        onProgress: (String) -> Unit, phone: PhoneCommandHandler?): CommandResult =
        run(workspace, argv, cwd, timeoutMs, onProgress)

    /** Sandbox路径对应的宿主Files;越界(含符号链接指到外面)or [forWrite] 时不在WorkspaceDown,Back null。只用来判断,读写走 [files]。 */
    fun hostPath(workspace: String, sandboxPath: String, forWrite: Boolean): File?

    /** 宿主侧读写SandboxDirectory里的Files都过这一道:Open一次", "在句柄Up核实", "再在这个句柄Up读写。 */
    val files: WorkspaceFileGate

    /** 规范化后的Sandbox路径 → (宿主根Directory, 根Down相对路径),交给 [files];SkillsDirectoryRead only,越界为 null。WorkspaceDirectory不存在时建Up。 */
    fun hostRoot(workspace: String, normalized: String, forWrite: Boolean): Pair<File, String>?

    /**
     * 把Files交给User:Default放进这段Conversations(Files卡片,在 Vexia Zovex 里Open),BackFiles名;
     * [download] 为真(User要Save to phone)时存到「Download/Vexia Zovex」,Back "Download/Vexia Zovex/<Name>"。
     * NoneConversations可放(比如Terminal里)时也存到「Download/Vexia Zovex」。
     */
    suspend fun share(file: File, name: String, download: Boolean = false): String

    fun freeBytes(): Long
    fun workspaceBytes(workspace: String): Long

    /**
     * 一个Workspace最多占多少(Settings › 任务运行 › 单个WorkspaceUp限)。Sandbox命令能写的单个Files也按它算,
     * 所以在Workspace里产出一个和Up限一样Large的Files是Allow的。Default [SANDBOX_WORKSPACE_MAX_BYTES]。
     */
    fun workspaceMaxBytes(): Long = SANDBOX_WORKSPACE_MAX_BYTES

    /**
     * 存完整Output到 /workspace/.vexia_zovex/out-<n>.txt,BackSandbox路径。经 [files] New(.vexia_zovex 被Use成链接等时抛异常,不写任何东西)。
     */
    fun saveOutput(workspace: String, text: String): String

    /** [skillPath]:`/opt/vexia_zovex/skills` Down的SkillsDirectory(相对路径);读随 App 打Package的那份清单,None为空。 */
    fun scriptManifest(skillPath: String): List<ScriptEntry>

    /**
     * Runtime还没准备OK(首次启动UnpackingMedium", "orNot started yet)时:From准备并等它,最多 [timeoutMs];Back等完后的Status。
     * Not supported的Device", "准备Error时尽FastBack。Default实现不等。
     */
    suspend fun awaitReady(timeoutMs: Long): SandboxStatus = status()

    /** 把 `/opt/vexia_zovex/skills` 核对成随 App 打Package的那份:多出", "缺少", "Change过的都重New同步。Error只Remember,不抛。 */
    suspend fun prepare() {}

    /** [skillPath] Down的 [file] 与打Package的那份逐字节相同;不同就重New同步一次再核,仍不同为 false。 */
    suspend fun verifyScript(skillPath: String, file: String): Boolean = true
}

/** [SandboxPort.openProcess] Back的长驻进程;Turn off时整棵进程树Until。 */
interface SandboxProcess : Closeable {
    val stdin: OutputStream
    val stdout: InputStream
    val stderr: InputStream

    /** 等进程退出至多 [timeoutMs](0 为不等),Back退出码;还在跑or实现不知道为 null。 */
    fun awaitExit(timeoutMs: Long): Int? = null
}

/**
 * UserTerminal的会话:[input] 写进 shell 的 stdin,[output] 是 stdout 和 stderr 合并后的Output。
 * Turn off时整棵进程树Until;树锁被Reset/Clear收回时 [revoked] 变为 true。
 */
interface SandboxShell : Closeable {
    val input: OutputStream
    val output: InputStream

    /** shell 退出时的退出码;被信号杀死是 128 + 信号。 */
    val exited: Deferred<Int>

    /** 被 [SandboxTree] 的独占License收回(Reset", "清Workspace)后为 true。 */
    val revoked: StateFlow<Boolean>

    /** Change窗口LargeSmall;实现Not supported时什么也不做。 */
    fun resize(cols: Int, rows: Int) {}
}

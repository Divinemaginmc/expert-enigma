package com.wangzan101.vexia_zovex.core.cap.root

import com.wangzan101.vexia_zovex.core.capability.Capability
import com.wangzan101.vexia_zovex.core.capability.CapabilityKey
import com.wangzan101.vexia_zovex.core.capability.CapabilityStatus
import com.wangzan101.vexia_zovex.core.capability.PromptEnv
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.ToolContext

internal const val ROOT = "root"

/** 以 root 跑命令的Port:已 root 的PhoneUp", "UserOpen了「Allow Vexia Zovex 执行 Root command」时由 App 给出,否则不给(Tools也就不登记)。 */
interface RootPort {
    /** 以 root 跑 [command],最多 [timeoutMs]。会阻塞,实现自己Use到 IO 线程。 */
    suspend fun run(command: String, timeoutMs: Long): RootRun
}

/** 一条 Root command的结局。 */
sealed interface RootRun {
    /**
     * 跑了。[stdout]", "[stderr] 各最多留 1 MB,多的丢掉并计入 [droppedBytes];[timedOut]:到时限被Until。
     */
    data class Done(
        val exitCode: Int, val timedOut: Boolean, val stdout: String, val stderr: String, val droppedBytes: Long, val durationMs: Long,
    ) : RootRun

    /** su Refuse了(User在 root 管理器里收回了Grant)。 */
    data object Denied : RootRun

    /** su 没回话。 */
    data object NoAnswer : RootRun

    /** PhoneUp找不到 su 了。 */
    data object Unavailable : RootRun
}

/**
 * Root command:一个Tools [RootRunCommand]。只有UserOpen了", "App 给了Port才装Up;不动屏幕,不Collapse(只有一个Tools)。
 * 会Change动东西的命令询问时先问User(Tools按参数声明,见 [RootRunCommand.approvalRisk])。
 */
internal class RootCapability(val port: RootPort) : Capability {
    override val id = ROOT

    override fun status(): CapabilityStatus = CapabilityStatus.Available

    override fun tools(): List<AgentTool> = RootGroup.tools

    override fun sections(env: PromptEnv): List<String> =
        if (RootGroup.tools.any { it.name in env.offered }) listOf(env.gate(Prompts.capability(ROOT))) else emptyList()

    override fun onTaskStart(ctx: ToolContext) {
        ctx[KEY] = this
    }

    companion object {
        val KEY = CapabilityKey<RootCapability>(ROOT)
    }
}

internal val ToolContext.rootPort: RootPort? get() = this[RootCapability.KEY]?.port

package com.wangzan101.vexia_zovex.core.assembly

import com.wangzan101.vexia_zovex.core.capability.Capability
import com.wangzan101.vexia_zovex.core.agent.CoreSections
import com.wangzan101.vexia_zovex.core.general.GeneralGroup
import com.wangzan101.vexia_zovex.core.run.GUEST_VERBS
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.ToolConfig
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.NoSurfaces
import com.wangzan101.vexia_zovex.core.screen.uistate.Interfaces

/** 每个 Run 在开局由 Provider OpenCapabilities；Provider 捕获自己的Port与资源，不进入核心循环。 */
internal interface CapabilityProvider {
    val id: String
    fun open(spec: RunSpec): Capability?
}

internal class RunAssembler(private val providers: List<CapabilityProvider>) {
    fun assemble(spec: RunSpec, config: ToolConfig, stableRefs: Boolean,
        formerPrefix: Map<String, String>, renamed: Map<String, String>,
        retired: Map<String, String>, moved: Map<String, List<String>>): ToolDispatcher {
        check(providers.map { it.id }.distinct().size == providers.size) { "duplicate capability provider ids" }
        val child = spec.provenance.origin == RunOrigin.Child
        val readOnly = spec.readOnly
        // 子任务有哪些Capabilities由 SpawnAgent 写进 capabilities(和主任务一样能Actions;并排派的不给Phone屏)
        val capabilities = providers.filter { !spec.guest && (spec.capabilities == null || it.id in spec.capabilities) }
            .mapNotNull { it.open(spec) }
        val general = GeneralGroup.tools.filterNot { (spec.readOnly || child) && it.verb == Verb.MemoryEdit }
            .filterNot { spec.provenance.attendance == Attendance.Unattended &&
            it.verb in setOf(Verb.AskUser, Verb.RequestConfirmation, Verb.HandToUser, Verb.ScheduleTask, Verb.ProfileEdit, Verb.SkillSave, Verb.SkillImport, Verb.MemoryEdit) }
            .filterNot { spec.provenance.origin == RunOrigin.Child && it.verb in setOf(Verb.SpawnAgent, Verb.MemorySave, Verb.MemoryEdit, Verb.ProfileEdit, Verb.ScheduleTask, Verb.SkillSave, Verb.SkillImport,
                Verb.AskUser, Verb.RequestConfirmation, Verb.HandToUser) }
            .filter { !readOnly || it.risk == Risk.Read }
            // 不是主人在Talk:只留不碰主人Data的那几样(白名单,New加的通用ToolsDefault不给)
            .filter { !spec.guest || it.verb in GUEST_VERBS }
        val capabilityTools = capabilities.flatMap { it.tools() }.filter { !readOnly || it.risk == Risk.Read ||
            it.capability == "web" && it.verb == Verb.Navigate }
        return ToolDispatcher(capabilities, general + capabilityTools,
            listOf(CoreSections) + capabilities, config, { ctx -> capabilities.mapNotNull { it.surface }.takeIf { it.isNotEmpty() }?.let { Interfaces.attach(ctx, it, stableRefs) } ?: NoSurfaces },
            formerPrefix, renamed, retired, moved,
            dynamicCapabilities = capabilities.filter { it.dynamicAvailability }.map { it.id }.toSet())
    }
}

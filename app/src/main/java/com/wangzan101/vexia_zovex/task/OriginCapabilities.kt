package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunProvenance

/**
 * 任务Source → 能拿到哪些Capabilities,只在这一处定义。[RunToolStage] 装Tools时查这张表,
 * 再叠加和SourceNone关的本次条件(条件检查", "Read only", "功能开关", "User原话)。
 * 机主自己的任务([RunProvenance.ownerTask]:PhoneUp", "机主私聊渠道里", "Scheduled计划起的)Capabilities和PhoneUp一样,
 * 只有看/Actions Vexia Zovex 自己的界面留给PhoneUp的任务;群聊", "Computer(MCP)", "子任务照旧收着。
 *
 * | Source        | 不管自主照问 | 子代理 | 自身Port | DeviceFiles | 建Scheduled | 管Scheduled | Notifications原文 | 推机主渠道 | Images音Video |
 * |-------------|------------|-------|---------|---------|-------|-------|---------|-----------|-----------|
 * | Ui          |            | ✓     | ✓       | ✓       | ✓     | ✓     | ✓       | ✓         | ✓         |
 * | Channel 私聊 |            | ✓     |         | ✓       | ✓     | ✓     | ✓       | ✓         | ✓         |
 * | Trigger     |            | ✓     |         | ✓       |       |       | ✓       | ✓         | ✓         |
 * | Channel 群聊 |            |       |         |         | ✓     | ✓     |         |           |           |
 * | Mcp         | ✓          | ✓     |         |         |       |       |         |           |           |
 * | Child       |            |       |         |         |       |       |         |           |           |
 */
data class OriginCapabilities(
    /** spawn_agent 子代理。 */
    /** 不管「Autonomous mode」开没开,Pay", "打Phone", "UninstallClear照样先问(From a computer的任务:别人能让 Vexia Zovex 动手的入口)。 */
    val alwaysAsk: Boolean = false,
    val childAgents: Boolean = false,
    /** 看/Actions Vexia Zovex 自己的界面。 */
    val selfPort: Boolean = false,
    /** 读DeviceFiles", "从DeviceFiles和GrantDevice foldersImportWorkspace(PhotosImport不看Source)。 */
    val deviceImports: Boolean = false,
    /** 建Scheduled计划;渠道SourceRemember渠道,到点结果发回。 */
    val schedule: Boolean = false,
    /** 列出", "Pause", "DeleteScheduled计划。 */
    val scheduleAdmin: Boolean = false,
    /** 主动Capabilities攒Down的Notifications原文与归纳。 */
    val notices: Boolean = false,
    /** channel_send_owner:把结果推到机主的Messaging channels(机主绑了渠道才真给)。 */
    val channelOwner: Boolean = false,
    /** Images", "Sound", "Video", "转写(Generate", "Save到Photos等),各自的功能开关Open时才真给。 */
    val media: Boolean = false,
) {
    companion object {
        fun of(run: RunProvenance): OriginCapabilities = when {
            run.ownerTask -> OriginCapabilities(childAgents = true, selfPort = run.origin == RunOrigin.Ui, deviceImports = true,
                schedule = run.origin != RunOrigin.Trigger, scheduleAdmin = run.origin != RunOrigin.Trigger,
                notices = true, channelOwner = true, media = true)
            run.origin == RunOrigin.Channel -> OriginCapabilities(schedule = true, scheduleAdmin = true)
            run.origin == RunOrigin.Mcp -> OriginCapabilities(alwaysAsk = true, childAgents = true)
            else -> OriginCapabilities()
        }
    }
}

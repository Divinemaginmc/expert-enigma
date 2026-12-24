package com.wangzan101.vexia_zovex.core.general

import com.wangzan101.vexia_zovex.core.tool.AgentTool

/** 通用Tools(不属于哪块屏):Wait", "回看", "问User", "确认", "交给User", "处理障碍", "Could not finish it就Until", "查读知识与Skills", "按User要求写DownSkills", "Memory", "查这个Conversations之前几轮的Records。按发给Model的顺序。 */
internal object GeneralGroup {
    val tools: List<AgentTool> = listOf(
        Wait, ViewPastScreens, ViewUserScreen, AskUser, RequestConfirmation, HandToUser, HandleObstacle, EndNotDone,
        KnowledgeSearch, KnowledgeRead, SkillSearch, SkillRead, SkillSave, SkillImportTool, MemorySearch, MemorySave, MemoryEdit, ProfileEdit, HistoryRead, NoticesRead, WebSearchTool, WebFetchTool, ScheduleTask, SpawnAgent,
        TaskMemorySearch, TaskMemoryTimeline, TaskMemoryStepRead,
        com.wangzan101.vexia_zovex.core.self.SettingsList, com.wangzan101.vexia_zovex.core.self.SettingsSet,
    ) + com.wangzan101.vexia_zovex.core.self.SelfGroup.tools
}

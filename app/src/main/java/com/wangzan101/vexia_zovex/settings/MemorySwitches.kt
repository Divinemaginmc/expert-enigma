package com.wangzan101.vexia_zovex.settings

/**
 * 一次运行里Memory与学习开不开。User那边None开关:Memory一直用", "一直记,一直学Skills和 App 知识,一直记任务摘要,
 * Vexia Zovex 自己归纳的不收;只有访客模式和评测按次关掉(见 `RunPrepStages`)。
 * 以前存Down的 `memory_settings.json` 不再读,关掉过的也按开着。
 */
data class MemorySwitches(
    /** 关 = 不检索", "不注入", "不提取", "不提供MemoryTools。 */
    val useMemory: Boolean = true,
    /** 任务Until后从User原话里AutomaticEditMemory。 */
    val autoRemember: Boolean = true,
    /** 从办成的任务里学Skills和 App 知识。 */
    val learnSkills: Boolean = true,
    /** 任务Until时记一条跨会话摘要,供Down次同类任务检索;关掉就既不记", "也不提供检索Tools。 */
    val rememberTasks: Boolean = true,
) {
    val taskMemoryEnabled: Boolean get() = useMemory && rememberTasks
}

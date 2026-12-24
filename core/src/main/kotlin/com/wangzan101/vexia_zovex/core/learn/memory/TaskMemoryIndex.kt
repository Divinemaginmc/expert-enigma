package com.wangzan101.vexia_zovex.core.learn.memory

import com.wangzan101.vexia_zovex.core.miniapp.PageValues

/** 跨会话任务摘要的检索:按关键词", "App Package名", "Time范围筛,给回最相关的几条(最New的在前)。 */
class TaskMemoryIndex(private val items: List<TaskMemory>) {

    /** 一层索引里的一条:Title", "Time", "用到的 App/网站", "一句话Conclusion和Steps,不给步骤原文。 */
    data class Hit(
        val id: String,
        val goal: String,
        val conclusion: String,
        val apps: List<String>,
        val sites: List<String>,
        val createdAt: Long,
        val steps: Int,
    )

    /** [query] 在目标", "Conclusion", "步骤标签里找(空 = 不过滤);[app] 按Package名过滤;[since] 只要这之后(含)的。 */
    fun search(query: String, app: String?, since: Long?, limit: Int): List<TaskMemory> {
        val q = PageValues.plain(query).trim()
        val appKey = app?.trim()?.takeIf { it.isNotEmpty() }
        return items.asSequence()
            .filter { since == null || it.createdAt >= since }
            .filter { appKey == null || it.apps.contains(appKey) }
            .filter {
                q.isEmpty() || PageValues.plain(it.goal).contains(q, ignoreCase = true) ||
                    it.conclusion.contains(q, ignoreCase = true) ||
                    it.steps.any { s -> s.label.contains(q, ignoreCase = true) }
            }
            .sortedByDescending { it.createdAt }
            .take(limit)
            .toList()
    }

    companion object {
        fun hit(m: TaskMemory): Hit =
            Hit(m.id, m.goal, m.conclusion, m.apps, m.sites, m.createdAt, m.steps.size)
    }
}

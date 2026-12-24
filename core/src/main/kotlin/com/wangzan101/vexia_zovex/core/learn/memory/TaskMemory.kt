package com.wangzan101.vexia_zovex.core.learn.memory

import kotlinx.serialization.Serializable

/** 一次任务Time线Up的一步:什么Time", "做了什么(给人看的一句话)", "那一步读到的原文(按需单独取)。 */
@Serializable
data class TaskMemoryStep(
    val atMs: Long,
    val label: String,
    val detail: String,
)

/**
 * 一次任务的跨会话摘要:目标", "一句话Conclusion", "动过的 App(Package名)与网站(域名)", "Time线Up的步骤。
 * 任务Until时Automatic写,加密落盘;检索时分三层给:先索引(goal / conclusion / apps / sites 的紧凑条目),
 * 再Time线(steps 的 label),Last某一步的原文(detail)。App 存Package名是为了按 App 稳定过滤与追溯。
 */
@Serializable
data class TaskMemory(
    val id: String,
    val goal: String,
    val conclusion: String,
    val apps: List<String>,
    val sites: List<String>,
    val createdAt: Long,
    val steps: List<TaskMemoryStep>,
)

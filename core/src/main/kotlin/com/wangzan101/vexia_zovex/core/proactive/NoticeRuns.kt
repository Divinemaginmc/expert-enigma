package com.wangzan101.vexia_zovex.core.proactive

import com.wangzan101.vexia_zovex.core.general.NOTICES_READ
import com.wangzan101.vexia_zovex.core.learn.memory.TaskMemory
import com.wangzan101.vexia_zovex.core.learn.memory.TaskMemoryRecorder
import com.wangzan101.vexia_zovex.core.run.record.RunEvent

/**
 * 一次运行有None读过Notifications,以及读过的话跨会话摘要里留什么。纯函数。
 *
 * 「读过」指Notifications的原文到过Model手里:这次运行调过 notices_read,or者这段Conversations里有Notifications提醒那一轮
 * ([com.wangzan101.vexia_zovex.core.agent.NoticeTurn],提醒的原文就在Up文里)。只是开工时带着「FromNotifications」的那一段
 * 归纳([ObservedContext])不算——那样的话非保守档Down几乎每个任务都算,摘要就等于关了。
 */
object NoticeRuns {
    /** [noticeTurnInContext]:这段Conversations里有Notifications提醒那一轮。 */
    fun readNotices(events: List<RunEvent>, noticeTurnInContext: Boolean): Boolean =
        noticeTurnInContext || events.any { it is RunEvent.Activity && it.label == NOTICES_READ }

    /**
     * 这次运行的跨会话摘要([TaskMemoryRecorder.record] 记出来的那条)该存成什么样:读过Notifications的,Conclusion只留结局那个词,
     * 不留Answeror理由的Text——Answer里多半转述了NotificationsContent,而摘要以后的任务搜得到,那时已经看不出它是从Notifications来的。
     * 目标(User自己的话)和步骤照留:Read notifications那一步不记对象", "也不产生读到的原文。
     */
    fun summary(task: TaskMemory, events: List<RunEvent>, noticeTurnInContext: Boolean): TaskMemory =
        if (readNotices(events, noticeTurnInContext)) task.copy(conclusion = TaskMemoryRecorder.outcome(events)) else task
}

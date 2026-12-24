package com.wangzan101.vexia_zovex.core.trigger

/** 本机User的计划管理；宿主负责持久化和重New布置闹钟。 */
interface ScheduleAdmin {
    fun list(threadId: String): List<TriggerDefinition>
    fun setEnabled(threadId: String, id: String, enabled: Boolean): Boolean
    fun remove(threadId: String, id: String): Boolean
    fun reschedule(threadId: String, id: String, atMs: Long): Boolean
    fun runNow(threadId: String, id: String): Boolean
    /** Save完整Edit后的同一计划；宿主再次核对Current归属，且保留最New执行账本。 */
    fun edit(threadId: String, id: String, change: (TriggerDefinition) -> TriggerDefinition): EditedSchedule? = null
}

data class EditedSchedule(val plan: TriggerDefinition, val scheduled: Scheduled)

/**
 * 存Next matchScheduled task之后的情况:[onTime] 为 false 表示系统没准许准时闹钟(到点可能不准时or起不来);
 * 这时 [userNotified] Speak这次有None真的给UserSendTurn on的Notes。
 */
data class Scheduled(val onTime: Boolean, val userNotified: Boolean = false, val reminderNotificationsBlocked: Boolean = false)

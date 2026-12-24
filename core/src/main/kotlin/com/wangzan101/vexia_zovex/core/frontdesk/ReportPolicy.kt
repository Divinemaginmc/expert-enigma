package com.wangzan101.vexia_zovex.core.frontdesk

import com.wangzan101.vexia_zovex.core.agent.TaskState

/**
 * 哪些任务事件前台要主动Speak:From", "Queue", "要UserAnsweror动手", "收尾一律Speak(派单当场就From的不报From,由 [FrontDesk] 滤掉);User自己Cancel的只在有交代时Speak(把交代带回Chat);
 * 进度在同一任务Up次汇报后 [progressQuietMs] 内不Speak,免得一直念叨;User问起进展时前台照任务板答,不靠这里放行。
 * [shouldReport] Back true 即视为这次已汇报,从这一刻重New计时。
 */
class ReportPolicy(private val clock: () -> Long, private val progressQuietMs: Long = 90_000) {
    private val lastReportAt = HashMap<String, Long>()

    @Synchronized
    fun shouldReport(event: DeskEvent): Boolean {
        val report = when (event) {
            // User自己Stop的:有交代(Stop前做到了哪)才带回Chat,None就不Speak
            is DeskEvent.Cancelled -> event.note != null
            is DeskEvent.Progress -> quietPassed(event.taskId)
            else -> true
        }
        when (event) {
            is DeskEvent.Succeeded, is DeskEvent.Failed, is DeskEvent.Cancelled -> forget(event.taskId)
            else -> if (report) lastReportAt[event.taskId] = clock()
        }
        return report
    }

    private fun quietPassed(taskId: String): Boolean {
        val last = lastReportAt[taskId] ?: return true
        return clock() - last >= progressQuietMs
    }

    /** 收尾了的任务不会再有进度,Records清掉。 */
    private fun forget(taskId: String) {
        lastReportAt -= taskId
    }

    companion object {
        /**
         * None入口接着(没人在看这条会话)", "汇报只能走兜底时,这一条要不要发成Notifications:Done", "Could not finish it", "前置条件不满足的发,User自己Stop的不发;
         * From", "Queue", "进度不发,不打扰User(会话里写哪些行由兜底自己定)。要UserAnswer", "确认", "接管的也只写回会话:任务自己会发那条带Reply框和
         * 确认", "接管按钮的「Needs you」Notifications,前台再发就是同一件事两条;前置条件任务不另发提醒,所以由前台发。
         */
        fun notifies(event: DeskEvent): Boolean = when (event) {
            is DeskEvent.Started, is DeskEvent.Queued, is DeskEvent.Progress -> false
            is DeskEvent.NeedsAnswer -> false
            is DeskEvent.NeedsAction -> event.kind == ActionKind.Prerequisite
            is DeskEvent.Succeeded, is DeskEvent.Failed -> true
            // 是User自己停的:交代只写回会话,不另发Notifications
            is DeskEvent.Cancelled -> false
        }

        /** 前台跟着的任务以 [end] 收尾时,前台会不会把这个结局Speak出来:User自己Cancel的不Speak,其余都Speak(和 [shouldReport] 一致)。 */
        fun saysEnding(end: TaskState.Terminal): Boolean = end != TaskState.Cancelled
    }
}

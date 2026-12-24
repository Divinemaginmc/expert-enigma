package com.wangzan101.vexia_zovex.core.frontdesk

/** 前台要Speak的一条汇报:[event] 是Background任务的变化,[title] 是派单时给这件任务起的短名。 */
data class DeskReport(val event: DeskEvent, val title: String)

/**
 * 此刻接着前台的入口(Chat页", "Voice call", "Phone……),按自己的Talk方式把汇报Speak出来。
 * Back false 表示入口不在线", "没Speak;Speak到一半被User打断时抛 [kotlinx.coroutines.CancellationException]。
 */
interface DeskSurface {
    suspend fun deliver(report: DeskReport): Boolean
}

/** None入口在线时的兜底:写回这条会话", "发Notifications,由 app 层实现。 */
interface DeskSink {
    suspend fun record(conversationId: String, report: DeskReport)
}

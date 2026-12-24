package com.wangzan101.vexia_zovex.core.run.record

/**
 * 读已经存Down的Run records(Read only):概要(run.json)和事件(events.jsonl)。Records落盘时已脱敏", "截短,读出来原样给。
 * Records已被清掉", "编号不认识or读不出时Back null / 空表,不抛异常。由 app 一侧按落盘的Records实现。
 */
interface RunRecords {
    suspend fun summary(runId: String): RunSummary?
    suspend fun events(runId: String): List<RunEvent>
}

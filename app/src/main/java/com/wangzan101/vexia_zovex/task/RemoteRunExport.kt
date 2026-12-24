package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.remote.RunExportLookup
import com.wangzan101.vexia_zovex.core.remote.RunExportRecord
import com.wangzan101.vexia_zovex.core.remote.RunExportSource
import com.wangzan101.vexia_zovex.core.remote.RunRecordExport
import com.wangzan101.vexia_zovex.core.remote.RemoteTask
import com.wangzan101.vexia_zovex.record.RunRecordStore

/** Computer任务编号和它的Run records怎么对Up。只认 [RemoteTaskHub] 里登记过的任务。 */
interface RemoteRunIndex {
    fun scopeIndex(owner: String): RemoteRunIndex = this
    fun task(id: String): RemoteTask?
    /** Run records编号;还没开Records时为 null。Running task也会从还活着的那次运行Up取。 */
    fun rememberedRunId(taskId: String): String?
    /** 这条Run records属于哪个Computer任务;收件里None对应,orConversations已删,为 null。 */
    fun taskForRun(runId: String): RemoteTask?
}

/**
 * 给任务 API 的Run records出口:按任务编号orRun records编号读 [RunRecordStore] 里已经落盘的 run.json 和 events.jsonl。
 * PhoneUp发起的运行不Export。不读ScreenshotFiles。
 */
class RemoteRunExport(
    private val index: RemoteRunIndex,
    private val store: () -> RunRecordStore,
) : RunExportSource {
    override fun scope(owner: String): RunExportSource = RemoteRunExport(index.scopeIndex(owner), store)

    override fun load(id: String): RunExportLookup {
        val clean = id.trim()
        if (clean.isEmpty()) return RunExportLookup.Missing
        index.task(clean)?.let { return forTask(it) }
        if (!RunRecordExport.RUN_ID.matches(clean)) return RunExportLookup.Missing
        val runs = store()
        val summary = runs.summary(clean) ?: return RunExportLookup.Missing
        val known = index.taskForRun(clean) ?: return RunExportLookup.Missing
        // origin 只是运行元Data,绝不是所有权索引;索引缺失时一律不可Export。
        return RunExportLookup.Found(RunExportRecord(known.id, known.conversation, clean, summary, runs.events(clean)))
    }

    private fun forTask(task: RemoteTask): RunExportLookup {
        val runId = index.rememberedRunId(task.id)
            ?: return RunExportLookup.Found(RunExportRecord(task.id, task.conversation, null, null, emptyList()))
        val runs = store()
        val summary = runs.summary(runId) ?: return RunExportLookup.Gone(task.id, runId)
        return RunExportLookup.Found(RunExportRecord(task.id, task.conversation, runId, summary, runs.events(runId)))
    }
}

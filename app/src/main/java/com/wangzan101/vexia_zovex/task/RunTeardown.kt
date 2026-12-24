package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.util.Log
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.agent.JudgedOutcome
import com.wangzan101.vexia_zovex.core.agent.LearnGate
import com.wangzan101.vexia_zovex.core.agent.OutcomeJudge
import com.wangzan101.vexia_zovex.core.agent.RunOutcome
import com.wangzan101.vexia_zovex.core.agent.StopSummary
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.learn.knowledge.AppKnowledgeDrafter
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeStore
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryExtractor
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.core.learn.memory.TaskMemoryRecorder
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.proactive.NoticeRuns
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.learn.replay.RouteRecorder
import com.wangzan101.vexia_zovex.core.run.RunProvenance
import com.wangzan101.vexia_zovex.core.learn.skills.SkillDrafter
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.ToolIndex
import com.wangzan101.vexia_zovex.memory.MemoryRuntime
import com.wangzan101.vexia_zovex.knowledge.FileRouteStore
import com.wangzan101.vexia_zovex.record.RunRecordStore
import com.wangzan101.vexia_zovex.settings.MemorySwitches
import com.wangzan101.vexia_zovex.ui.ToolLabels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.UUID

/** 学习相关的一组运行时依赖;由 execute 开局时拼OK,收尾/学习阶段读它。 */
internal class LearnKit(
    val switches: MemorySwitches, val memory: MemoryStore?, val utterances: UserUtterances?, val dispatcher: ToolDispatcher,
    val agent: AgentLoop, val catalog: GuideCatalog, val knowledge: KnowledgeStore,
    val model: ChatModel, val light: ChatModel?, val runRecords: RunRecordStore?,
    val routesOn: Boolean, val priorTurns: List<Turn>,
)

/**
 * 收尾后的交代与学习(断点交代", "Stop交代", "结局判定", "Memory提取", "路线Records)。原 TaskRun 里的对应函数整体搬到这里。
 * 需要读的 TaskRun 瞬时字段经 lambda 注入。
 */
internal class RunTeardown(
    private val service: TaskService,
    private val conversationId: String,
    private val goal: String,
    private val state: TaskRunState,
    private val kit: () -> LearnKit?,
    private val env: TaskEnvironment,
    private val memoryRuntime: MemoryRuntime,
    private val snapshot: () -> TaskModelSnapshot?,
    private val routeStore: FileRouteStore,
    private val noticeTainted: () -> Boolean,
    private val provenance: () -> RunProvenance,
) {
    /** 真正Error后的断点交代:只按Records拼,不再请Model,也不把短Error原因Change写成OK。 */
    suspend fun checkpointSummary(): String? {
        val k = kit()
        val runId = state._runId.value
        val recorded = withContext(Dispatchers.IO) {
            try {
                runId?.let { id -> k?.runRecords?.events(id) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        val events = recorded?.takeIf { StopSummary.worthSaying(it, null) } ?: synchronized(state.activityLog) { state.activityLog.toList() }
        if (!StopSummary.worthSaying(events, null)) return null
        val lang = com.wangzan101.vexia_zovex.i18n.AppLanguage.resolved(service).tag
        val labels = ToolLabels()
        return StopSummary.plain(k?.agent?.taskText ?: goal, events, null, labels::label, {
            ConfirmationNotifier.appLabel(service, it)
        }, language = lang)
    }

    /**
     * UserStop之后:按这次已经做了的事写几行交代(见 [StopSummary]),Read onlyRun records,不再Actions任何东西。
     * Light model优先,没配Use main model;没Model", "Error", "超时就按Records直接拼。没什么可交代的为 null。
     */
    suspend fun stopSummary(draft: String?): String? {
        val k = kit()
        val runId = state._runId.value
        val recorded = withContext(Dispatchers.IO) { runId?.let { id -> runCatching { k?.runRecords?.events(id) }.getOrNull() } }
        val events = recorded?.takeIf { e -> e.any { it is RunEvent.Activity } } ?: synchronized(state.activityLog) { state.activityLog.toList() }
        if (!StopSummary.worthSaying(events, draft)) return null
        // 还没Done装配就Stop的也用开局Fast照，绝不在收尾时重读已经Change变的Settings。
        val (main, light) = if (k != null) k.model to k.light else snapshot()?.let { it.oneShotMain to it.oneShotLight } ?: (null to null)
        val lang = com.wangzan101.vexia_zovex.i18n.AppLanguage.resolved(service).tag
        val labels = ToolLabels()
        return StopSummary(light ?: main, main, language = lang).summarize(k?.agent?.taskText ?: goal, events, draft, labels::label) {
            ConfirmationNotifier.appLabel(service, it)
        }
    }

    /**
     * 结果交给User之后Calls(不拖慢", "不Change交出的Answer):Answer按User的要求判结局([OutcomeJudge],Light model优先),
     * 记进Run records和这一轮Conversations;只有办成的([LearnGate])才记路线", "给回放的路线记OK。
     * Discard", "Error", "Cancel的直接Back null。普通任务没动过手(见 [AgentLoop.handsOn])时也Skipped。
     * 判不成是 [RunOutcome.Unknown]。
     */
    suspend fun settleOutcome(end: TaskState, conversations: ConversationStore): JudgedOutcome? {
        val k = kit() ?: return null
        if (end !is TaskState.Succeeded || !k.agent.handsOn) return null
        val judged = OutcomeJudge(k.light ?: k.model, k.model).judge(k.agent.taskText ?: goal, end.answer, k.priorTurns)
        val runId = state._runId.value
        if (runId != null) withContext(Dispatchers.IO) {
            k.runRecords?.append(runId, judged.event(System.currentTimeMillis()))
            if (BuildConfig.DEBUG) k.runRecords?.mirrorToExternal(runId)
            runCatching { conversations.updateTurn(conversationId, runId) { it.copy(result = judged.outcome.wire) } }
                .onFailure { VexiaZovexLog.w(TAG, "could not save run outcome", it) }
        }
        k.agent.noteOutcome(judged.outcome)
        // 只有办成的才记成路线;从落盘的运行事件里取
        if (runId != null && LearnGate.shouldSaveRoute(k.routesOn, end, judged.outcome, runId, goal)) k.runRecords?.let { s ->
            saveRoute(goal, withContext(Dispatchers.IO) { s.events(runId) }, k.dispatcher.index)
        }
        return judged
    }

    /**
     * 结果NotificationsSend之后Calls:Remember用到的个人Skills的结果", "提取Memory", "起草Skills,Notes挂到这一轮的结果卡片Up并存进Conversations。
     * 在进程级的作用域里跑,Server退出也不Interrupt。
     */
    suspend fun learnAfter(end: TaskState, outcome: RunOutcome?, conversations: ConversationStore) {
        rememberTask()
        val k = kit() ?: return
        val runId = state._runId.value
        val learning = RunLearning(
            k.switches, k.memory, memoryRuntime.skills(), k.catalog,
            extractor = k.memory?.let { MemoryExtractor(k.light ?: k.model) },
            drafter = SkillDrafter(k.model),
            appDrafter = AppKnowledgeDrafter(k.light ?: k.model),
            appDrafts = memoryRuntime.appKnowledge(),
            screenMaps = memoryRuntime.screenMaps(),
            routes = routeStore,
            ids = { UUID.randomUUID().toString() },
            // 等手UpNone在跑的任务再学:任务名单一变就看一眼(Queue的不算,和 hasActiveRuns 同一个口径)
            yieldToForeground = { service.taskState.runs.first { !service.hasActiveRuns() } },
        )
        val notes = learning.learn(RunAftermath(
            conversationId, runId, k.agent.taskText ?: goal, end, k.utterances.takeIf { k.memory != null }?.all.orEmpty(), k.dispatcher.savedChanges, k.agent.usedMemoryIds,
            k.dispatcher.definitions().map { it.name }.toSet(), k.dispatcher.index,
            events = { withContext(Dispatchers.IO) { runId?.let { k.runRecords?.events(it) }.orEmpty() } },
            origin = provenance().origin,
            knowledge = k.knowledge,
            outcome = outcome ?: RunOutcome.Unknown,
            noticeTainted = noticeTainted() || k.agent.carriedObserved,
        ))
        if (runId == null || notes.memoryNotes.isEmpty() && notes.usedMemory.isEmpty() && notes.skillNotes.isEmpty()) return
        memoryRuntime.publish(notes)
        withContext(Dispatchers.IO) {
            runCatching {
                conversations.updateTurn(conversationId, runId) { it.copy(memoryNotes = notes.memoryNotes, usedMemory = notes.usedMemory, skillNotes = notes.skillNotes) }
            }.onFailure { VexiaZovexLog.w(TAG, "could not save memory notes", it) }
        }
    }

    /**
     * 任务Until之后:按这次运行的事件记一条跨会话摘要(不拖慢交付,Error不影响任务结局)。
     */
    private suspend fun rememberTask() {
        val runId = state._runId.value ?: return
        // 这一轮开跑时定Down的开关要开着:不是主人在Talk的那一轮(TaskRun.guest)开跑时就关了,不进主人的任务摘要
        if (kit()?.switches?.taskMemoryEnabled == false) return
        val events = withContext(Dispatchers.IO) { runCatching { kit()?.runRecords?.events(runId) }.getOrNull() } ?: return
        val labels = ToolLabels()
        val recorded = TaskMemoryRecorder.record(goal, events, System.currentTimeMillis(), UUID.randomUUID().toString(), labels::label) {
            ConfirmationNotifier.appLabel(service, it)
        } ?: return
        val task = NoticeRuns.summary(recorded, events, noticeTurnInContext = noticeTainted())
        withContext(Dispatchers.IO) {
            runCatching { memoryRuntime.taskMemory().add(task) }
                .onFailure { VexiaZovexLog.w(TAG, "task memory not saved", it) }
        }
    }

    /** 办成的运行记成路线;记不成(不该记", "写盘Error)不影响任务结局。 */
    private suspend fun saveRoute(goal: String, events: List<RunEvent>, tools: ToolIndex) = withContext(Dispatchers.IO) {
        runCatching {
            val route = RouteRecorder.record(goal, events, System.currentTimeMillis(), tools) ?: return@runCatching
            val versions = route.packages.mapNotNull { p ->
                runCatching { service.packageManager.getPackageInfo(p, 0).versionName }.getOrNull()?.let { p to it }
            }.toMap()
            routeStore.putReplacing(route.copy(appVersions = versions))
        }.onFailure { VexiaZovexLog.w(TAG, "route not saved", it) }
    }

    private companion object {
        const val TAG = "VexiaZovexTask"
    }
}

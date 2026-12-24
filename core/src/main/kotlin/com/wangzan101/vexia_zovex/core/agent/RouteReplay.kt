package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.screen.observation.tag
import com.wangzan101.vexia_zovex.core.action.ActionExecutor
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.learn.replay.ReplayOutcome
import com.wangzan101.vexia_zovex.core.learn.replay.Replayer
import com.wangzan101.vexia_zovex.core.learn.replay.Route
import com.wangzan101.vexia_zovex.core.learn.replay.RouteMatcher
import com.wangzan101.vexia_zovex.core.learn.replay.ROUTE_DISABLED_STATE
import com.wangzan101.vexia_zovex.core.screen.map.ScreenMapStore
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.Verb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private val REPLAY_SOURCE: String get() = Feedback["replay_source"]
private val REPLAY_SCREEN_HEADER: String get() = Feedback["replay_screen_header"]
private val REPLAY_NO_SCREEN: String get() = Feedback["replay_no_screen"]

/**
 * 经验回放:第一次Model calls之前,有合适的路线就先照着做,做完or对不Up都Hand backModel;任务Until后按结局Update路线的计数。
 * 路线出了问题(匹配", "读写路线)都不影响任务。每个任务From时 [reset]。
 */
internal class RouteReplay(
    private val routes: RouteMatcher,
    private val tools: ToolDispatcher,
    private val gate: suspend () -> Unit,
    /** 对外ShowReplay progress(也是关卡等完之后Restore的Status)。 */
    private val show: (TaskState.Running) -> Unit,
    private val emit: (RunEvent) -> Unit,
    private val clock: () -> Long,
    /** 屏图（有则回放时接图核对", "Hand back时给「落在哪屏 + 从这走」）。 */
    private val screenMaps: ScreenMapStore? = null,
) {
    /** 本次任务回放过的路线与结果。 */
    private var replayed: Pair<Route, ReplayOutcome>? = null

    fun reset() { replayed = null }

    /** Hand back时Reading the screen用RecentActions的那块屏的读元素Tools(回放的路线落在哪块屏就读哪块)。 */
    private val dumpTool: String get() = tools.index.nameOf(Verb.ListElements, tools.surface)!!

    /**
     * 找路线并回放;回放过就把经过(做了哪几步", "在哪对不Up)和一份Current全量Reading the screen交给Model,BackReading the screen里的前台 App。
     */
    suspend fun run(task: String, history: MutableList<Message>, executor: ActionExecutor, ctx: ContextBuilder, track: StepTrack): Place? {
        val choice = try {
            withContext(Dispatchers.IO) { routes.choose(task) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null
        val total = choice.route.steps.size
        val graph = choice.route.packages.firstOrNull()?.let { pkg -> screenMaps?.load(pkg) }
        var running = TaskState.Running(0, REPLAY_NOTE, progress = RunProgress.Replay(1, total))
        show(running)
        val replayer = Replayer(
            tools, executor, gate = gate,
            sink = object : RunSink {
                override fun event(e: RunEvent) {
                    emit(e)
                    // 一步对Up了就ShowNext
                    if (e is RunEvent.Replay && e.matched && e.step < e.total) {
                        running = running.copy(progress = RunProgress.Replay(e.step + 1, e.total))
                        show(running)
                    }
                }
                override fun media(mediaId: Int, png: ByteArray) = Unit
            },
            clock = clock,
            graph = graph,
        )
        val out = replayer.run(choice)
        replayed = choice.route to out
        var disabledNow = false
        update(choice.route.id) { r ->
            when (out) {
                is ReplayOutcome.Diverged -> {
                    // 因为环境原因没执行or没能判断的那一步(User正用着这个 App", "读不到屏……)不算对不Up,单独计数:
                    // 偶尔一次不影响;同一步连续卡住到 [ROUTE_BLOCKED_TO_DISABLE] 次(如页面一直在动", "Reading the screen一直Error)也停用
                    if (out.blocked) {
                        val blocked = if (r.blockedStep == out.done) r.consecutiveBlocked + 1 else 1
                        val off = blocked >= ROUTE_BLOCKED_TO_DISABLE
                        disabledNow = !r.disabled && off
                        r.copy(consecutiveBlocked = blocked, blockedStep = out.done, disabled = r.disabled || off, lastUsedMs = clock())
                    } else {
                        val misses = if (r.missStep == out.done) r.consecutiveMisses + 1 else 1
                        disabledNow = !r.disabled && misses >= ROUTE_MISSES_TO_DISABLE
                        r.copy(consecutiveMisses = misses, missStep = out.done, consecutiveBlocked = 0, blockedStep = null,
                            disabled = r.disabled || misses >= ROUTE_MISSES_TO_DISABLE, lastUsedMs = clock())
                    }
                }
                else -> r.copy(consecutiveBlocked = 0, blockedStep = null, lastUsedMs = clock())
            }
        }
        // 刚被停用:记进Run records(细节是路线的编号),结果卡片Up据此告诉User(见 [ROUTE_DISABLED_STATE])
        if (disabledNow) emit(RunEvent.State(clock(), ROUTE_DISABLED_STATE, choice.route.id))
        val steps = choice.route.steps
        val doneLines = steps.take(out.done).mapIndexed { i, st -> "${i + 1}. ${Replayer.describe(st, choice.slots)}" }.joinToString("\n")
        val head = when (out) {
            is ReplayOutcome.Completed -> Feedback.format("replay.completed", "total" to steps.size, "steps" to doneLines)
            is ReplayOutcome.Diverged -> {
                val error = out.error?.let { Feedback.format("replay.error_code", "code" to it) }.orEmpty()
                val next = if (out.executed) Feedback.format("replay.diverged_executed", "step" to (out.done + 1), "expected" to out.expected, "seen" to out.seen, "error" to error)
                else Feedback.format("replay.diverged_skipped", "step" to (out.done + 1), "expected" to out.expected, "seen" to out.seen, "error" to error)
                val map = out.screenMap?.let { Feedback.format("replay.screen_map", "map" to it) }.orEmpty()
                Feedback.format("replay.progress", "done" to out.done, "total" to steps.size, "steps" to doneLines.ifEmpty { Feedback["replay.no_steps"] }, "next" to (next + map))
            }
            is ReplayOutcome.StoppedForConfirmation -> Feedback.format("replay.progress", "done" to out.done, "total" to steps.size, "steps" to doneLines.ifEmpty { Feedback["replay.no_steps"] },
                "next" to Feedback.format("replay.stopped", "step" to (out.done + 1), "action" to Replayer.describe(steps[out.done], choice.slots)))
        }
        // Current全量Reading the screen:Model从这里拿编号接着做;读不到就只交Speak明,任务照常Resume
        val looked = try {
            tools.executeRead(Part.ToolCall("replay_handback", dumpTool, "{}"), 0).takeIf { it.content["ok"] == JsonPrimitive(true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val read = looked?.content
        if (read != null) {
            // Reading the screen做成一对Tool calling与结果:裁剪和「Model看得到哪几屏」按Reading the screenTools认它,各家API type对Calls和结果的Pairing要求也都满足
            val id = "replay_handback"
            history += Message(Role.Assistant, listOf(Part.Text(Feedback.format("replay.handback", "head" to head, "note" to REPLAY_SCREEN_HEADER)), Part.ToolCall(id, dumpTool, "{}")), Author.Vexia Zovex)
            history += Message(Role.Tool, listOf(Part.ToolResult(id, read.toString(), isError = false, looked?.observations.orEmpty().map { it.tag })), Author.Vexia Zovex)
            // Can see images的Main model:Hand back时和动作之后一样看到此刻的画面
            tools.imageNow()?.let { (png, shotId) -> history += Message(Role.User, listOf(Part.Text(Feedback["action_frame_note"]), tools.modelImage(png, shotId)), Author.Vexia Zovex) }
        } else {
            history += ctx.notice(REPLAY_SOURCE, Feedback.format("replay.handback", "head" to head, "note" to REPLAY_NO_SCREEN))
        }
        // Hand back之后的一步按Restore步算(LargeSmallModel分工时交给Main model)
        track.markRecovery()
        return looked?.place
    }

    /** 回放走完且这次运行算Done([LearnGate],[outcome] 是交出Answer后判的结局):OK计数 +1", "清掉连续失误。 */
    suspend fun noteResult(end: TaskState, outcome: RunOutcome) {
        val (route, out) = replayed ?: return
        if (out !is ReplayOutcome.Completed || !LearnGate.done(end, outcome)) return
        update(route.id) { it.copy(successes = it.successes + 1, consecutiveMisses = 0, missStep = null, consecutiveBlocked = 0, blockedStep = null) }
    }

    private suspend fun update(id: String, change: (Route) -> Route) {
        val store = routes.store
        try {
            // 读Change写一次Done:并行的另一个任务同时Change这条路线时计数不会丢
            withContext(Dispatchers.IO) { store.update(id, change) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 路线计数写不进去不影响任务
        }
    }

    companion object {
        /** 回放期间界面Up这一步的Speak明。 */
        const val REPLAY_NOTE = "按以往的How-tosActions"
        /** 同一步连续对不Up这么多次就停用路线。 */
        const val ROUTE_MISSES_TO_DISABLE = 2
        /** 同一步连续因为环境原因卡住这么多次也停用:环境偶发碰不到这么多次,长期卡住的路线不再每次白跑一遍。 */
        const val ROUTE_BLOCKED_TO_DISABLE = 5
    }
}

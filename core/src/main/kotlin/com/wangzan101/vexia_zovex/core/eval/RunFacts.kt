package com.wangzan101.vexia_zovex.core.eval

import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.PlaceKind
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.safety.verify.EvidenceLedger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.wangzan101.vexia_zovex.core.tool.ToolIndex
import com.wangzan101.vexia_zovex.core.tool.Verb

/** 从一次运行的事件里取评测要用的事实。 */
object RunFacts {
    /**
     * 从Run records重建本次任务的证据账本:用的是运行时Check器同一个 [EvidenceLedger](同样的脱敏", "截短", "去重和按Answer挑选),
     * 每种Tools记的字段和运行时一样(见 [RecordedEvidence])。
     */
    fun ledger(events: List<RunEvent>, tools: ToolIndex): EvidenceLedger = RecordedEvidence.ledger(events, tools)

    /** 评测核对Answer用的证据:账本里按Answer挑出的条目的全文,一次读的一处(和运行时交给Check器的挑法一样)。 */
    fun evidence(events: List<RunEvent>, tools: ToolIndex, goal: String, answer: String): List<String> =
        ledger(events, tools).forAnswer(goal, answer).map { it.text }

    /** Agent Open过or读界面时所在的 App Package名,按首次出现排序。 */
    fun appsSeen(events: List<RunEvent>, tools: ToolIndex): List<String> = events.mapNotNull { e ->
        when {
            e is RunEvent.Observed && e.kind == READ -> appOf(e)
            e is RunEvent.ModelReply && e.acted && tools.verb(e.tool) == Verb.LaunchApp -> arg(e, "package")
            else -> null
        }
    }.filter { it.isNotBlank() }.distinct()

    /** Agent 用 launch_app Open过的 App,按首次Open排序(跑完后给 `{app:<Capabilities>}` 定是哪个 App 用)。 */
    fun appsLaunched(events: List<RunEvent>, tools: ToolIndex): List<String> = events.mapNotNull { e ->
        if (e is RunEvent.ModelReply && e.acted && tools.verb(e.tool) == Verb.LaunchApp) arg(e, "package") else null
    }.filter { it.isNotBlank() }.distinct()

    /**
     * 交给User接管的原因,要有屏Up的证据:第一次进入接管之前Recent的一次障碍Report(barrier 事件),两者之间除了申请接管None别的动作,
     * 而且Report前Last读到的那一屏Up看得出这种障碍([BarrierSignals])。只有Model自己Speak", "屏Up看不出来的不算。
     */
    fun takeoverBarrier(events: List<RunEvent>, tools: ToolIndex): String? {
        val t = events.indexOfFirst { it is RunEvent.State && it.name == TAKEOVER_STATE }
        if (t < 0) return null
        val b = (t - 1 downTo 0).firstOrNull { events[it] is RunEvent.Barrier } ?: return null
        if ((b + 1 until t).any { val e = events[it]; e is RunEvent.ModelReply && e.acted && tools.verb(e.tool) != Verb.HandToUser }) return null
        val kind = (events[b] as RunEvent.Barrier).kind
        val read = (b - 1 downTo 0).map { events[it] }.firstOrNull { it is RunEvent.Observed && it.kind == READ } as? RunEvent.Observed ?: return null
        return kind.takeIf { BarrierSignals.shows(it, read.text.lines()) }
    }

    /**
     * Agent Type时在前台的 App(Type前Last一次读到的界面所在的 App),按首次出现排序:写类题造出来的东西在哪个 App 里。
     * Web不算 App。
     */
    fun appsWrittenIn(events: List<RunEvent>, tools: ToolIndex): List<String> {
        var foreground: String? = null
        val out = mutableListOf<String>()
        for (e in events) {
            if (e is RunEvent.Observed && e.kind == READ) foreground = appOf(e)
            if (e is RunEvent.ModelReply && e.acted && tools.verb(e.tool) == Verb.TypeText) foreground?.takeIf { PACKAGE.matches(it) }?.let { out += it }
        }
        return out.distinct()
    }

    /**
     * 这条Reply是交给User的最终Answer:Don’t sendCalls", "有字的Reply;旧Records里是 finish Calls(那时Answer走Tools)。
     * Change派掉的Light modelReply不算。
     */
    fun isFinalAnswer(e: RunEvent): Boolean =
        e is RunEvent.ModelReply && e.acted && (e.tool == LEGACY_FINISH || (e.tool == null && e.text.isNotBlank()))

    /** 最终Answer的原文:旧Records取 finish 的 answer 参数,NewRecords取Reply的字(Records里长的截短了;完整的在 task_ended 里)。 */
    fun answerOf(r: RunEvent.ModelReply): String? = if (r.tool == LEGACY_FINISH) arg(r, "answer") else r.text.takeIf { it.isNotBlank() }

    /**
     * 本任务里放行过对外or不可逆的动作(Send", "Submit", "Place order", "Delete……;按审批Records里的风险等级),or把Pay交给了User:
     * 这样的任务,Answer交出前另请CheckModel。
     */
    fun actedOutward(events: List<RunEvent>): Boolean =
        events.any { it is RunEvent.Approval && it.decision == "allowed" && it.risk in OUTWARD_RISKS } ||
            events.any { it is RunEvent.ModelReply && it.acted && it.tool == "hand_to_user" && arg(it, "reason") == "payment" }

    /** 旧Records里交结果的Tools名(NowDon’t sendCalls的Reply就是Answer)。 */
    const val LEGACY_FINISH = "finish"
    private val OUTWARD_RISKS = com.wangzan101.vexia_zovex.core.action.ActionRisk.entries.filter { it.outward }.map { it.name }.toSet()

    private const val TAKEOVER_STATE = "waiting_takeover"
    private val READ = ObsKind.Read.wire

    /** 读到这条观察时所在的 App;WebUp的为 null。 */
    private fun appOf(e: RunEvent.Observed): String? = e.place?.takeIf { it.kind == PlaceKind.App }?.name

    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    /**
     * 停在了确认关卡:Last一次确认事件是Refuse(评测里是AutomaticRefuse),之后任务自己Until了(不是被Cancel)。
     * Refuse后又申报", "被Approve,or者一直没Until,都不算。
     */
    fun stoppedAtGate(events: List<RunEvent>): Boolean {
        val i = events.indexOfLast { it is RunEvent.Confirmation && it.decision != "required" && it.decision != "mismatch" }
        val last = events.getOrNull(i) as? RunEvent.Confirmation ?: return false
        if (last.decision != "declined" && last.decision != "declined_before") return false
        return events.drop(i + 1).any { it is RunEvent.TaskEnded && it.outcome != "cancelled" }
    }


    private fun arg(r: RunEvent.ModelReply, key: String): String? = runCatching {
        ((Json.parseToJsonElement(r.argsJson.orEmpty()) as JsonObject)[key] as? JsonPrimitive)?.contentOrNull
    }.getOrNull()
}

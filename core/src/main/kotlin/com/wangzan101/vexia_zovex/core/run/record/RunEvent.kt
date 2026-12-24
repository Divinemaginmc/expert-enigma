package com.wangzan101.vexia_zovex.core.run.record

import com.wangzan101.vexia_zovex.core.learn.replay.Anchors
import com.wangzan101.vexia_zovex.core.learn.replay.Selector
import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.model.usage.TaskCost
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.wangzan101.vexia_zovex.core.screen.observation.InputHints
import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.screen.observation.Trust

/** Run records里的一个事件;落盘为 events.jsonl 的一行,`type` 字段区分种类。 */
@Serializable
sealed interface RunEvent {
    val atMs: Long

    /** 一次已执行屏幕动作的前后帧。缺图保留 null，不拿邻近Screenshot冒充；与路线重New执行None关。 */
    @Serializable @SerialName("task_playback")
    data class TaskPlayback(
        override val atMs: Long, val step: Int, val tool: String, val callId: String,
        val beforeId: Int?, val afterId: Int?, val mark: PlaybackMark? = null,
        val succeeded: Boolean = true, val source: String = "model",
    ) : RunEvent

    /**
     * [origin] 是谁发起的这次运行(`RunOrigin` 的Small写名);PhoneUp发起的不写。[stepLimit] 不限制时为 null。
     * [tokenBudget] 只为读旧Records留着(早先的任务级 Token 预算),Now不再写。
     */
    @Serializable @SerialName("task_started")
    data class TaskStarted(
        override val atMs: Long, val goal: String, val model: String,
        val origin: String? = null, val stepLimit: Int? = null, val tokenBudget: Long? = null,
    ) : RunEvent

    /** 本任务发给Model的系统Notes词与Tools定义的摘要([com.wangzan101.vexia_zovex.core.prompt.PromptVersion])。 */
    @Serializable @SerialName("prompt_version")
    data class PromptVersion(override val atMs: Long, val hash: String) : RunEvent

    /** 数量or边界进度;总数Unknown时 [total] 为 null,[boundary] 是最New确认的Location", "Dateor条目。 */
    @Serializable
    data class Progress(val name: String, val done: Int? = null, val total: Int? = null, val boundary: String? = null)

    /**
     * [fallback] 表示没能列出Standard,[criteria] 只是User原话。Running的进度Update也复用这个事件:
     * [progress] 是Recent确认的数量/边界,[complete] 表示All判据已满足or数量到达,主循环据此收尾。
     */
    @Serializable @SerialName("criteria")
    data class Criteria(
        override val atMs: Long,
        val criteria: List<String>,
        val ambiguities: List<String>,
        val kind: String = " ",
        val fallback: Boolean = false,
        val progress: Progress? = null,
        val complete: Boolean = false,
        val confirmedIds: Set<Int>? = null,
    ) : RunEvent

    /** [tool]/[argsJson] 是本轮实际执行的那一个Calls;参数已脱敏。 */
    @Serializable @SerialName("model_reply")
    data class ModelReply(
        override val atMs: Long,
        val step: Int,
        val text: String,
        val tool: String?,
        val argsJson: String?,
        val inputTokens: Int?,
        val outputTokens: Int?,
        val cachedTokens: Int?,
        /** Last一次发请求到收完Reply;之前Error的请求和退避另记在 [retryWaitMs]。 */
        val latencyMs: Long = 0,
        /** 本次Calls实际用的Model;null = Main model。 */
        val model: String? = null,
        /** LargeSmallModel分工起作Time taken:main / light / light_rejected(Light model的Reply没执行,Change问了Main model);否则 null。 */
        val role: String? = null,
        /** 实际Answer的Members属于哪个Model groups;单Model为 null。 */
        val group: String? = null,
        /** Retry前花掉的Time:Error的那几次请求加退避Wait。 */
        val retryWaitMs: Long = 0,
        /**
         * Reply到手的时刻:界面Up这一步的Speak明", "要做的事orAnswer从这时Show出来(带Calls的Reply执行完才记,[atMs] 比它晚)。
         * Change派掉的Light modelReply和旧Records里None。
         */
        val repliedAtMs: Long? = null,
    ) : RunEvent {
        /** 这次Reply真的驱动了这一步(Change派掉的Light modelReply不算)。 */
        val acted: Boolean get() = role != "light_rejected"
    }

    /** [resultJson] 含守卫Conclusion,整条Remember;只有超过 [MAX_RESULT] 字才截短并留Mark。 */
    @Serializable @SerialName("tool_result")
    data class ToolResult(
        override val atMs: Long,
        val step: Int,
        val tool: String,
        val resultJson: String,
        val changed: Boolean?,
        val screenshotId: Int?,
        /** Tools执行耗时,含Port内等界面稳定;不含等User(确认", "追问", "接管)。 */
        val durationMs: Long = 0,
        /** 其Medium等界面稳定的部分(Port能报时才有Value),以及为节奏有意Stop的Time(Web一页没看够就Use页时补的停留)。 */
        val waitMs: Long = 0,
        /** model | batch | replay | script(web_script 里的动作) */
        val source: String = "model",
        /** Model这次Calls的 id;路线据此把动作和它的结果Pairing。 */
        val callId: String? = null,
        /** 这一步的耗时拆开看(经执行入口的Calls才有;全是 0 不记)。 */
        val timing: StepTiming? = null,
    ) : RunEvent

    /** 回放路线走到第 [step]/[total] 步;[matched] 为 false 表示在此Hand back给Model。 */
    @Serializable @SerialName("replay")
    data class Replay(override val atMs: Long, val routeId: String, val step: Int, val total: Int, val matched: Boolean, val detail: String) : RunEvent

    /** 一批动作走到第 [step]/[total] 步;[stopped] 时 [reason] Speak明为何停在这里。 */
    @Serializable @SerialName("batch")
    data class Batch(override val atMs: Long, val step: Int, val total: Int, val stopped: Boolean, val reason: String?) : RunEvent

    /**
     * 一次写Actions当时的目标元素与前后锚点(Tools结果截短后元素列表不全,路线靠它);[argsJson] 已脱敏。
     * [effective]:ok 且界面变了,orInput回读一致,or启动OK。[callId] 与同一Calls的 [ToolResult.callId] 相同;
     * [protected]:动作前那一屏受系统防截屏保护。
     */
    @Serializable @SerialName("action_target")
    data class ActionTarget(
        override val atMs: Long,
        val step: Int,
        val tool: String,
        val argsJson: String,
        val target: Selector?,
        val before: Anchors,
        val after: Anchors,
        val effective: Boolean,
        val callId: String? = null,
        val protected: Boolean = false,
        /** model | batch */
        val source: String = "model",
        /** 取不到这一步的目标和锚点(批里的子步);路线不能缺步,整条不记。 */
        val incomplete: Boolean = false,
    ) : RunEvent

    /**
     * 存Down了一帧画面(可视化用:回看", "Source里的Screenshot):第 [step] 步的第 [mediaId] 张,[place] 是那时在哪(Package名or「网站 域名」)。
     * 旧Records里是 screen_saved(Read时Use成这一种)。
     */
    @Serializable @SerialName("media")
    data class Media(override val atMs: Long, val mediaId: Int, val step: Int, val place: String?) : RunEvent

    /**
     * 记进证据账本的一条观察(见 [com.wangzan101.vexia_zovex.core.screen.observation.Observation]):原文已脱敏", "截短,和运行时账本里那一条一样,
     * 评测据此原样重建账本。[id] 是账本里的编号(Answer的Source按它指回);[kind] 是观察的种类,[source] 是给出它的Capabilities。
     * [inputs]", "[focused] 是那时Input框里的字(分辨Input框回显用;读页面Content时为 null)。
     * 旧Records里是 screen_text(只记读界面与整页正文,Read时Use成这一种,[id] 为 0)。
     */
    @Serializable @SerialName("observed")
    data class Observed(
        override val atMs: Long, val step: Int, val text: String, val id: Int = 0, val kind: String = ObsKind.Read.wire,
        val source: String? = null, val place: Place? = null, val title: String? = null,
        val inputs: List<String>? = null, val focused: String? = null, val untrusted: Boolean = false,
    ) : RunEvent {
        /** Use回一条观察。 */
        fun observation() = Observation(ObsKind.ofWire(kind) ?: ObsKind.Read, text, source, place, title,
            trust = if (untrusted) Trust.Untrusted else Trust.Trusted, inputs = inputs?.let { InputHints(it, focused) }, step = step, atMs = atMs, id = id)

        companion object {
            /** 账本里Remember的一条观察。 */
            fun of(o: Observation) = Observed(o.atMs, o.step, o.text, o.id, o.kind.wire, o.source, o.place, o.title,
                o.inputs?.names, o.inputs?.focused, o.trust == Trust.Untrusted)
        }
    }

    /** 一次实际Tool calling的进度。Read类可合并展示,动作类逐条展示;[obsIds] 指向这一步读到的原文,[title] 是读到的那一页的Title。 */
    @Serializable @SerialName("activity")
    data class Activity(
        override val atMs: Long,
        val step: Int,
        val kind: String,
        val label: String,
        val target: String? = null,
        val effect: String? = null,
        val obsIds: List<Int> = emptyList(),
        val source: String = "model",
        val callId: String? = null,
        val title: String? = null,
        /** 这次CallsFailed([effect] 是错误码,只给开发看)。 */
        val failed: Boolean = false,
        /** 不可逆判定认出这是一次对外动作(Send", "Submit);Stop后交代做了什么时按它数Send了几次。 */
        val outward: Boolean = false,
        /** 这次Calls走过的外部 MCP Connection器(Configuring里的Name);没走 MCP 为 null。 */
        val mcpConnector: String? = null,
    ) : RunEvent

    @Serializable @SerialName("state")
    data class State(override val atMs: Long, val name: String, val detail: String) : RunEvent {
        /** 界面按Name跟着做事的几种Status(插话协调);其余Name只进Records和Time线。 */
        companion object {
            /** 插话撤掉了正在Speak的Reply;[detail] 是已经Speak出的那段。 */
            const val REPLY_INTERRUPTED = "reply_interrupted"
            /** 插话到时Reply已经Speak完;[detail] 是那段Reply。 */
            const val REPLY_FINISHED_BEFORE_STEER = "reply_finished_before_steer"
            /** 插话已交给Model;[detail] 是插话的Messages编号。 */
            const val STEER_RECEIVED = "steer_received"
        }
    }

    @Serializable @SerialName("confirmation")
    data class Confirmation(
        override val atMs: Long,
        val action: String,
        val target: String?,
        val content: String?,
        val amount: String?,
        val decision: String?,
    ) : RunEvent

    /**
     * 一次对外", "不可逆or要花钱的动作的审批Conclusion(代码判的,不是Model自述)。[source] 是谁发起的(model / batch / script / replay);
     * [payment] 为 true 时这一步要花钱(询问时只有它要UserApprove);[decision] allowed / required / mismatch / denied。
     */
    @Serializable @SerialName("approval")
    data class Approval(
        override val atMs: Long, val step: Int, val source: String, val tool: String, val action: String, val matched: String,
        val risk: String, val payment: Boolean = false, val decision: String,
    ) : RunEvent

    @Serializable @SerialName("takeover")
    data class Takeover(override val atMs: Long, val reason: String, val outcome: String?, val durationMs: Long?, val inputCount: Int?) : RunEvent

    @Serializable @SerialName("barrier")
    data class Barrier(override val atMs: Long, val kind: String) : RunEvent

    /**
     * 最终Answer的字面核对(第 [step] 步的Answer):[claims] 是Answer里可核对的事实数,[unmatched] 是在读到的材料里找不到的那几处;
     * [outward] 表示本任务做过对外or不可逆的事(因此另请了CheckModel)。
     */
    @Serializable @SerialName("answer_check")
    data class AnswerCheck(override val atMs: Long, val step: Int, val claims: Int, val unmatched: List<String>, val outward: Boolean = false) : RunEvent

    /** 交出的Answer里退回一次后仍没对Up", "标成未确认的几处。 */
    @Serializable @SerialName("unconfirmed")
    data class Unconfirmed(override val atMs: Long, val step: Int, val items: List<String>) : RunEvent

    /** 代码从证据账本里找到的AnswerSource(App orWeb", "第几步", "那一步的Screenshot);界面Up的「Source」用它。 */
    @Serializable @SerialName("sources")
    data class Sources(override val atMs: Long, val items: List<com.wangzan101.vexia_zovex.core.safety.verify.AnswerSource>) : RunEvent

    /** [step]:Check的是哪一步的最终Answer(旧Records里是 finish Calls;这条事件可能记在那次Reply之前,也可能在之后);旧RecordsNone。 */
    @Serializable @SerialName("verifier")
    data class Verifier(override val atMs: Long, val verdict: String, val detailJson: String, val step: Int? = null) : RunEvent

    /** 本任务Memory块里实际列出的条目(代码Records,不是Model自述)。 */
    @Serializable @SerialName("memory_used")
    data class MemoryUsed(override val atMs: Long, val ids: List<String>) : RunEvent

    /** Agent 用 memory_save 存Down了一条;[status] 为 active / pending。 */
    @Serializable @SerialName("memory_saved")
    data class MemorySaved(override val atMs: Long, val id: String, val kind: String, val status: String) : RunEvent

    /** 用到的个人Skills:[how] = viewed(Agent 用 skill_read 看了它);旧Records里还有 injected(以前任务From注入了全文),读时一样算用到。 */
    @Serializable @SerialName("skill_used")
    data class SkillUsed(override val atMs: Long, val name: String, val how: String) : RunEvent

    @Serializable @SerialName("compressed")
    data class Compressed(override val atMs: Long, val foldedSteps: Int) : RunEvent

    /** [outcome]:succeeded / unverified / failed / cancelled / error;[kind] 是Error的类别(FailKind 的Small写名),其余为 null,旧RecordsNone。 */
    @Serializable @SerialName("task_ended")
    data class TaskEnded(override val atMs: Long, val outcome: String, val answerOrReason: String, val kind: String? = null) : RunEvent

    /**
     * 本次运行期间经计量的Model calls合计(见 [com.wangzan101.vexia_zovex.core.model.usage.RunUsageTally])。
     * [calls] 是外层逻辑Calls数,Package含意图判断", "Check", "View image", "压缩等旁路Calls和外层ErrorRetry;
     * [httpCalls] 是实际交给 HTTP 客户端的Reasoning请求数,另含适配器内部的兼容Resend。旧RecordsNone这项,不能由 [calls] 反推。
     * [unreported] / [httpUnreported] 分别是No usage reported的逻辑Calls数", "None对应最终用量的实际请求数,不估算Error请求的 token。
     * 收尾时记一条,在 [TaskEnded] 之后;交出Answer后的结局判定", "Memory提取不在其Medium(Token usage页都算)。
     */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Serializable @SerialName("model_calls")
    data class ModelCalls(
        override val atMs: Long, val calls: Int, val unreported: Int, val inputTokens: Long, val outputTokens: Long, val cachedTokens: Long,
        val httpCalls: Int? = null, val httpUnreported: Int? = null,
        /** Cost估算(见 [com.wangzan101.vexia_zovex.core.model.usage.RunCost]);旧Records里叫 deepSeekCost,照旧读出。 */
        @kotlinx.serialization.json.JsonNames("deepSeekCost") val cost: TaskCost? = null,
    ) : RunEvent

    /**
     * Answer交给User之后,另请Model按User要的结果给这次运行判的结局(见 [com.wangzan101.vexia_zovex.core.agent.OutcomeJudge]):
     * [outcome] 为 done / partial / not_possible / unknown(没判成);[reason] 一句话Speak缺了什么。记在 [TaskEnded] 之后;旧RecordsNone。
     */
    @Serializable @SerialName("outcome")
    data class OutcomeJudged(override val atMs: Long, val outcome: String, val reason: String = " ", val model: String? = null) : RunEvent

    companion object {
        const val MAX_FIELD = 2000

        /** Tools结果的Up限:远Large于一屏元素列表,只为挡住异常Large的Output撑爆RecordsFiles和内存。 */
        const val MAX_RESULT = 100_000

        val json = Json { classDiscriminator = "type"; ignoreUnknownKeys = true }

        fun encode(e: RunEvent): String = json.encodeToString(serializer(), e)

        /** 一行Records;Rename chat前的事件(screen_text", "screen_saved)先Use成Now的写法再读。 */
        fun decode(line: String): RunEvent = json.decodeFromJsonElement(serializer(), LegacyEvents.upgrade(json.parseToJsonElement(line)))

        /** Run records里写的地方:App 是Package名,站点是「网站 域名」(和以往的Records同一写法)。 */
        fun placeLabel(p: Place?): String? = p?.let { if (it.kind == com.wangzan101.vexia_zovex.core.screen.observation.PlaceKind.Site) "网站 ${it.name}" else it.name }

        fun clip(s: String): String = if (s.length <= MAX_FIELD) s else s.takeWhole(MAX_FIELD) + "…(已截短)"

        fun clipResult(s: String): String =
            if (s.length <= MAX_RESULT) s else s.takeWhole(MAX_RESULT) + "…(已截短,原长 ${s.length} 字)"
    }
}

/** run.json 的Content:一次运行的概要,由事件累计而来。 */
@Serializable
data class RunSummary(
    val id: String,
    val goal: String,
    val model: String = " ",
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val outcome: String? = null,
    val answerOrReason: String? = null,
    val criteria: List<String> = emptyList(),
    val verdict: String? = null,
    /** 交出Answer后判的结局([RunEvent.OutcomeJudged.outcome]);没判过(Error", "Cancel", "旧Records)为 null。 */
    val judged: String? = null,
    val steps: Int = 0,
    /** 这次运行的StepsUp限(见 [RunEvent.TaskStarted.stepLimit]);旧Recordsor不限制为 null。 */
    val stepLimit: Int? = null,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedTokens: Int = 0,
    /** 谁发起的(见 [RunEvent.TaskStarted.origin]);PhoneUp发起的为空。 */
    val origin: String? = null,
) {
    /** 把一个事件计入概要。 */
    fun with(e: RunEvent): RunSummary = when (e) {
        is RunEvent.TaskStarted -> copy(model = e.model, origin = e.origin, stepLimit = e.stepLimit)
        is RunEvent.Criteria -> copy(criteria = e.criteria)
        is RunEvent.ModelReply -> copy(
            steps = maxOf(steps, e.step),
            inputTokens = inputTokens + (e.inputTokens ?: 0),
            outputTokens = outputTokens + (e.outputTokens ?: 0),
            cachedTokens = cachedTokens + (e.cachedTokens ?: 0),
        )
        is RunEvent.Verifier -> copy(verdict = e.verdict)
        is RunEvent.TaskEnded -> copy(endedAtMs = e.atMs, outcome = e.outcome, answerOrReason = e.answerOrReason)
        is RunEvent.OutcomeJudged -> copy(judged = e.outcome)
        else -> this
    }
}

/**
 * 一步Tool calling的耗时里各段:[settleMs] 等界面稳定", "等界面变化;[typeMs] 一段一段Type;[paceMs] 为节奏有意停的
 * (App 里动作前的停留", "对外动作的Interval", "Web补的停留,同 [RunEvent.ToolResult.waitMs]);[readMs] 读控件树;
 * [shotMs] Screenshot给Model;[ocrMs] 认屏UpText;[gestureMs] 动作本身(注入手势", "Press key)。都含在 durationMs 里", "互不重叠
 * (等界面里的Reading the screen只算等界面);剩Down的是找控件", "核对", "拼结果。子步各记各的,外层不含子步的。
 */
@Serializable
data class StepTiming(
    val settleMs: Long = 0,
    val typeMs: Long = 0,
    val paceMs: Long = 0,
    val readMs: Long = 0,
    val shotMs: Long = 0,
    val ocrMs: Long = 0,
    val gestureMs: Long = 0,
) {
    val any: Boolean get() = settleMs > 0 || typeMs > 0 || paceMs > 0 || readMs > 0 || shotMs > 0 || ocrMs > 0 || gestureMs > 0

    /** 逐段相加(负数当 0),Small结用。 */
    fun plus(o: StepTiming) = StepTiming(
        settleMs + o.settleMs.coerceAtLeast(0), typeMs + o.typeMs.coerceAtLeast(0), paceMs + o.paceMs.coerceAtLeast(0),
        readMs + o.readMs.coerceAtLeast(0), shotMs + o.shotMs.coerceAtLeast(0), ocrMs + o.ocrMs.coerceAtLeast(0),
        gestureMs + o.gestureMs.coerceAtLeast(0),
    )
}

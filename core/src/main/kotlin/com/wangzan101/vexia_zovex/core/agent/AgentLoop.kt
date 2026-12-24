package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.tool.fail
import com.wangzan101.vexia_zovex.core.run.trace.RunTrace
import com.wangzan101.vexia_zovex.core.safety.guard.OperationGuards
import com.wangzan101.vexia_zovex.core.safety.guard.GuardVerdict
import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.screen.observation.tag
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.prompt.PromptVersion
import com.wangzan101.vexia_zovex.core.tool.parseArgs
import com.wangzan101.vexia_zovex.core.action.ActionExecutor
import com.wangzan101.vexia_zovex.core.action.ActionOutcome
import com.wangzan101.vexia_zovex.core.action.ActionRecorder
import com.wangzan101.vexia_zovex.core.action.OutwardPacing
import com.wangzan101.vexia_zovex.core.action.ApprovalSettings
import com.wangzan101.vexia_zovex.core.action.ConfirmChoice
import com.wangzan101.vexia_zovex.core.action.FollowUp
import com.wangzan101.vexia_zovex.core.action.Origin
import com.wangzan101.vexia_zovex.core.action.Presented
import com.wangzan101.vexia_zovex.core.action.Refusals
import com.wangzan101.vexia_zovex.core.device.access.AppAccessDenied
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.learn.knowledge.AppKindLookup
import com.wangzan101.vexia_zovex.core.learn.knowledge.ChannelFacts
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeStore
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.memory.ProfileEntry
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.StopReason
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.proactive.ObservedContext
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.run.RunEventBus
import com.wangzan101.vexia_zovex.core.run.RunInbox
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.run.RunProvenance
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.Interaction
import com.wangzan101.vexia_zovex.core.run.LocalInteraction
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.tool.HandBack
import com.wangzan101.vexia_zovex.core.tool.HandBackOutcome
import com.wangzan101.vexia_zovex.core.tool.Outcome
import com.wangzan101.vexia_zovex.core.tool.AskPort
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.learn.replay.RouteMatcher
import com.wangzan101.vexia_zovex.core.screen.map.ScreenMapStore
import com.wangzan101.vexia_zovex.core.safety.verify.Verifier
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.ZoneId
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenSource

/** 批做完后另看的一眼:Content和画面同一时刻。 */
internal fun batchViewNote(content: String) = Feedback.format("batch_view_note", "screen" to content)

/** 进度块取出后，其余Text保持一条助手Messages；Calls及其私有Data原样保留。 */
internal fun cleanReplyParts(parts: List<Part>, text: String): List<Part> {
    var textWritten = false
    return parts.mapNotNull { part ->
        if (part !is Part.Text) part else if (textWritten) null else {
            textWritten = true
            Part.Text(text).takeIf { text.isNotEmpty() }
        }
    }
}

private val MEMORY_VERBS = setOf(Verb.MemorySearch, Verb.MemorySave, Verb.MemoryEdit)
/** 查本地Memory与Skills资料", "之前几轮的Records:这些Calls不会Open app or网站,不算动手。 */
private val DISCUSSION_LOOKUP_VERBS = setOf(Verb.MemorySearch, Verb.KnowledgeSearch, Verb.KnowledgeRead, Verb.SkillSearch, Verb.SkillRead, Verb.HistoryRead, Verb.NoticesRead)

/**
 * 驱动“Model ↔ Tools”的循环,只做调度:问Model([ModelCaller])→ 交执行入口([ActionExecutor])→
 * 按Strategy([TurnPolicy]", "[StopRules]", "[StuckAdvice]", "[NoticePolicy])决定提醒", "建议与结局 → 写进历史。
 * 结局:Don’t sendTool calling的Reply就是给User的最终Answer(核对见 [AnswerReview],Source由代码从证据账本里找);
 * 随Calls写的Text是Progress notes([TaskState.Running.narration])。做不成", "要问User", "要User亲手做,各走 end_not_done", "
 * ask_user", "hand_to_user。只有空Reply(or被OutputUp限截断的Reply)会被提醒,而且只提醒一次。
 * 整轮都是可并行的Read才一起做,否则只执Line start个动作。写Actions前过 [gate](Capabilities的前置条件不满足时Suspend,如Phone锁屏),守卫Conclusion放进Tools结果的 guard 字段。
 * gate Suspend前用 setWaiting Report原因(Capabilities给的 [TaskState.Held]),放行时传 null;
 * Wait期间对外Show该Status,Until后Restore Running。
 * How it went以 [RunEvent] 交给 [sink](已脱敏", "Large字段截短),存Down的画面经 [RunSink.media] 交出。
 */
class AgentLoop(
    internal val model: ChatModel,
    internal val tools: ToolDispatcher,
    internal val basePrompt: String,
    internal val maxSteps: Int = DEFAULT_MAX_STEPS,
    internal val gate: suspend (setWaiting: (TaskState?) -> Unit) -> Unit = {},
    internal val knowledge: KnowledgeStore? = null,
    /** 各 App 的屏图(页面结构);为 null 时不注入。进入有图的 App 时随 APP.md 一起给。 */
    internal val screenMaps: ScreenMapStore? = null,
    sink: RunSink = RunSink.NONE,
    /** Installed App(Package名, Show名),只用于按任务Text挑参考资料;取不到时按空列表处理。 */
    internal val installedApps: suspend () -> List<Pair<String, String>> = { emptyList() },
    /** 问系统This phoneUp负责某一类(计算器", "日历……)的是哪个 App,开局给 App 候选用(见 [AppCandidates]);为 null 时只按Show名找。 */
    internal val appKinds: AppKindLookup? = null,
    /** 最终Answer交出前", "按风险才请的独立Check(见 [AnswerReview]);为 null 时只做字面核对(产品路径必须给)。 */
    internal val verifier: Verifier? = null,
    /** Pay的确认关卡；自主执行路径传 null，也不向Model提供 request_confirmation。 */
    internal val confirmations: ConfirmationGate? = ConfirmationGate(),
    /** 询问 / 自主(Medium途Use成自主时从Next起照它);Default询问。 */
    internal val approvals: ApprovalSettings = ApprovalSettings.ASK,
    /** 等UserAnswer确认的时限,到时按Decline;为 null 时一直等(Test)。 */
    confirmTimeoutMs: Long? = null,
    /** Vexia Zovex 自己的Package名:作用在它Up面的写Actions不做。 */
    internal val selfPackage: String? = null,
    /** 追问(ask_user 与开工前的歧义问题)等UserAnswer的时限;计时走协程调度器的时钟,Test里用虚拟Time。 */
    inputTimeoutMs: Long = DEFAULT_INPUT_TIMEOUT_MS,
    /** 选渠道用的事实;给了就在任务开头注入一行「Ready渠道」。 */
    internal val channelFacts: (suspend () -> ChannelFacts)? = null,
    /** 提速开关;Default全关。 */
    val flags: SpeedFlags = SpeedFlags.OFF,
    /** 事件Time与耗时用的钟;Test里Use成假时钟。 */
    internal val clock: () -> Long = System::currentTimeMillis,
    /** LargeSmallModel分工;只在 flags.lightSteps Open时用。 */
    router: ModelRouter? = null,
    /** 规划任务阶段([stages])用的Model(Light model);null Use main model。 */
    internal val stagePlanner: ChatModel? = null,
    /** 经验回放的路线匹配;只在 flags.replay Open时用。 */
    routes: RouteMatcher? = null,
    /** SkillsDirectory(含个人Skills);任务From时列出AllSkills,并按目标给几条 App/站点知识的索引。为 null or [recommendSkills] 关着时不给索引。 */
    internal val skills: GuideCatalog? = null,
    internal val recommendSkills: Boolean = true,
    /** Memory;为 null(or总开关关)时不检索", "不注入", "不提供 memory_* Tools。 */
    internal val memory: MemoryStore? = null,
    /** 运行时Status里的本地Time按这个Time zone写。 */
    internal val zone: ZoneId = ZoneId.systemDefault(),
    /** Model calls遇到一时的故障(限流", "5xx", "网络)时的Retry。 */
    retry: RetryPolicy = RetryPolicy(),
    /** Don’t sendCalls的Reply收Down当最终Answer之前问一次(见 [BeforeAccept]);Default照收。Steps用完后的Last一轮不问。 */
    internal val beforeAccept: suspend (answer: String) -> BeforeAccept = { BeforeAccept.Accept },
    internal val interaction: Interaction = LocalInteraction,
    internal val profileSnapshot: List<ProfileEntry> = emptyList(),
    internal val autonomous: Boolean = false,
    /** 主动Capabilities从Notifications里攒Down", "够格带进这次任务的那一段(见 [com.wangzan101.vexia_zovex.core.proactive.ObservedContext]);None为 null。 */
    internal val observed: String? = null,
    /** 前台派活时附的补充Speak明(背景和Edit);以 Vexia Zovex 的Speak明进Context,不进User原话([utterances])。None为 null。 */
    internal val deskNote: String? = null,
    /** 派活的前台Conversations里User自己Speak过的话:只用来认Memory", "Skills的引文(「记住刚才那个Address」),不进Context。 */
    internal val deskWords: List<String> = emptyList(),
    /** 开局的Mini apps索引(见 [com.wangzan101.vexia_zovex.core.miniapp.MiniAppIndex]),由Calls方按Source取OK;None为 null。 */
    internal val miniapps: String? = null,
    /** 交互界面Turn on可见Text流；评测和BackgroundCalls保持原请求Format。 */
    internal val streamReplies: Boolean = false,
    /** 这个Conversations里User发来的屏幕(见 [UserScreenTurns]);None时带屏幕的那一行原样给Model。 */
    internal val userScreens: UserScreenSource? = null,
    /** 评测可保留旧收尾Check；交互产品由执行过程观察结果，收尾只EditSource。 */
    internal val reviewFinalAnswer: Boolean = true,
    /** 同一网站", "App 里连着做对外动作(Send", "Submit)时两次之间的Interval;Default不等。 */
    internal val outwardPacing: OutwardPacing = OutwardPacing.Off,
    /** Main model的备援链。 */
    internal val modelFallbacks: List<ChatModel> = emptyList(),
    internal val trace: RunTrace? = null,
    /** PluginsNotes词钩子:拼OK系统Notes词发Model前过它;为 null 时原样发。 */
    internal val promptTransform: (suspend (String) -> String)? = null,
    /** 这一轮用的Persona(Name · 修订号);只写进Run records,不参与Notes词拼装。NonePersona为 null。 */
    internal val personaLabel: String? = null,
    internal val stages: TaskStages? = null,
) {
    init {
        require(maxSteps > 0) { "maxSteps must be positive" }
        // 只有开着回放才在写Actions前取目标元素与锚点
        tools.captureTargets = flags.replay
        tools.observeMcpCalls(::showMcpCall)
    }

    /** Run records:按因果先后写(见 [RecordOrder])。 */
    val events = RunEventBus().also { bus ->
        bus.subscribe(sink)
        trace?.let { bus.subscribe(it) }
    }
    internal val sink = RecordOrder(events).also { order ->
        // 记进证据账本的每条观察原样进Run records(跟在读到它的那次Calls的结果后面)
        tools.observer = { record { order.observed(RunEvent.Observed.of(it)) } }
    }

    internal val caller = ModelCaller(model, tools, router, flags, retry, ::emit, ::now, autonomous, trace, modelFallbacks)
    /** 本任务的ContextGenerate器(外壳", "预算", "已给过的参考资料)。 */
    internal var ctx = ContextBuilder()
    /** 本任务里User发来的屏幕(开局时建)。 */
    internal var screens: UserScreenTurns? = null
    /** 这次的原话给Model时的Look(带着屏幕时Use成了Speak明,见 [UserScreenTurns]);Not started yet为 null。判结局", "提取Memory按它读。 */
    @Volatile var taskText: String? = null
        internal set
    /**
     * UserRecent一句话(开局原话or插话)里他这次打的字,见 [ownWords];插话里没Type(只发了屏幕", "只选了字)时沿用Up一句的。
     * LanguageNotes和Answer的Language检查按它;Memory", "Skills的引文收的是 [UserWords.said](还认他引的自己Speak过的话)。
     */
    internal var latestWords = " "

    internal val _state = MutableStateFlow<TaskState>(TaskState.Idle)
    val state: StateFlow<TaskState> = _state.asStateFlow()

    @Volatile internal var usedMemory: List<String> = emptyList()
    /** 本次任务Memory块里列出的条目编号;任务Until后Read。 */
    val usedMemoryIds: List<String> get() = usedMemory

    /** 这次任务开工时带没带「从Notifications里得来的」那一段;任务Until后Read(带了就不Automatic提取Memory,不靠读Run records也知道)。 */
    val carriedObserved: Boolean get() = observed != null

    /** 本次任务真的用过的Capabilities组(记进这一轮,Down一轮开局预先Expand);任务Until后Read。 */
    val usedGroups: Set<String> get() = tools.used

    /** User本次Speak的话(memory_save", "skill_save 的引文校验用);给了就收集,只在内存里", "每个任务FromClear。 */
    internal val utterances get() = tools.utterances

    internal val user = UserExchange(tools, confirmations, confirmTimeoutMs, inputTimeoutMs, { utterances }, { _state.value = it }, ::emit, ::now)
    /** 自身Tools的当次Approve:复用等UserAnswer的那条路,同一次Tool calling里等,不分成两步。 */
    internal val askPort = object : AskPort {
        override suspend fun awaitAnswer(prompt: String, options: List<String>?) = user.awaitAnswer(prompt, options)
    }
    init { tools.ctx.ask = askPort }
    internal val replay = routes?.let { RouteReplay(it, tools, ::awaitGate, { r -> gateState = r; _state.value = r }, ::emit, clock) }

    @Volatile internal var job: Job? = null
    /** 锁屏/被拿走关卡等完之后Restore的界面Status(Current这一步", "批or回放)。 */
    @Volatile internal var gateState: TaskState = TaskState.Idle
    @Volatile internal var cancelRequested = false
    /** 被插话撤掉请求的那一步;之后迟到的流式Text不再Show。 */
    @Volatile internal var interruptedStep = 0
    /** 紧挨在Answer之前那次Calls随手写的正文(见 [AnswerCarry]);之后的Calls没写正文就清掉。 */
    @Volatile internal var carriedBody: String? = null
    /** 本Conversations之前几轮UserSpeak的话,只给Check器理解追问;不含干活Model的任何东西。 */
    internal var earlierGoals: List<String> = emptyList()
    /** 本次运行的结局;判过结局后路线计数要用([noteOutcome])。 */
    @Volatile internal var lastEnd: TaskState? = null
    /** 本次运行动过手:调过查阅(Memory", "知识", "Skills", "历史", "Notifications)以外的Tools,or照路线回放过。纯问答为 false,收尾据此决定要不要判结局。 */
    @Volatile var handsOn: Boolean = false
        private set
    internal val review = AnswerReview(tools, verifier, ::emit, ::now)
    /** 本任务每一步存Down的画面编号(步 → 编号),Answer的Source按它附Up画面。 */
    internal val media = mutableMapOf<Int, MutableList<Int>>()
    /** 本任务的Answer已因核对没对Up退回过一次;再没对Up就标成未确认交出,不再退回。 */
    internal var gapsNudged = false
    internal var provenance = RunProvenance()
    /** 这次运行能不能照学过的路线先做(见 [RunSpec.replay])。 */
    internal var replayAllowed = true
    val activeAsk: Delivery.Ask? get() = user.activeAsk

    /** New入口:同一Conversations里的插话和控制经 [inbox] 进入;旧入口ResumeUse相同的执行路径。 */
    suspend fun run(spec: RunSpec, inbox: RunInbox): TaskState {
        return runInternal(spec.goal, spec.priorTurns, inbox, spec.provenance, spec.threadId, replayRoutes = spec.replay)
    }

    suspend fun run(task: String, priorTurns: List<Turn> = emptyList()): TaskState =
        runInternal(task, priorTurns, null, RunProvenance(), "local")

    internal suspend fun runInternal(
        task: String, priorTurns: List<Turn>, inbox: RunInbox?, runProvenance: RunProvenance, threadId: String,
        replayRoutes: Boolean = true,
    ): TaskState {
        cancelRequested = false
        provenance = runProvenance
        replayAllowed = replayRoutes
        user.begin(threadId, runProvenance, interaction)
        inbox?.bind(object : RunInbox.Handler {
            override suspend fun answer(text: String, askId: String?) = user.answerInput(text, askId)
            override suspend fun confirm(choice: ConfirmChoice, askId: String?) = user.answerConfirmation(choice, askId)
            override suspend fun handBack(result: HandBack, askId: String?) = user.resumeAfterTakeover(result, askId)
            override fun cancel() = this@AgentLoop.cancel()
        })
        caller.reset(basePrompt)
        caller.promptTransform = promptTransform
        // Approve只在一次任务内有效
        confirmations?.reset()
        utterances?.clear()
        emit(RunEvent.TaskStarted(now(), Redactor.text(task), model.name,
            origin = runProvenance.origin.takeIf { it != RunOrigin.Ui }?.name?.lowercase(),
            stepLimit = maxSteps.takeIf { it != Int.MAX_VALUE }))
        // Persona在 TaskStarted 之后记,Time线按「From时用了谁」读;NonePersona不写
        personaLabel?.let { emit(RunEvent.State(now(), "persona", it)) }
        var end: TaskState? = null
        replay?.reset()
        lastEnd = null
        handsOn = false
        try {
            end = runLoop(task, priorTurns, inbox)
            lastEnd = end
            return end
        } catch (e: CancellationException) {
            end = TaskState.Cancelled
            throw e
        } finally {
            tools.taskEnded()
            emit(ended(end))
            inbox?.close()
        }
    }

    internal suspend fun runLoop(task: String, priorTurns: List<Turn>, inbox: RunInbox?): TaskState {
        val end = try {
            coroutineScope {
                // 插话的信号装在整个运行的Context里:撤掉也不丢东西的Wait据此提前Until(见 waitOrSteer)
                val body = async(inbox?.signal ?: EmptyCoroutineContext) { loop(task, priorTurns, inbox) }
                job = body
                if (cancelRequested) body.cancel()
                body.await()
            }
        } catch (e: CancellationException) {
            if (!cancelRequested) throw e
            TaskState.Cancelled
        } finally {
            job = null
            user.clear()
            confirmations?.reset()
        }
        _state.value = end
        return end
    }

    /** 写Actions前过 [gate]:Suspend期间对外ShowWait原因,Until后Restore [gateState]。 */
    internal suspend fun awaitGate() {
        try {
            gate { waiting ->
                _state.value = waiting ?: gateState
                if (waiting != null) emit(waitingEvent(waiting))
            }
        } finally {
            _state.value = gateState
        }
    }

    /**
     * 交出的Answer判过结局([OutcomeJudge])之后Calls:回放走完的路线只On it成([LearnGate])时记一次OK。
     * Error", "Cancel的任务不判也NoneCalls;不Calls就不记OK。
     */
    suspend fun noteOutcome(outcome: RunOutcome) {
        val end = lastEnd ?: return
        replay?.noteResult(end, outcome)
    }

    /** 交回接管的结局;结局作为 hand_to_user 的Tools结果交给Model。 */
    suspend fun resumeAfterTakeover(result: HandBack) = user.resumeAfterTakeover(result)

    /** 旧的交回方式:一律算 complete;[note] 为 [USER_FINISHED_NOTE] 时表示UserSpeak已自己办完。 */
    suspend fun resumeAfterTakeover(note: String) =
        resumeAfterTakeover(HandBack(HandBackOutcome.complete, userFinished = note == USER_FINISHED_NOTE))

    /** Answer追问;None在等的问题(已超时", "已答过)时Back false,由界面告诉UserAnswer来晚了。 */
    suspend fun answerInput(text: String): Boolean = user.answerInput(text)

    fun cancelInput(askId: String): Boolean = user.cancelInput(askId)

    suspend fun answerConfirmation(approved: Boolean) = answerConfirmation(if (approved) ConfirmChoice.Once else ConfirmChoice.Deny)

    suspend fun answerConfirmation(choice: ConfirmChoice) = user.answerConfirmation(choice)

    fun cancel() {
        cancelRequested = true
        job?.cancel()
    }

    internal data class LoopOpening(
        val task: String,
        val priorTurns: List<Turn>,
        val screen: UserScreenTurns.Rendered?,
        val context: Message?,
        val memoryMessage: String?,
    )

    internal data class LoopHistory(val messages: MutableList<Message>, val labels: Map<String, String>)

    /** Current给Model的Tools单和它的系统Notes词:ExpandNew组时一起Use,没Expand就一字不变。 */
    internal inner class ToolOffer {
        private var openGroups = tools.expanded
        private val extra = listOfNotNull(BatchRunner.spec(tools.batchable()).takeIf { flags.batchSteps })
        var current = emptyList<ToolSpec>()
            internal set

        private fun keep(spec: ToolSpec): Boolean {
            val verb = tools.verb(spec.name)
            return (confirmations != null || verb != Verb.RequestConfirmation) && (memory != null || verb !in MEMORY_VERBS)
        }

        fun recordPromptVersion(): List<String> {
            // Notes词Versions按每组都Expand的Look算:同一版Notes词不因这次Expand了哪几组而不同
            val everything = tools.offeredNow(extra, all = true).filter(::keep)
            emit(RunEvent.PromptVersion(now(), PromptVersion.of(SystemPrompt.assemble(basePrompt, tools.promptSections(everything, all = true)), everything)))
            return everything.map { it.name }
        }

        // 每次问Model之前:Expand了New的组时,Tools和系统Notes词跟着Use;没Expand就一字不变
        fun refresh() {
            val offer = tools.offeredNow(extra).filter(::keep)
            if (offer == current) return
            current = offer
            caller.systemPrompt = SystemPrompt.assemble(basePrompt, tools.promptSections(current))
            (tools.expanded - openGroups).forEach { emit(RunEvent.State(now(), "tools_opened", it)) }
            openGroups = tools.expanded
        }
    }

    internal suspend fun loop(raw: String, rawPrior: List<Turn>, inbox: RunInbox?): TaskState {
        openingMarks = mutableListOf("start" to now())
        val opening = prepareOpening(raw, rawPrior)
        openingMark("opening")
        val task = opening.task
        // 开局预先Expand:Up一轮用过的组,和这次的话一定用得Up的(见 ToolDispatcher.preload)
        tools.preload(task, opening.priorTurns.lastOrNull()?.groups.orEmpty()).forEach { emit(RunEvent.State(now(), "tools_preloaded", it)) }
        val offer = ToolOffer()
        val allToolNames = offer.recordPromptVersion()
        offer.refresh()
        openingMark("tools")
        val guards = OperationGuards(maxSteps)
        val recorder = ActionRecorder(sink, clock, saveScreen = { id, png -> sink.media(id, png) })
        val executor = ActionExecutor(tools, guards, confirmations, gate = ::awaitGate, recorder = recorder, offScreen = tools.offScreenGuard(), approvals = approvals,
            provenance = provenance,
            selfPackage = selfPackage, autonomous = autonomous, pacing = outwardPacing, onScreenAction = stages?.let { it::action })
        media.clear()
        gapsNudged = false
        interruptedStep = 0
        carriedBody = null
        // 除User原话以外的Context都经它Generate:统一外壳", "统一预算
        ctx = ContextBuilder(ContextBudget.forWindow(model.capabilities.contextTokens), zone = zone)
        val (history, labels) = prepareHistory(opening)
        return LoopSession(opening, offer, allToolNames, guards, recorder, executor, history, labels, inbox).run()
    }

    /** 一轮运行里Model轮次和Tools执行共享的Status;每个Suspend阶段自管自己的临时量。 */
    internal inner class LoopSession(
        private val opening: LoopOpening,
        private val offer: ToolOffer,
        private val allToolNames: List<String>,
        private val guards: OperationGuards,
        private val recorder: ActionRecorder,
        private val executor: ActionExecutor,
        private val history: MutableList<Message>,
        private val labels: Map<String, String>,
        private val inbox: RunInbox?,
    ) {
        private val task = opening.task
        private var note = " "
        private var emptyNudged = false
        private var progressOnlyTurns = 0
        private var truncatedCallTurns = 0
        // 调过Tools才有可核对的材料;交给UserPay和放行过对外动作一样,Answer要另请Check
        private var acted = false
        private var paymentHandedOver = false
        // UserAnswer了追问", "还没做别的事:这时就要交Answer,先提醒一次照做(见 [owedFollowUp])
        private var answered: String? = null
        private var followUpNudged = false
        private var resultReadNudged = false
        private var languageNudged = false
        // Tool calling漏成Text的Reply刚退回过一次(见 [LeakedToolCall]);Works调了Tools就重New算
        private var leakNudged = false
        // Up一次结果自己Speak明Change动成了的Calls(Tools在结果Up声明 committed,见 [ToolExecution.committed]:存Mini apps", "记一笔orUndo一批", "写Memory", "ChangeScheduled task和 Vexia Zovex 自己的Settings)之后None yetCallsError过。
        // 这时调 end_not_done 多半是拿它当「收尾」:「任务Done，None需UntilError。」,任务却记成Could not finish it。先提醒一次,再调才算数
        private var changeWentThrough = false
        private var endQuestioned = false
        private fun facts() = ReviewFacts(acted, paymentHandedOver || recorder.outwardActs > 0, recorder.lastChangeMark?.let { !tools.readSince(it) } == true)
        // WebUp每个站点只在第一次进入时按域名找一次知识
        private val visitedSites = mutableSetOf<String>()

        // 任务此刻在哪(App", "站点……);由Capabilities一侧按每次Calls的结果给出
        private var place: Place? = null
        private var stuck = StuckState()
        private var lastProgressVersion = guards.progressVersion
        private fun stuckAdvice(verdicts: List<GuardVerdict>, typed: String?): String? {
            val version = guards.progressVersion
            val (next, advice) = StuckAdvice.next(stuck, StuckInput(verdicts, typed, place?.name, version != lastProgressVersion))
            lastProgressVersion = version
            stuck = next
            return advice
        }
        private val track = StepTrack()
        private val eachLoop = EachLoopDetector()
        private val progress = TaskProgressTracker(::now, ::emit)
        private var firstToolStep: Int? = null
        private val newData = NewDataTracker()
        private fun acceptProgress(parsed: CompletionPlanBlock.Extracted, step: Int) = progress.acceptParsed(parsed, step)

        suspend fun run(): TaskState {
            replayOpening()
            openingMark("replay")
            for (step in 1..maxSteps) {
                val end = runStep(step)
                if (end != null) return end
            }
            appendSteers(history, inbox)
            offer.refresh()
            return finalTurn(task, history, offer.current, maxSteps + 1, labels, place, recorder, facts(), inbox, progress)
        }

        private suspend fun replayOpening() {
            // 第一次Model calls之前:有合适的路线就先照着做,不调Model;做完or对不Up都Hand backModel
            if (flags.replay && replayAllowed && replay != null) {
                replay.run(task, history, executor, ctx, track)?.let { place = it; acted = true; handsOn = true }
            }
        }

        private suspend fun runStep(step: Int): TaskState? {
            appendSteers(history, inbox)
            if (maxSteps != Int.MAX_VALUE) TurnPolicy.beforeStep(TurnSnapshot(step, maxSteps))?.let { history += ctx.notice(it.source, it.text) }
            appendRuntimeState(history, place, labels, step, progress.pending(step, afterFirstTool = firstToolStep == step - 1))
            _state.value = TaskState.Running(step, note, progress = progress.state(step))
            offer.refresh()
            var asked = now()
            // 开局耗时在等UserHand back控制之前记:手动接管的Time不算进开局
            reportOpening()
            tools.manualControl?.awaitAutomatic()
            val controlVersion = tools.manualControl?.version
            val routed = try {
                routedOrRedirect(inbox, history, offer.current, track, step, { asked = it }, previewFor(step))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return StopRules.modelFailed(e)
            }
            if (routed == null) {
                keepInterrupted(history, inbox, step)
                return null
            }
            tools.manualControl?.awaitAutomatic()
            if (controlVersion != tools.manualControl?.version) {
                history += ctx.notice("manual_control", "The screen changed. Read the current screen and reconsider the next step; the earlier proposed action was not executed.")
                return null
            }
            val (reply, used) = routed
            val rawText = reply.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }.trim()
            val parsed = CompletionPlanBlock.extract(rawText)
            parsed.stage?.let { stages?.reported(it) }
            acceptProgress(parsed, step)
            val text = parsed.text
            val cleanParts = cleanReplyParts(reply.parts, text)
            history += Message(Role.Assistant, cleanParts, Author.Vexia Zovex).also { caller.noteReply(it, used, reply.usage) }
            val calls = ReplyCalls(reply.parts) { acceptProgress(it, step) }
            note = text.ifEmpty { calls.action?.name ?: note }
            val tool = calls.action?.name
            val reason = calls.action?.let { tools.callReason(it.name, parseArgs(it.argsJson)) }
            val retryWaitMs = caller.lastRetryWaitMs
            val repliedAtMs = now()
            val latencyMs = repliedAtMs - asked - retryWaitMs
            // 随Calls写的字是Progress notes,界面Up的Realtime那一行先用它
            val narration = text.takeIf { !calls.isEmpty && it.isNotEmpty() }
            _state.value = TaskState.Running(step, note, tool, progress = progress.state(step), reason = reason, narration = narration,
                preview = text.takeIf { streamReplies && calls.isEmpty && it.isNotEmpty() })
            // 带Calls的Reply等执行完再记:要看Port是否Report了Password框
            fun recordReply(argsJson: String?) = emit(RunEvent.ModelReply(
                now(), step, RunEvent.clip(Redactor.text(text)), tool, argsJson,
                reply.usage?.inputTokens, reply.usage?.outputTokens, reply.usage?.cachedInputTokens, latencyMs,
                if (caller.recordRoles) used.name else null, if (caller.recordRoles) caller.roleOf(used) else null, retryWaitMs = retryWaitMs,
                group = caller.groupOf(used),
                repliedAtMs = repliedAtMs,
            ))

            val first = calls.action
            // 被OutputUp限截断的Reply里带的Calls,参数可能只写了一半:不执行,回截断错误让Model重来;连着三次就Until
            if (first != null && reply.stopReason == StopReason.MaxTokens) {
                recordReply(null)
                emit(RunEvent.State(now(), ReplyCalls.TRUNCATED_CALL, first.name))
                history += calls.truncated()
                if (++truncatedCallTurns >= 3) return StopRules.noAnswer()
                return null
            }
            truncatedCallTurns = 0
            return if (first == null) {
                handleAnswer(step, calls, text, reply.stopReason, ::recordReply)
            } else {
                handleTool(step, calls, first, reason, narration, ::recordReply)
            }
        }

        /** Don’t sendCalls的Reply:Progress notes", "最终Answer,和交出去之前的各道核对。 */
        private suspend fun handleAnswer(
            step: Int,
            calls: ReplyCalls,
            text: String,
            stopReason: StopReason,
            recordReply: (String?) -> Unit,
        ): TaskState? {
            if (!calls.isEmpty) {
                recordReply(null)
                history += calls.results()
                if (++progressOnlyTurns >= 3) return StopRules.noAnswer()
                return null
            }
            track.after(null, ok = false, guard = false, changed = null, recovery = false, app = null)
            recordReply(null)
            // Model给出最终Answer时,先收Down在途的User插话,再决定是否交出Answer。
            if (keepFinished(history, inbox)) return null
            // 空Reply", "被OutputUp限截断的半截话不是Answer:提醒一次,再这样就Until
            if (text.isEmpty() || stopReason == StopReason.MaxTokens) {
                val n = TurnPolicy.afterEmpty(emptyNudged, truncated = text.isNotEmpty()) ?: return StopRules.noAnswer()
                emptyNudged = true
                history += ctx.notice(n.source, n.text)
                return null
            }
            emptyNudged = false
            // Tool calling原样漏成了Text(Server端没解析成Calls):不是Answer。退回一次,经ToolsAPI type重NewCalls;
            // 紧接着又漏就Until,不把原样的Mark交给User
            val leaked = LeakedToolCall.find(text, allToolNames)
            if (leaked != null) {
                if (leakNudged) return StopRules.toolCallAsText()
                leakNudged = true
                emit(RunEvent.State(now(), "tool_call_as_text", RunEvent.clip(leaked)))
                TurnPolicy.leakedToolCall(leaked).let { history += ctx.notice(it.source, it.text) }
                return null
            }
            // User刚ApproveorAnswer了什么", "之后却什么也没做:先提醒一次照做orSpeak明为什么不做;之后照常核对
            val owed = owedFollowUp(answered).takeIf { !followUpNudged }
            if (owed != null) {
                followUpNudged = true
                TurnPolicy.followUp(owed).let { history += ctx.notice(it.source, it.text) }
                return null
            }
            val before = beforeAccept(text)
            if (before is BeforeAccept.Continue) {
                history += ctx.notice(Feedback["before_accept_source"], before.note)
                return null
            }
            val currentFacts = facts()
            if (!reviewFinalAnswer && currentFacts.unreadChange && !resultReadNudged) {
                resultReadNudged = true
                history += ctx.notice("operation_result", "The result of the last action has not been read yet. Look at the current screen first to confirm the actual state, then answer; if it cannot be read, say so plainly.")
                return null
            }
            // Answer的正文不是UserRecent那句的Language:退回一次整段Change写;Change写后还不对照样交出
            if (!languageNudged) {
                val mismatch = ReplyLanguage.mismatch(latestWords, text)
                if (mismatch != null) {
                    languageNudged = true
                    TurnPolicy.language(mismatch).let { history += ctx.notice(it.source, it.text) }
                    return null
                }
            }
            // Don’t sendCalls的Reply就是最终Answer；产品路径只EditSource。
            val result = conclude(task, text, step, currentFacts, history)
            if (result != null) {
                // 交出之前还有插话(核对", "EditSource时到的):不收尾,带着它接着做;None就关Up收件箱,之后的话才是Down一件事
                if (inbox?.closeUnlessSteered() == false) { keepFinished(history, inbox); return null }
                return result
            }
            return null
        }

        /** 带Calls的Reply:批量步", "确认关卡", "单步执行和执行后的收尾判断。 */
        private suspend fun handleTool(
            step: Int,
            calls: ReplyCalls,
            first: Part.ToolCall,
            reason: String?,
            narration: String?,
            recordReply: (String?) -> Unit,
        ): TaskState? {
            emptyNudged = false
            leakNudged = false
            progressOnlyTurns = 0
            carriedBody = narration?.takeIf(AnswerCarry::isBody)
            acted = true
            if (tools.verb(first.name) !in DISCUSSION_LOOKUP_VERBS) handsOn = true
            if (firstToolStep == null) firstToolStep = step
            // Answer之后又做了别的:那个Answer算有了Down文
            answered = null

            if (stages != null && tools.verb(first.name) !in setOf(Verb.AskUser, Verb.RequestConfirmation, Verb.HandToUser)) {
                stages.planIfNeeded(latestWords, stagePlanner ?: model)
            }
            if (calls.actions.size > 1 && confirmations?.hasGrant != true) {
                val reads = executor.parallelReads(calls.actions, Origin.Model(step), object : FollowUp {
                    override suspend fun present(exec: ToolExecution, verdicts: List<GuardVerdict>) =
                        presented(exec, verdicts, stuckAdvice(verdicts, null))
                }) {
                    if (calls.actions.any { tools.verb(it.name) !in DISCUSSION_LOOKUP_VERBS }) handsOn = true
                    recordReply(Redactor.args(tools.verb(first.name), first.argsJson, secretField = true))
                    calls.actions.forEach { trace?.toolStarted(step, it.name, it.id, now()) }
                }
                if (reads != null) {
                    val results = calls.actions.zip(reads) { call, ran -> result(call, ran.exec, ran.content) }
                    history += calls.results(*results.toTypedArray())
                    var noNewData = false
                    for ((call, ran) in calls.actions.zip(reads)) {
                        if (afterTool(step, call, ran, ran.content.containsKey("advice"))) noNewData = true
                        attachReads(call, ran.exec)
                    }
                    if (results.any { it.isError } || reads.any { it.verdicts.isNotEmpty() }) track.markRecovery()
                    (guards.stop ?: executor.offScreenStop)?.let { return StopRules.guard(it) }
                    return closeIfNeeded(step, noNewData)
                }
            }
            trace?.toolStarted(step, first.name, first.id, now())
            val args = parseArgs(first.argsJson)

            // User刚Approve的那一步要单独做:批里的步Don’t sendApprove,混进去会被关卡拦Down,Approve也可能被别的步用掉or作废
            if (((flags.batchSteps && first.name == DO_STEPS_TOOL) || tools.composite(first.name)) && confirmations?.hasGrant == true) {
                val content = fail("approved_step_first", APPROVED_STEP_FIRST).content
                history += calls.results(Part.ToolResult(first.id, content.toString(), isError = true))
                recordReply(if (first.name == DO_STEPS_TOOL) BatchRunner.redactArgs(first.argsJson) else Redactor.args(tools.verb(first.name), first.argsJson, secretField = true))
                recorder.result(step, first.name, tools.verb(first.name), content, JsonObject(emptyMap()), null, null, 0, "model", first.id)
                track.after(tools.verb(first.name), ok = false, guard = false, changed = null, recovery = false, app = null)
                return null
            }
            if (flags.batchSteps && first.name == DO_STEPS_TOOL) {
                val end = batch(first, calls, history, offer.current, guards, executor, track, eachLoop, step, note, first.name, reason, narration, recordReply = recordReply,
                    app = { place = it }, steerWaiting = { inbox?.hasSteers() == true },
                    noteVerdicts = { s, sub, v ->
                        // 和单步一样计卡住提醒与同一段字的重复Input
                        val typed = StuckAdvice.typedText(tools.verb(s.tool), parseArgs(s.argsJson), sub?.content)
                        stuckAdvice(v, typed)
                    })
                if (end != null) return end
                if (progress.plan.complete) return finalTurn(task, history, offer.current, step + 1, labels, place, recorder, facts(), inbox, progress, Closeout.Completed)
                return null
            }

            val verb = tools.verb(first.name)
            val running = TaskState.Running(step, note, first.name, progress = progress.state(step), reason = reason, narration = narration)
            gateState = running
            var advice: String? = null
            var waitsForUser = false
            val action = executor.run(first, Origin.Model(step), object : FollowUp {
                override suspend fun resolve(exec: ToolExecution): ToolExecution? {
                    var e = exec
                    (e.outcome as? Outcome.Confirm)?.let { e = user.confirm(it, step, running) }
                    // 要等User的(追问", "接管):等之前先Remember这次Reply,WaitingCancel task,Run records里也留得住
                    waitsForUser = e.outcome is Outcome.Input || e.outcome is Outcome.Takeover
                    if (waitsForUser) recordReply(Redactor.args(tools.verb(first.name), first.argsJson, secretField = true))
                    // 追问的Answer(or超时)就是这次Calls的Tools结果,Calls与结果Pairing
                    (e.outcome as? Outcome.Input)?.let { o ->
                        e = user.input(o, running)
                        if (e.content["ok"] == JsonPrimitive(true)) answered = o.prompt
                    }
                    // 等到交回,交回的结局就是这次Calls的Tools结果;Cancel task就此Until
                    (e.outcome as? Outcome.Takeover)?.let { e = user.takeover(it, running) ?: return null }
                    return e
                }

                override suspend fun present(exec: ToolExecution, verdicts: List<GuardVerdict>): Presented {
                    val e = exec
                    val a = stuckAdvice(verdicts, StuckAdvice.typedText(verb, args, e.content))
                    advice = a
                    val shown = presented(e, verdicts, advice)
                    history += calls.results(result(first, e, shown.content))
                    // 只有Port明确Speak「不是Password框」才记原文
                    val secret = (e.content["secret"] as? JsonPrimitive)?.booleanOrNull != false
                    if (!waitsForUser) recordReply(Redactor.args(tools.verb(first.name), first.argsJson, secret))
                    return shown
                }

                override fun refused(content: JsonObject) {
                    history += calls.results(Part.ToolResult(first.id, content.toString(), isError = true))
                    recordReply(Redactor.args(tools.verb(first.name), first.argsJson, secretField = true))
                }

                // 不在屏Up", "Tools声明要问的一步(拨号", "ResetClear):用和Pay同一张确认卡片当场问,申报就是这一步本身
                override suspend fun approve(request: ConfirmationRequest, taskWide: Boolean): ToolExecution =
                    user.confirm(Outcome.Confirm(request, request.app, taskWide, payment = false), step, running)
            })
            val ran = when (action) {
                is ActionOutcome.Cancelled -> return TaskState.Cancelled
                is ActionOutcome.Refused -> {
                    guards.stop?.let {
                        recordReply(Redactor.args(tools.verb(first.name), first.argsJson, secretField = true))
                        return StopRules.guard(it)
                    }
                    // ApplyPermissionsRefuse已经由执行入口作为Tools结果交给Model:不Until任务,让ModelUse路线or向UserSpeak明
                    if (AppAccessDenied.isAppAccessCode(action.code) || action.code == com.wangzan101.vexia_zovex.core.run.ManualControl.CHANGED) {
                        track.after(tools.verb(first.name), ok = false, guard = false, changed = null, recovery = false, app = null)
                        return null
                    }
                    // Model单步只会被守卫叫停", "被确认关卡拦Downor因作用在 Vexia Zovex 自己身Up不做;别的RefuseSpeak明执行入口和这里对不Up
                    check(action.hit != null || action.code == Refusals.OWN_APP) { "unexpected refusal ${action.code} for ${first.name}" }
                    // 被确认关卡拦Down:不计入Error熔断,交给Model走确认流程
                    track.after(tools.verb(first.name), ok = false, guard = action.before.isNotEmpty(), changed = null, recovery = false, app = null)
                    return null
                }
                is ActionOutcome.Ran -> action
            }
            val exec = ran.exec
            val noNewData = afterTool(step, first, ran, advice != null)
            // 没送到User手里的接管不算把Pay交出去了
            val handedOver = (exec.content["error"] as? JsonPrimitive)?.contentOrNull != UserExchange.TAKEOVER_UNAVAILABLE
            if (verb == Verb.HandToUser && handedOver && (args["reason"] as? JsonPrimitive)?.contentOrNull == PAYMENT) paymentHandedOver = true
            val questionEnd = verb == Verb.EndNotDone && exec.outcome is Outcome.Failure && changeWentThrough && !endQuestioned
            val stopNow = guards.stop ?: executor.offScreenStop
            val end = StopRules.afterAction(exec.outcome, stopNow)
            if (end != null) {
                if (stopNow == null && questionEnd) {
                    endQuestioned = true
                    emit(RunEvent.State(now(), "end_not_done_questioned", first.name))
                    history += ctx.notice(END_QUESTION_SOURCE, Feedback["loop.end_not_done_after_change"])
                    return null
                }
                // Model自己Speak做不成(end_not_done)时User刚补了话:不收尾,带着这句话接着做;守卫叫停照样Until
                if (stopNow == null && exec.outcome is Outcome.Failure && inbox?.closeUnlessSteered() == false) {
                    appendSteers(history, inbox)
                    return null
                }
                return end
            }

            attachReads(first, exec)
            return closeIfNeeded(step, noNewData)
        }

        private fun presented(exec: ToolExecution, verdicts: List<GuardVerdict>, advice: String?): Presented {
            val content = if (verdicts.isEmpty() && advice == null) exec.content
            else JsonObject(exec.content +
                (if (verdicts.isEmpty()) emptyMap() else mapOf("guard" to JsonArray(verdicts.map { it.toJson() }))) +
                (advice?.let { mapOf("advice" to JsonPrimitive(it)) } ?: emptyMap()))
            return Presented(exec, content)
        }

        private fun result(call: Part.ToolCall, exec: ToolExecution, content: JsonObject): Part.ToolResult {
            val error = (exec.content["ok"] as? JsonPrimitive)?.booleanOrNull == false
            return Part.ToolResult(call.id, ScreenElementTable.text(content, flags.tablesAtBirth && !error), error, exec.observations.map { it.tag })
        }

        private fun afterTool(step: Int, call: Part.ToolCall, ran: ActionOutcome.Ran, advised: Boolean): Boolean {
            val verb = tools.verb(call.name)
            val exec = ran.exec
            val noNewData = newData.after(verb, exec)
            if (noNewData) emit(RunEvent.State(now(), "no_new_data", NewDataTracker.LIMIT.toString()))
            val isError = (exec.content["ok"] as? JsonPrimitive)?.booleanOrNull == false
            noteResultEvents(verb, exec.content)
            exec.place?.let { place = it }
            track.after(verb, !isError, ran.verdicts.isNotEmpty() || advised, exec.changed, false, exec.place?.name)
            if (eachLoop.feed(verb, !isError)) {
                history += ctx.notice(EACH_LOOP_SOURCE, Feedback.format("loop.repeating_items", "count" to EachLoopDetector.REPEATS))
                track.markRecovery()
            }
            val picture = ran.picture
            val shotId = ran.shotId
            if (picture != null && shotId != null) {
                record { sink.media(shotId, picture) }
                media.getOrPut(step) { mutableListOf() } += shotId
                emit(RunEvent.Media(now(), shotId, step, RunEvent.placeLabel(place)))
            }

            if (verb != Verb.EndNotDone) {
                if (isError) changeWentThrough = false
                else if (exec.committed) changeWentThrough = true
            }
            return noNewData
        }

        private suspend fun attachReads(call: Part.ToolCall, exec: ToolExecution) {
            val verb = tools.verb(call.name)
            val offScreen = tools.offScreen(call.name)
            val isError = (exec.content["ok"] as? JsonPrimitive)?.booleanOrNull == false
            if (exec.images.isNotEmpty()) {
                // 读到的ImagesFiles不是屏幕画面,Don’t send screenshotId
                history += Message(Role.User, listOf(Part.Text(NoticePolicy.imageNote(verb, offScreen))) +
                    exec.images.mapIndexed { i, img -> tools.modelImage(img, if (offScreen) null else exec.imageIds.getOrNull(i)) }, Author.Vexia Zovex)
            }
            for (lookup in NoticePolicy.knowledgeAfter(verb, exec.place, !isError)) when (lookup) {
                is KnowledgeLookup.App -> injectKnowledge(history, knowledge?.byPackage(lookup.pkg), lookup.pkg)
                // 同一份知识不会重复注入
                is KnowledgeLookup.Site -> if (visitedSites.add(lookup.host)) injectKnowledge(history, knowledge?.byDomain(lookup.host), null)
            }
        }

        private suspend fun closeIfNeeded(step: Int, noNewData: Boolean): TaskState? {
            if (progress.plan.complete) return finalTurn(task, history, offer.current, step + 1, labels, place, recorder, facts(), inbox, progress, Closeout.Completed)
            if (noNewData) return finalTurn(task, history, offer.current, step + 1, labels, place, recorder, facts(), inbox, progress, Closeout.NoNewData)
            return null
        }
    }

    companion object {
        const val STEER_MARKER = "<user_interjection>"
        /** Change动成了之后又调 end_not_done 时那次提醒的Source名(见 handleTool)。 */
        const val END_QUESTION_SOURCE = "end_not_done"
        const val DEFAULT_MAX_STEPS = 60
        /** 开局各段耗时(毫秒)的运行事件名,见 [reportOpening]。 */
        const val OPENING_STATE = "opening_ms"
        /** 开局给了Model的 App 候选(Package名,逗号分隔),见 [AppCandidates]。 */
        const val APP_CANDIDATES_STATE = "app_candidates"
        /** Works任务None固定Steps截止；显式Steps预算只用于评测和指定Up限的子任务。 */
        const val UNLIMITED_STEPS = Int.MAX_VALUE
        /** Check期间界面Up这一步的Speak明。 */
        const val VERIFYING_NOTE = "正在核实结果"
        val APPROVED_STEP_FIRST: String get() = Feedback["approved_step_first"]
        /** Answer里退回一次后仍没对Up的几处,结局Speak明里这样开头(界面另按 [TaskState.Succeeded.unconfirmed] 逐条标出)。 */
        const val UNCONFIRMED_NOTE = "未确认:"
        /** hand_to_user 交给UserPay时的原因;Pay是不可逆的事,Answer要另请Check。 */
        internal const val PAYMENT = "payment"
        /** 逐条干活重复提醒的Source标签。 */
        internal const val EACH_LOOP_SOURCE = "each loop"
        const val DEFAULT_INPUT_TIMEOUT_MS = 15 * 60_000L
        /** 交回接管后Tools结果里的提醒(界面Test按它认)。 */
        val HANDBACK_NOTE: String get() = UserExchange.HANDBACK_NOTE

        /** User点了「I did it myself」。 */
        val USER_FINISHED_NOTE: String get() = Feedback["user_finished_note"]
    }

    internal fun now() = clock()

    // 开局各段的时刻:第一次问Model之前一次性记成 opening_ms(每段毫秒数),之后Clear
    internal var openingMarks = mutableListOf<Pair<String, Long>>()
    internal fun openingMark(name: String) { if (openingMarks.isNotEmpty()) openingMarks += name to now() }
    internal fun reportOpening() {
        if (openingMarks.size < 2) return
        openingMark("ask")
        val detail = openingMarks.zipWithNext { (_, a), (name, b) -> "$name=${b - a}" }.joinToString(",")
        openingMarks = mutableListOf()
        emit(RunEvent.State(now(), OPENING_STATE, detail))
    }

    internal fun detail(s: String) = RunEvent.clip(Redactor.text(s))

    internal inline fun record(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // RecordsError不影响任务
        }
    }

    internal fun emit(e: RunEvent) = record { sink.event(e) }

    internal fun ended(end: TaskState?): RunEvent.TaskEnded = when (end) {
        // 核对过却Couldn’t verify(含标成未确认的):记成 unverified,和评测", "ConversationsRecords同一个Speak法
        is TaskState.Succeeded -> RunEvent.TaskEnded(now(), if (end.doubtful) "unverified" else "succeeded", Redactor.text(end.answer))
        is TaskState.Failed -> RunEvent.TaskEnded(now(), "failed", Redactor.text(end.reason), end.kind.name.lowercase())
        TaskState.Cancelled -> RunEvent.TaskEnded(now(), "cancelled", FailureTexts.text(FailureCode.Cancelled))
        else -> RunEvent.TaskEnded(now(), "error", FailureTexts.text(FailureCode.Aborted))
    }

    internal fun waitingEvent(s: TaskState): RunEvent.State = when (s) {
        is TaskState.Held -> RunEvent.State(now(), s.reason.code, detail(s.reason.why))
        else -> RunEvent.State(now(), s::class.simpleName.orEmpty(), " ")
    }
}

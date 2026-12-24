package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.TokenEstimate
import com.wangzan101.vexia_zovex.core.run.trace.RunTrace
import com.wangzan101.vexia_zovex.core.action.ConfirmDecision
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelNeed
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.SingleToolCall
import com.wangzan101.vexia_zovex.core.model.StreamingChatModel
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.model.Usage
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.parseArgs
import kotlinx.coroutines.CancellationException
import com.wangzan101.vexia_zovex.core.model.usage.ConversationMeter
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 一次Model calls:历史只追加,估算越过触发点才压缩一次([ContextCompressor],完整历史不动)", "Main model一时的故障按 [retry] Retry", "Context超长时压得更狠再发一次,
 * lightSteps Open时按 [router] 在LargeSmallModel之间分工(Light modelError不Retry,这一步直接Change问Main model)。每个任务From时 [reset]。
 *
 * Main model", "Light model都可以是Model groups([ModelPool]):一次Calls按MembersCapabilities和StrategyChoose,Error按 [FailoverPolicy] UseNext match;
 * 每个Members各有一份压缩Status", "用量锚点,UseMembers时用 [viewFor] 去掉别家Model的私有Data。
 */
internal class ModelCaller(
    private val model: ChatModel,
    private val tools: ToolDispatcher,
    private val router: ModelRouter?,
    private val flags: SpeedFlags,
    private val retry: RetryPolicy,
    private val emit: (RunEvent) -> Unit,
    private val now: () -> Long,
    private val autonomous: Boolean = false,
    private val trace: RunTrace? = null,
    /** Main model的备援(Project 3):Main model这一步Error且 [Failover] SpeakUse,就按序接手;DefaultNone,行为和原来一样。 */
    private val fallbacks: List<ChatModel> = emptyList(),
) {
    /**
     * 这次请求放不放开并行Tool calling,按这次Send去的Tools定:里面有作用在屏幕Up的Tools(Phone", "Web)就保持每轮一个Calls——
     * 主循环对屏幕动作每轮只执行第一个,其余回 parallel_tool_call_skipped,放开了Model会一次写OK几个动作", "白写还以为做了;
     * None屏幕Tools", "又有可并行的Read onlyTools时才放开,让Model一轮里并发查资料", "Read file。
     */
    internal fun parallelToolCalls(specs: List<ToolSpec>): Boolean =
        specs.none { tools.surfaceOf(it.name) != null } && specs.any { tools.parallelSafe(it.name) }

    /** 每个Model一份压缩Status:各自的Context", "各自Send的那份历史,Light model那次压缩不连累Main model的请求前缀。 */
    private val compressors = java.util.IdentityHashMap<ChatModel, ContextCompressor>()
    private fun compressorFor(m: ChatModel) =
        compressors.getOrPut(m) { ContextCompressor(tools.index,
            diffScreens = tools.inlineScreen, triggerOverride = m.capabilities.compactionTriggerTokens,
            foldEvery = m.capabilities.compactionEveryRounds, maxOutput = m.capabilities.maxOutputTokens) }
    private val compactions = java.util.IdentityHashMap<ChatModel, CompactionState>()
    /** 本任务里已为Retry等过的Time(对着 [RetryPolicy.taskWaitBudgetMs])。 */
    private var taskRetryWaitMs = 0L

    /** Main model链:[model] 加Up备援。切过去之后本任务余Down都用它(和Light model停用一个道理),[reset] 回到Main model。 */
    private val chain: List<ChatModel> = listOf(model) + fallbacks
    private var chainIndex = 0

    /** 本任务里Main model最初的错误", "和每个链UpModel先犯的错误(整条链Error时的Speak法用,MK-1 第 2 批);[reset] Clear。 */
    private var headError: ModelError? = null
    private val trialLog = ArrayList<Pair<Int, ModelError>>()
    /** 本任务里因限流冷却先Skipped", "还没回头问的链UpDown标([ModelRetry.skipCooling]);[reset] Clear。 */
    private val skippedCooling = ArrayList<Int>()

    /** Recent一次主Model calls实际用的Model:切到备援后就是备援;[routed] 按它记账。 */
    var lastMainUsed: ChatModel = model
        private set

    /** 本任务的系统Notes词:开工时按发给Model的同一份Tools列表拼([SystemPrompt.assemble]),任务内不变。 */
    var systemPrompt: String = " "

    /** PluginsNotes词钩子:拼OK系统Notes词发Model前过它;为 null 时原样发。 */
    var promptTransform: (suspend (String) -> String)? = null

    /** Recent一次Calls在OK那次请求之前花掉的Time(Error的请求", "退避", "UseMembers);从第一次真正Send请求起算。 */
    var lastRetryWaitMs = 0L
        private set

    /** 每条已进历史的Reply是哪个Model给的(按Messages身份);Change model时按它去掉别家Model的私有Data。没记到的(任务From前就在历史里的)视同Main model给的。 */
    private val producers = java.util.IdentityHashMap<Message, ChatModel>()

    /** 带真实用量的Reply(按Messages身份)和给出它的Model,是量请求LargeSmall的锚点([UsageMeter]);压缩Change写前缀后Clear。 */
    private val anchors = java.util.IdentityHashMap<Message, Pair<ChatModel, UsageMeter.Anchor>>()
    /** 每个ModelRecent一次请求的固定开销估算;Reply进历史时和用量一起记进锚点。 */
    private val lastOverhead = java.util.IdentityHashMap<ChatModel, Int>()

    fun reset(prompt: String) {
        systemPrompt = prompt
        compactions.clear()
        taskRetryWaitMs = 0
        chainIndex = 0
        headError = null
        trialLog.clear()
        skippedCooling.clear()
        lastMainUsed = model
        compressors.values.forEach { it.forget() }
        producers.clear()
        anchors.clear()
        lastOverhead.clear()
    }

    /** Reply进了历史:Remember是哪个Model给的;有真实 usage 的记成ContextLargeSmall的锚点。 */
    fun noteReply(m: Message, used: ChatModel, usage: Usage?) {
        if (m.role == Role.Assistant) producers[m] = used
        val overhead = lastOverhead[used]
        if (usage != null && overhead != null) anchors[m] = used to UsageMeter.Anchor(usage, overhead)
    }

    /** 发给 [using] 的整份请求有多Large:Recent一条它给的", "带真实用量的Reply作锚点,None就全量估算(见 [UsageMeter])。 */
    private fun requestTokens(messages: List<Message>, using: ChatModel, overhead: Int, scale: Double): Int =
        UsageMeter.of(messages, overhead, scale) { m -> anchors[m]?.takeIf { it.first === using }?.second }

    /** 本任务里分工是否在起作用:开关Open", "Light model能接Phone步", "没因不可Restore的错误停用。 */
    private val routing: Boolean get() = flags.lightSteps && router?.active == true

    /** 开了分工就在Run records里记每次Calls的Model和角色(停用之后也记,便于对比)。 */
    val recordRoles: Boolean get() = flags.lightSteps && router != null

    fun roleOf(m: ChatModel) = if (router?.isLight(m) == true) ROLE_LIGHT else ROLE_MAIN

    /** 这次Calls用的Members属于哪个Model groups;单Model为 null。子任务None router 时回退到主池。 */
    fun groupOf(m: ChatModel): String? {
        router?.groupOf(m)?.let { return it }
        val mainPool = model.asPool()
        return if (mainPool === m || mainPool.owns(m)) mainPool.groupName else null
    }

    /**
     * 按 [router] 选Model。Light modelError", "没调Tools(Don’t sendCalls的Reply是最终Answer,只由Main model给),or要Discard", "确认", "接管", "追问", "做不可逆的事,
     * 它的Reply不执行(作为 [ROLE_LIGHT_REJECTED] Remember用量),这一步Change问Main model,Change问前用 [restarted] 报New的起问时刻。
     * BackReply和实际用的Model。
     */
    suspend fun routed(
        history: List<Message>, specs: List<ToolSpec>, track: StepTrack, step: Int, restarted: (Long) -> Unit,
        onText: ((String) -> Unit)? = null,
    ): Pair<ModelReply, ChatModel> {
        val r = router?.takeIf { routing } ?: return askRouted(history, specs, step, onText = onText)
        val picked = r.pick(track.context(step, history.any { m -> m.parts.any { it is Part.Image } }).copy(userSpoke = userSpokeSinceReply(history)))
        if (!r.isLight(picked)) return askRouted(history, specs, step, onText = onText)
        // Light model的Context可能更Small:它报超长", "它那次折叠多少,都不连累Main model(压缩StatusBy model分开记)
        val asked = now()
        val light = try {
            complete(history, specs, picked.asPool(), RetryPolicy.NONE, step, onText)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Key", "额度", "Model name", "请求本身不对,Retry也没用:本任务余Down的步都Use main model
            if (e is ModelError.Auth || e is ModelError.IllegalHeader || e is ModelError.QuotaExceeded || e is ModelError.ModelNotFound ||
                e is ModelError.ModelNotAvailable || e is ModelError.ToolsUnsupported ||
                e is ModelError.ChatGptLimitReached || e is ModelError.ChatGptNotEligible || e is ModelError.SignInExpired || e is ModelError.AccountPlanNotAllowed ||
                e is ModelError.GroupUnavailable || e is ModelError.GroupExhausted ||
                (e is ModelError.Server && e.status in 400..499)) r.disable()
            null
        }
        val actions = light?.first?.parts?.actionCalls().orEmpty()
        val blocked = actions.firstOrNull(::needsMain)
        if (light != null && actions.isNotEmpty() && blocked == null) return light
        r.noteTrouble()
        val reply = light?.first
        val used = light?.second
        val text = reply?.parts?.filterIsInstance<Part.Text>()?.joinToString(" ") { it.text }?.trim().orEmpty()
        emit(RunEvent.ModelReply(
            now(), step, RunEvent.clip(Redactor.text(text)), blocked?.name, blocked?.let { Redactor.args(tools.verb(it.name), it.argsJson, secretField = true) },
            reply?.usage?.inputTokens, reply?.usage?.outputTokens, reply?.usage?.cachedInputTokens, now() - asked,
            used?.name ?: picked.name, ROLE_LIGHT_REJECTED, group = r.groupOf(picked),
        ))
        emit(RunEvent.State(now(), "light_to_main", blocked?.name ?: if (light == null) "light_error" else "no_tool"))
        onText?.invoke(" ")
        restarted(now())
        return askRouted(history, specs, step, onText = onText)
    }

    /** Last一条ModelReply之后有User自己的话(插话,见 [Author.User]);开局那句在第一条Reply之前,不算。 */
    private fun userSpokeSinceReply(history: List<Message>): Boolean {
        val last = history.indexOfLast { it.role == Role.Assistant }
        return last >= 0 && (last + 1 until history.size).any { history[it].author == Author.User }
    }

    private fun needsMain(call: Part.ToolCall): Boolean =
        ModelRouter.mainOnly(call.name, tools.verb(call.name)) ||
            (!autonomous && ConfirmDecision.mayBeIrreversible(tools, call.name, parseArgs(call.argsJson)))

    /**
     * 问 [using](DefaultMain model):Send的是给它看的那份历史([viewFor])压缩后的副本。
     * 问Main model时走Main model链:[complete] Discard(Retry耗尽or不可Retry)且 [Failover] SpeakUse,就Use链UpNext match再问;
     * 链用完", "or [Failover] Speak不Use,原样抛出,ErrorSpeak法和None备援时一样。问别的Model照旧单发。
     * 链Up的Model还在限流冷却时先Skipped", "问后面的,规则和前台 [RetryingChatModel] 共用 [ModelRetry.skipCooling]。
     */
    suspend fun ask(history: List<Message>, specs: List<ToolSpec>, step: Int, using: ChatModel = model, onText: ((String) -> Unit)? = null): ModelReply =
        askRouted(history, specs, step, using, onText).first

    /** 同 [ask],Back实际Answer的Model(组里可能是任一个Members)。问Main model时同样走Main model链。 */
    suspend fun askRouted(
        history: List<Message>, specs: List<ToolSpec>, step: Int, using: ChatModel = model, onText: ((String) -> Unit)? = null,
    ): Pair<ModelReply, ChatModel> {
        if (using !== model) return complete(viewFor(history, using), specs, using.asPool(), retry, step, onText)
        // 整条链都Error时的Speak法(MK-1 第 2 批):以Main model最初的错误为主", "附每个备援错在哪(见 [terminalError]);
        // 只试过一个Model就原样交出,和None备援时一致。每步先把错误记进 [trialLog]:切过去之后,
        // 后面的步直接由备援起问,Main model的错不在手边,靠这份Records才拼得回整条链的Speak法。
        while (true) {
            val current = chain[chainIndex]
            // 和前台同一条规则([ModelRetry.skipCooling]):它还在限流冷却", "要等的超过Change model的门槛,
            // 后面还没问过的里有None等这么久的,先问后面的;后面的都没答出来再回头问它
            val untried = (chainIndex + 1 until chain.size).filter { i -> trialLog.none { it.first == i } }
            if (ModelRetry.skipCooling(current.name, untried.map { chain[it].name })) {
                skippedCooling += chainIndex
                emit(RunEvent.State(now(), "model_switch", "${current.name} -> ${chain[untried.first()].name} cooling"))
                chainIndex = untried.first()
                continue
            }
            try {
                val result = complete(
                    viewFor(history, current), specs, current.asPool(), retry, step, onText,
                    hasFallback = chainIndex + 1 < chain.size,
                )
                lastMainUsed = result.second
                return result
            } catch (e: ModelError) {
                if (trialLog.none { it.first == chainIndex }) trialLog += chainIndex to e
                if (chainIndex == 0 && headError == null) headError = e
                val next = Failover.nextIndex(e, chainIndex, chain.size)
                    // 链走到头:回头问因冷却Skipped的,这个错误AllowUse到它才Use
                    ?: skippedCooling.firstOrNull { Failover.nextIndex(e, it - 1, it + 1) == it }
                        ?.also { skippedCooling.remove(it) }
                    ?: throw terminalError(e)
                onText?.invoke(" ")
                emit(RunEvent.State(now(), "model_switch", "${current.name} -> ${chain[next].name} ${RetryPolicy.label(e)}"))
                chainIndex = next
            }
        }
    }

    /** 链Up不再Use了,决定交出哪个错误:只试过一个Model原样;试过整条链Package成 [ModelError.ChainFailed]。 */
    private fun terminalError(e: ModelError): ModelError {
        return if (trialLog.size < 2) e
        else ModelError.ChainFailed(headError ?: e, trialLog.map { (index, err) -> chain[index].name to err })
    }

    /**
     * 发给 [to] 的历史:不是 [to] 给出的Reply去掉思考Content和CallsUp的私有Data(这些只能原样回给产生它的那个Model)。
     * 没记到Source的Reply视同Main model给的:发给Main model(or含Main model的组)时留着,发给Light modelor备援时都剥。只看字段在不在,不分Providers。
     */
    private fun viewFor(history: List<Message>, to: ChatModel): List<Message> {
        if (producers.isEmpty() && to === model) return history
        return history.map { m ->
            val from = producers[m]
            val foreign = m.role == Role.Assistant && (from?.let { !belongsTo(to, it) } ?: !belongsTo(to, model))
            if (!foreign || m.parts.none { it is Part.Thinking || (it is Part.ToolCall && it.opaque != null) }) m
            else m.copy(parts = m.parts.mapNotNull { p ->
                when {
                    p is Part.Thinking -> null
                    p is Part.ToolCall && p.opaque != null -> p.copy(opaque = null)
                    else -> p
                }
            })
        }
    }

    /** [from] 是不是 [to] 这个池里的Members;单Model按对象相同。 */
    private fun belongsTo(to: ChatModel, from: ChatModel): Boolean =
        (to as? ModelPool)?.owns(from) ?: (to === from)

    /** 一次Calls里第一次真正Send请求的时刻;UseMembers后也保留,Wait时长从它起算。 */
    private class AttemptClock { var firstAttemptAt: Long? = null }

    /**
     * 一次Calls:按Strategy排OKMembers,逐个尝试;OKBackReply和实际用的Model。
     * 组里有多个候选时,同一Members最多只Retry一次,把机会留给Next match;单Model保持原来的Retry次数。
     * 限流要等得久时([ModelRetry]),后面还有Members就不等", "直接Use;Last一个Members看 [hasFallback](Main model链Up还有None备援,由 [askRouted] 给)。
     */
    private suspend fun complete(
        history: List<Message>, specs: List<ToolSpec>, pool: ModelPool, policy: RetryPolicy, step: Int,
        onText: ((String) -> Unit)? = null, hasFallback: Boolean = false,
    ): Pair<ModelReply, ChatModel> {
        lastRetryWaitMs = 0
        // 单Model池不看Choose条件:不必为它整份估算历史(长ConversationsDown这一步很贵)
        val candidates = if (pool is SingleMemberPool) pool.members else pool.ordered(needOf(history, specs))
        if (candidates.isEmpty()) throw ModelError.GroupUnavailable(pool.groupName ?: " ", "NoneReadyMembers")
        val clock = AttemptClock()
        var last: Throwable? = null
        for ((index, member) in candidates.withIndex()) {
            val using = member.model
            val memberBegan = now()
            try {
                val reply = attemptMember(
                    viewFor(history, using), specs, using, policy, step, onText, clock,
                    maxRetries = if (candidates.size > 1) minOf(policy.maxRetries, 1) else policy.maxRetries,
                    hasNext = index < candidates.lastIndex || hasFallback,
                )
                pool.noteResult(member, now() - memberBegan, null)
                return reply to using
            } catch (e: CancellationException) {
                throw e
            } catch (e: ModelError) {
                last = e
                pool.noteResult(member, now() - memberBegan, e)
                if (!FailoverPolicy.canFailover(e) || index == candidates.lastIndex) throw e
                onText?.invoke(" ")
                val next = candidates.getOrNull(index + 1)
                emit(RunEvent.State(
                    now(), "model_route",
                    "${pool.groupName ?: "group"} ${member.label} -> ${next?.label ?: "-"} ${RetryPolicy.label(e)}",
                ))
            } catch (e: Exception) {
                last = e
                pool.noteResult(member, now() - memberBegan, e)
                if (index == candidates.lastIndex) throw e
                onText?.invoke(" ")
            }
        }
        throw last ?: ModelError.GroupUnavailable(pool.groupName ?: " ")
    }

    /** 对 [using] 的一次完整尝试:压缩", "发请求", "同MembersRetry", "超长再压。[hasNext]:它Discard之后还有组里Next matchMembersor链Up的备援可Use。 */
    private suspend fun attemptMember(
        history: List<Message>, specs: List<ToolSpec>, using: ChatModel, policy: RetryPolicy, step: Int,
        onText: ((String) -> Unit)?, clock: AttemptClock, maxRetries: Int, hasNext: Boolean,
    ): ModelReply {
        val retrier = ModelRetry(policy, maxRetries, hasNext)
        val overhead = TokenEstimate.of(systemPrompt) + specs.sumOf { TokenEstimate.of(it.name + it.description + it.parametersJsonSchema) }
        val contextTokens = using.capabilities.contextTokens
        val compressor = compressorFor(using)
        var compaction = compactions[using] ?: CompactionState()
        var overflowRetried = false
        var overflowRewrote = false
        while (true) {
            val current = ContextRecovery.ensure(history, compressor.current(history, contextTokens))
            val currentTokens = requestTokens(current, using, overhead, compressor.scale)
            val raw = compressor.compress(history, contextTokens, currentTokens, compaction.aggressive, overhead, using.capabilities.maxImages)
            if (raw.rewritten) anchors.clear()
            val restored = ContextRecovery.ensure(history, raw.messages)
            val sent = if (restored === raw.messages) raw else raw.copy(messages = restored, estimate = TokenEstimate.of(restored))
            val (next, report) = CompactionPolicy.sent(compaction, sent.foldedSteps)
            if (report) emit(RunEvent.Compressed(now(), sent.foldedSteps))
            compaction = next
            compactions[using] = compaction
            try {
                // 差异的 base 被裁掉or折叠时,Down一次写Actions要发全量
                if (tools.inlineScreen) tools.setVisibleObservations(visibleReads(sent.messages))
                // 撞过 429 的话等全局冷却窗口过去再发(不在冷却立即Back,零开销)
                ModelRetry.beforeSend(using.name)
                // 从第一次Send请求起算:Error的请求", "退避和UseMembers都算RetryWait,第一次Send之前的准备不算
                val sentAt = now()
                lastRetryWaitMs = clock.firstAttemptAt?.let { sentAt - it } ?: 0L
                if (clock.firstAttemptAt == null) clock.firstAttemptAt = sentAt
                val mode = if (parallelToolCalls(specs)) kotlin.coroutines.EmptyCoroutineContext else SingleToolCall()
                suspend fun invokeModel(): ModelReply = withContext(mode) {
                    val prompt = promptTransform?.invoke(systemPrompt) ?: systemPrompt
                    if (onText == null) using.complete(prompt, sent.messages, specs)
                    else if (using is StreamingChatModel) using.completeStreaming(prompt, sent.messages, specs, onText)
                    else using.complete(prompt, sent.messages, specs).also { result ->
                        result.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }
                            .takeIf(String::isNotEmpty)?.let(onText)
                    }
                }
                suspend fun send(): ModelReply =
                    if (currentCoroutineContext()[ConversationMeter] != null && roleOf(using) == ROLE_MAIN)
                        withContext(ConversationMeter.MainRequest(step)) { invokeModel() }
                    else invokeModel()
                val reply = if (trace == null) send() else {
                    val change = when {
                        overflowRewrote -> "overflow_compaction folded=" + raw.foldedSteps
                        raw.rewritten && current != sent.messages -> "history_rewritten folded=" + raw.foldedSteps
                        else -> null
                    }
                    overflowRewrote = false
                    trace.modelCall(step, using, tools::verb, change, sent.messages) { send() }
                }
                return reply.also { r ->
                    ModelRetry.succeeded(using.name)
                    lastOverhead[using] = overhead
                    r.usage?.let { compressor.calibrate(sent.estimate + overhead, it.inputTokens) }
                }
            } catch (e: ModelError.ContextTooLong) {
                onText?.invoke(" ")
                val (after, again) = CompactionPolicy.overflow(compaction, overflowRetried) {
                    compressor.overflow(history, contextTokens, overhead)
                }
                compaction = after
                compactions[using] = compaction
                overflowRetried = true
                if (again) { anchors.clear(); overflowRewrote = true }
                if (!again) throw e
            } catch (e: ModelError) {
                onText?.invoke(" ")
                // 限流记进全局冷却", "其余按退避,规则和前台共用 [ModelRetry]
                val wait = retrier.waitAfter(e, using.name, taskRetryWaitMs) ?: throw e
                taskRetryWaitMs += wait
                emit(RunEvent.State(now(), "model_retry", "${roleOf(using)} ${RetryPolicy.label(e)} #${retrier.retries} ${wait}ms"))
                // WaitingCancel task就此Until
                retrier.pause(e, wait)
            }
        }
    }

    /** 这次请求对Members的要求:要不要Tools", "有None图", "估算多Large。 */
    private fun needOf(history: List<Message>, specs: List<ToolSpec>): ModelNeed {
        val images = history.sumOf { m -> m.parts.count { it is Part.Image } }
        val overhead = TokenEstimate.of(systemPrompt) + specs.sumOf { TokenEstimate.of(it.name + it.description + it.parametersJsonSchema) }
        return ModelNeed(
            toolCalls = specs.isNotEmpty(), vision = images > 0, images = images,
            estimatedTokens = TokenEstimate.of(history) + overhead,
        )
    }

    companion object {
        /** [RunEvent.ModelReply.role] 的取Value;分工没起作Time taken为 null。 */
        const val ROLE_MAIN = "main"
        const val ROLE_LIGHT = "light"
        /** Light model的Reply没执行,这一步Change问了Main model;仍是一次Model calls,用量照记。 */
        const val ROLE_LIGHT_REJECTED = "light_rejected"
    }
}

/** Send的历史里还完整可见的Read(按编号):带元素列表的Read结果与带 screen 对象的动作结果。 */
internal fun visibleReads(messages: List<Message>): Set<String> {
    val out = HashSet<String>()
    for (m in messages) for (p in m.parts) {
        if (p !is Part.ToolResult) continue
        val obj = try { Json.parseToJsonElement(p.content) as? JsonObject } catch (e: SerializationException) { null } ?: continue
        val shown = (obj["screen"] as? JsonObject) ?: obj.takeIf(ScreenElementTable::hasRows) ?: continue
        (shown["snapshotId"] as? JsonPrimitive)?.contentOrNull?.let(out::add)
    }
    return out
}

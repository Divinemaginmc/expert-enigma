package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.core.proactive.NoticeInbox
import com.wangzan101.vexia_zovex.core.proactive.NoticeTriage
import com.wangzan101.vexia_zovex.core.proactive.ProactiveCall
import com.wangzan101.vexia_zovex.core.proactive.TargetedModel
import com.wangzan101.vexia_zovex.core.proactive.TriageConsent
import com.wangzan101.vexia_zovex.core.proactive.TriageCounts
import com.wangzan101.vexia_zovex.core.proactive.TriageGate
import com.wangzan101.vexia_zovex.core.proactive.TriageMark
import com.wangzan101.vexia_zovex.core.proactive.TriagePlan
import com.wangzan101.vexia_zovex.core.proactive.TriagePlanner
import com.wangzan101.vexia_zovex.core.proactive.TriageResult
import com.wangzan101.vexia_zovex.core.proactive.TriageTarget
import com.wangzan101.vexia_zovex.core.model.usage.ProactiveBudget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 判定要用的", "App 别处的东西,都由 VexiaZovexApp 经 lambda 给:判定关着时一样都不碰(ProvidersConfiguring", "用量账本)。
 * [target] 是Now会用的Providers和Model(不建Model,给界面和门口的检查);[model] 建Model,连同建它用的那个目标
 * (同一次读Configuring,发请求前对着它查Approve);[busy] 是「有任务在跑」。
 */
class TriageHooks(
    val target: () -> TriageTarget?,
    /** 建Model。参数是这次要发哪一种请求(ReplyUp限跟着它定)。 */
    val model: (ProactiveCall) -> TargetedModel?,
    val tokensToday: () -> Long,
    val callsToday: () -> Long,
    val usageVersion: () -> StateFlow<Long>,
    val busy: StateFlow<Boolean>,
)

enum class TriageStatus {
    Off,
    /** 判定开着,但主动Capabilities没在看守:什么都不做。 */
    Paused,
    NoModel,
    NeedsConsent,
    /** 连不UpModel(or等到超时也没回应),整个停一阵再试;待判定的留着。 */
    Unreachable,
    Locked,
    /** 有任务在跑,等它Until。 */
    Busy,
    /** 判定那份 Token Today用完了(or请求时被拒", "按 Token 算):TomorrowResume。 */
    TokensUsedUp,
    /** 判定那份请求次数Today用完了:TomorrowResume。 */
    CallsUsedUp,
    /** 有待判定的在等这个 App 凑一批,or判过的Notifications有了NewContent", "在等冷却到点。 */
    Waiting,
    Sending,
    Idle,
}

/**
 * 给界面的:Now的Status", "各条的结果(按Notifications键;SendTime对Up的是这次的结果,比Records旧的是冷却前那次的结果)", "几个数。
 */
data class TriageState(
    val status: TriageStatus = TriageStatus.Off,
    val marks: Map<String, TriageMark> = emptyMap(),
    val counts: TriageCounts = TriageCounts(),
)

/**
 * 判定的调度:在 [ProactiveRuntime] 那条串行协程Up跑,只在看守期间([watch])活着。
 *
 * 省电:不轮询。收件箱变了", "锁屏Status变了", "[TriageHooks.busy] 变了", "外部Change了开关or预算([poke])时才看一遍([evaluate]);
 * 计时(凑批", "判过or判Error的Notifications冷却到点)只在解锁时才有,一看到锁着就Cancel,锁着时到点的解锁后再看;锁着时正在发的请求也Cancel,那一批照旧待判定(不算Error),解锁后再发。
 * 一次只发一批,一批只有一个 App。不AutomaticRetry:Error的那批记成Error,按连续Error的次数停一段,停着期间的Update不发,
 * 停完有NewContent才再判;NoneNewContent就等User点「Try again」([retryFailed])才再发一次。
 * 预算用完(请求时被拒,or账本那边已到Up限)就当天安静Stop。
 * 结果只在内存里([TriagePlanner]);日志([log])只记结果类别和条数,不记NotificationsText和理由。
 */
internal class TriageRunner(
    private val inbox: NoticeInbox,
    private val hooks: TriageHooks,
    private val on: () -> Boolean,
    private val consent: () -> TriageConsent?,
    private val budgetLimit: () -> Long,
    private val language: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val planner: TriagePlanner = TriagePlanner(),
    private val log: (String) -> Unit = {},
    /** 和归纳共用的请求位(一次只发一个Background请求);不给就是自己一个。 */
    private val slot: RequestSlot = RequestSlot(),
) {
    private val mutable = MutableStateFlow(TriageState())
    val state: StateFlow<TriageState> = mutable.asStateFlow()

    private var host: CoroutineScope? = null
    private var readLocked: () -> Boolean = { true }
    private var timer: Job? = null
    private var inFlight: Job? = null

    /**
     * 连不UpModel(网络不通", "代理不通),or连Up了却等到超时也没回应时,整个停一阵,不是只停这一批的那几条Notifications:这和Notifications的ContentNone关,
     * 只按会话各自冷却的话,每来一个New会话都会再连一次(New会话不在冷却里),来得多的时候就是不停地重连", "白耗请求次数。
     * 连续连不Up几次停得越久([TriagePlanner.failureHoldMs])。判成一批", "User点了Retry", "Use了ProvidersorModel", "重NewFrom看守,都清掉。
     * 没连Up的那一批照旧待判定,不算Error;超时的那一批算Error(可能是这一批本身的问题,不AutomaticResend,User可以手动再试)。
     */
    private var unreachable = 0
    private var unreachableUntilMs = 0L
    /** Stop时用的是哪一家的哪个Model:Use了就不再停。By provider id 和Model name认(和Approve一样),不看Show名", "不比对象。 */
    private var unreachableTarget: TriageConsent? = null

    private fun reachableAgain() {
        unreachable = 0
        unreachableUntilMs = 0L
        unreachableTarget = null
    }

    /** Test看:计时(凑批or冷却到点)在不在。 */
    internal val timerActive: Boolean get() = timer?.isActive == true
    internal val requestActive: Boolean get() = inFlight?.isActive == true

    /**
     * 看守期间一直跑;被Cancel(锁屏不Cancel它,关掉功能", "Turn off Vexia Zovex 才Cancel)时计时和请求随之Cancel,正在发的那批照旧待判定。
     * [readLocked] 每次从系统读一次锁屏Status(发请求前也读一次,不只看 [locked] 的旧Value)。
     */
    suspend fun watch(locked: StateFlow<Boolean>, readLocked: () -> Boolean) {
        var mine: CoroutineScope? = null
        try {
            coroutineScope {
                mine = this
                // Up一次看守留Down的(它的收尾可能还没轮到)不算数:那一批照旧待判定
                timer?.cancel()
                timer = null
                inFlight?.cancel()
                inFlight = null
                slot.release(this@TriageRunner)
                planner.abort()
                // 重NewFrom看守(开关关了又开", "回到前台):Up一次因为连不Up而停着的不接着停
                reachableAgain()
                host = this
                slot.listen(this@TriageRunner) { evaluate() }
                this@TriageRunner.readLocked = readLocked
                launch { inbox.state.collect { evaluate() } }
                launch { locked.collect { evaluate() } }
                launch { hooks.busy.collect { evaluate() } }
                awaitCancellation()
            }
        } finally {
            // 停了又马Up重NewFrom看守时,New的那次可能已经接手:只收拾自己的
            if (host === mine) {
                host = null
                timer = null
                inFlight = null
                planner.abort()
                publish(if (on()) TriageStatus.Paused else TriageStatus.Off)
                slot.unlisten(this)
                slot.release(this)
                slot.wakeOthers(this)
            }
        }
    }

    /** 开关", "Approve", "预算之类变了:重New看一遍。要在串行协程Up调。 */
    fun poke() {
        if (host != null) evaluate() else publish(if (on()) TriageStatus.Paused else TriageStatus.Off)
    }

    /**
     * 不再收的 App(「App access」里禁用了):正在发的是它的那一批就Cancel(照旧待判定;Records随后从收件箱里去掉,也就不再发),
     * 再看一遍。要在串行协程Up调,在收件箱去掉Records之后。
     */
    fun dropApps(keep: (String) -> Boolean) {
        val pkg = planner.inFlightApp ?: return
        if (keep(pkg)) return
        stopRequest()
        poke()
    }

    /** 「Retry the failed ones once」:点一次只多试一次。要在串行协程Up调。 */
    fun retryFailed() {
        planner.retryFailed(clock())
        // User在等结果:连不Up而停着的也不再停,马Up再试
        reachableAgain()
        poke()
    }

    /** UserChange了预算:不再认Today请求时被拒的那次,按账本重New算。 */
    fun budgetChanged() {
        planner.clearBudgetLatch()
        poke()
    }

    /** 主动Capabilities关掉时:结果一并清掉(和收件箱同生同灭)。 */
    fun clear() {
        stopRequest()
        timer?.cancel()
        timer = null
        planner.clear()
        publish(if (on()) TriageStatus.Paused else TriageStatus.Off)
    }

    /**
     * 看一遍Now该做什么。用到的外部东西(ModelConfiguring", "用量账本)抛了异常也不能带垮看守(它和锁屏的看守在同一个作业里):
     * Remember类别,当作这次什么都不做。
     */
    private fun evaluate() {
        try {
            evaluateOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("triage evaluate failed: ${e.javaClass.simpleName}")
            // 已开了一批", "请求却没Send去:算这批Error,免得一直卡在「正在发」
            if (inFlight == null && planner.inFlightNow) planner.fail(clock())
            // 已经在发的请求不动:读一DownConfiguringError不Speak明它该停(停了它已经算过钱,回头还得再发一遍)。只是这一回不发New的。
            // 但只在确实没锁屏时才留着:锁屏Status读不出来", "or锁着,照旧停——锁屏不发是硬规矩
            val unlocked = try { !readLocked() } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
            if (inFlight != null && unlocked) publish(TriageStatus.Sending) else stopAndPublish(TriageStatus.Idle)
        }
    }

    private fun evaluateOrThrow() {
        val scope = host ?: return
        timer?.cancel()
        timer = null
        val now = clock()
        planner.sync(inbox.state.value, now)
        if (!on()) return stopAndPublish(TriageStatus.Off)
        if (readLocked()) return stopAndPublish(TriageStatus.Locked)
        when (TriageGate.of(true, consent(), hooks.target())) {
            TriageGate.NoModel -> return stopAndPublish(TriageStatus.NoModel)
            TriageGate.NeedsConsent -> return stopAndPublish(TriageStatus.NeedsConsent)
            else -> {}
        }
        // 连不UpModel", "正停着:到点再看(钟被往回拨了", "剩Down的比最长的一级还长的不算;Use了ProvidersorModel的不再停)
        if (unreachable > 0 && unreachableTarget?.isFor(hooks.target()) != true) reachableAgain()
        val offlineFor = unreachableUntilMs - now
        if (unreachable > 0 && offlineFor > 0 && offlineFor <= TriagePlanner.BACKOFF_MS.last()) {
            timer = scope.launch {
                delay(offlineFor)
                timer = null
                evaluate()
            }
            return publish(TriageStatus.Unreachable)
        }
        when (val plan = planner.plan(unlocked = true, busy = hooks.busy.value, budgetLeft = budgetLeft(), nowMs = now)) {
            // 归纳那边正在发:等它发完(它发完会叫这边再看一遍)
            is TriagePlan.Send -> if (slot.heldByOther(this)) publish(TriageStatus.Waiting) else send(scope, plan.packageName)
            is TriagePlan.WaitUntil -> {
                timer = scope.launch {
                    delay((plan.atMs - now).coerceAtLeast(0))
                    timer = null
                    evaluate()
                }
                publish(TriageStatus.Waiting)
            }
            is TriagePlan.Idle -> publish(when (plan.why) {
                TriagePlan.Why.Locked -> TriageStatus.Locked
                TriagePlan.Why.Nothing -> TriageStatus.Idle
                TriagePlan.Why.BudgetUsedUp -> budgetStatus()
                TriagePlan.Why.Busy -> TriageStatus.Busy
                TriagePlan.Why.InFlight -> TriageStatus.Sending
            })
        }
    }

    private fun send(scope: CoroutineScope, packageName: String) {
        val items = planner.begin(packageName)
        if (items.isEmpty()) return publish(TriageStatus.Idle)
        // Approve是对着这一家的这个Model给的:对着建Model用的那个目标再对一次,回来时再对一次
        val consented = consent()
        // 建Model(要解密 Key)Error算这一批Error,不留着待判定:否则每来一条都再出一次错
        val built = try {
            hooks.model(ProactiveCall.Triage)
        } catch (e: Exception) {
            planner.fail(clock())
            log("triage model unavailable: ${e.javaClass.simpleName}")
            return publish(TriageStatus.Idle)
        }
        if (built == null || consented == null) {
            planner.abort()
            return publish(TriageStatus.NoModel)
        }
        // 门口查过之后Configuring可能变了:建Model用的不是Approve过的那个,就不发(照旧待判定,等User重New确认)
        if (!consented.covers(built.target)) {
            planner.abort()
            log("triage not sent: target is not the consented one")
            return publish(TriageStatus.NeedsConsent)
        }
        val model = built.model
        val lang = language()
        publish(TriageStatus.Sending)
        // 先Remember作业再From跑:请求体里要拿它和 inFlight 比
        val job = scope.launch(start = CoroutineStart.LAZY) {
            // 这里抛出去会带垮整个看守(锁屏", "归纳都在里面):读Reply时出了意外也只算这批Error
            val result = try {
                NoticeTriage(model, lang).triage(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("triage request failed: ${e.javaClass.simpleName}")
                TriageResult.Failed()
            }
            // 已经不是在发的那一个(被Cancel了,Model却还是回来了;New的一批可能已经在发):什么都不动
            if (inFlight !== coroutineContext.job) return@launch
            inFlight = null
            slot.release(this@TriageRunner)
            // 用Up结果时也一样:出了意外就当这批Error
            try {
                val now = clock()
                planner.sync(inbox.state.value, now)
                val stillConsented = runCatching { on() && consent() == consented && consented.covers(hooks.target()) }.getOrDefault(false)
                if (!stillConsented) {
                    planner.abort()
                    log("triage result dropped: consent or switch changed")
                } else when (result) {
                    is TriageResult.Judged -> {
                        planner.finish(result.verdicts, now)
                        reachableAgain()
                    }
                    is TriageResult.Failed -> {
                        // 没连Up:和这一批的ContentNone关,这一批照旧待判定。别的Error记在这一批Up
                        if (result.unreachable) planner.abort() else planner.fail(now)
                        // 没连Up", "or等到超时也没回应:整个停一阵再试(见 unreachable)
                        if (result.unreachable || result.unanswered) {
                            unreachable++
                            unreachableUntilMs = now + TriagePlanner.failureHoldMs(unreachable)
                            unreachableTarget = TriageConsent.of(built.target)
                        }
                    }
                    TriageResult.BudgetExhausted -> planner.budgetExhausted(now)
                }
                // Error的写明是哪一种(没连Up / Reply读不懂),只有这几个字,NoneContent
                val why = (result as? TriageResult.Failed)
                    ?.let { if (it.unreachable) " unreachable" else if (it.unanswered) " unanswered" else if (it.unreadable) " unreadable" else " " }.orEmpty()
                log("triage batch: ${result.javaClass.simpleName}$why, ${items.size} items")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("triage apply failed: ${e.javaClass.simpleName}")
                if (planner.inFlightNow) planner.fail(clock())
            }
            // 先看自己还有None要发的(判定先),再叫等着的归纳
            evaluate()
            slot.wakeOthers(this@TriageRunner)
        }
        slot.take(this)
        inFlight = job
        job.start()
    }

    /** 判定那份([ProactiveBudget.TRIAGE_SHARE_PERCENT]%)还有None;整份里余Down的留给主动Capabilities的OtherRoles。 */
    private fun budgetLeft(): Boolean = triageExhausted() == null

    private fun triageExhausted(): ProactiveBudget.Limit? =
        ProactiveBudget.triageExhausted(hooks.tokensToday(), hooks.callsToday(), budgetLimit())

    /**
     * Stop是因为哪一项:先看判定那份;那份还有", "却是请求时被拒(当天记着,别的Roles把整份用完了)的,看整份里哪项用完;
     * 都看不出(账本还没跟Up)按 Token 算。
     */
    private fun budgetStatus(): TriageStatus {
        val limit = triageExhausted()
            ?: ProactiveBudget.exhausted(hooks.tokensToday(), hooks.callsToday(), budgetLimit())
            ?: ProactiveBudget.Limit.Tokens
        return if (limit == ProactiveBudget.Limit.Calls) TriageStatus.CallsUsedUp else TriageStatus.TokensUsedUp
    }

    /** Cancel正在发的请求(锁屏", "关掉", "Use了Providers):那一批照旧待判定。 */
    private fun stopRequest() {
        val job = inFlight ?: return
        inFlight = null
        job.cancel()
        planner.abort()
        log("triage request cancelled")
        slot.release(this)
        slot.wakeOthers(this)
    }

    private fun stopAndPublish(status: TriageStatus) {
        stopRequest()
        publish(status)
    }

    private fun publish(status: TriageStatus) {
        mutable.value = TriageState(status, planner.marks(), planner.counts())
    }
}

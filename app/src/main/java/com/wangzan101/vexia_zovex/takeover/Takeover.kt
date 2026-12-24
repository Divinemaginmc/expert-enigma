package com.wangzan101.vexia_zovex.takeover

import com.wangzan101.vexia_zovex.core.tool.HandoverActivity
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.safety.gate.TargetAppRestoreFailed
import com.wangzan101.vexia_zovex.core.tool.HandBack
import com.wangzan101.vexia_zovex.core.tool.HandBackOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 接管要用到的DeviceCapabilities与 Agent 动作;由任务Server按Current任务实现。任务编号None效时为 -1。 */
interface TakeoverPort {
    /** Agent Virtual display最Up面的任务。 */
    suspend fun agentTopTask(): Int
    /** launch_app Open的那个任务与Package。 */
    suspend fun targetTask(): Int
    fun targetPackage(): String?
    suspend fun packageOf(taskId: Int): String?
    /** 任务所在的屏;任务已经不在了(页面办完自己关掉了)为 -1。 */
    suspend fun displayOf(taskId: Int): Int
    suspend fun moveToMain(taskId: Int): Boolean
    suspend fun moveBack(taskId: Int): Boolean
    /** 挪回目标 App。旧任务已消失时按同一份 App Restore,Restore不了抛 [TargetAppRestoreFailed]。 */
    suspend fun restoreTarget(): Boolean
    /** 开or关该 App 的Sound。 */
    fun setSound(packageName: String, on: Boolean)
    /** User明确Turn sound back on;实现要连同本次任务的AutomaticMute规则一起Update。 */
    fun unmute(packageName: String) = setSound(packageName, true)
    /** User明确再静Up;实现不走AutomaticMute的判定(显式意图优先),并连同本次任务的AutomaticMute规则一起Update。 */
    fun muteAgain(packageName: String) = setSound(packageName, false)
    /** From数User在主屏Up对该Package的Actions;App 交到User手Up时Calls。 */
    fun watchInput(packageName: String)
    /** 此刻数到的Actions和所在页面;没在数时为 null。 */
    suspend fun handoverActivity(): HandoverActivity?
    fun stopWatching()
    /** 把接管的结局Hand back Agent 循环。 */
    suspend fun resume(result: HandBack)
    fun cancel()

    /**
     * Current界面是Web时,把Current标签(同一个页面)拿到主屏给User:OK true,Error false;不是Web界面为 null,走挪任务的老路。
     * [key] 是这次Wait的编号,Web接管界面Up的按钮带着它。
     */
    suspend fun showWeb(reason: String, key: Int): Boolean? = null

    /** 把Web标签放回Background,Back接管期间的Actions次数和页面Title;[loggedIn] 时把Current网站记为「UserSign in过」。 */
    suspend fun returnWeb(loggedIn: Boolean): HandoverActivity? = null

    /** 主屏Up的Web界面此刻被占着(Settings页的网站Sign in开着):[showWeb] Error时据此告诉User「先把那边弄完」而不是「挪动Error」。 */
    fun webBusy(): Boolean = false
}

/**
 * 主屏一次只交一个 App 给User:几个任务同时请求接管时按先后Queue,只有排在最前的能「I’ll handle it」。
 * Queue的是各任务的 [Takeover];[changes] 每次进出队都变,任务Server据此RedrawNotifications。
 * 排在后面的不计Wait时限,排到最前时才From计时(见 [Takeover.reachedFront])。
 */
class TakeoverQueue {
    private val waiting = mutableListOf<Takeover>()
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    @Synchronized fun join(owner: Takeover) {
        if (waiting.none { it === owner }) { waiting += owner; _changes.value++ }
    }

    fun leave(owner: Takeover) {
        val front = synchronized(this) {
            val wasFirst = waiting.firstOrNull() === owner
            if (!waiting.removeAll { it === owner }) return
            _changes.value++
            waiting.firstOrNull()?.takeIf { wasFirst }
        }
        front?.reachedFront()
    }

    /** 不在队里的(没在等接管)也算最前:它不会挡别人,也不被别人挡。 */
    @Synchronized fun isFirst(owner: Any): Boolean = waiting.indexOfFirst { it === owner } <= 0

    /** [owner] 前面还有几个任务在等User处理;不在队里为 -1。 */
    @Synchronized fun ahead(owner: Any): Int = waiting.indexOfFirst { it === owner }

    /** 排在 [owner] 后面还有几个任务等User处理。 */
    @Synchronized fun behind(owner: Any): Int {
        val i = waiting.indexOfFirst { it === owner }
        return if (i < 0) 0 else waiting.size - 1 - i
    }
}

/**
 * 接管的Status机:Agent 请求接管 → Wait →「I’ll handle it」把Virtual display最Up面的任务挪到主屏 →
 * 「Done」/「I did it myself」挪回并Hand back Agent;「Skipped」不处理直接Hand back(App 在主屏就先挪回);
 * 任何时候都可「Cancel task」,Cancel时 App 留在原处。
 * 没人点「I’ll handle it」时保留任务和现场,每隔 [TAKEOVER_WAIT_TIMEOUT_MS] 提醒一次,不把Wait变成Error;
 * 接手之后不再计时。计时跑在 [scope] Up,[now] 量接手时长;TestUse成虚拟Time。
 * 给了 [queue] 时和Other任务的接管Queue,排在后面的不能「I’ll handle it」。
 */
class Takeover(
    private val port: TakeoverPort,
    private val scope: CoroutineScope,
    private val queue: TakeoverQueue? = null,
    private val remind: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    enum class Stage { None, Waiting, HandedOver }
    enum class Problem { MoveToMainFailed, MoveBackFailed, WebBusy }

    private val _stage = MutableStateFlow(Stage.None)
    val stage: StateFlow<Stage> = _stage.asStateFlow()
    private val _problem = MutableStateFlow<Problem?>(null)
    /** Recent一次挪动Error的原因,Down一次OK后Clear。 */
    val problem: StateFlow<Problem?> = _problem.asStateFlow()

    /** App 在User手Up(主屏):这时它不在Virtual displayUp是有意的,不算「被User拿走」。 */
    val handedOver: Boolean get() = _stage.value == Stage.HandedOver

    private val mutex = Mutex()
    /** Current这次Wait,和已经Hand back的那次;同一个Status在循环往Down走之前被再次发布时不能重New进入Wait。 */
    @Volatile private var current: TaskState.WaitingTakeover? = null
    @Volatile private var answered: TaskState.WaitingTakeover? = null
    /** 第几次Wait;Notifications按钮带着它,点到的若是Up一次Wait遗留的就不算数。 */
    @Volatile var waitKey = 0
        private set
    /** 交到User手Up的是Web标签(不是挪到主屏的任务)。 */
    private var handedWeb = false
    /** 挪到主屏的任务和它的Package。 */
    private var handed = -1
    private var handedPackage: String? = null
    private var handedAt = 0L
    private var timer: Job? = null

    fun onState(state: TaskState) {
        when (state) {
            is TaskState.WaitingTakeover -> if (state !== answered && _stage.value == Stage.None) {
                current = state
                queue?.join(this)
                waitKey++
                _problem.value = null
                _stage.value = Stage.Waiting
                // 排在别的任务的接管后面时先不计时:User还没空看它
                if (queue == null || queue.isFirst(this)) armTimer(state)
            }
            // Wait接管时循环停在那里,不会发布别的Status;发布了别的就是Hand back后往Down走了,or任务Until了
            else -> {
                stopTimer()
                if (_stage.value == Stage.HandedOver) port.stopWatching()
                current = null
                answered = null
                handedWeb = false
                queue?.leave(this)
                handed = -1
                handedPackage = null
                _stage.value = Stage.None
                _problem.value = null
            }
        }
    }

    /** 「I’ll handle it」。 */
    suspend fun handOver(key: Int? = null): Boolean = mutex.withLock {
        if (_stage.value != Stage.Waiting || !keyMatches(key)) return false
        if (queue != null && !queue.isFirst(this)) return false
        // 先Mark再挪:轮询「被挪走」的监视器可能在挪动刚Done时就看到
        _stage.value = Stage.HandedOver
        // Web界面:把同一个标签拿到眼前,不挪任务", "不动Sound
        when (port.showWeb(current?.reason ?: "other", waitKey)) {
            true -> {
                handedWeb = true
                stopTimer()
                handedAt = now()
                _problem.value = null
                return true
            }
            false -> {
                _stage.value = Stage.Waiting
                _problem.value = if (port.webBusy()) Problem.WebBusy else Problem.MoveToMainFailed
                return false
            }
            null -> Unit
        }
        // 挪Virtual display最Up面的任务:App 常把Sign in", "Pay页开在另一个任务里
        val id = port.agentTopTask().takeIf { it >= 0 } ?: port.targetTask()
        if (id >= 0) {
            if (!port.moveToMain(id)) {
                _stage.value = Stage.Waiting
                _problem.value = Problem.MoveToMainFailed
                return false
            }
            handed = id
            handedPackage = port.packageOf(id) ?: port.targetPackage()
        }
        stopTimer()
        handedAt = now()
        _problem.value = null
        handedPackage?.let {
            port.setSound(it, true)
            port.watchInput(it)
        }
        true
    }

    /** 「Done」:Agent 先Reading the screen核实再Resume。 */
    suspend fun handBack(key: Int? = null): Boolean = giveBack(HandBack(HandBackOutcome.complete), key)

    /** 「I did it myself」:Agent 不再Actions,只核实结果并Until。 */
    suspend fun finishedMyself(key: Int? = null): Boolean = giveBack(HandBack(HandBackOutcome.complete, userFinished = true), key)

    /**
     * 浮层Turn sound back on只接管真正交到User手Up的 App;Wait接管", "Web接管orNone目标Package都Back false,
     * 让Calls方走普通PhoneAudio路径。Back true 表示这条接管路径Handled,不代表 shell 写Actions一定OK。
     */
    @Synchronized
    fun unmute(): Boolean {
        if (_stage.value != Stage.HandedOver || handedWeb) return false
        val packageName = handedPackage ?: return false
        port.unmute(packageName)
        return true
    }

    /** 浮层把Sound再静回去;条件与路由同 [unmute]。 */
    @Synchronized
    fun muteBack(): Boolean {
        if (_stage.value != Stage.HandedOver || handedWeb) return false
        val packageName = handedPackage ?: return false
        port.muteAgain(packageName)
        return true
    }

    /** 交到User手Up(不是Web)的那个Package;其余Status为 null。浮层的Sound开关据此取键。 */
    val handedOverPackage: String? get() = handedPackage.takeIf { _stage.value == Stage.HandedOver && !handedWeb }

    /** 「Skipped」:不处理,告诉 Agent None发生交回;App 若在主屏先挪回,挪不回就保持原状。 */
    suspend fun skip(key: Int? = null): Boolean = giveBack(HandBack(HandBackOutcome.skipped), key)

    /**
     * Web接管界面Up按了系统Back键 =「先放着」:标签放回Background,任务回到Wait接管(Notifications还在,可以再点「I’ll handle it」),
     * Wait会重New按Interval提醒。只在已经接手时有效。
     */
    suspend fun putAside(key: Int? = null): Boolean = mutex.withLock {
        if (_stage.value != Stage.HandedOver || !handedWeb || !keyMatches(key)) return false
        port.returnWeb(loggedIn = false)
        handedWeb = false
        _stage.value = Stage.Waiting
        current?.let(::armTimer)
        true
    }

    /** 「Cancel task」:App 若在主屏就留在主屏,不从User眼前抽走;Web标签则放回Background(任务的标签随后关掉)。 */
    suspend fun cancel() = mutex.withLock {
        stopTimer()
        if (handedWeb) {
            port.returnWeb(loggedIn = false)
            handedWeb = false
        }
        if (_stage.value == Stage.HandedOver) port.stopWatching()
        handed = -1
        handedPackage = null
        _stage.value = Stage.None
        _problem.value = null
        queue?.leave(this)
        port.cancel()
    }

    /** 没带 key(Apply内按钮)总是认;带了的必须是Current这次Wait。 */
    private fun keyMatches(key: Int?) = key == null || key == waitKey

    private suspend fun giveBack(result: HandBack, key: Int?): Boolean = mutex.withLock {
        if (!keyMatches(key)) false else giveBackLocked(result)
    }

    private suspend fun giveBackLocked(given: HandBack): Boolean {
        val from = _stage.value
        if (from == Stage.None) return false
        var result = given
        if (from == Stage.HandedOver && handedWeb) {
            // 交回(DoneorI did it myself)都算User在这个网站UpSign in过;Skipped则不算
            val done = result.outcome == HandBackOutcome.complete
            val activity = port.returnWeb(loggedIn = done)
            if (done) result = result.copy(durationMs = now() - handedAt, inputCount = activity?.inputCount, stoppedAt = activity?.stoppedAt, url = activity?.url)
            handedWeb = false
        } else if (from == Stage.HandedOver) {
            // 停在哪一页要在挪回之前看:挪回后它就不在主屏了
            if (result.outcome == HandBackOutcome.complete) {
                val activity = port.handoverActivity()
                result = result.copy(durationMs = now() - handedAt, inputCount = activity?.inputCount, stoppedAt = activity?.stoppedAt)
            }
            // 交出去的Other页面可能办完就关掉了;launch_app 的目标即使Use了任务编号也要Restore
            val target = port.targetTask()
            if (handed >= 0 && handed != target && port.displayOf(handed) == MAIN_DISPLAY && !port.moveBack(handed)) {
                _problem.value = Problem.MoveBackFailed
                return false
            }
            try {
                if (target >= 0 && !port.restoreTarget()) {
                    _problem.value = Problem.MoveBackFailed
                    return false
                }
            } catch (e: TargetAppRestoreFailed) {
                result = result.copy(appReturnFailure = e.message)
            }
            port.stopWatching()
            setOfNotNull(handedPackage, port.targetPackage()).forEach { port.setSound(it, false) }
            handed = -1
            handedPackage = null
        }
        stopTimer()
        _problem.value = null
        _stage.value = Stage.None
        answered = current
        queue?.leave(this)
        port.resume(result)
        return true
    }

    /** 前面的接管处理完,轮到这一个:从Now起按Interval提醒。 */
    internal fun reachedFront() {
        val waiting = current
        if (_stage.value == Stage.Waiting && waiting != null && timer == null) armTimer(waiting)
    }

    private fun armTimer(state: TaskState.WaitingTakeover) {
        timer?.cancel()
        timer = scope.launch {
            while (true) {
                delay(TAKEOVER_WAIT_TIMEOUT_MS)
                val waiting = mutex.withLock {
                    // 已经接手", "Hand backorUse成了Down一次Wait时不再提醒。
                    _stage.value == Stage.Waiting && current === state
                }
                if (!waiting) break
                remind()
            }
        }
    }

    private fun stopTimer() {
        timer?.cancel()
        timer = null
    }

    companion object {
        private const val MAIN_DISPLAY = 0
        /** 还没点「I’ll handle it」时重复提醒的Interval;接手之后不提醒,任务不会因Wait而Error。 */
        const val TAKEOVER_WAIT_TIMEOUT_MS = 15 * 60_000L
    }
}

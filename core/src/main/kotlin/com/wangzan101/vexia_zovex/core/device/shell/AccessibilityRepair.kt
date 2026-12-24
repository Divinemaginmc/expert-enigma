package com.wangzan101.vexia_zovex.core.device.shell

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** App 看到的 Vexia Zovex Accessibility service:系统列表里有None它([enabled]),Server实例是否连着([connected])。 */
data class A11yObservation(val enabled: Boolean, val connected: Boolean) {
    /**
     * Server没在运行,就要修:不管是系统里开着却没绑定(进程被杀后系统当它崩溃了),
     * 还是被从系统列表里拿掉了(强行Stop时系统会这样做)。User要关掉就关「替我Turn on accessibility」。
     */
    val stuck: Boolean get() = !connected
}

/** Automatic重启Accessibility service进行到哪一步:要用Server的一方据此决定多等一会儿还是马UpDiscard。 */
enum class RepairPhase {
    /** None要修的(Server连着", "User在 Vexia Zovex 里关掉了替我Open", "助手不在", "试过两次Discard了)。 */
    Idle,
    /** 卡住了,先等一会儿看系统自己会不会连Up。 */
    Pending,
    /** 正在去掉再加回", "等Server连Up。 */
    Repairing,
}

/**
 * Up一次Automatic重启Accessibility service的结果(只记在内存里,给Settings页", "自检和DiagnosticsSpeak一句)。
 * [error] 是Failed时Last一次写系统SettingsError的原因;命令都OK", "只是Server没连Up时为 null。
 */
data class RepairOutcome(val restarted: Boolean, val atMillis: Long, val attempts: Int, val error: String? = null)

/**
 * Vexia Zovex 的Accessibility service没在运行时Turn on for me:Built-in helper在运行时,用它把 Vexia Zovex 的Server写回系统列表
 * ([RecoveryPermissions.restartAccessibility]:列表里有就去掉再加回让系统Link again,None就直接加Up)。
 * App 自己有修Change系统Settings的Grant时([direct])直接写,None等助手(Wireless debugging is off也能修)。
 * 只看三路Status:Server([A11yObservation])", "Built-in helper和User是否已解锁;任一变化都重New判断,不轮询。
 *
 * - 只要没在运行就修;User在 Vexia Zovex 里关掉了「替我Turn on accessibility」", "or在系统Settings里亲手关掉了 Vexia Zovex 的Server([userOff])才不管。
 *   亲手关掉是看得出来的:Vexia Zovex 开着时看着它从系统列表里没了,过了 [GRACE_MS] 还没回来。强行Stop时进程先被杀,
 *   看不到这一Down,Down次启动照旧当被拿掉来修;自己去掉再加回只停一两秒,也不会被当成亲手关掉。User再Open(系统Settings里or Vexia Zovex 的修复按钮)就清掉。
 * - 开机后User还没解锁过一次时(Credentials加密的存储还没解开),Not supported直接启动的Server本来就绑不Up:这时不修,
 *   等User解锁([watch] 的 unlocked 变为 true)后再判断一次,该修照样修。
 * - 刚卡住时先等 [GRACE_MS]:进程刚起来时系统通常马Up会连Up,不必动手。
 * - 每次卡住最多试 [MAX_ATTEMPTS] 次,Interval逐次拉长;还是没连Up就Stop,留给界面Up手动处理的Notes。
 *   Server连Up了才算这一次过去,之后再断开重New计数。
 */
class AccessibilityRepair(
    private val restart: suspend (gapMs: Long) -> PermissionResult,
    private val consent: () -> RecoveryConsent,
    /** App 自己就能写系统Settings(拿到了修Change系统Settings的Grant)时为 true:这时None等Built-in helper。 */
    private val direct: () -> Boolean = { false },
    /** User亲手在系统Settings里关掉了 Vexia Zovex 的Server(要跨进程记着:关掉后 Vexia Zovex 被杀再起来也不能写回)。 */
    private val userOff: UserOffStore = UserOffStore.InMemory(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** 记「User亲手关掉了」;App 存在Preferences里,Test用内存的。 */
    interface UserOffStore {
        var value: Boolean

        class InMemory(override var value: Boolean = false) : UserOffStore
    }

    private val _last = MutableStateFlow<RepairOutcome?>(null)
    val last: StateFlow<RepairOutcome?> = _last.asStateFlow()

    private val _phase = MutableStateFlow(RepairPhase.Idle)
    val phase: StateFlow<RepairPhase> = _phase.asStateFlow()

    private enum class Result { Restored, GaveUp, Interrupted }

    private data class WatchInputs(
        val service: A11yObservation,
        val helper: BuiltinShellStatus,
        val unlocked: Boolean,
    )

    /**
     * 一直看着,直到被Cancel。修的过程MediumStatus的变化(Package括自己去掉又加回)按最New的一份再判断一次。
     * [unlocked] 是开机后User解锁过None;没解锁时不修,解锁时它的变化让这里再判断一次。
     */
    suspend fun watch(
        service: StateFlow<A11yObservation>,
        helper: StateFlow<BuiltinShellStatus>,
        unlocked: StateFlow<Boolean> = MutableStateFlow(true),
    ) {
        var exhausted = false
        var wasEnabled: Boolean? = null
        // 这个进程亲眼看到它从列表里没了(可能是User在系统Settings里关掉的);回到列表才清掉。
        // 没了和断开常常分两次到,要一直记着,不能只看相邻两次
        var removedWhileWatching = false
        combine(service, helper, unlocked, ::WatchInputs).conflate().collect { (s, h, u) ->
            if (wasEnabled == true && !s.enabled) removedWhileWatching = true
            if (s.enabled) removedWhileWatching = false
            wasEnabled = s.enabled
            if (s.enabled && userOff.value) userOff.value = false
            if (s.connected) {
                exhausted = false
                return@collect
            }
            if (exhausted || !eligible(s, h, u)) return@collect
            try {
                _phase.value = RepairPhase.Pending
                delay(GRACE_MS)
                // 之前看到没了", "or等的这段Time里没了(先断开", "后出列表),过了WaitTime还没回来:当亲手关掉,Remember来不再写回
                if ((removedWhileWatching || s.enabled) && !service.value.enabled) {
                    userOff.value = true
                    return@collect
                }
                if (!eligible(service.value, helper.value, unlocked.value)) return@collect
                _phase.value = RepairPhase.Repairing
                exhausted = repair(service, helper, unlocked) == Result.GaveUp
            } finally {
                _phase.value = RepairPhase.Idle
            }
        }
    }

    private fun eligible(s: A11yObservation, h: BuiltinShellStatus, unlocked: Boolean) =
        s.stuck && unlocked &&
            (direct() || h == BuiltinShellStatus.Running) && consent().wants(RecoveryCapability.Accessibility) && !userOff.value

    private suspend fun repair(
        service: StateFlow<A11yObservation>,
        helper: StateFlow<BuiltinShellStatus>,
        unlocked: StateFlow<Boolean>,
    ): Result {
        var error: String? = null
        for (attempt in 1..MAX_ATTEMPTS) {
            if (attempt > 1) {
                delay(BACKOFF_MS * (attempt - 1))
                val s = service.value
                if (s.connected) return Result.Restored.also { record(true, attempt - 1) }
                if (!eligible(s, helper.value, unlocked.value)) return Result.Interrupted
            }
            val result = restart(GAP_MS * attempt)
            error = (result as? PermissionResult.Failed)?.detail
            if (result == PermissionResult.Done &&
                withTimeoutOrNull(CONNECT_TIMEOUT_MS) { service.first { it.connected } } != null
            ) {
                return Result.Restored.also { record(true, attempt) }
            }
        }
        record(false, MAX_ATTEMPTS, error)
        return Result.GaveUp
    }

    private fun record(restarted: Boolean, attempts: Int, error: String? = null) {
        _last.value = RepairOutcome(restarted, now(), attempts, error)
    }

    companion object {
        const val GRACE_MS = 3_000L
        const val MAX_ATTEMPTS = 2
        /** 去掉和加回之间的停顿,逐次拉长(1 秒", "2 秒):两次写入挨得太近,系统可能只看到Last的列表。 */
        const val GAP_MS = 1_000L
        const val BACKOFF_MS = 5_000L
        const val CONNECT_TIMEOUT_MS = 8_000L
        /** 从卡住到Discard最长要多久:先等一会儿,两次去掉再加回", "各等连Up,Medium间退避一次,再留些跑命令的余量。 */
        const val WORST_CASE_MS = GRACE_MS + MAX_ATTEMPTS * CONNECT_TIMEOUT_MS + GAP_MS * 3 + BACKOFF_MS + 2_000L

        /**
         * 要用Accessibility service时等它:先照常等 [baseMs];还没连Up", "但正要修or正在修([phase] 不是 Idle),
         * 就接着等到连Upor修的那一边Stop(修OK了Server已经连着,Discard了Back null),总共不超过 [capMs]。
         * None要修的就和以前一样,[baseMs] 到了Back null。
         */
        suspend fun <T : Any> awaitService(
            service: StateFlow<T?>,
            phase: StateFlow<RepairPhase>,
            baseMs: Long,
            capMs: Long = WORST_CASE_MS,
        ): T? {
            withTimeoutOrNull(baseMs) { service.filterNotNull().first() }?.let { return it }
            if (phase.value == RepairPhase.Idle) return service.value
            return withTimeoutOrNull((capMs - baseMs).coerceAtLeast(0)) {
                combine(service, phase, ::Pair).first { (s, p) -> s != null || p == RepairPhase.Idle }.first
            }
        }
    }
}

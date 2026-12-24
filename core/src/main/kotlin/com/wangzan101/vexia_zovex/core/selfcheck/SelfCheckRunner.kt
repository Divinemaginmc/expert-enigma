package com.wangzan101.vexia_zovex.core.selfcheck

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 一次自检此刻的Look:[results] 按 [SelfCheck] 的顺序,每项一条。 */
data class SelfCheckState(
    val phase: Phase = Phase.Idle,
    val results: List<CheckResult> = SelfCheck.entries.map { CheckResult(it) },
    val facts: DeviceFacts? = null,
    val elapsedMs: Long = 0,
) {
    enum class Phase { Idle, Running, Done, Cancelled }

    fun of(check: SelfCheck): CheckResult = results[check.ordinal]

    /** 跑完orCancel了:可以出Report。 */
    val ended: Boolean get() = phase == Phase.Done || phase == Phase.Cancelled
}

/**
 * 按 [SelfCheck] 的依赖并行跑完每一项:互不依赖的项同时跑(Built-in browser", "Sandbox和Virtual display那一串一起走),
 * 共用同一块Virtual display的动作与观察按先后顺序来(见 [SelfCheck.after])。先要过的没过就Skipped并写明缺哪一项;
 * 每项有自己的时限,整次还有总时限 [budgetMs],每项From时剩多少用多少,Time用完的余Down项记为Skipped。
 * Error按Error记,不Interrupt后面的项。不论跑完", "Error还是被Cancel,Last都调 [SelfCheckPort.release]。
 * [state] 随时给出进度,界面照着画。一个实例只跑一次。
 */
class SelfCheckRunner(
    private val port: SelfCheckPort,
    private val now: () -> Long = System::currentTimeMillis,
    private val budgetMs: Long = TOTAL_BUDGET_MS,
) {
    private val _state = MutableStateFlow(SelfCheckState())
    val state: StateFlow<SelfCheckState> = _state.asStateFlow()

    suspend fun run(): SelfCheckState {
        val start = now()
        _state.value = SelfCheckState(SelfCheckState.Phase.Running)
        try {
            coroutineScope {
                // 每项跑完(Pass", "Error", "Skippedor被Cancel)就 complete,等它的项再From
                val done = SelfCheck.entries.associateWith { CompletableDeferred<Unit>() }
                for (c in SelfCheck.entries) launch {
                    try {
                        step(c, start, done)
                    } finally {
                        done.getValue(c).complete(Unit)
                    }
                }
            }
            finish(SelfCheckState.Phase.Done, start)
        } catch (e: CancellationException) {
            finish(SelfCheckState.Phase.Cancelled, start)
            throw e
        } finally {
            withContext(NonCancellable) { runCatching { port.release() } }
        }
        return _state.value
    }

    private suspend fun step(c: SelfCheck, start: Long, done: Map<SelfCheck, CompletableDeferred<Unit>>) {
        // 先等依赖项和只排先后的项都跑完;Cancel时这里会抛出,由 run() 统一收尾
        for (d in c.needs) done.getValue(d).await()
        for (d in c.after) done.getValue(d).await()
        val results = _state.value.results
        c.needs.firstOrNull { !results[it.ordinal].status.passed }?.let { blocker ->
            set(CheckResult(c, CheckStatus.Skipped, "needs ${blocker.key} (${results[blocker.ordinal].status.name.lowercase()})", blockedBy = blocker))
            return
        }
        val t0 = now()
        val left = budgetMs - (t0 - start)
        if (left <= 0) {
            set(CheckResult(c, CheckStatus.Skipped, "out of time", Advice.OutOfTime))
            return
        }
        set(CheckResult(c, CheckStatus.Running))
        val limit = minOf(c.timeoutMs, left)
        val outcome = try {
            withTimeoutOrNull(limit) { if (c == SelfCheck.DEVICE) device() else port.check(c) }
                ?: CheckOutcome.fail("timed out after ${seconds(limit)} s", Advice.TimedOut)
        } catch (e: TimeoutCancellationException) {
            // Port里自己的时限到了(不是这次自检被Cancel)
            CheckOutcome.fail("timed out inside the check", Advice.TimedOut)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CheckOutcome.fail("error: ${e.javaClass.simpleName}", Advice.Error)
        }
        set(CheckResult(c, outcome.status, outcome.detail, outcome.advice, durationMs = now() - t0))
        _state.update { it.copy(elapsedMs = now() - start) }
    }

    private suspend fun device(): CheckOutcome {
        val f = port.facts()
        _state.update { it.copy(facts = f) }
        return judgeDevice(f)
    }

    private fun set(r: CheckResult) {
        _state.update { s -> s.copy(results = s.results.map { if (it.check == r.check) r else it }) }
    }

    /** Until:还没Conclusion的(Cancel时正在跑的和后面的)都记为Skipped。 */
    private fun finish(phase: SelfCheckState.Phase, start: Long) {
        _state.update { s ->
            s.copy(
                phase = phase,
                elapsedMs = now() - start,
                results = s.results.map { if (it.status.final) it else CheckResult(it.check, CheckStatus.Skipped, "cancelled", Advice.Cancelled) },
            )
        }
    }

    companion object {
        /** 整次自检的总时限:各项的时限加起来比这长,Works情况Down远用不完。 */
        const val TOTAL_BUDGET_MS = 90_000L

        private fun seconds(ms: Long) = (ms + 999) / 1000

        /**
         * 「Device」这一项:安卓 12 以DownPhone control用不了;这个环境None能起助手的路也用不了;
         * NoneWireless debugging只能Start from a computer,算Partial。
         */
        fun judgeDevice(f: DeviceFacts): CheckOutcome {
            val detail = "Android ${f.androidRelease} (SDK ${f.sdk}), ${f.abis.firstOrNull() ?: "unknown ABI"}" +
                ", wireless debugging ${when (f.wirelessDebugging) { true -> "present"; false -> "missing"; null -> "unknown" }}"
            return when {
                f.sdk < DeviceFacts.MIN_PHONE_SDK -> CheckOutcome.fail("$detail; phone control needs Android 12+", Advice.PhoneTooOld)
                f.phoneControlUnavailable -> CheckOutcome.fail(
                    "$detail, developer options page missing; phone control unavailable in this environment", Advice.PhoneControlUnavailable,
                )
                f.wirelessDebugging == false -> CheckOutcome.partial(detail, Advice.NoWirelessDebugging)
                else -> CheckOutcome.pass(detail)
            }
        }
    }
}

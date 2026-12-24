package com.wangzan101.vexia_zovex.core.device.shell

import kotlinx.coroutines.delay

/** 判断要不要重起助手时看的几样东西。 */
data class RecoveryInputs(
    /** 本机存着Pairing钥匙。 */
    val paired: Boolean,
    /** 系统的Wireless debugging开关;有的Phone读不到,为 null。 */
    val wirelessDebugging: Boolean?,
    val status: BuiltinShellStatus,
)

enum class StopReason {
    NotPaired,
    /** Wireless debugging is off:等它Open时再来(由监Listen开关的一方重New触发)。 */
    WirelessDebuggingOff,
    /** Error的类别要User出手(Pair again", "连 Wi-Fi),Retry没用。 */
    NeedsUser,
    OutOfAttempts,
}

sealed interface RecoveryDecision {
    data object Healthy : RecoveryDecision
    /** 等 [delayMs] 后用Paired的钥匙重连一次。 */
    data class Try(val delayMs: Long) : RecoveryDecision
    /** 别人正在连:等 [delayMs] 再看,不叠一次重连。 */
    data class Wait(val delayMs: Long) : RecoveryDecision
    data class Stop(val reason: StopReason) : RecoveryDecision
}

data class RecoveryOutcome(val recovered: Boolean, val attempts: Int, val stoppedBecause: StopReason?)

/**
 * 助手不在时什么时候重起", "隔多久", "试几次。拔 USB", "adbd 重启会带走所有 shell 身份的进程,
 * 所以不区分「怎么没的」:只要Pairing还在", "Wireless debugging没被确认关掉", "Error不需要User出手,就按退避重连。
 * 信任网络与否读不到,一律先试,Error由Connection结果Talk。
 */
object RecoveryPolicy {
    const val MAX_ATTEMPTS = 5
    const val BASE_DELAY_MS = 2_000L
    const val MAX_DELAY_MS = 30_000L

    /** 第一次马Up试,之后 2", "4", "8", "16 秒……封顶 30 秒。 */
    fun backoffMs(attempt: Int): Long =
        if (attempt <= 0) 0L else (BASE_DELAY_MS shl (attempt - 1).coerceAtMost(20)).coerceAtMost(MAX_DELAY_MS)

    fun decide(inputs: RecoveryInputs, attempts: Int): RecoveryDecision {
        val s = inputs.status
        return when {
            s == BuiltinShellStatus.Running -> RecoveryDecision.Healthy
            !inputs.paired || s == BuiltinShellStatus.NotPaired -> RecoveryDecision.Stop(StopReason.NotPaired)
            inputs.wirelessDebugging == false -> RecoveryDecision.Stop(StopReason.WirelessDebuggingOff)
            s is BuiltinShellStatus.Failed && needsUser(s.reason) -> RecoveryDecision.Stop(StopReason.NeedsUser)
            attempts >= MAX_ATTEMPTS -> RecoveryDecision.Stop(StopReason.OutOfAttempts)
            s == BuiltinShellStatus.Connecting -> RecoveryDecision.Wait(backoffMs(attempts).coerceAtLeast(BASE_DELAY_MS))
            else -> RecoveryDecision.Try(backoffMs(attempts))
        }
    }

    private fun needsUser(f: BuiltinShellFailure) = f.defaultFix != BuiltinShellFix.Retry

    /**
     * 按 [decide] 一直试到Restoreor该停。[attempt] 是一次重连(真实现里是 `BuiltinShellControl.retry()`,
     * 它不抛异常,结果写进Status);[inputs] 每轮重New读。
     */
    suspend fun recover(
        inputs: suspend () -> RecoveryInputs,
        attempt: suspend () -> Unit,
        sleep: suspend (Long) -> Unit = { delay(it) },
    ): RecoveryOutcome {
        var attempts = 0
        while (true) {
            when (val d = decide(inputs(), attempts)) {
                RecoveryDecision.Healthy -> return RecoveryOutcome(recovered = true, attempts = attempts, stoppedBecause = null)
                is RecoveryDecision.Stop -> return RecoveryOutcome(recovered = false, attempts = attempts, stoppedBecause = d.reason)
                is RecoveryDecision.Wait -> { sleep(d.delayMs); attempts++ }
                is RecoveryDecision.Try -> { sleep(d.delayMs); attempt(); attempts++ }
            }
        }
    }
}

/** 开机时「重启后AutomaticRestore」要不要动手:看它是否已经Worked(DefaultOpen", "补Up过的也算),不看User有None拨过开关。 */
object BootRestore {
    const val MIN_SDK = 31

    enum class Gate { Act, Skip, PermissionMissing }

    fun gate(sdkInt: Int, consent: RecoveryConsent, holdsPermission: Boolean): Gate = when {
        sdkInt < MIN_SDK || !consent.isApplied(RecoveryCapability.RestoreAfterReboot) -> Gate.Skip
        !holdsPermission -> Gate.PermissionMissing
        else -> Gate.Act
    }
}

/** Up一次开机AutomaticRestore的结果,给Settings页如实Show。 */
enum class RestoreOutcome {
    Restored,
    /** 这一项Open过,但修Change系统Settings的Grant已经不在。 */
    PermissionMissing,
    /** 写Wireless debugging开关被系统Refuseor写了不Worked:This phoneNot supported开机Turn on for me。 */
    SettingUnavailable,
    /** 开关Open了,但没能连Up(比如不在信任的 Wi-Fi Up)。 */
    NotRecovered,
}

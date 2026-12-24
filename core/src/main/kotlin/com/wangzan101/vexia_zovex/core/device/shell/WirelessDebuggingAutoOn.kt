package com.wangzan101.vexia_zovex.core.device.shell

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 替UserTurn on Wireless debuggingStop来的原因;Stop后要等Use了 Wi-Fi", "User亲手Open过", "点了Retryor助手起来了才再写。 */
enum class AutoOnBlock {
    /** 写了Open,系统马Up又拨回关着:这个 Wi-Fi 还没被AllowWireless debugging(系统同时会问User要不要Allow)。 */
    NotAllowedHere,
    /** 系统不让写(写入抛异常orBackError)。 */
    Refused,
    /** 连着替UserOpen了 [WirelessDebuggingAutoOn.MAX_WRITES] 次,助手还是没起来。 */
    GaveUp,
}

/** 此刻要不要替UserTurn on Wireless debugging。 */
sealed interface AutoOnGate {
    data object Act : AutoOnGate
    /** 离Up一次写太近:等 [ms] 再来。 */
    data class Wait(val ms: Long) : AutoOnGate
    data class Skip(val reason: AutoOnSkip) : AutoOnGate
}

enum class AutoOnSkip {
    /** User在 Vexia Zovex 里关掉了「AutomaticTurn on Wireless debugging」。 */
    Declined,
    /** Vexia Zovex None修Change系统Settings的Grant。 */
    NoPermission,
    /** Not on this phoneWireless debugging(华为 EMUI/HarmonyOS 删了入口,写也开不了)。 */
    Unsupported,
    /** 没连 Wi-Fi:系统不会在None Wi-Fi 时Turn on Wireless debugging(写了也会被拨回)。 */
    NoWifi,
    /** 已经Stop了,见 [AutoOnBlock]。 */
    Blocked,
}

/**
 * Built-in helper要启动", "Wireless debugging却关着时,替User把它Open(只开不关)。助手一旦起来就不再需要Wireless debugging,
 * 但重New启动它(重启Phone后", "Vexia Zovex Update后", "助手没了)要靠Wireless debugging;而安卓原版在 Wi-Fi 断开时", "重启后都会把它关掉。
 *
 * 只在User没关掉「AutomaticTurn on Wireless debugging」", "Vexia Zovex 自己拿着修Change系统Settings的Grant", "连着 Wi-Fi 时写。
 * 要助手启动时助手当然不在,经PairedConnection跑命令又要先有Wireless debugging,所以只有 App 直接写这一条路;做不到就不动,界面照旧给手动Open的办法。
 *
 * 依赖的安卓原版行为(AdbDebuggingManager 对 `adb_wifi_enabled` 的处理):
 * - Settings被写成 1 后,系统检查Current Wi-Fi:没连 Wi-Fi 就马Up写回 0;
 *   这个网络(按 BSSID)不在「始终Allow」名单里,也马Up写回 0,同时弹框问User「Allow在此网络UpUseWireless debugging吗」(可勾「始终Allow」)。
 *   User点了Allow,系统自己再写回 1 并Open;Refuse就一直关着。
 * - 网络在名单里:保持 1,随后起Wireless debuggingServer(Port由Connection那一步照常去找)。
 * 所以写完后看 [settleMs]:这段Time里读到关着就当这个 Wi-Fi 还没被Allow,Stop([AutoOnBlock.NotAllowedHere]),
 * 不再反复写(每写一次系统就弹一次框),直到Use了 Wi-Fi", "User亲手Open", "点了Retryor助手起来了([reset])。
 * 有的系统对这一项另有处理(写入被拒", "写了不Worked),一样Stop,不钻各家的实现。
 * 写之间按 [gapAfter] 拉开Interval;连着写了 [MAX_WRITES] 次助手都没起来也Stop。
 */
class WirelessDebuggingAutoOn(
    /** User要不要这一项(没在 Vexia Zovex 里关掉「AutomaticTurn on Wireless debugging」)。 */
    private val wants: () -> Boolean,
    /** Vexia Zovex 自己拿着修Change系统Settings的Grant。 */
    private val canWrite: () -> Boolean,
    /** 系统的Wireless debugging开关;读不到为 null。 */
    private val read: () -> Boolean?,
    /** 把Wireless debugging开关写成Open;系统不让写时Back false or抛异常。 */
    private val write: () -> Boolean,
    /** This phone有NoneWireless debugging(见 [WirelessDebuggingAvailability])。 */
    private val usable: () -> Boolean = { true },
    private val now: () -> Long = System::currentTimeMillis,
    private val settleMs: Long = SETTLE_MS,
    private val pollMs: Long = POLL_MS,
) {
    private val _blocked = MutableStateFlow<AutoOnBlock?>(null)
    /** Stop来的原因;没Stop为 null。给Settings页和StatusSpeak一句。 */
    val blocked: StateFlow<AutoOnBlock?> = _blocked.asStateFlow()

    /** [AutoOnBlock.Refused] 时系统给的原因(写入抛出的异常);None为 null。在 [blocked] 变化之前写OK。 */
    @Volatile var refusal: String? = null
        private set

    /** 正在写", "等系统处理:这段Time里开关的变化由这里判断,别人不要跟着动。 */
    @Volatile var writing = false
        private set

    private var writes = 0
    private var lastWriteAt = 0L

    @Synchronized
    fun gate(wifi: Boolean): AutoOnGate {
        if (_blocked.value == null && writes >= MAX_WRITES) _blocked.value = AutoOnBlock.GaveUp
        return decide(wants(), canWrite(), wifi, _blocked.value, writes, now() - lastWriteAt, usable())
    }

    /** 写Open并等系统处理完。开关保持OpenBack true;被拒or被拨回Back false,并Remember原因Stop。 */
    suspend fun turnOn(): Boolean {
        synchronized(this) {
            writing = true
            writes++
            lastWriteAt = now()
        }
        try {
            val written = runCatching(write)
            val accepted = written.getOrDefault(false)
            if (!accepted) refusal = written.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
            if (!accepted || read() == false) return false.also { block(if (accepted) AutoOnBlock.NotAllowedHere else AutoOnBlock.Refused) }
            var waited = 0L
            while (waited < settleMs) {
                delay(pollMs)
                waited += pollMs
                if (read() == false) return false.also { block(AutoOnBlock.NotAllowedHere) }
            }
            return true
        } finally {
            writing = false
        }
    }

    /** Use了 Wi-Fi", "User亲手Open了Wireless debuggingor点了Retry", "助手起来了:从头算。 */
    @Synchronized
    fun reset() {
        writes = 0
        lastWriteAt = 0L
        refusal = null
        _blocked.value = null
    }

    private fun block(reason: AutoOnBlock) {
        _blocked.value = reason
    }

    companion object {
        /** 写完后看多久有None被系统拨回去;原版是收到Settings变化后马Up处理,几百毫秒内就会拨回。 */
        const val SETTLE_MS = 3_000L
        const val POLL_MS = 250L
        const val MAX_WRITES = 3
        const val BASE_GAP_MS = 10_000L
        const val MAX_GAP_MS = 5 * 60_000L

        /** 写过 [writes] 次之后,Down一次至少隔多久:第一次不等,之后 10 秒", "20 秒……封顶 5 分钟。 */
        fun gapAfter(writes: Int): Long =
            if (writes <= 0) 0L else (BASE_GAP_MS shl (writes - 1).coerceAtMost(20)).coerceAtMost(MAX_GAP_MS)

        fun decide(wants: Boolean, canWrite: Boolean, wifi: Boolean, blocked: AutoOnBlock?, writes: Int, sinceLastMs: Long, usable: Boolean = true): AutoOnGate {
            if (!wants) return AutoOnGate.Skip(AutoOnSkip.Declined)
            if (!canWrite) return AutoOnGate.Skip(AutoOnSkip.NoPermission)
            if (!usable) return AutoOnGate.Skip(AutoOnSkip.Unsupported)
            if (blocked != null || writes >= MAX_WRITES) return AutoOnGate.Skip(AutoOnSkip.Blocked)
            if (!wifi) return AutoOnGate.Skip(AutoOnSkip.NoWifi)
            val gap = gapAfter(writes)
            return if (sinceLastMs < gap) AutoOnGate.Wait(gap - sinceLastMs) else AutoOnGate.Act
        }
    }
}

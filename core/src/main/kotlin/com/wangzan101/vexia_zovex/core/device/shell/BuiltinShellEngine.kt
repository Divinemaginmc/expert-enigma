package com.wangzan101.vexia_zovex.core.device.shell

import com.wangzan101.vexia_zovex.core.device.adb.AdbConnectionException
import com.wangzan101.vexia_zovex.core.device.adb.AdbKeyUnreadableException
import com.wangzan101.vexia_zovex.core.device.adb.AdbPairingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 引擎要的平台Capabilities。阻塞Calls都在 IO 调度器Up执行。 */
interface BuiltinShellPlatform {
    fun paired(): Boolean
    fun setPaired(paired: Boolean)
    /** Wireless debugging开关;读不到为 null(不拦着往Down走)。 */
    fun wirelessDebugging(): Boolean?
    fun wifiConnected(): Boolean
    suspend fun findPairingPorts(timeoutMs: Long): List<Int>
    /** Pair with a code;Error抛 [AdbPairingException]。 */
    fun pair(port: Int, code: String)
    /** 连本机 adbd 并起助手(不等交接);Error抛 [AdbConnectionException],存着的钥匙读不出抛 [AdbKeyUnreadableException]。 */
    suspend fun launchHelper()
    /** 让正在跑的助手撤掉Change动并退出;None就什么都不做。 */
    fun stopHelper()
    /** 删掉Pairing钥匙和交API type令;「用 root 启动」也一并关掉(解除Pairing就是StopPhone control,看门狗不再经 su 把助手起回来)。 */
    fun forget()
    /** Not paired时收Down过助手(是ComputerVia USB 起的):它停了要告诉User怎么再起,而不是当作从没Settings过。持久化。 */
    fun usbStarted(): Boolean
    fun setUsbStarted(on: Boolean)
    /** 「用 root 启动」此刻能不能用(User的开关", "有None su", "su Up一次的答复);DefaultNone这条路。 */
    fun rootStart(): RootStart = RootStart.Off
    /**
     * 经 su 以 shell 身份起助手(不等交接),Back su 的答复:[SuAnswer.Granted] 时助手已在起,交接由引擎等;
     * PhoneUp找不到 su 了为 null。Error抛异常(当作原因不明)。
     */
    suspend fun launchHelperAsRoot(): SuAnswer? = null
    /** Remember su 的答复,持久化;null 是忘掉Up一次的Refuse(User点了Retry)。 */
    fun setRootAnswer(answer: SuAnswer?) {}
    /** User明确点了 Root Error后的Retry。Back true 表示平台已发起异步Grant,Done后会Notifications引擎。 */
    fun requestRootStart(): Boolean = false
    /** 此刻 Shizuku 的安装", "运行和GrantStatus;DefaultUnavailable。 */
    fun shizukuState(): ShizukuPlatformState = ShizukuPlatformState.Unavailable
    /** 经 Shizuku 调起助手(不等交接);OKBack null,ErrorBack具体原因。 */
    suspend fun launchHelperViaShizuku(): BuiltinShellFailure? = BuiltinShellFailure.ShizukuNotRunning
    /** 本机 `adb tcpip` PortUp Vexia Zovex 的钥匙被信任过(User点过「Allow USB debugging」):Port开着时 Vexia Zovex 能自己起助手。持久化。 */
    fun localPortAuthorized(): Boolean = false
    fun setLocalPortAuthorized(on: Boolean) {}
    /** 经本机 `adb tcpip` Port起助手(不等交接);Error抛 [AdbConnectionException]。 */
    suspend fun launchHelperViaLocalPort() {
        throw AdbConnectionException(AdbConnectionException.Reason.CONNECT_FAILED, "no local adb port")
    }
    /**
     * 本机 `adb tcpip` Port开着时,让它记住 Vexia Zovex 的钥匙:Phone会弹「Allow USB debugging吗」。
     * 认了Back true;Port没开or没人AllowBack false。
     */
    suspend fun authorizeLocalPort(): Boolean = false
}

/** 看门狗重起助手的Interval:第 n 次Error后等 base·2^(n-1),封顶 [maxMs];连续Error [maxAttempts] 次后Stop等人or等开关变化。 */
data class Backoff(val baseMs: Long = 2_000, val maxMs: Long = 60_000, val maxAttempts: Int = 5) {
    fun delayAfter(failures: Int): Long? {
        if (failures >= maxAttempts) return null
        return (baseMs shl (failures - 1).coerceIn(0, 20)).coerceAtMost(maxMs)
    }
}

object BuiltinShellFailures {
    fun ofPairing(reason: AdbPairingException.Reason) = when (reason) {
        AdbPairingException.Reason.WRONG_CODE -> BuiltinShellFailure.WrongCode
        // 所有PairingPort都连不Up:Pairing窗口可能已经关了(Port随窗口一起消失)
        AdbPairingException.Reason.CONNECT_FAILED -> BuiltinShellFailure.PairingWindowClosed
        AdbPairingException.Reason.TLS_FAILED, AdbPairingException.Reason.PROTOCOL -> BuiltinShellFailure.Unknown
        AdbPairingException.Reason.NOT_LOCAL -> BuiltinShellFailure.NotLocal
    }

    fun ofConnection(reason: AdbConnectionException.Reason) = when (reason) {
        AdbConnectionException.Reason.UNAUTHORIZED -> BuiltinShellFailure.AuthorizationRevoked
        AdbConnectionException.Reason.NOT_LOCAL -> BuiltinShellFailure.NotLocal
        AdbConnectionException.Reason.CONNECT_FAILED,
        AdbConnectionException.Reason.TLS_FAILED,
        AdbConnectionException.Reason.PROTOCOL -> BuiltinShellFailure.ConnectFailed
    }

    /** 看门狗自己再试有None用:钥匙被Undo", "Address不合法", "没 Wi-Fi", "缺 Shizuku/Grant要等Useror开关变化。 */
    fun retryable(f: BuiltinShellFailure) = f == BuiltinShellFailure.ConnectFailed ||
        f == BuiltinShellFailure.HelperStartFailed || f == BuiltinShellFailure.ShizukuBindFailed ||
        f == BuiltinShellFailure.Unknown
}

/**
 * Built-in helper的Status与看门狗。[helper] 有Value就是助手的 Binder 在手(Running);
 * None时:Vexia Zovex 自己起得来(UserOpen了「用 root 启动」且能用,or配过对)就先等 [graceMs](还活着的助手会在 Vexia Zovex 进程起来后自己交接),
 * 再起一个:先经 su(见 [BuiltinShellPlatform.rootStart]),不行or没Open再经 adbd;Error按 [backoff] Retry。
 * su Refuseor不回话时Remember来,不再自己去问,等User点Retry。
 * 要起助手时Wireless debugging is off,有 [autoOn] 就先替UserOpen(条件和Stop的规矩见 [WirelessDebuggingAutoOn])。
 */
class BuiltinShellEngine(
    private val platform: BuiltinShellPlatform,
    private val helper: StateFlow<Any?>,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val backoff: Backoff = Backoff(),
    private val graceMs: Long = 3_000,
    private val handoffTimeoutMs: Long = 15_000,
    private val discoveryTimeoutMs: Long = 10 * 60_000L,
    private val pairingPortTimeoutMs: Long = 5_000,
    private val autoOn: WirelessDebuggingAutoOn? = null,
) : BuiltinShellControl {
    private val _status = MutableStateFlow(initialStatus())
    override val status: StateFlow<BuiltinShellStatus> = _status.asStateFlow()
    private val _discovery = MutableStateFlow<PairingDiscovery>(PairingDiscovery.Idle)
    override val pairingDiscovery: StateFlow<PairingDiscovery> = _discovery.asStateFlow()

    /** Recent一次PairingorConnection failed的异常类别和Speak明(Diagnostics用,原文未脱敏);连Up后Clear。 */
    @Volatile var lastError: String? = null
        private set

    private val launchLock = Mutex()
    private var failures = 0
    private var retryJob: Job? = null
    private val pairingLock = Mutex()
    private val discoveryLock = Mutex()
    private var discoveryJob: Job? = null
    private var pendingImmediate = false
    private var started = false

    override val paired: Boolean get() = platform.paired()

    override val shizukuStart: Boolean
        get() = platform.shizukuState().ready

    override val restart: HelperRestart get() = when {
        platform.shizukuState().ready || (!platform.paired() && platform.shizukuState().installed) -> HelperRestart.Shizuku
        platform.paired() -> HelperRestart.Wireless
        platform.localPortAuthorized() -> HelperRestart.LocalPort
        platform.usbStarted() -> HelperRestart.UsbCommand
        else -> HelperRestart.None
    }

    override val rootStart: Boolean get() = platform.rootStart() == RootStart.Ready

    /** Vexia Zovex 自己起得来助手:Shizuku 就绪", "su", "Paired的Wireless debuggingorGrant过的本机Port。 */
    private fun selfStart(): Boolean = platform.shizukuState().ready || rootStart || adbStart()

    /** 经 adbd 起得来:配过Wireless debugging,or本机 `adb tcpip` Port认过 Vexia Zovex 的钥匙。 */
    private fun adbStart(): Boolean = platform.paired() || platform.localPortAuthorized()

    /** 只由助手交接的收集协程访问，防止两次交接同时请求Grant。 */
    private var localPortAuthorization: Job? = null

    /**
     * 助手是ComputerVia USB 起的(Not paired", "没Grant过本机Port):命令里顺带Open了本机Port时,趁User就在Phone旁边让它认Down Vexia Zovex 的钥匙,
     * 以后助手停了", "Vexia Zovex Update了,Vexia Zovex 就能自己经这个Port起助手。Port没开就什么都不做。
     */
    private fun askLocalPort() {
        if (localPortAuthorization?.isCompleted == false || platform.paired() || platform.localPortAuthorized()) return
        if (platform.rootStart() != RootStart.Off) return
        localPortAuthorization = scope.launch {
            val ok = runCatching { withContext(io) { platform.authorizeLocalPort() } }.getOrDefault(false)
            if (ok) platform.setLocalPortAuthorized(true)
        }
    }

    private fun initialStatus(): BuiltinShellStatus = when {
        helper.value != null -> BuiltinShellStatus.Running
        selfStart() -> BuiltinShellStatus.Connecting
        // Computer起过的助手可能还活着,等它来交接
        platform.usbStarted() -> BuiltinShellStatus.Connecting
        else -> idleStatus()
    }

    /**
     * Vexia Zovex 自己起不来", "手里也None助手时的Status:未Pairing", "没用 root", "Computer也没起过而装了 Shizuku 时报 Shizuku 缺哪一步;
     * 否则看 root", "Computer启动or未Pairing。
     */
    private fun idleStatus(): BuiltinShellStatus =
        if (!platform.paired() && platform.rootStart() == RootStart.Off && !platform.usbStarted() && platform.shizukuState().installed) {
            BuiltinShellStatus.Failed(platform.shizukuState().failure())
        } else {
            wirelessOrRootIdleStatus()
        }

    private fun wirelessOrRootIdleStatus(): BuiltinShellStatus {
        platform.rootStart().failure?.let { return BuiltinShellStatus.Failed(it) }
        return if (platform.usbStarted()) BuiltinShellStatus.Failed(BuiltinShellFailure.UsbHelperStopped) else BuiltinShellStatus.NotPaired
    }

    /** From看着助手:掉线就重起。只在功能Open时调。 */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        var first = true
        scope.launch {
            helper.collect { h ->
                if (h != null) {
                    synchronized(this@BuiltinShellEngine) { failures = 0; retryJob?.cancel(); pendingImmediate = false }
                    lastError = null
                    autoOn?.reset()
                    // Not paired", "也没用 root or Shizuku 就来了:是ComputerVia USB 起的。Remember来,它停了才知道该怎么Notes
                    if (!platform.paired() && platform.rootStart() == RootStart.Off && !shizukuStart) {
                        platform.setUsbStarted(true)
                        askLocalPort()
                    }
                    _status.value = BuiltinShellStatus.Running
                } else if (!selfStart()) {
                    // App 刚起来时还活着的助手会自己来交接;用着用着断了也可能是正在New codeNew的来交接:
                    // 都先等一会儿再Speak它停了,免得界面一闪「Stopped」
                    if (platform.usbStarted()) {
                        _status.value = BuiltinShellStatus.Connecting
                        schedule(graceMs)
                    } else {
                        _status.value = idleStatus()
                    }
                } else {
                    if (_status.value == BuiltinShellStatus.Running) _status.value = BuiltinShellStatus.Connecting
                    val alreadyImmediate = synchronized(this@BuiltinShellEngine) { pendingImmediate && retryJob?.isActive == true }
                    if (!alreadyImmediate) {
                        schedule(if (first) (if (shizukuStart) 0L else graceMs) else backoff.baseMs)
                    }
                }
                first = false
            }
        }
    }

    /** 有人要用助手却None:没在起", "也没排着Retry就马Up起一次。 */
    fun need() {
        if (helper.value != null || !selfStart()) return
        synchronized(this) { if (retryJob?.isActive == true) return }
        if (launchLock.isLocked) return
        schedule(0)
    }

    /**
     * 「用 root 启动」的开关or su 的答复变了(User在Settings", "Steer页里Open", "关掉", "重NewGrant):助手不在就按New的情况从头再试;
     * Vexia Zovex 自己起不来了就照实ChangeStatus。
     */
    fun rootChanged() {
        if (helper.value != null) return
        synchronized(this) {
            failures = 0
            retryJob?.cancel()
            retryJob = null
            pendingImmediate = false
        }
        if (selfStart()) schedule(0) else _status.value = idleStatus()
    }

    /** Shizuku StatusorGrant变了:有助手就保持运行;否则按NewStatus马Up试or照实ChangeStatus。 */
    fun shizukuChanged() {
        synchronized(this) {
            failures = 0
            retryJob?.cancel()
            retryJob = null
            pendingImmediate = false
        }
        if (helper.value != null) return
        if (selfStart()) schedule(0) else _status.value = idleStatus()
    }

    /**
     * Wireless debugging开关变了:刚Open就从头再试。关掉时只ChangeStatus,不马Up替UserOpen(User可能是亲手关的),等要用助手时再Speak。
     * Vexia Zovex 自己正在写这个开关时不跟着动:系统可能马Up拨回去,由写的那一边判断。
     */
    fun wirelessDebuggingChanged() {
        // 经 su 起助手不看Wireless debugging
        if (helper.value != null || !platform.paired() || rootStart) return
        if (autoOn?.writing == true) return
        if (platform.wirelessDebugging() == false) {
            if (!shizukuStart) _status.value = offStatus()
            return
        }
        autoOn?.reset()
        synchronized(this) { failures = 0 }
        schedule(0)
    }

    /**
     * 连Up了 Wi-Fi:之前卡在「None Wi-Fi」就马Up再试(None能Web);能替UserTurn on Wireless debugging时,
     * 卡在Wireless debugging is off(Package括Previous match网络不Allow)也马Up再试。Use了网络,Previous match网络Up的Refuse不再算数。
     */
    fun wifiAvailable() {
        autoOn?.reset()
        val s = _status.value
        val off = s == BuiltinShellStatus.WirelessDebuggingOff || s == BuiltinShellStatus.Failed(BuiltinShellFailure.WifiNotAllowed)
        if (s != BuiltinShellStatus.Failed(BuiltinShellFailure.NoWifi) && !(autoOn != null && off)) return
        synchronized(this) { failures = 0 }
        schedule(0)
    }

    /** Wireless debugging is off时Show的Status:这个 Wi-Fi Up刚被系统拨回过就照实Speak,否则就是关着。 */
    private fun offStatus(): BuiltinShellStatus =
        if (autoOn?.blocked?.value == AutoOnBlock.NotAllowedHere) BuiltinShellStatus.Failed(BuiltinShellFailure.WifiNotAllowed)
        else BuiltinShellStatus.WirelessDebuggingOff

    /** Wireless debugging is off:能替UserOpen就Open,开着没被拨回Back true 接着连;否则写OKStatusBack false。 */
    private suspend fun turnOnWirelessDebugging(): Boolean {
        val auto = autoOn ?: return false.also { _status.value = offStatus() }
        when (val g = auto.gate(platform.wifiConnected())) {
            AutoOnGate.Act -> {
                _status.value = BuiltinShellStatus.Connecting
                if (withContext(io) { auto.turnOn() }) return true
            }
            // 离Up一次写太近:到时候再来一次
            is AutoOnGate.Wait -> synchronized(this) {
                retryJob = scope.launch {
                    delay(g.ms)
                    launchOnce()
                }
            }
            is AutoOnGate.Skip -> Unit
        }
        _status.value = offStatus()
        return false
    }

    @Synchronized
    private fun schedule(delayMs: Long) {
        pendingImmediate = delayMs == 0L
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(delayMs)
            launchOnce()
        }
    }

    /** 起一次助手。整段持着 [launchLock]。 */
    private suspend fun launchOnce(): Unit = launchLock.withLock { launchSteps() }

    private suspend fun launchSteps() {
        synchronized(this) { pendingImmediate = false }
        if (helper.value != null) return
        // Shizuku 就绪就先走它;不行时还有 root or adbd 就接着往Down走
        if (platform.shizukuState().ready) {
            _status.value = BuiltinShellStatus.Connecting
            val failure = attemptShizuku()
            if (failure == null) {
                lastError = null
                _status.value = BuiltinShellStatus.Running
                return
            }
            if (!rootStart && !adbStart()) {
                failed(failure)
                return
            }
        }
        // 先走 root:NonePairing", "None Wi-Fi;不行时配过对就接着走Wireless debugging
        if (rootStart) {
            _status.value = BuiltinShellStatus.Connecting
            val failure = attemptRoot()
            if (failure == null) {
                lastError = null
                _status.value = BuiltinShellStatus.Running
                return
            }
            if (!adbStart()) {
                failed(failure)
                return
            }
        }
        // 本机 adb tcpip Port:NonePairing", "None Wi-Fi;Port没开(多半是重启过)且Not paired时,让User插线再运行一次命令
        if (platform.localPortAuthorized()) {
            _status.value = BuiltinShellStatus.Connecting
            val failure = attemptLocalPort()
            if (failure == null) {
                lastError = null
                _status.value = BuiltinShellStatus.Running
                return
            }
            if (!platform.paired()) {
                failed(failure)
                return
            }
        }
        if (!platform.paired()) {
            _status.value = idleStatus()
            return
        }
        if (platform.wirelessDebugging() == false && !turnOnWirelessDebugging()) return
        _status.value = BuiltinShellStatus.Connecting
        val failure = attempt()
        if (failure == null) {
            lastError = null
            _status.value = BuiltinShellStatus.Running
            return
        }
        failed(failure)
    }

    /** 报Error;看门狗自己再试有用的按 [backoff] 排Down一次。 */
    private fun failed(failure: BuiltinShellFailure) {
        _status.value = BuiltinShellStatus.Failed(failure)
        val next = synchronized(this) { ++failures }
        if (BuiltinShellFailures.retryable(failure)) backoff.delayAfter(next)?.let { d ->
            synchronized(this) {
                retryJob = scope.launch {
                    delay(d)
                    launchOnce()
                }
            }
        }
    }

    /** 经 Shizuku 起一次助手并等交接。 */
    private suspend fun attemptShizuku(): BuiltinShellFailure? {
        val failure = try {
            withContext(io) { platform.launchHelperViaShizuku() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = describe(e)
            return BuiltinShellFailure.ShizukuBindFailed
        }
        if (failure != null) {
            lastError = "shizuku: ${failure.name}"
            return failure
        }
        if (withTimeoutOrNull(handoffTimeoutMs) { helper.first { it != null } } != null) return null
        runCatching { platform.stopHelper() }
        lastError = "helper handoff timed out (shizuku)"
        return BuiltinShellFailure.ShizukuBindFailed
    }

    /** 经 su 起一次助手并等交接;su 的答复Remember来(Refuse", "不回话之后就不再自己去问)。 */
    private suspend fun attemptRoot(): BuiltinShellFailure? {
        val answer = try {
            withContext(io) { platform.launchHelperAsRoot() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = describe(e)
            return BuiltinShellFailure.Unknown
        } ?: return BuiltinShellFailure.RootUnavailable.also { lastError = "su not found" }
        platform.setRootAnswer(answer)
        return when (answer) {
            SuAnswer.Granted ->
                if (withTimeoutOrNull(handoffTimeoutMs) { helper.first { it != null } } != null) null
                else BuiltinShellFailure.HelperStartFailed.also { lastError = "helper handoff timed out (root)" }
            SuAnswer.Denied -> BuiltinShellFailure.RootDenied.also { lastError = "su denied" }
            SuAnswer.NoAnswer -> BuiltinShellFailure.RootNoAnswer.also { lastError = "su did not answer" }
            SuAnswer.WrongUid -> BuiltinShellFailure.RootNoShellUid.also { lastError = "su cannot switch to the shell uid" }
        }
    }

    /** 经本机 adb tcpip Port起一次助手并等交接。钥匙不被认了(UserUndo了 USB debuggingGrant)就忘掉这条路。 */
    private suspend fun attemptLocalPort(): BuiltinShellFailure? = try {
        withContext(io) { platform.launchHelperViaLocalPort() }
        if (withTimeoutOrNull(handoffTimeoutMs) { helper.first { it != null } } != null) null
        else BuiltinShellFailure.HelperStartFailed.also { lastError = "helper handoff timed out (local port)" }
    } catch (e: CancellationException) {
        throw e
    } catch (e: AdbConnectionException) {
        lastError = "local port: " + describe(e)
        if (e.reason == AdbConnectionException.Reason.UNAUTHORIZED) platform.setLocalPortAuthorized(false)
        if (e.reason == AdbConnectionException.Reason.UNAUTHORIZED || e.reason == AdbConnectionException.Reason.CONNECT_FAILED) {
            BuiltinShellFailure.UsbHelperStopped
        } else {
            BuiltinShellFailures.ofConnection(e.reason)
        }
    } catch (e: Exception) {
        lastError = "local port: " + describe(e)
        BuiltinShellFailure.Unknown
    }

    private suspend fun attempt(): BuiltinShellFailure? = try {
        withContext(io) { platform.launchHelper() }
        if (withTimeoutOrNull(handoffTimeoutMs) { helper.first { it != null } } != null) null
        else BuiltinShellFailure.HelperStartFailed.also { lastError = "helper handoff timed out" }
    } catch (e: CancellationException) {
        throw e
    } catch (e: AdbConnectionException) {
        lastError = describe(e)
        val f = BuiltinShellFailures.ofConnection(e.reason)
        if (f == BuiltinShellFailure.ConnectFailed && !platform.wifiConnected()) BuiltinShellFailure.NoWifi else f
    } catch (e: AdbKeyUnreadableException) {
        lastError = describe(e)
        BuiltinShellFailure.KeyUnreadable
    } catch (e: Exception) {
        lastError = describe(e)
        BuiltinShellFailure.Unknown
    }

    private fun describe(e: Exception): String =
        e.javaClass.simpleName + ((e as? AdbConnectionException)?.reason?.let { "($it)" } ?: (e as? AdbPairingException)?.reason?.let { "($it)" } ?: " ") +
            (e.message?.let { ": " + it.take(200) } ?: " ")

    override fun startDiscovery() {
        synchronized(this) {
            if (pairingLock.isLocked) return
            // Pairing code填错后又回到Pairing这一步(Steer页Refresh", "重开Pairing框):照常重New找,Pairing框重开过Port就Use了;
            // 找到之前先留着刚应答过的Port,Notifications里的Input框不消失,找到New的就Use掉它
            val answered = (_discovery.value as? PairingDiscovery.Found)
                ?.takeIf { _status.value == BuiltinShellStatus.Failed(BuiltinShellFailure.WrongCode) }
            // 还在找也重NewFrom:User又回到Pairing这件事Up了,找的时限从Now算
            discoveryJob?.cancel()
            if (answered == null) _discovery.value = PairingDiscovery.Searching
            discoveryJob = scope.launch {
                val ports = findPairingPorts(discoveryTimeoutMs)
                synchronized(this@BuiltinShellEngine) {
                    ensureActive()
                    _discovery.value = ports.firstOrNull()?.let { PairingDiscovery.Found(it, ports.drop(1)) }
                        ?: answered ?: PairingDiscovery.Idle
                }
            }
        }
    }

    // 等Up一次搜寻注销系统监Listen后再查,Package括Pairing时Cancel的Background搜寻。
    private suspend fun findPairingPorts(timeoutMs: Long): List<Int> = discoveryLock.withLock {
        withContext(io) { platform.findPairingPorts(timeoutMs) }
    }

    override fun stopDiscovery() {
        synchronized(this) {
            discoveryJob?.cancel()
            discoveryJob = null
            _discovery.value = PairingDiscovery.Idle
        }
    }

    override suspend fun startPairing(code: String, port: Int?) {
        if (!pairingLock.tryLock()) return
        try {
            val previousStatus = _status.getAndUpdate { BuiltinShellStatus.Connecting }
            val candidates = synchronized(this) {
                val found = _discovery.value as? PairingDiscovery.Found
                stopDiscovery()
                listOfNotNull(port, found?.port) + found?.otherPorts.orEmpty()
            }
            try {
                pairWithFallback(code, candidates)
            } catch (e: CancellationException) {
                _status.compareAndSet(BuiltinShellStatus.Connecting, previousStatus)
                throw e
            } catch (e: Exception) {
                val wrongCode = e as? WrongCodeAtPort
                val error = wrongCode?.error ?: e
                lastError = describe(error)
                val failure = (error as? AdbPairingException)?.let { BuiltinShellFailures.ofPairing(it.reason) }
                    ?: BuiltinShellFailure.Unknown
                synchronized(this) {
                    if (wrongCode != null) _discovery.value = PairingDiscovery.Found(wrongCode.port)
                    _status.value = BuiltinShellStatus.Failed(failure)
                }
                return
            }
            platform.setPaired(true)
            retry()
        } finally {
            pairingLock.unlock()
        }
    }

    private class WrongCodeAtPort(val port: Int, val error: AdbPairingException) : Exception(error)

    /** 依次试候选Port,都连不Up再找一次PairingPort;配不成就抛出。 */
    private suspend fun pairWithFallback(code: String, candidates: List<Int>): Unit = withContext(io) {
        val tried = HashSet<Int>()
        var connectionFailure: AdbPairingException? = null
        fun tryPorts(ports: List<Int>): Boolean {
            for (port in ports) {
                ensureActive()
                if (port !in 1..65535 || !tried.add(port)) continue
                try {
                    platform.pair(port, code)
                    return true
                } catch (e: AdbPairingException) {
                    when (e.reason) {
                        AdbPairingException.Reason.WRONG_CODE -> throw WrongCodeAtPort(port, e)
                        AdbPairingException.Reason.CONNECT_FAILED -> connectionFailure = e
                        else -> throw e
                    }
                }
            }
            return false
        }
        if (tryPorts(candidates)) return@withContext
        if (tryPorts(findPairingPorts(pairingPortTimeoutMs))) return@withContext
        throw connectionFailure ?: AdbPairingException(AdbPairingException.Reason.CONNECT_FAILED, "pairing port not found")
    }

    override suspend fun retry() {
        synchronized(this) {
            failures = 0
            retryJob?.cancel()
            retryJob = null
            pendingImmediate = false
        }
        // User看着 su Refuse", "没回话的Notes点了Retry:由平台明确再请求一次,no notification accessStatus不会Automatic问 su
        val s = _status.value
        if (s is BuiltinShellStatus.Failed && s.reason in ROOT_ASKABLE) {
            if (platform.requestRootStart()) {
                _status.value = BuiltinShellStatus.Connecting
                return
            }
            platform.setRootAnswer(null)
        }
        // User点了Retry:之前替UserTurn on Wireless debugging时的Refuse不再算数(不Allow的网络Up系统会再问一次)
        autoOn?.reset()
        if (helper.value != null) {
            _status.value = BuiltinShellStatus.Running
            return
        }
        launchOnce()
    }

    override suspend fun unpair() {
        synchronized(this) {
            retryJob?.cancel()
            retryJob = null
            pendingImmediate = false
        }
        launchLock.withLock {
            withContext(io) {
                // 先忘掉「Computer起过」:助手Stop时Status就是没Settings,不Notes再跑命令
                platform.setUsbStarted(false)
                runCatching { platform.stopHelper() }
                platform.forget()
            }
            platform.setPaired(false)
            _status.value = BuiltinShellStatus.NotPaired
        }
    }

    private companion object {
        /** 点Retry会再问 su 的几种Error。 */
        val ROOT_ASKABLE = setOf(BuiltinShellFailure.RootDenied, BuiltinShellFailure.RootNoAnswer, BuiltinShellFailure.RootNoShellUid)
    }
}

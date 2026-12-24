package com.wangzan101.vexia_zovex.cap.phone.setup

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellControl
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFailure
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.PairingCode
import com.wangzan101.vexia_zovex.core.device.shell.PairingDiscovery
import com.wangzan101.vexia_zovex.cap.phone.shell.SystemIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 一次Pairing的全过程:找Pairing窗口", "None障碍开着时自己读Pairing code([PairingCodeReader])", "
 * 读不到就弹带Input框的Notifications", "把码交给Built-in helper [control]", "Show结果。
 * 跟着进程走,不跟界面(User在系统Settings里看Pairing code时 Vexia Zovex 的界面已经不在前台):由 [com.wangzan101.vexia_zovex.cap.phone.PhoneServices] 建一份。
 */
class PairingCoordinator(context: Context, private val control: BuiltinShellControl) {
    private val app = context.applicationContext
    /** Pairing", "Retry", "解除Pairing这类动作也放这里跑:界面关了也要做完。 */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watch: Job? = null
    private val deadline = SlidingDeadline(WINDOW_MS) { SystemClock.elapsedRealtime() }
    /** NotificationsUp此刻Show的;再次提醒前对一Down,已经Use成别的(比如刚填了码)就不再弹旧的。 */
    @Volatile private var shown: PairingNotice? = null
    private val _repairing = MutableStateFlow(false)
    /** User点了「Pair again」且New的PairingNot started yet:助手即便在运行也要等NewPairing。 */
    val repairing: StateFlow<Boolean> = _repairing
    /**
     * 填了码", "PairingNot started yet([submit] 起,到 [pair] 把StatusChange成「正在Pairing」为止):这段TimeNotifications一律是「正在Pairing」。
     * Notifications不再按填码前的Status弹Error误orInput框,也不在这时Until跟踪,见 [PairingNotice.follow]。
     */
    @Volatile private var submitted = false
    /** 区分这次向导实际配过对和Paired的助手自行重连。 */
    @Volatile private var pairingAttempted = false

    fun startRepair() { _repairing.value = true }

    fun cancelRepair() { _repairing.value = false }

    /** From一次Pairing:Status一变成「正在Pairing」就UntilPair again的Wait(免得被运行Medium的旧Status抢先判成Done)和填码后的Wait([submitted])。 */
    suspend fun pair(code: String, port: Int?) = coroutineScope {
        Log.i(TAG, "pairing with ${if (port != null) "port $port" else "the found port"}")
        pairingAttempted = true
        val job = launch(start = CoroutineStart.UNDISPATCHED) { control.startPairing(code, port) }
        _repairing.value = false
        submitted = false
        job.join()
        resumeDiscoveryAfterClosedWindow()
    }

    @Synchronized
    private fun resumeDiscoveryAfterClosedWindow() {
        if (watch?.isActive == true &&
            control.status.value == BuiltinShellStatus.Failed(BuiltinShellFailure.PairingWindowClosed) &&
            control.pairingDiscovery.value == PairingDiscovery.Idle
        ) {
            control.startDiscovery()
        }
    }

    /** From看着Pairing;已经在看就把时限从Now起重New算 [WINDOW_MS],不重来一遍(免得Notifications又从头弹)。 */
    fun begin() = begin(discover = true)

    @Synchronized
    private fun begin(discover: Boolean) {
        deadline.extend()
        if (discover) control.startDiscovery()
        if (watch?.isActive == true) {
            Log.i(TAG, "already watching; deadline extended")
            return
        }
        Log.i(TAG, "watching for pairing (status ${control.status.value}, accessibility ${ScreenAccessibility.instance.value != null})")
        pairingAttempted = false
        watch = scope.launch {
            val reader = launch { PairingCodeReader.run(app, control, this@PairingCoordinator) }
            val notices = launch {
                // 三样各由一个协程送进 combine,送到的先后不一定是Change的先后(先Change的「正在Pairing」可能后到):每次都按此刻的Value算。
                // 按写入的反序读:pair 先写「正在Pairing」再清 repairing 和 submitted
                combine(control.status, control.pairingDiscovery, _repairing) { _, _, _ ->
                    val pending = submitted
                    val r = _repairing.value
                    val status = control.status.value
                    // Pairing code错误的Status发布前,引擎先保留收到答复的Port。
                    val discovery = control.pairingDiscovery.value
                    PairingNotice.follow(status, discovery, r, pending)
                }
                    .distinctUntilChanged()
                    .onEach { (notice, done) -> Log.i(TAG, "notice ${notice?.let { it::class.simpleName } ?: "none"} (discovery ${control.pairingDiscovery.value}, status ${control.status.value})${if (done) "; done" else " "}") }
                    .transformWhile { emit(it.first); !it.second }
                    // Status一变就丢掉还没到点的弹出和再次提醒
                    .collectLatest { notice ->
                        if (notice == null) return@collectLatest
                        post(notice)
                        if (notice == PairingNotice.Done && pairingAttempted) returnFromSettings()
                    }
            }
            if (!deadline.await(notices)) {
                Log.i(TAG, "stopped watching: no pairing within ${WINDOW_MS / 60_000} min")
                notices.cancel()
                cancelNotice()
            }
            reader.cancel()
            control.stopDiscovery()
        }
    }

    private suspend fun returnFromSettings(): Unit = withContext(Dispatchers.Main.immediate) {
        val service = ScreenAccessibility.instance.value ?: return@withContext
        if (!DeveloperOptionsNavigator.awaitSettingsAfterPairing(service)) return@withContext
        runCatching {
            service.startActivity(Intent().setClassName(service, SystemIntents.MAIN_PAGE_CLASS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { VexiaZovexLog.w(TAG, "could not return to Vexia Zovex after pairing", it) }
    }

    /** Send [notice];没人理就隔一阵再弹,次数有Up限。 */
    private suspend fun post(notice: PairingNotice) {
        delay(PairingNotice.delayBefore(notice, autoRead = ScreenAccessibility.instance.value != null))
        show(notice)
        var sent = 0
        while (true) {
            delay(PairingNotice.realertAfter(notice, sent) ?: return)
            if (shown != notice) return
            show(notice)
            sent++
        }
    }

    private fun show(notice: PairingNotice) {
        Log.i(TAG, "show notification ${notice::class.simpleName}")
        shown = notice
        PairingNotifier.show(app, notice)
    }

    private fun cancelNotice() {
        shown = null
        PairingNotifier.cancel(app)
    }

    @Synchronized
    fun end(keepRepairing: Boolean = false) {
        if (watch?.isActive == true) Log.i(TAG, "stopped watching")
        watch?.cancel()
        watch = null
        if (!keepRepairing) _repairing.value = false
        control.stopDiscovery()
        cancelNotice()
    }

    /**
     * NotificationsorSteer页里填的码。不是 6 digits就原地Notes重填", "不去试,Back null;对的话马UpUse成「正在Pairing」,免得Input框一直转圈,
     * Back这次Pairing(Notifications那边据此等它做完再Until广播,见 [PairingCodeInput])。
     */
    fun submit(raw: String, port: Int?): Job? {
        val code = PairingCode.normalize(raw)
        if (code == null) {
            Log.i(TAG, "entered code is not 6 digits")
            show(PairingNotice.EnterCode(port, PhoneSetupCopy.NOTIFY_CODE_INVALID))
            return null
        }
        submitted = true
        begin(discover = false)
        show(PairingNotice.Working)
        return scope.launch { pair(code, port) }
    }

    private companion object {
        const val TAG = "VexiaZovexPairing"
        /** Pairing窗口开着的Time有限;从Last一次 [begin] 起超过这么久没配Up就不再找,Down次 [begin] 再From。 */
        const val WINDOW_MS = 10 * 60_000L
    }
}

/**
 * NotificationsInput框的落点。系统可能冻结Background的 Vexia Zovex:收到广播时先解冻它,广播一Until又可能马Up冻住,
 * Pairing停在半路。所以等Pairing做完(or最多 [HOLD_MS])再Until广播,这段Time进程算在处理广播,不会被当成Background冻住。
 */
open class PairingCodeInput : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(PairingNotifier.KEY_CODE)?.toString() ?: return
        val port = intent.getIntExtra(PairingNotifier.EXTRA_PORT, -1).takeIf { it > 0 }
        val pairing = PhoneServices.of(context).pairing
        val job = pairing.submit(code, port) ?: return
        val pending = goAsync()
        pairing.scope.launch {
            try {
                withTimeoutOrNull(HOLD_MS) { job.join() }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        /** 广播最短 10 秒不Until就算None响应,留余量。够找PairingPort(5 秒)再Pairing;之后的Connection被冻住也只是晚一点,Pairing已经Remember了。 */
        const val HOLD_MS = 8_000L
    }
}

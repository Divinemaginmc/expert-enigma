package com.wangzan101.vexia_zovex.cap.phone.setup

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.cap.phone.a11y.breadthFirst
import com.wangzan101.vexia_zovex.cap.phone.a11y.SystemPickers
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellControl
import com.wangzan101.vexia_zovex.core.device.shell.PairingDiscovery
import com.wangzan101.vexia_zovex.core.device.shell.PairingScreen
import com.wangzan101.vexia_zovex.core.device.shell.PhoneSetupFlow
import com.wangzan101.vexia_zovex.core.device.shell.PairingScreenReading
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart

/**
 * Pairing时借 Vexia Zovex 的Accessibility service读出系统Pairing窗口Up的Pairing code,读到就直接Pairing,UserNone去Notifications里填。
 * 只在 [PairingCoordinator] 开着的这段Time里跑,只看系统Settings的窗口;读到的码不写日志。
 * None障碍没开就什么也不做,Pairing照样走Notifications。
 */
internal object PairingCodeReader {
    /** 窗口Content常常分几次刷出来,等它稳一Down再读。 */
    private const val SETTLE_MS = 300L
    private const val MAX_NODES = 400
    private const val TAG = "VexiaZovexPairing"

    suspend fun run(context: Context, control: BuiltinShellControl, coordinator: PairingCoordinator) {
        val settings = SystemPickers.settingsPackage(context.packageManager) ?: run {
            VexiaZovexLog.w(TAG, "no system settings app found; not reading the code")
            return
        }
        val tried = mutableSetOf<String>()
        var last: String? = null
        ScreenAccessibility.instance.collectLatest { service ->
            if (service == null) {
                Log.i(TAG, "accessibility not running; the code goes through the notification")
                return@collectLatest
            }
            Log.i(TAG, "reading the pairing window of $settings")
            merge(
                service.eventsFor(Display.DEFAULT_DISPLAY).filter { it.packageName?.toString() == settings }.map { },
                // 没在窗口Up读到Port时,Port找到后再读一次,None等New的None障碍事件。
                control.pairingDiscovery.filterIsInstance<PairingDiscovery.Found>().map { },
            )
                .onStart { emit(Unit) }
                .conflate()
                .collect {
                    delay(SETTLE_MS)
                    val portFound = control.pairingDiscovery.value is PairingDiscovery.Found
                    val status = PhoneSetupFlow.effectiveStatus(control.status.value, coordinator.repairing.value)
                    val readings = readings(service, settings)
                    // 只在看到的和Up次不同时记一句;码本身不记,只记有None
                    val seen = "${readings.size} window(s), code ${readings.any { it.code != null }}, port ${readings.firstNotNullOfOrNull { it.port }}, port found $portFound, status $status"
                    if (seen != last) {
                        Log.i(TAG, "saw $seen")
                        last = seen
                    }
                    val attempt = readings.firstNotNullOfOrNull {
                        PairingScreen.attempt(it, portFound, status, tried)
                    } ?: return@collect
                    Log.i(TAG, "read a code from the screen; pairing")
                    tried += attempt.code
                    coordinator.pair(attempt.code, attempt.port)
                }
        }
    }

    /** 每个系统Settings窗口各读一次:Pairing code和Port要在同一个窗口里(Pairing窗口Down面那页也有一个「IP:Port」)。 */
    private fun readings(service: ScreenAccessibility, settings: String): List<PairingScreenReading> =
        service.windowsOn(Display.DEFAULT_DISPLAY).mapNotNull { w ->
            val root = runCatching { w.root }.getOrNull() ?: return@mapNotNull null
            if (root.packageName?.toString() != settings) return@mapNotNull null
            PairingScreen.read(texts(root))
        }

    private fun texts(root: AccessibilityNodeInfo): List<String> =
        root.breadthFirst(MAX_NODES).mapNotNull { n -> n.text?.toString()?.takeIf { it.isNotBlank() } }.toList()
}

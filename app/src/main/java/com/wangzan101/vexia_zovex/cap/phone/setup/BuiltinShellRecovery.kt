package com.wangzan101.vexia_zovex.cap.phone.setup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.core.device.shell.A11yLossRecord
import com.wangzan101.vexia_zovex.core.device.shell.A11yObservation
import com.wangzan101.vexia_zovex.core.device.shell.A11yStartCheck
import com.wangzan101.vexia_zovex.core.device.shell.AccessibilityList
import com.wangzan101.vexia_zovex.core.device.shell.AccessibilityRepair
import com.wangzan101.vexia_zovex.core.device.shell.BootRestore
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellControl
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.PermissionCommands
import com.wangzan101.vexia_zovex.core.device.shell.PermissionResult
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryCapability
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryInputs
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryPermissions
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryPolicy
import com.wangzan101.vexia_zovex.core.device.shell.RestoreOutcome
import com.wangzan101.vexia_zovex.core.device.shell.ShellCommandRunner
import com.wangzan101.vexia_zovex.settings.RecoverySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Built-in helper的AutomaticRestore和那几项Capabilities。跑 shell 命令用 [runner](经助手orPaired的Connection;两样都None时不给);
 * Capabilities与开机结果记在 [settings];[control] 是Built-in helper本身。由 [com.wangzan101.vexia_zovex.cap.phone.PhoneServices] 建一份,
 * App 启动时由 [start] From看着Connection。
 */
class BuiltinShellRecovery(
    context: Context,
    private val runner: ShellCommandRunner,
    private val settings: RecoverySettings,
    private val control: BuiltinShellControl,
) {
    private val app = context.applicationContext

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    val permissions: RecoveryPermissions by lazy {
        // 助手在运行(不论怎么起的)orPairing过,命令就有路可走
        RecoveryPermissions({ runner.takeIf { control.status.value == BuiltinShellStatus.Running || control.paired } }, settings, app.packageName)
    }

    /**
     * Accessibility service没在运行时Turn on for me它;结果([AccessibilityRepair.last])给Settings页Speak一句。
     * App 自己有修Change系统Settings的Grant(「重启后AutomaticRestore」给的)就直接写,不必等助手;None才经助手。
     */
    val accessibilityRepair = AccessibilityRepair(
        restart = { gap -> if (canWriteSecure()) restartDirectly(gap) else permissions.restartAccessibility(gap) },
        consent = { settings.consent.value },
        direct = ::canWriteSecure,
        userOff = settings.accessibilityUserOff,
    )

    private fun canWriteSecure() =
        app.checkSelfPermission(PermissionCommands.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** 和 [RecoveryPermissions.restartAccessibility] 同样的步骤,只是由 App 自己写系统Settings:None就加Up,有却没绑定就去掉再加回。 */
    private suspend fun restartDirectly(gapMs: Long): PermissionResult = withContext(Dispatchers.IO) {
        val cr = app.contentResolver
        val me = PermissionCommands.accessibilityService(app.packageName)
        fun read() = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        fun write(list: String) {
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.ifEmpty { null })
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, if (list.isEmpty()) 0 else 1)
        }
        try {
            val current = read()
            if (AccessibilityList.contains(current, me)) {
                write(AccessibilityList.without(current, me))
                withContext(NonCancellable) {
                    delay(gapMs)
                    // 加回Error时把原来的列表(连同总开关)写回,不让 Vexia Zovex 从列表里消失;这次仍按加回Error报
                    try {
                        write(AccessibilityList.with(read(), me))
                    } catch (e: Exception) {
                        runCatching { write(current.orEmpty()) }
                        throw e
                    }
                }
            } else {
                write(AccessibilityList.with(current, me))
            }
            PermissionResult.Done
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PermissionResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 助手每次变成运行Medium(刚Pairing完", "掉线后重起", "App 启动时本来就配过对", "开机AutomaticRestore连Up),就把DefaultOpen", "
     * User没关掉", "还没Worked的几项补Up。这几条路Last都落到同一个Status,所以只在这里看,不在各处分别调。
     * 同时看着Accessibility service:没在运行", "又有办法写系统Settings(App 自己有Grantor助手在运行)时,Turn on for me它。
     */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        scope.launch { permissions.applyWhenRunning(control.status) }
        val service = accessibility
        // 启动时看一眼:被强行Stop后系统会把Server从列表里拿掉,or者在列表里却迟迟不绑定;Remember来给Diagnostics
        val initial = service.value
        val seen = settings.accessibilitySeen
        scope.launch {
            val connected = withTimeoutOrNull(A11yStartCheck.CONNECT_WAIT_MS) { service.first { it.connected } } != null
            A11yStartCheck.loss(initial, connected, seen)?.let {
                settings.recordA11yLoss(A11yLossRecord(it, System.currentTimeMillis()))
            }
        }
        scope.launch { service.collect { if (it.connected) settings.accessibilitySeen = true } }
        scope.launch { accessibilityRepair.watch(service, control.status, userUnlocked) }
    }

    /**
     * 开机后User解锁过None([UserManager.isUserUnlocked]):没解锁时Accessibility service本来就绑不Up,Automatic修复先不动;
     * 收到 [Intent.ACTION_USER_UNLOCKED] 时重读一次,让Automatic修复再判断。整个进程一份。
     */
    private val userUnlocked: StateFlow<Boolean> by lazy {
        fun read() = runCatching { app.getSystemService(UserManager::class.java)?.isUserUnlocked }.getOrNull() != false
        callbackFlow {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { trySend(read()) }
            }
            val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(receiver, filter)
            trySend(read()) // 注册前后之间的变化
            awaitClose { runCatching { app.unregisterReceiver(receiver) } }
        }.stateIn(scope, SharingStarted.Eagerly, read())
    }

    /** 系统列表里有None Vexia Zovex(跟着系统Settings的变化)和Server实例是否连着(跟着连Up", "断开)。整个进程一份。 */
    val accessibility: StateFlow<A11yObservation> by lazy { serviceObservations() }

    private fun serviceObservations(): StateFlow<A11yObservation> {
        val cr = app.contentResolver
        val me = PermissionCommands.accessibilityService(app.packageName)
        fun enabled() = AccessibilityList.contains(Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), me)
        val listChanges = callbackFlow {
            val observer = object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) { trySend(Unit) }
            }
            cr.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
            send(Unit)
            awaitClose { cr.unregisterContentObserver(observer) }
        }
        return combine(listChanges, ScreenAccessibility.instance) { _, service -> A11yObservation(enabled(), service != null) }
            .stateIn(scope, SharingStarted.Eagerly, A11yObservation(enabled(), ScreenAccessibility.instance.value != null))
    }

    /** 开机后按已Worked的「重启后AutomaticRestore」重NewTurn on Wireless debugging并重起助手;不需要动手时Back null。 */
    suspend fun restoreAfterBoot(): RestoreOutcome? {
        // Not paired过(助手是ComputerVia USB 起的):Vexia Zovex 自己起不来助手,不去动Wireless debugging;
        // 用 root 启动or Shizuku Ready时,也不去动Wireless debugging
        if (!control.paired || control.rootStart || control.shizukuStart) return null
        val holds = app.checkSelfPermission(PermissionCommands.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
        when (BootRestore.gate(Build.VERSION.SDK_INT, settings.consent.value, holds)) {
            BootRestore.Gate.Skip -> return null
            BootRestore.Gate.PermissionMissing -> return RestoreOutcome.PermissionMissing.also(settings::recordRestore)
            BootRestore.Gate.Act -> Unit
        }
        val cr = app.contentResolver
        // Capabilities检测:写入被拒(抛异常/Back false)or写了读回来不是 1,都当This phoneNot supported
        val written = DeveloperSettings.turnOnWirelessDebugging(cr) && DeveloperSettings.wirelessDebugging(cr)
        if (!written) return RestoreOutcome.SettingUnavailable.also(settings::recordRestore)

        val outcome = withTimeoutOrNull(BOOT_BUDGET_MS) {
            RecoveryPolicy.recover(
                inputs = {
                    RecoveryInputs(
                        paired = control.paired,
                        // 不在信任的 Wi-Fi Up时系统会把开关拨回去:每轮重读,拨回去就停
                        wirelessDebugging = DeveloperSettings.wirelessDebugging(cr),
                        status = control.status.value,
                    )
                },
                attempt = { control.retry() },
            )
        }
        val result = if (outcome?.recovered == true) RestoreOutcome.Restored else RestoreOutcome.NotRecovered
        return result.also(settings::recordRestore)
    }

    private companion object {
        /** 开机广播 goAsync 之后约有一分钟;留余量。 */
        const val BOOT_BUDGET_MS = 50_000L
    }
}

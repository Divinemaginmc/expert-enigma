package com.wangzan101.vexia_zovex.cap.phone

import android.content.Context
import com.wangzan101.vexia_zovex.cap.phone.setup.BuiltinShellManager
import com.wangzan101.vexia_zovex.cap.phone.setup.BuiltinShellRecovery
import com.wangzan101.vexia_zovex.cap.phone.setup.PairingCoordinator
import com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupPrompt
import com.wangzan101.vexia_zovex.cap.phone.shell.BuiltinShellConnection
import com.wangzan101.vexia_zovex.cap.phone.shell.HelperHub
import com.wangzan101.vexia_zovex.cap.phone.shell.SharedShell
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellControl
import com.wangzan101.vexia_zovex.settings.RecoverySettings

/**
 * PhoneCapabilities在 Vexia Zovex 进程里的Server,由 App 建一份", "经 [Owner] 给出:Built-in helper(交接落点", "Pairing与看门狗", "
 * AutomaticRestore与Grant)", "任务和启动Restore共用的那条 shell Connection", "Pairing流程", "「Set up」Notes。
 * 助手进程(HelperMain", "ShellService)跑在 shell 身份Down,None App 对象,不经这里。
 */
class PhoneServices(context: Context) {
    private val app = context.applicationContext

    /** 助手交来 Binder 的落点:助手只认一个进程里的一个落点。 */
    val hub = HelperHub(app)

    /** Pairing", "经 adbd 起助手", "看门狗。 */
    val shellManager = BuiltinShellManager(app, hub) { recoverySettings.consent.value }

    /** Built-in helper本身(Status", "Pairing", "Retry", "解除Pairing)。 */
    val shellControl: BuiltinShellControl get() = shellManager.engine

    /** AutomaticRestore与Grant开关的Settings。 */
    val recoverySettings: RecoverySettings by lazy { RecoverySettings(RecoverySettings.prefs(app)) }

    /** AutomaticRestore与那几项Grant开关。 */
    val recovery: BuiltinShellRecovery by lazy { BuiltinShellRecovery(app, shellManager.commandRunner, recoverySettings, shellControl) }

    /** 任务与启动Restore共用的那条 shell Connection。 */
    val sharedShell = SharedShell { BuiltinShellConnection(hub) { shellManager.need() } }

    /** 一次Pairing的全过程。 */
    val pairing: PairingCoordinator by lazy { PairingCoordinator(app, shellControl) }

    /** 任务要用Phone", "助手却没在运行时的Notes。 */
    val setupPrompt = PhoneSetupPrompt(app)

    /** 给出进程里那一份的 Application。 */
    interface Owner {
        val phone: PhoneServices
    }

    companion object {
        fun of(context: Context): PhoneServices = (context.applicationContext as? Owner)?.phone
            ?: error("the Application (${context.applicationContext.javaClass.name}) must implement PhoneServices.Owner to give the phone's shared services")
    }
}

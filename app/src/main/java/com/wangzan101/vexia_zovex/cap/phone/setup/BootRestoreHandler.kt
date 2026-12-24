package com.wangzan101.vexia_zovex.cap.phone.setup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import kotlinx.coroutines.launch

/**
 * 开机广播。只有UserOpen了「重启后AutomaticRestore」", "并且 Vexia Zovex 还拿着修Change系统Settings的Grant时才动手,
 * 其余情况什么都不做(判断在 [BuiltinShellRecovery.restoreAfterBoot])。
 * App Update([Intent.ACTION_MY_PACKAGE_REPLACED])会杀掉进程", "断掉Built-in helper,和开机走同一条Restore路径。
 */
open class BootRestoreHandler : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!isRestart(intent.action)) return
        val pending = goAsync()
        val phone = PhoneServices.of(context)
        phone.pairing.scope.launch {
            try {
                runCatching { phone.recovery.restoreAfterBoot() }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** 进程刚被系统重New拉起", "之前开着的东西都没了:开机,or App 刚被Update。两者走同一条Restore路径。 */
        fun isRestart(action: String?): Boolean =
            action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED
    }
}

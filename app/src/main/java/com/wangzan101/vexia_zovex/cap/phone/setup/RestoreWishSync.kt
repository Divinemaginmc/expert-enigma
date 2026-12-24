package com.wangzan101.vexia_zovex.cap.phone.setup

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.cap.phone.shell.HelperHub
import com.wangzan101.vexia_zovex.core.device.shell.A11yObservation
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryCapability
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryConsent
import com.wangzan101.vexia_zovex.core.device.shell.RestoreWish
import com.wangzan101.vexia_zovex.core.device.shell.RestoreWishSender
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch

/**
 * 把「Vexia Zovex 被杀后要不要拉起来」([RestoreWish])交给Built-in helper:胶囊模式", "有None任务在跑", "「替我Turn on accessibility」", "
 * 系统列表里有None Vexia Zovex 的Accessibility service,任一变了", "orUse了助手,就经 [IVexiaZovexShell.setRestoreWish] 再交一次。
 * 助手读不到 Vexia Zovex 的Settings,Vexia Zovex 死后只按Last交到的这一份行事。
 */
class RestoreWishSync(
    private val hub: HelperHub,
    /** 胶囊设成了Always。 */
    private val capsuleAlways: Flow<Boolean>,
    private val taskRunning: Flow<Boolean>,
    private val consent: Flow<RecoveryConsent>,
    private val accessibility: Flow<A11yObservation>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sender = RestoreWishSender<IVexiaZovexShell> { shell, wish ->
        runCatching { shell.setRestoreWish(wish.flags) }
            .onFailure { VexiaZovexLog.w(TAG, "cannot hand the restore wish to the helper", it) }
            .isSuccess
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        var lastOn: Boolean? = null
        // 列表里没了 Vexia Zovex 的Server要过一会儿才交出去:进程被强行Stop时系统会先拿掉它,不能让这一Down把心愿Change掉;
        // 一直None(User在系统Settings里关掉了)才不替他写回
        val accessibilityOn = accessibility.map { it.enabled }.distinctUntilChanged().mapLatest { on ->
            if (!on && lastOn == true) delay(OFF_SETTLE_MS)
            lastOn = on
            on
        }
        val wishes = combine(capsuleAlways, taskRunning, consent, accessibilityOn) { always, busy, c, on ->
            RestoreWish.of(always, busy, c.wants(RecoveryCapability.Accessibility), on)
        }.distinctUntilChanged()
        scope.launch { combine(hub.shell, wishes, ::Pair).collect { (shell, wish) -> sender.update(shell, wish) } }
    }

    private companion object {
        const val TAG = "VexiaZovexRestoreWish"
        const val OFF_SETTLE_MS = 3_000L
    }
}

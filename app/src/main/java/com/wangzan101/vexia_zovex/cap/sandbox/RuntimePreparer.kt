package com.wangzan101.vexia_zovex.cap.sandbox

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.content.Intent
import android.util.Log
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.sandbox.SandboxService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 在Background setupRuntime:App 启动时", "Vexia Zovex 升级后", "Reset后", "任务要用而还没准备OK时,也补装升级时没装完的Package。
 * 对User不可见,只在准备期间有一条Low优先级的Medium性Notifications([SandboxForeground])。
 */
object RuntimePreparer {
    private const val TAG = "RuntimePreparer"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var job: Job? = null
    /** 这个进程里准备Error过:App 启动时不再AutomaticRetry,任务要Time taken([ensure] 的 retryFailed)才再试。 */
    @Volatile private var failed = false

    /** 正在进行的准备;None为 null。 */
    val current: Job? get() = job?.takeIf { it.isActive }

    /** 需要准备就From,Back这次准备(已在准备就Back那一个);不需要Back null。 */
    @Synchronized
    fun ensure(context: Context, retryFailed: Boolean = false): Job? {
        current?.let { return it }
        val app = context.applicationContext
        val state = SandboxState.get(app)
        if (!needsWork(
                state.status.value, state.installedVersion, BundledRuntime.VERSION,
                skipBroken = failed && !retryFailed, pendingPackages = state.pendingPackageRestore.isFile,
            )
        ) return null
        val j = scope.launch {
            try {
                RootfsInstaller.create(app).install { _, _ -> }
                failed = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                VexiaZovexLog.w(TAG, "runtime preparation failed", e)
            }
        }
        job = j
        // 前台Server让进程在准备期间不被回收,并ShowMedium性Notifications;Background时系统不让启动前台Server,就只在进程里准备
        try {
            SandboxForeground.start(app)
        } catch (e: Exception) {
            Log.i(TAG, "preparing without the foreground notification: $e")
        }
        return j
    }

    /** Import backup后Turn off Vexia Zovex 时调:CancelUnpacking并撤掉准备Notifications;进度Files仍由安装器按原子写入规则保留,Down次Open可重New准备。 */
    @Synchronized
    fun stop(context: Context) {
        job?.cancel()
        job = null
        context.applicationContext.stopService(Intent(context.applicationContext, SandboxService::class.java))
    }

    /** 要不要准备:没装", "Versions过期", "出过错,or者Go online后需要重装软件Package。 */
    internal fun needsWork(
        status: SandboxStatus, installed: String?, bundled: String, skipBroken: Boolean, pendingPackages: Boolean = false,
    ): Boolean = when (status) {
        is SandboxStatus.Unsupported, is SandboxStatus.Installing -> false
        is SandboxStatus.Ready -> installed != bundled || (status.network && pendingPackages)
        SandboxStatus.NotInstalled -> true
        is SandboxStatus.Broken -> !skipBroken
    }
}

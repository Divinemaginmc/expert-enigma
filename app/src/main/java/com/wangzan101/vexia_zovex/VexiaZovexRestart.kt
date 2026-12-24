package com.wangzan101.vexia_zovex

import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.wangzan101.vexia_zovex.calls.CallStandbyRecoveryJob
import com.wangzan101.vexia_zovex.cap.sandbox.RuntimePreparer
import com.wangzan101.vexia_zovex.mcp.McpService
import com.wangzan101.vexia_zovex.miniapp.NoticeFeedListener
import com.wangzan101.vexia_zovex.sandbox.SandboxService
import com.wangzan101.vexia_zovex.settings.ChatGptSignInService
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.task.TaskService

/**
 * Import backup后「Turn off Vexia Zovex」:Restore的Data要等进程重开才Worked。这里Collapse胶囊,停掉任务", "Computer connection", "渠道和几个前台Server,
 * 关掉 Vexia Zovex 的每一格任务", "收掉Notifications,LastUntil进程。不留任何Mark,UserDown次Open就是Works启动。
 */
object VexiaZovexRestart {
    private val handler = Handler(Looper.getMainLooper())

    /** 界面在前台时传 Activity(顺带关掉this screen)。过 [EXIT_DELAY_MS] 再清一遍Notifications并Until进程,留一点Time让ServerStop来的善后做完。 */
    fun closeForRestore(context: Context) {
        val app = context.applicationContext as VexiaZovexApp
        stopAll(app)
        (context as? Activity)?.finishAndRemoveTask()
        // Mini apps各占一格任务:留在Recent任务里的话,进程Until后它顶到最前,系统会为它把 Vexia Zovex 又拉起来
        runCatching { closeAllTasks(app.getSystemService(ActivityManager::class.java).appTasks) { it.finishAndRemoveTask() } }
        runCatching { app.getSystemService(NotificationManager::class.java)?.cancelAll() }
        handler.postDelayed({
            // ServerStop来时可能又发了一条「任务已Interrupt」;收干净再走
            runCatching { app.getSystemService(NotificationManager::class.java)?.cancelAll() }
            Process.killProcess(Process.myPid())
        }, EXIT_DELAY_MS)
    }

    private fun stopAll(app: VexiaZovexApp) {
        // 浮层挂在Accessibility serviceUp,进程Until前也可能还活着:先当场拆掉,别等进程
        runCatching { app.capsule.stopNow() }
        CallStandbyRecoveryJob.reconcile(app, authorized = false)
        runCatching { RuntimePreparer.stop(app) }
        runCatching { app.channels.stopAll { app.stopService(Intent(app, it)) } }
        runCatching { if (FeatureFlags.get(app).proactive()) app.proactive.pause() }
        runCatching { NoticeFeedListener.release(app) }
        runCatching { app.mcp.stopServer() }
        runCatching { app.chatGptSignIn.cancel() }
        runCatching { app.stopService(Intent(app, TaskService::class.java)) }
        runCatching { app.stopService(Intent(app, McpService::class.java)) }
        runCatching { app.stopService(Intent(app, SandboxService::class.java)) }
        runCatching { app.stopService(Intent(app, ChatGptSignInService::class.java)) }
    }

    /** 给停Server", "写Conversations留一点Time;User看Up去是点了就关,不会有明显停顿。 */
    private const val EXIT_DELAY_MS = 800L
}

/** 把 Vexia Zovex 的每一格任务([tasks])都用 [close] 收掉;某一格收不掉(已经没了)也接着收后面的。 */
internal fun <T> closeAllTasks(tasks: List<T>, close: (T) -> Unit) {
    tasks.forEach { runCatching { close(it) } }
}

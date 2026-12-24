package com.wangzan101.vexia_zovex.cap.phone.shell

import android.os.Handler
import android.os.Looper

/**
 * 进程内共用一条 shell Connection,按Quoted计数绑定/解绑;由 [com.wangzan101.vexia_zovex.cap.phone.PhoneServices] 建一份。
 * 解绑会撤掉 shell 一侧的Virtual display等Change动,所以任务和启动Restore不能各自绑一条再各自解绑。[create] 第一次要Time taken建Connection。
 */
class SharedShell(private val create: () -> ShellBinding) {
    private var connection: ShellBinding? = null
    private var users = 0
    private val main = Handler(Looper.getMainLooper())

    @Synchronized
    fun acquire(): ShellBinding {
        val c = connection ?: create().also { connection = it }
        if (users++ == 0) onMain { c.bind() }
        return c
    }

    @Synchronized
    fun release() {
        check(users > 0) { "release without acquire" }
        if (--users == 0) {
            val c = connection
            onMain { synchronized(this) { if (users == 0) c?.unbind() } }
        }
    }

    /** 「Reconnect」:已绑定却None助手时请看门狗马Up再起一次;没人绑着就什么也不做。 */
    @Synchronized
    fun reconnect() {
        connection?.takeIf { users > 0 }?.reconnect()
    }

    // 绑定/解绑统一放到主线程,避免与Connection回调交错
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}

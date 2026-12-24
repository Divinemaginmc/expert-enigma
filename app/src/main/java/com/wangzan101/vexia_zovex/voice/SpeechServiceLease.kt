package com.wangzan101.vexia_zovex.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.speech.RecognitionService

/**
 * 在Speech input期间保持一份公开的ServerConnection,让Speech inputServer能够UseCalls方的前台Capabilities。
 * 这里只等ConnectionNotifications,不CallsServer的 Binder 协议;Speech input本身仍交给 SpeechRecognizer。
 */
internal class SpeechServiceLease(
    private val binder: Binder,
    private val onReady: () -> Unit,
    private val onUnavailable: () -> Unit,
) : AutoCloseable {
    /** 平台Connection的薄API type;生命周期可以不依赖系统对象Test。 */
    interface Binder {
        fun bind(onConnected: () -> Unit, onUnavailable: () -> Unit): Boolean
        fun unbind()
    }

    private val lock = Any()
    private var started = false
    private var binding = false
    private var accepted = false
    private var closed = false
    private var unbound = false
    private var ready = false
    private var pendingReady = false
    private var pendingUnavailable = false

    /**
     * 每份Connection只发起一次。false 表示None绑Up,由Calls方Use普通Speech input路径,这里不另发失效Notifications。
     * bind 内同步到来的回调等它BackOK后再交给Calls方,避免Error的绑定先启动Speech input。
     */
    fun start(): Boolean {
        synchronized(lock) {
            if (closed) return false
            if (started) return binding || accepted
            started = true
            binding = true
        }
        val bound = try {
            binder.bind(::connected, ::unavailable)
        } catch (_: Exception) {
            false
        }
        val cleanup = synchronized(lock) {
            binding = false
            accepted = bound
            if (!bound) closed = true
            closed && takeUnbind()
        }
        if (cleanup) unbindQuietly()
        if (bound) {
            val failed = synchronized(lock) { pendingUnavailable }
            if (failed) unavailable() else {
                val notifyReady = synchronized(lock) { pendingReady }
                if (notifyReady) connected()
            }
        }
        return bound
    }

    private fun connected() = synchronized(lock) {
        if (closed || pendingUnavailable || ready) return@synchronized
        if (binding) {
            pendingReady = true
            return@synchronized
        }
        ready = true
        // 回调和 close 串行;Calls方在回调里 close 也可以重入。
        try {
            onReady()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun unavailable() {
        val cleanup = synchronized(lock) {
            if (closed) return
            if (binding) {
                pendingUnavailable = true
                return
            }
            closed = true
            takeUnbind()
        }
        if (cleanup) unbindQuietly()
        onUnavailable()
    }

    override fun close() {
        val cleanup = synchronized(lock) {
            if (closed) return
            closed = true
            // bind 还没Back时不能提前解绑:它可能尚未登记Connection。Back后由 start 补做。
            takeUnbind()
        }
        if (cleanup) unbindQuietly()
    }

    /** 只在锁内Calls;From过的绑定即使Back false or抛错,也清一次Connection登记。 */
    private fun takeUnbind(): Boolean {
        if (!started || binding || unbound) return false
        unbound = true
        return true
    }

    private fun unbindQuietly() {
        try {
            binder.unbind()
        } catch (_: Exception) {
            // None登记OK", "Server已经消失等情形也算收拾完了,不重复解绑。
        }
    }

    companion object {
        /** 仅给Calls方本来就有权绑定的公开Server持有Connection;不申请Permissions,不更Change系统Configuring。 */
        fun forService(
            context: Context,
            service: ComponentName,
            onReady: () -> Unit,
            onUnavailable: () -> Unit,
        ): SpeechServiceLease? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
            return try {
                val app = context.applicationContext
                val info = app.packageManager.getServiceInfo(service, 0)
                if (!info.exported) return null
                val permission = info.permission
                if (!permission.isNullOrEmpty() && app.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return null
                SpeechServiceLease(ServiceBinder(app, service), onReady, onUnavailable)
            } catch (_: Exception) {
                null
            }
        }
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.R)
    private class ServiceBinder(private val context: Context, private val service: ComponentName) : Binder {
        private var connected: (() -> Unit)? = null
        private var unavailable: (() -> Unit)? = null
        private val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) { connected?.invoke() }
            override fun onServiceDisconnected(name: ComponentName?) { unavailable?.invoke() }
            override fun onNullBinding(name: ComponentName?) { unavailable?.invoke() }
            override fun onBindingDied(name: ComponentName?) { unavailable?.invoke() }
        }

        override fun bind(onConnected: () -> Unit, onUnavailable: () -> Unit): Boolean {
            connected = onConnected
            unavailable = onUnavailable
            return context.bindService(Intent(RecognitionService.SERVICE_INTERFACE).setComponent(service), connection,
                Context.BIND_AUTO_CREATE or Context.BIND_INCLUDE_CAPABILITIES)
        }

        override fun unbind() {
            // 即使系统的解绑抛错,也不让迟到回调再持有会话。
            connected = null
            unavailable = null
            context.unbindService(connection)
        }
    }
}

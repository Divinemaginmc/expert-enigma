package com.wangzan101.vexia_zovex.cap.phone.shell

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import java.lang.reflect.Method

/**
 * shell 进程直接访问系统Clipboard。有的系统里 ClipboardManager 读Clipboard前会先读 Settings,
 * 但 app_process None普通 App 的进程登记,不能经 ActivityThread Get ContentProvider。
 * Binder 仍按Package名", "uid", "User和Device检查Permissions;这里只避开 Java Package装层额外的 Settings 查询。
 * 认不出的API type(例如EarlierVersions的签名)退回 ClipboardManager,行为与以前一样。
 */
@SuppressLint("PrivateApi")
internal class ShellClipboard(private val context: Context) {
    private val manager: ClipboardManager by lazy {
        ClipboardManager::class.java.getDeclaredConstructor(Context::class.java, Handler::class.java)
            .apply { isAccessible = true }.newInstance(context, Handler(Looper.getMainLooper() ?: Looper.myLooper()!!))
    }
    private val service: Any? by lazy {
        runCatching {
            val binder = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String::class.java).invoke(null, "clipboard") as IBinder
            Class.forName("android.content.IClipboard\$Stub")
                .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        }.getOrNull()
    }
    private val getClip by lazy { method("getPrimaryClip") }
    private val getDescription by lazy { method("getPrimaryClipDescription") }
    private val hasClip by lazy { method("hasPrimaryClip") }
    private val callerLabel by lazy {
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(ShellContext.SHELL_PACKAGE, 0)).toString()
        }.getOrDefault(ShellContext.SHELL_PACKAGE)
    }

    val primaryClip: ClipData?
        get() = getClip.let { if (it == null) manager.primaryClip else call(it) as ClipData? }
    val primaryClipDescription: ClipDescription?
        get() = getDescription.let { if (it == null) manager.primaryClipDescription else call(it) as ClipDescription? }
    fun hasPrimaryClip(): Boolean = hasClip.let { if (it == null) manager.hasPrimaryClip() else call(it) as Boolean }
    // 写入仍走框架原来的 ClipData 准备和Clear流程,只替Use有额外 Settings 查询的Read路径。
    fun setPrimaryClip(clip: ClipData) = manager.setPrimaryClip(clip)
    fun clearPrimaryClip() = manager.clearPrimaryClip()

    /** 按Capabilities找API type:先认原版签名,再认已知的Extensions签名;都不是就Back null,由Calls方退回 ClipboardManager。 */
    private fun method(name: String): Method? {
        if (service == null) return null
        val type = runCatching { Class.forName("android.content.IClipboard") }.getOrNull() ?: return null
        val s = String::class.java
        val i = Int::class.javaPrimitiveType!!
        val candidates = listOf(
            // Android 14+:Package名", "attributionTag", "userId", "deviceId
            arrayOf(s, s, i, i),
            // Android 12–13:Package名", "attributionTag", "userId
            arrayOf(s, s, i),
            // 有的系统把Read扩成:Package名", "Apply名", "隐私栈", "attributionTag", "userId", "deviceId", "是否UserActions
            arrayOf(s, s, s, s, i, i, Boolean::class.javaPrimitiveType!!),
        )
        return candidates.firstNotNullOfOrNull { runCatching { type.getMethod(name, *it) }.getOrNull() }
    }

    private fun call(method: Method): Any? {
        val userId = Process.myUid() / 100_000
        val args: Array<Any?> = when (method.parameterTypes.size) {
            // BackgroundSave/还原不是User点「Paste」,不伪造UserActions;隐私栈与框架DefaultValue一样为空。
            7 -> arrayOf(ShellContext.SHELL_PACKAGE, callerLabel, " ", null, userId, 0, false)
            // ShellContext 是DefaultDevice的系统Context,与原 ClipboardManager Use的Device一致。
            4 -> arrayOf(ShellContext.SHELL_PACKAGE, null, userId, 0)
            else -> arrayOf(ShellContext.SHELL_PACKAGE, null, userId)
        }
        return method.invoke(service, *args)
    }
}

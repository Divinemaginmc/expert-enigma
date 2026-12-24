package com.wangzan101.vexia_zovex.cap.phone.setup

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import com.wangzan101.vexia_zovex.cap.phone.shell.HelperHub
import com.wangzan101.vexia_zovex.core.device.shell.HelperHandoff
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * 「Start from a computer」的Script:ComputerVia USB debugging跑 `adb shell sh <外部FilesDirectory>/usb-start.sh`,起的是和Wireless debugging同一个助手,
 * 交接也走同一个 [HelperHub.offer](同样核对 shell 身份", "口令", "签名)。
 * 助手不在时写带一次性口令的Script;助手连着时Use成Don’t send口令的Speak明,磁盘Up不留能用的口令。
 * 外部FilesDirectory App 自己写NonePermissions,shell 也读得到;别的 App 读不到。
 */
class UsbStartScript(context: Context, private val hub: HelperHub) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    /** Script在PhoneUp的Location;外部存储暂时Unavailable时为 null。 */
    private fun file(): File? = app.getExternalFilesDir(null)?.let { File(it, HelperHandoff.USB_SCRIPT) }

    /** ComputerUp要跑的那条命令(Steer页Show", "Copy的就是它)。 */
    fun command(): String =
        HelperHandoff.usbCommand(file()?.absolutePath ?: "/storage/emulated/0/Android/data/${app.packageName}/files/${HelperHandoff.USB_SCRIPT}")

    /** App 启动时调:跟着助手在不在", "口令有None被作废(解除Pairing)重写Script。 */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        scope.launch { HelperHandoff.usbScriptWrites(hub.shell, hub.nonceResets).collect { write(connected = it) } }
    }

    /** 有人要用助手却None", "OpenSteer页时调:再写一遍(口令还New就沿用,见 [HelperHub.usbNonce])。 */
    fun refresh() {
        scope.launch { write(connected = hub.shell.value != null) }
    }

    @Synchronized
    private fun write(connected: Boolean) {
        val f = file() ?: return
        val text = runCatching {
            HelperHandoff.usbFile(
                connected, app.applicationInfo.sourceDir, app.packageName, Process.myUid(), { ownCertPin(app) }, hub::usbNonce, f.absolutePath,
            )
        }.getOrElse {
            VexiaZovexLog.w(TAG, "cannot build ${f.name}", it)
            return
        }
        // 先写临时Files再Rename chat:Computer那边正在读时不会读到半截
        runCatching {
            check(AtomicFiles.write(f, text, durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.DeleteAndRetry)) { "rename failed" }
        }.onFailure { VexiaZovexLog.w(TAG, "cannot write ${f.name}", it) }
    }

    private companion object {
        const val TAG = "VexiaZovexUsbStart"
    }
}

/** Vexia Zovex 签名证书的指纹:助手每次交接前都拿它核对 Vexia Zovex(两种启动方式共用),取自本 App 自己的安装信息。 */
internal fun ownCertPin(context: Context): String {
    val signers = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        .signingInfo?.apkContentsSigners?.map { it.toByteArray() }
    return HelperHandoff.certPin(signers) ?: error("cannot read own signing certificate")
}

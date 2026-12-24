package com.wangzan101.vexia_zovex.cap.phone.shell

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.core.device.shell.HandoffDiagnostics
import com.wangzan101.vexia_zovex.core.device.shell.HandoffNonces
import com.wangzan101.vexia_zovex.core.device.shell.HelperHandoff
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestoreReport
import com.wangzan101.vexia_zovex.core.device.shell.NonceSlots
import com.wangzan101.vexia_zovex.core.device.shell.NonceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import android.os.ParcelFileDescriptor
import java.io.IOException
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell

/**
 * Vexia Zovex 进程里Built-in helper Binder 的落点。助手经 [HandoffProvider] 交来 Binder,在这里核对后收Down;
 * 由 [com.wangzan101.vexia_zovex.cap.phone.PhoneServices] 建一份(助手只认一个进程里的一个落点),
 * [BuiltinShellConnection] 和看门狗都看它的 [shell]。
 */
class HelperHub internal constructor(
    context: Context,
    private val directoryStore: com.wangzan101.vexia_zovex.settings.DeviceDirectoryStore = com.wangzan101.vexia_zovex.settings.DeviceDirectoryStore.get(context),
    initialShell: IVexiaZovexShell? = null,
) {
    private val app = context.applicationContext

    private val _shell = MutableStateFlow<IVexiaZovexShell?>(initialShell)
    /** Now手里的助手API type;助手进程死了就变回 null。 */
    val shell: StateFlow<IVexiaZovexShell?> = _shell.asStateFlow()

    private val _restores = MutableStateFlow<HelperRestoreReport?>(null)
    /** 助手交接时报来的「Vexia Zovex 被杀后由它拉起来」的Records(Diagnostics用);没拉过为 null。 */
    val restores: StateFlow<HelperRestoreReport?> = _restores.asStateFlow()

    private val handoffDiagnostics = HandoffDiagnostics()

    /** 本次启动尝试的交接Refuse;不含口令", "Binder", "Package路径or具体 UID。 */
    val lastHandoffRejection: String? get() = handoffDiagnostics.lastRejection

    /** 经助手代连本进程的 WebView 调试套接字;助手不在时抛 IOException,助手Refuseor连不Up为 null。 */
    fun openDevtoolsSocket(endpoint: String): ParcelFileDescriptor? {
        val sh = shell.value ?: throw IOException("phone helper is not running")
        return sh.openDevtoolsSocket(endpoint)
    }

    private val deviceFilesLock = Any()
    private val deviceFilesSession = java.util.UUID.randomUUID().toString()
    private val detachScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /** Revoke a previously installed policy even if the user never opens Download again. */
    fun syncDownload() = synchronized(deviceFilesLock) {
        val policy = directoryStore.download()
        runCatching {
            shell.value?.setDeviceFilePolicy(DEVICE_FILE_POLICY_PROTOCOL, deviceFilesSession, policy.revision, policy.enabled)
        }
        Unit
    }

    private fun policyStatus(status: String) = Bundle().apply { putString("status", status) }

    /** Reinstall the current policy before each operation, including after a reconnect. */
    private inline fun deviceFileCall(block: (IVexiaZovexShell) -> Bundle): Bundle = synchronized(deviceFilesLock) {
        val sh = shell.value ?: return@synchronized policyStatus("helper_unavailable")
        val policy = directoryStore.download()
        if (!policy.enabled) return@synchronized policyStatus("policy_disabled")
        val ack = try {
            sh.setDeviceFilePolicy(DEVICE_FILE_POLICY_PROTOCOL, deviceFilesSession, policy.revision, policy.enabled)
        } catch (_: Exception) {
            val alive = runCatching { sh.asBinder().pingBinder() }.getOrDefault(false)
            return@synchronized policyStatus(if (alive) "helper_incompatible" else "helper_unavailable")
        }
        when (DeviceFilePolicySync.classify(
            protocol = ack?.getInt("protocol", 0),
            status = ack?.getString("status"),
            session = ack?.getString("session"),
            revision = ack?.getLong("revision", -1),
            expectedSession = deviceFilesSession,
            expectedRevision = policy.revision,
            enabled = policy.enabled,
        )) {
            DeviceFilePolicySync.Synced -> Unit
            DeviceFilePolicySync.Unsynced -> return@synchronized policyStatus("policy_unsynced")
            DeviceFilePolicySync.Incompatible -> return@synchronized policyStatus("helper_incompatible")
        }
        if (policy != directoryStore.download()) return@synchronized policyStatus("policy_changed")
        val response = block(sh)
        if (shell.value !== sh || directoryStore.download() != policy) {
            response.getParcelable<ParcelFileDescriptor>("fd")?.close()
            policyStatus("policy_changed")
        } else response
    }

    fun listFiles(afterName: String?, limit: Int): Bundle = deviceFileCall { it.listFiles(afterName, limit) }

    fun searchFiles(name: String?, extension: String?, after: Long, before: Long, results: Int, entries: Int, timeout: Int): Bundle =
        deviceFileCall { it.searchFiles(name, extension, after, before, results, entries, timeout) }

    /** OK时Calls方须Turn offBack的 fd。 */
    fun openFile(name: String): Bundle = deviceFileCall { it.openFile(name) }

    /** 交给助手的本进程令牌:Vexia Zovex 进程一死,助手就从它的死亡Notifications得知,撤掉 Vexia Zovex 留Down的Change动。 */
    private val token = Binder()
    private val nonces: HandoffNonces by lazy { HandoffNonces(PrefsNonceStore(app), SystemClock::elapsedRealtime, System::currentTimeMillis) }

    /** 经 adbd 起New助手前调:这个一次性口令经 exec 流的StandardInput交给助手。 */
    fun issueLaunchNonce(): String {
        handoffDiagnostics.launchStarted()
        return nonces.issueLaunch()
    }

    /** 写进「Start from a computer」Script的一次性口令(见 [HandoffNonces.usbNonce]);交接走的是同一个 [offer]。 */
    fun usbNonce(): String = nonces.usbNonce()

    /** 口令被整体作废的次数(见 [HandoffNonces.resets]):「Start from a computer」Script跟着它重写。 */
    val nonceResets: StateFlow<Int> get() = nonces.resets

    /** 解除Pairing:口令All作废(还活着的助手Down次交接会Rejected并退出),手里的API type也放掉。 */
    fun forget() {
        nonces.clear()
        handoffDiagnostics.clear()
        synchronized(deviceFilesLock) {
            _shell.value = null
        }
    }

    /**
     * 助手来交接。只收 shell(uid 2000)", "自报 uid/pid 与Calls方一致", "跑的是Current这份 APK", "口令对的;
     * 再调一次 Binder 确认它确实在来交接的这个进程里,Last才用掉口令并Use发Down一枚。
     */
    @Synchronized
    fun offer(extras: Bundle?, callingUid: Int, callingPid: Int): Bundle {
        val binder = extras?.getBinder(HelperHandoff.KEY_BINDER)
        HelperHandoff.check(
            callingUid, callingPid,
            reportedUid = extras?.getInt(HelperHandoff.KEY_UID, -1) ?: -1,
            reportedPid = extras?.getInt(HelperHandoff.KEY_PID, -1) ?: -1,
            helperApk = extras?.getString(HelperHandoff.KEY_APK),
            appApk = app.applicationInfo.sourceDir,
            hasBinder = binder != null,
        )?.let { return reject(callingUid, it) }
        val gate = nonces
        val nonce = extras?.getString(HelperHandoff.KEY_NONCE)
        // 口令不对就不碰Other party给的 Binder
        if (!gate.matches(nonce)) return reject(callingUid, HelperHandoff.Reject.BadNonce)
        val shell = IVexiaZovexShell.Stub.asInterface(binder!!)
        val ids = runCatching { shell.identity() }.getOrNull()
        if (ids == null || ids.size < 2 || ids[0] != callingUid || ids[1] != callingPid) {
            return reject(callingUid, HelperHandoff.Reject.BinderElsewhere)
        }
        val next = gate.accept(nonce) ?: return reject(callingUid, HelperHandoff.Reject.BadNonce)
        try {
            binder.linkToDeath({ synchronized(deviceFilesLock) { _shell.compareAndSet(shell, null) } }, 0)
        } catch (e: Exception) {
            return reject(callingUid, HelperHandoff.Reject.NoBinder)
        }
        // Use了New的助手:旧的随后会被New的Until,它的死亡Notifications因为不是Current这个而被Ignore
        handoffDiagnostics.clear()
        synchronized(deviceFilesLock) {
            _shell.value = shell
        }
        if (extras?.containsKey(HelperHandoff.KEY_RESTORED_AT) == true) {
            _restores.value = HelperRestoreReport(
                extras.getLong(HelperHandoff.KEY_RESTORED_AT), extras.getInt(HelperHandoff.KEY_RESTORES), extras.getLong(HelperHandoff.KEY_GAVE_UP_AT),
            )
        }
        Log.i(TAG, "helper pid $callingPid handed off")
        return Bundle().apply {
            putBoolean(HelperHandoff.KEY_ACCEPTED, true)
            putString(HelperHandoff.KEY_NEXT, next)
            putBinder(HelperHandoff.KEY_TOKEN, token)
        }
    }

    /**
     * Attach a helper binder obtained from Shizuku's UserService.
     * Verifies the remote identity runs as shell (2000) or root (0) and links death cleanup.
     */
    @Synchronized
    fun attachShizuku(binder: IBinder): IVexiaZovexShell? {
        val shell = IVexiaZovexShell.Stub.asInterface(binder) ?: return null
        val ids = runCatching { shell.identity() }.getOrNull()
        if (ids == null || ids.size < 2 || (ids[0] != HelperHandoff.SHELL_UID && ids[0] != 0)) {
            VexiaZovexLog.w(TAG, "shizuku helper identity rejected: ${ids?.contentToString()}")
            return null
        }
        try {
            binder.linkToDeath(
                {
                    synchronized(deviceFilesLock) {
                        _shell.compareAndSet(shell, null)
                    }
                },
                0,
            )
        } catch (_: Exception) {
            return null
        }
        handoffDiagnostics.clear()
        synchronized(deviceFilesLock) {
            _shell.value = shell
        }
        Log.i(TAG, "shizuku helper pid ${ids[1]} uid ${ids[0]} attached")
        return shell
    }

    /** Detach the Shizuku-backed helper and release any resources it held for Vexia Zovex. */
    fun detachShizuku(shell: IVexiaZovexShell? = null) {
        val target = synchronized(deviceFilesLock) {
            val current = _shell.value
            if (shell == null || current === shell) {
                _shell.value = null
                current
            } else {
                null
            }
        }
        if (target != null) {
            detachScope.launch { runCatching { target.releaseAll() } }
        }
    }

    private fun reject(callingUid: Int, why: HelperHandoff.Reject): Bundle {
        handoffDiagnostics.reject(why, callingUid)
        VexiaZovexLog.w(TAG, "helper handoff rejected: ${handoffDiagnostics.lastRejection}")
        return Bundle().apply {
            putBoolean(HelperHandoff.KEY_ACCEPTED, false)
            putString(HelperHandoff.KEY_REASON, why.name)
        }
    }

    private companion object {
        const val TAG = "VexiaZovexHelperHub"
        const val PREFS = "builtin_helper"
    }

    private class PrefsNonceStore(context: Context) : NonceStore {
        private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        override fun load() = NonceSlots(
            prefs.getString("resume", null), prefs.getString("launch", null), prefs.getLong("launchAt", 0),
            prefs.getString("usb", null), prefs.getLong("usbAt", 0),
        )
        // 同步写:助手拿到New口令后 Vexia Zovex 可能马Up被杀,New进程要认得它
        override fun save(slots: NonceSlots) {
            prefs.edit().putString("resume", slots.resume).putString("launch", slots.launch).putLong("launchAt", slots.launchAt)
                .putString("usb", slots.usb).putLong("usbAt", slots.usbAt).commit()
        }
    }
}

/**
 * Built-in helper交接 Binder 的入口。要对 shell 开放所以是 exported,清单里另要求 INTERACT_ACROSS_USERS_FULL
 * (shell 有,普通 App None),普通 App 连 provider 都拿不到;真正的把关在 [HelperHub.offer]。
 * 落点是 App 的那一份([PhoneServices.of]):App 对象在 provider 之前就构造OK了,但交接Calls可能早于or与 Application.onCreate 同时到达;
 * 安全靠 VexiaZovexApp.phone 与 [HelperHub] 里口令都是同步的 lazy(谁先到谁建", "只建一次),[HelperHub.offer] 本身也加了锁,不依赖 onCreate 先跑完。
 */
open class HandoffProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != HelperHandoff.METHOD_ATTACH) return null
        val ctx = context ?: return null
        return PhoneServices.of(ctx).hub.offer(extras, Binder.getCallingUid(), Binder.getCallingPid())
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

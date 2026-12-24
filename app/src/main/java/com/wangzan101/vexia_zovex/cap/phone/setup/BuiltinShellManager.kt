package com.wangzan101.vexia_zovex.cap.phone.setup

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.util.Log
import com.wangzan101.vexia_zovex.core.device.adb.AdbConnectPort
import com.wangzan101.vexia_zovex.core.device.adb.AdbConnection
import com.wangzan101.vexia_zovex.core.device.adb.ConnectCandidates
import com.wangzan101.vexia_zovex.core.device.adb.AdbPairing
import com.wangzan101.vexia_zovex.core.device.adb.AdbServiceTypes
import com.wangzan101.vexia_zovex.core.device.adb.AdbTls
import com.wangzan101.vexia_zovex.core.device.adb.LocalPortScan
import com.wangzan101.vexia_zovex.core.device.adb.NioPortScanner
import com.wangzan101.vexia_zovex.core.device.adb.PortCache
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellEngine
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFailure
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellPlatform
import com.wangzan101.vexia_zovex.core.device.shell.HelperHandoff
import com.wangzan101.vexia_zovex.core.device.shell.PermissionCommands
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryCapability
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryConsent
import com.wangzan101.vexia_zovex.core.device.shell.WirelessDebuggingAutoOn
import com.wangzan101.vexia_zovex.core.device.shell.ShellCommandRunner
import com.wangzan101.vexia_zovex.core.device.shell.ShizukuPlatformState
import com.wangzan101.vexia_zovex.core.device.shell.SuAnswer
import com.wangzan101.vexia_zovex.core.device.shell.SuProbe
import com.wangzan101.vexia_zovex.cap.phone.shell.HelperHub
import com.wangzan101.vexia_zovex.cap.phone.shell.adb.AndroidAdb
import com.wangzan101.vexia_zovex.cap.phone.shell.adb.NsdAdbServiceFinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.Inet4Address
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

/**
 * Built-in helper的真实现:Pairing", "经本机 adbd or su 起助手", "看门狗。由 [com.wangzan101.vexia_zovex.cap.phone.PhoneServices] 建一份,
 * App 启动时由 [start] From看着助手;[hub] 是助手交来 Binder 的落点;[consent] 是User对那几项Capabilities的Choose(「AutomaticTurn on Wireless debugging」看它)。
 */
class BuiltinShellManager(context: Context, private val hub: HelperHub, private val consent: () -> RecoveryConsent) {
    private val app = context.applicationContext
    private var started = false

    private val _scanningPorts = MutableStateFlow(false)
    /** 正在扫本机找Wireless debuggingPort(Steer页Show「正在本机查找…」)。 */
    val scanningPorts: StateFlow<Boolean> = _scanningPorts.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 已 root 的PhoneUp「Start the phone helper with root」「Allow Vexia Zovex 执行 Root command」两个开关;变了就让看门狗按New的情况再试。 */
    val root = RootControl(app, scope) { engine.rootChanged() }

    /** Shizuku 官方 API 通道:检查安装/运行/Grant并绑定 UserService。 */
    val shizuku = ShizukuController(app, hub) { engine.shizukuChanged() }

    private val platform: AndroidPlatform by lazy {
        AndroidPlatform(
            app, hub, root, shizuku, scope,
            { lastConnectCandidates = it },
            { _scanningPorts.value = it },
            { lastHelperLaunchStage = it },
        )
    }

    /** Recent一次找ConnectionPort时各Source给了几个候选(Diagnostics用);这次进程里还没连过为 null。 */
    @Volatile var lastConnectCandidates: ConnectCandidates? = null
        private set

    /** Recent一次启动助手走到的Confirm阶段;不Package含口令", "Address", "Command lineor异常原文。 */
    @Volatile var lastHelperLaunchStage: String? = null
        private set

    /** 要起助手时替UserTurn on Wireless debugging:只由 App 自己写系统Settings(要起助手时None别的ConnectionReady)。 */
    val wirelessAutoOn: WirelessDebuggingAutoOn by lazy {
        WirelessDebuggingAutoOn(
            wants = { consent().wants(RecoveryCapability.AutoWirelessDebugging) },
            canWrite = { app.checkSelfPermission(PermissionCommands.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED },
            usable = { !DeveloperSettings.wirelessDebuggingMissing(app.contentResolver) },
            read = platform::wirelessDebugging,
            write = { DeveloperSettings.writeWirelessDebuggingOn(app.contentResolver) },
        )
    }

    /** Pairing客户端 + 看门狗。 */
    val engine: BuiltinShellEngine by lazy {
        BuiltinShellEngine(
            platform, hub.shell, scope, Dispatchers.IO, autoOn = wirelessAutoOn,
        )
    }

    /**
     * Restore和Grant开关用:助手在就经它跑(ComputerVia USB 起的助手NonePairing的Connection也能用);
     * 不在才每条命令单独连一次Paired的 adbd,跑完就断。
     */
    val commandRunner = ShellCommandRunner { command ->
        withContext(Dispatchers.IO) {
            if (hub.shell.value == null && engine.shizukuStart) {
                engine.need()
                withTimeoutOrNull(SHIZUKU_COMMAND_WAIT_MS) { hub.shell.first { it != null } }
            }
            val running = hub.shell.value
            if (running != null) {
                running.runCommand(command)?.getString("output").orEmpty()
            } else {
                platform.connect().use { it.exec(command).readText() }
            }
        }
    }

    /** 「Start from a computer」的Script:跟着助手在不在重写。 */
    val usbScript = UsbStartScript(app, hub)

    /** 有人要用助手却None:看门狗起一个(Pairing过才行),Script也备OK给Computer用。 */
    fun need() {
        engine.need()
        usbScript.refresh()
    }

    /** Refresh Shizuku Status;若Changed a little立即Notifications引擎。 */
    fun refreshShizuku(): ShizukuPlatformState {
        val before = shizuku.state.value
        val after = shizuku.refresh()
        if (after != before) engine.shizukuChanged()
        return after
    }

    /** 在Background线程Refresh Shizuku Status;若Changed a little立即Notifications引擎。 */
    fun refreshShizukuAsync() {
        scope.launch(Dispatchers.IO) { refreshShizuku() }
    }

    /** User在Steer页填了Wireless debugging的Port:Down一次Connection带Up它(只用这一次,连Up了就记作缓存),然后Retry。 */
    suspend fun connectWithPort(port: Int) {
        platform.manualPort.set(port)
        engine.retry()
    }

    @Synchronized
    fun start() {
        if (started || Build.VERSION.SDK_INT < MIN_SDK) return
        started = true
        usbScript.start()
        root.refresh()
        refreshShizukuAsync()
        val e = engine
        // Wireless debugging一Open就试着连回去;关掉时Status马Up变成「Wireless debugging off」
        app.contentResolver.registerContentObserver(
            DeveloperSettings.wirelessDebuggingUri, false,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = e.wirelessDebuggingChanged()
            },
        )
        // 卡在「None Wi-Fi」orWireless debugging is off时,一连Up任意 Wi-Fi(None能Web)就再试
        runCatching {
            app.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = e.wifiAvailable()
                },
            )
        }
        e.start()
        shizuku.start(refreshNow = false)
    }

    private class AndroidPlatform(
        private val app: Context,
        private val hub: HelperHub,
        private val root: RootControl,
        private val shizuku: ShizukuController,
        private val scope: CoroutineScope,
        private val candidates: (ConnectCandidates) -> Unit,
        private val scanning: (Boolean) -> Unit,
        private val launchStage: (String) -> Unit,
    ) : BuiltinShellPlatform {
        /** User填的Port,Down一次Connection取走。 */
        val manualPort = AtomicReference<Int?>(null)
        private val scan = LocalPortScan(NioPortScanner(), ::localHosts, { LocalPortScan.parseRange(portRangeText()) })
        private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        private val finder = NsdAdbServiceFinder(app)
        private val portCache = object : PortCache {
            override fun load() = prefs.getInt("port", 0).takeIf { it > 0 }
            override fun save(port: Int) { prefs.edit().putInt("port", port).apply() }
        }

        override fun paired() = Build.VERSION.SDK_INT >= MIN_SDK && prefs.getBoolean("paired", false)

        override fun setPaired(paired: Boolean) {
            prefs.edit().putBoolean("paired", paired).apply()
        }

        override fun rootStart() = root.rootStart()

        override fun setRootAnswer(answer: SuAnswer?) = root.setStartAnswer(answer)

        override fun requestRootStart(): Boolean {
            root.requestStart()
            return true
        }

        override fun shizukuState(): ShizukuPlatformState = shizuku.state.value

        override suspend fun launchHelperViaShizuku(): BuiltinShellFailure? {
            shizuku.launchHelper()?.let { return it }
            dropRootShizukuHelper()
            return null
        }

        /**
         * Shizuku 的 root 模式Down UserService 是 uid 0,建不了Virtual display(见 [HelperHandoff.mustDropRoot])。
         * 请它起一个Built-in helper:那个助手和 adbd 是 root 时一样先降成 shell 再起,经 provider 交接(口令", "APK", "签名照旧核对)。
         * 交接到了就放掉 Shizuku 的这一个;没起成", "没交接到就照旧用 root 的这一个。
         */
        private suspend fun dropRootShizukuHelper() {
            val bound = withTimeoutOrNull(HANDOFF_WAIT_MS) { hub.shell.first { it != null } } ?: return
            val uid = runCatching { bound.identity()[0] }.getOrNull() ?: return
            if (!HelperHandoff.mustDropRoot(uid)) return
            // 起一次Built-in helper(它自己再降成 shell);交接没等到就再起一次——第一次可能只是没来得及把 Binder 交Up来。
            repeat(HANDOFF_ATTEMPTS) { attempt ->
                val started = runCatching {
                    bound.startShellHelper(app.applicationInfo.sourceDir, app.packageName, Process.myUid(), ownCertPin(app), hub.issueLaunchNonce())
                }.getOrDefault(false)
                if (!started) {
                    VexiaZovexLog.w(TAG, "shizuku runs as root and could not start a shell helper; keeping the root one")
                    launchStage("shizuku_root_shell_start_failed")
                    return
                }
                if (withTimeoutOrNull(HANDOFF_WAIT_MS) { hub.shell.first { it != null && it !== bound } } != null) {
                    Log.i(TAG, "shizuku runs as root: switched to a shell helper")
                    launchStage("shizuku_root_shell_switched")
                    shizuku.stopHelper()
                    return
                }
                VexiaZovexLog.w(TAG, "shell helper from shizuku root did not hand off (attempt ${attempt + 1})")
            }
            // 两次都没交接到:诊断能看出是起不来还是交接超时,通话音讯页也能据此NotesSwitchWireless debugging
            launchStage("shizuku_root_shell_handoff_timeout")
            VexiaZovexLog.w(TAG, "shell helper from shizuku root did not hand off; keeping the root one")
        }

        /**
         * 经 su 以 shell 身份起同一个助手:`su 2000 -c '<id -u; 和Wireless debugging同样的命令>'`。先读到 2000(su 答应了", "也切到了 shell)
         * 才把口令写进StandardInput;交接核对和Wireless debugging起的完全一样(shell 身份", "APK", "口令", "签名指纹)。
         * 交接到了(or超时)再关StandardInput,sh 读到结尾就退出;助手在 setsid 另起的会话里,不受影响。
         */
        override suspend fun launchHelperAsRoot(): SuAnswer? {
            val su = RootShell.su() ?: return null.also { root.suGone() }
            val command = HelperHandoff.rootCommand(app.applicationInfo.sourceDir, app.packageName, Process.myUid(), ownCertPin(app))
            val p = RootShell.start(SuProbe.shellArgs(su, command))
            val before = hub.shell.value
            try {
                val uid = try {
                    runInterruptible { RootShell.readUid(p, ROOT_ASK_MS) }
                } catch (e: TimeoutException) {
                    return SuAnswer.NoAnswer
                } catch (e: ExecutionException) {
                    return SuAnswer.Denied
                }
                when (uid) {
                    null -> return SuAnswer.Denied
                    HelperHandoff.SHELL_UID -> Unit
                    else -> return SuAnswer.WrongUid
                }
                p.outputStream.apply {
                    write(HelperHandoff.stdinLine(hub.issueLaunchNonce()))
                    flush()
                }
                withTimeoutOrNull(HANDOFF_WAIT_MS) { hub.shell.first { s -> s != null && s !== before } }
                return SuAnswer.Granted
            } finally {
                runCatching { p.outputStream.close() }
                if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroy()
            }
        }

        override fun localPortAuthorized() = prefs.getBoolean(KEY_LOCAL_PORT, false)

        override fun setLocalPortAuthorized(on: Boolean) {
            prefs.edit().putBoolean(KEY_LOCAL_PORT, on).apply()
        }

        override suspend fun launchHelperViaLocalPort() {
            val tls = AndroidAdb.tls(AndroidAdb.identity(app))
            launchOver { AdbConnection.open(LOCALHOST, AdbConnectPort.TCPIP_PORT, tls, timeoutMs = LOCAL_PORT_TIMEOUT_MS) }
        }

        override suspend fun authorizeLocalPort(): Boolean = runCatching {
            val tls = AndroidAdb.tls(AndroidAdb.pairingIdentity(app))
            AdbConnection.open(LOCALHOST, AdbConnectPort.TCPIP_PORT, tls, timeoutMs = LOCAL_PORT_TIMEOUT_MS, offerKey = true).close()
            Log.i(PAIRING_TAG, "local adb port accepted our key")
            true
        }.getOrElse {
            Log.i(PAIRING_TAG, "local adb port not authorized: ${it.message}")
            false
        }

        override fun usbStarted() = prefs.getBoolean("usbStarted", false)

        override fun setUsbStarted(on: Boolean) {
            prefs.edit().putBoolean("usbStarted", on).apply()
        }

        // 这一项没写过时读出 null:看不清就不拦着
        override fun wirelessDebugging(): Boolean? =
            Settings.Global.getString(app.contentResolver, DeveloperSettings.ADB_WIFI_ENABLED)?.let { it == "1" }

        override fun wifiConnected(): Boolean = runCatching {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION")
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        }.getOrDefault(true)

        override suspend fun findPairingPorts(timeoutMs: Long): List<Int> =
            finder.findPorts(AdbServiceTypes.PAIRING, timeoutMs)
                .also { Log.i(PAIRING_TAG, if (it.isNotEmpty()) "found pairing ports $it" else "no pairing window within $timeoutMs ms") }

        override fun pair(port: Int, code: String) {
            AdbPairing(AndroidAdb.tls(AndroidAdb.pairingIdentity(app))).pair(LOCALHOST, port, code)
        }

        override suspend fun launchHelper() {
            launchStage("preparing")
            val tls = AndroidAdb.tls(AndroidAdb.identity(app))
            launchOver { connect(tls) }
        }

        /** 拿到一条到 adbd 的Connection后起助手:Wireless debugging和本机 adb tcpip Port共用。 */
        private suspend fun launchOver(open: suspend () -> AdbConnection) {
            // 助手每次交接前都核对 Vexia Zovex 的签名
            val command = HelperHandoff.command(app.applicationInfo.sourceDir, app.packageName, Process.myUid(), ownCertPin(app))
            launchStage("adb_connecting")
            val connection = open()
            launchStage("adb_connected")
            // 流开着 sh 就一直等;交接到了(or超时)再关,交接结果仍由引擎从 HelperHub 判断
            val before = hub.shell.value
            connection.use {
                val stream = it.exec(command)
                launchStage("exec_opened")
                stream.write(HelperHandoff.stdinLine(hub.issueLaunchNonce()))
                launchStage("launch_nonce_written")
                val handedOff = withTimeoutOrNull(HANDOFF_WAIT_MS) { hub.shell.first { s -> s != null && s !== before } }
                launchStage(if (handedOff != null) "handoff_received" else "handoff_timeout")
            }
        }

        suspend fun connect(tls: AdbTls = AndroidAdb.tls(AndroidAdb.identity(app))): AdbConnection =
            AdbConnectPort(
                ::tlsPort, finder, portCache, report = candidates, scan = scan, manual = { manualPort.getAndSet(null) }, scanning = scanning,
            ).connect { host, port -> AdbConnection.open(host, port, tls) }

        /** 扫Port时只扫本机自己:127.0.0.1 和 Wi-Fi Up的 IPv4 Address。 */
        private fun localHosts(): List<String> = listOf(LOCALHOST) + runCatching {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION")
            cm.allNetworks.filter { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
                .flatMap { cm.getLinkProperties(it)?.linkAddresses.orEmpty() }
                .mapNotNull { (it.address as? Inet4Address)?.hostAddress }
        }.getOrDefault(emptyList())

        /** 系统分配临时Port的范围;有的系统不让 App 读,读不到就扫Default的一段。 */
        private fun portRangeText(): String? = runCatching { File(PORT_RANGE_FILE).readText() }.getOrNull()

        override fun stopHelper() {
            val remaining = hub.shell.value
            hub.detachShizuku(remaining)
            val unbind = shizuku.prepareStop()
            if (unbind || remaining != null) {
                scope.launch(Dispatchers.IO) {
                    if (unbind) shizuku.unbindService()
                    // destroy 会让助手进程当场退出,这一Calls多半以 DeadObjectException Until
                    if (remaining != null) runCatching { remaining.destroy() }
                }
            }
        }

        override fun forget() {
            root.turnOffStart()
            hub.forget()
            AndroidAdb.forget(app)
            prefs.edit().remove("port").remove(KEY_LOCAL_PORT).apply()
        }

        @SuppressLint("PrivateApi")
        private fun tlsPort(): Int? = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
                .invoke(null, TLS_PORT_PROPERTY) as String?
        }.getOrNull()?.trim()?.toIntOrNull()
    }

    companion object {
        /** Built-in helper从安卓 12 起启用;旧系统UseDon’t send较New屏幕标志的兼容路径。 */
        const val MIN_SDK = Build.VERSION_CODES.S
        private const val PREFS = "builtin_shell"
        private const val SHIZUKU_COMMAND_WAIT_MS = 5_000L
        /** 和Pairing其余几处(PairingCoordinator", "PairingCodeReader)用同一个,按它一条命令就能看完Pairing经过。 */
        private const val PAIRING_TAG = "VexiaZovexPairing"
        private const val TAG = "VexiaZovexBuiltinShell"
        /** 安卓原版 adbd 把Wireless debugging的ConnectionPort写在这个系统属性里;读不到时靠缓存", "mDNS", "扫本机Port和User填的Port。 */
        private const val TLS_PORT_PROPERTY = "service.adb.tls.port"
        private const val LOCALHOST = AdbConnectPort.LOCALHOST
        private const val KEY_LOCAL_PORT = "localPortAuthorized"
        private const val LOCAL_PORT_TIMEOUT_MS = 3_000
        private const val PORT_RANGE_FILE = "/proc/sys/net/ipv4/ip_local_port_range"
        private const val HANDOFF_WAIT_MS = 15_000L
        /** root 助手降成 shell 助手时最多起几次;没等到交接再起一次,规避一次性的慢。 */
        private const val HANDOFF_ATTEMPTS = 2
        /** 看门狗经 su 起助手时等 su 回话(Grant过的马Up回;要弹Grant框时给User一点Time)。 */
        private const val ROOT_ASK_MS = 45_000L
    }
}

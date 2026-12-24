package com.wangzan101.vexia_zovex.mcp

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.core.mcp.McpEndpoint
import com.wangzan101.vexia_zovex.core.mcp.McpRpc
import android.content.Context
import android.content.Intent
import android.util.Log
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.core.remote.RemoteAccess
import com.wangzan101.vexia_zovex.core.remote.RemoteActivity
import com.wangzan101.vexia_zovex.core.remote.RemoteHost
import com.wangzan101.vexia_zovex.core.remote.RemoteEndpoints
import com.wangzan101.vexia_zovex.core.remote.RemoteTaskLog
import com.wangzan101.vexia_zovex.core.remote.RelayClient
import com.wangzan101.vexia_zovex.core.remote.RelayGateway
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.settings.RelaySettings
import com.wangzan101.vexia_zovex.settings.TailscaleSettings
import com.wangzan101.vexia_zovex.core.remote.TailscaleNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.wangzan101.vexia_zovex.core.mcp.McpUsb
import com.wangzan101.vexia_zovex.core.device.shell.HelperHandoff
import com.wangzan101.vexia_zovex.device.AndroidDeviceAccess
import com.wangzan101.vexia_zovex.core.remote.RemoteTasks
import com.wangzan101.vexia_zovex.core.remote.RunExportSource
import com.wangzan101.vexia_zovex.task.RemoteRunExport
import com.wangzan101.vexia_zovex.task.RemoteTaskHub
import com.wangzan101.vexia_zovex.settings.McpSettings
import com.wangzan101.vexia_zovex.settings.McpUsbSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/** Computer connection此刻的Look:关着", "在监Listen哪个Port", "or没能开起来(Port被占等)。 */
sealed interface McpServerState {
    data object Off : McpServerState
    data class Listening(val port: Int) : McpServerState
    data class Failed(val message: String) : McpServerState
}

/**
 * Computer connection(MCP)的开关与Server:整个进程一份。局域网([settings])和 USB([usb])的监Listen范围见 [McpModes],
 * Remote网关([relaySettings])Use独立出站通道。有一种开着就起 [McpService] 前台Server,
 * 由各自开关决定本地监Listen和出站Connection;都关了就Stop。三种方式的任务共用 [tasks] 和同一协议入口。
 */
class McpRuntime(
    private val context: Context, val settings: McpSettings, val usb: McpUsbSettings, private val tasks: RemoteTasks,
    val device: AndroidDeviceAccess,
    val relaySettings: RelaySettings,
    private val history: com.wangzan101.vexia_zovex.core.remote.RemoteHistory? = null,
    calls: com.wangzan101.vexia_zovex.core.calls.PhoneCallPort? = null,
    companion: com.wangzan101.vexia_zovex.core.remote.RemoteCompanion? = null,
    oauthStore: com.wangzan101.vexia_zovex.settings.RelayOAuthStore? = null,
    val tailscaleSettings: TailscaleSettings = TailscaleSettings(File(context.filesDir, "settings")),
) {
    private val _state = MutableStateFlow<McpServerState>(McpServerState.Off)
    val state: StateFlow<McpServerState> = _state.asStateFlow()
    @Volatile private var host: RemoteHost? = null
    private var hostListen = McpModes.Listen.Off
    private val records: RunExportSource? = (tasks as? RemoteTaskHub)?.let { hub -> RemoteRunExport(hub) { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).runRecords } }
    /** Remote任务Records:Computer开的每个任务一条,「Computer connection」页里看。 */
    val taskLog = RemoteTaskLog(File(context.filesDir, RemoteTaskLog.FILE))
    /**
     * 凭令牌连进来的 AI(Name", "经哪条路", "什么时候用过),「让 AI 用 Vexia Zovex」里列出来,一个一个能Remove。
     * CopySetup instructions", "Configuring时发给每个 AI 的令牌也在这,只存摘要;Name不是秘密,明文存。
     */
    val tokenClients = com.wangzan101.vexia_zovex.core.remote.TokenClients(
        load = { File(context.filesDir, TOKEN_CLIENTS_FILE).takeIf { it.isFile }?.readText() },
        save = { text -> com.wangzan101.vexia_zovex.core.workspace.AtomicFiles.write(File(context.filesDir, TOKEN_CLIENTS_FILE), text.toByteArray(), durable = false) })
    private val endpoints = RemoteEndpoints(tasks, BuildConfig.VERSION_NAME, device = device.access, history = history, records = records, calls = calls, companion = companion,
        log = taskLog, tokenClients = tokenClients,
        // Mini apps的Tools:每次请求现取Port,取不到也只是None这些Tools
        miniapps = {
            runCatching { com.wangzan101.vexia_zovex.miniapp.MiniApps.get(context).port }
                .onFailure { VexiaZovexLog.w("McpRuntime", "mini apps unavailable over MCP", it) }.getOrNull()
        },
        // From a computer的 .vexia_zovexapp 和Import页走同一条路（清绑定", "Save器的检查和试跑", "带的Data照样核对后拷进去），Source记Import
        miniappInstall = { content ->
            com.wangzan101.vexia_zovex.miniapp.MiniAppTransfer.install(context, content, com.wangzan101.vexia_zovex.core.miniapp.AppOrigin.Imported)
        },
        protocol = McpEndpoint,
        // 别的 AI 交来的话进Conversations的前台(和在 Vexia Zovex 里Type同一条路);From a computer的Files用任务API type那份分块Up传
        desk = com.wangzan101.vexia_zovex.frontdesk.ExternalDeskEntry(context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp, tasks.fileAccess?.uploads))
    /** Web版 AI 的Grant:Code", "已Grant列表都在这;公网Address(Tailscale 给的or网关的)就是GrantServer的Address。 */
    val oauth = com.wangzan101.vexia_zovex.core.remote.RemoteOAuth(
        issuer = { publicBase() },
        resourcePath = McpEndpoint.path,
        load = { runCatching { oauthStore?.load() }.onFailure { VexiaZovexLog.w("McpRuntime", "oauth store unreadable", it) }.getOrNull() },
        save = { text -> oauthStore?.save(text) })
    private val relayAccess = RemoteAccess(token = { if (relaySettings.config.value.enabled) settings.token() else null }, oauth = oauth, protocol = McpEndpoint,
        grants = { t -> if (relaySettings.config.value.enabled) tokenClients.grantFor(t) else null })
    // Wake and unlock只看Phone control里那一个开关(DeviceAccess 自己判断),不按连法另设
    private val relay = RelayClient(CoroutineScope(SupervisorJob() + Dispatchers.IO), { req ->
        oauth.handle(req) ?: relayAccess.handle(req) { endpoints.handle(it) }
    })
    private val relayNetwork = RelayNetwork(context, relay::networkChanged)
    val relayState get() = relay.state

    private val tailscaleAccess = RemoteAccess(token = { if (tailscaleOn) settings.token() else null }, oauth = oauth, protocol = McpEndpoint,
        grants = { t -> if (tailscaleOn) tokenClients.grantFor(t) else null })
    /** 「用 Tailscale」:This phone的架构带了那个程序(arm64)才有,None就只有Self-hosted gateway。 */
    val tailscale: TailscaleNode? = File(context.applicationInfo.nativeLibraryDir, TailscaleNode.BINARY).takeIf { it.isFile }?.let { bin ->
        TailscaleNode(bin, File(context.noBackupFilesDir, "tailscale"), CoroutineScope(SupervisorJob() + Dispatchers.IO), { req ->
            oauth.handle(req) ?: tailscaleAccess.handle(req) { endpoints.handle(it) }
        }, onError = { VexiaZovexLog.w(TAG, "tailscale link error", it) })
    }
    private val tailscaleNetwork = TailscaleNetwork(context) { tailscale?.networkChanged(it) }

    /** Remote页的「连法」:选过就按选的;没选过时已Pair gateway的按网关,别的按 Tailscale。 */
    val remoteMode: String get() = when {
        tailscale == null -> TailscaleSettings.GATEWAY
        else -> tailscaleSettings.config.value.mode ?: if (relaySettings.config.value.paired) TailscaleSettings.GATEWAY else TailscaleSettings.TAILSCALE
    }
    private val relayOn get() = remoteMode == TailscaleSettings.GATEWAY && relaySettings.config.value.enabled
    private val tailscaleOn get() = remoteMode == TailscaleSettings.TAILSCALE && tailscale != null && tailscaleSettings.config.value.on
    private val active get() = listen() != McpModes.Listen.Off || relayOn || tailscaleOn
    /** Remote访问(按Current连法)开着:Notifications里SpeakRemote。 */
    internal val remoteOn get() = relayOn || tailscaleOn

    /** Web版 AI 连的公网Address(Don’t send结尾斜杠):按Current连法;None yet(Not paired", "Tailscale 没就绪)时为 null。 */
    fun publicBase(): String? = if (remoteMode == TailscaleSettings.TAILSCALE)
        (tailscale?.state?.value as? TailscaleNode.State.Ready)?.url
    else relaySettings.config.value.gateway?.let { g -> runCatching { RelayGateway.parse(g).toString().removeSuffix("/") }.getOrNull() }

    fun setRemoteMode(mode: String) {
        tailscaleSettings.setMode(mode)
        apply()
    }

    fun setTailscaleEnabled(on: Boolean) {
        if (!on) { tailscaleNetwork.stop(); tailscale?.stop() }
        try { tailscaleSettings.setEnabled(on) } finally { if (!on) apply() }
        if (on) apply()
    }

    /** Sign out of Tailscale:This phone从User的 Tailscale 网络里注销,Remote访问关Up;Grant是对这个Address给的,一并Undo。 */
    fun logoutTailscale() {
        tailscaleNetwork.stop()
        tailscale?.logout()
        tailscaleSettings.setEnabled(false)
        apply()
        oauth.revokeAll()
    }

    /** Recent连过的客户端和Last一次请求;没在监Listen时为空。 */
    val activity: RemoteActivity get() = if (active) endpoints.activity.value else RemoteActivity()

    /** Pairing只SaveCredentials,必须User另行Turn onRemote访问。 */
    suspend fun pairRelay(gateway: String, code: String) {
        check(!relaySettings.config.value.paired) { "Unpair the previous gateway first" }
        val remote = RelayGateway(RelayGateway.parse(gateway), RelayGateway.http())
        val paired = remote.pair(code)
        try { relaySettings.save(paired) }
        catch (e: Exception) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { remote.unpair(paired.deviceToken) } }
            throw e
        }
    }

    fun setRelayEnabled(on: Boolean) {
        if (!on) { relayNetwork.stop(); relay.stop() }
        try { relaySettings.setEnabled(on) } finally { if (!on) apply() }
        if (on) apply()
    }

    suspend fun unpairRelay() {
        setRelayEnabled(false)
        relaySettings.pairing()?.let { RelayGateway(RelayGateway.parse(it.gateway), RelayGateway.http()).unpair(it.deviceToken) }
        relaySettings.clear()
        // Grant是对这个网关给的,Use网关Don’t send过去
        oauth.revokeAll()
    }

    fun listen(): McpModes.Listen = McpModes.listen(settings.enabled.value, usb.enabled.value)

    /** Settings页Up局域网那种的开关。 */
    fun setEnabled(on: Boolean) {
        settings.setEnabled(on)
        apply()
    }

    /** Settings页Up USB 那种的开关(Computer经 adb 开关的走 [McpService] 的动作,同一套)。 */
    fun setUsbEnabled(on: Boolean) {
        if (on) usb.enable() else usb.disable()
        apply()
    }

    /** UseListening port:存Down", "按NewPort重写ComputerUp跑的Script;有一种Connection开着就重起Server按NewPort重绑并ResendConnection信息。 */
    fun setPort(port: Int) {
        settings.setPort(port)
        writeUsbScript()
        apply()
    }

    /** 开关变了:还有一种开着就让Server按New的开关重New监Listen,都关了就停Server。 */
    private fun apply() {
        if (active) ensureRunning() else {
            context.stopService(Intent(context, McpService::class.java))
            _state.value = McpServerState.Off
        }
    }

    /**
     * 有一种开着就把Server起来(已经在跑就让它按开关重New对一遍)。从Background起前台Server可能被系统Refuse,这时记成没开起来,
     * 等Down次Open Vexia Zovex 的界面再起。
     */
    fun ensureRunning() {
        if (!active) return
        runCatching { context.startForegroundService(Intent(context, McpService::class.java)) }
            .onFailure { e ->
                VexiaZovexLog.w(TAG, "could not start computer access service", e)
                _state.value = McpServerState.Failed(e.message ?: e::class.simpleName.orEmpty())
            }
    }

    /**
     * 由 [McpService] 调:同步本地监Listen和Remote通道。监Listen范围没变时复用Server,USB 开着时发布Connection信息。
     * 本地监Listen和Remote通道均未启用or未能启动时Back false。
     */
    @Synchronized internal fun sync(): Boolean {
        val want = listen()
        // PortChange了也要重绑(RemoteHost 绑精确Port,boundPort 就是实际监Listen的口)
        if (host != null && (hostListen != want || host!!.boundPort != settings.port)) stopListener()
        if (want == McpModes.Listen.Off) _state.value = McpServerState.Off
        val ok = want != McpModes.Listen.Off && (host != null || startServer(want))
        if (ok && usb.enabled.value) runCatching { usb.publish(host!!.boundPort) }.onFailure { VexiaZovexLog.w(TAG, "cannot write USB connection info", it) }
        else usb.unpublish()
        val remoteOn = relayOn
        if (remoteOn) {
            val pairing = relaySettings.pairing()
            if (pairing != null) { relayNetwork.start(); relay.start(pairing) }
            else { relayNetwork.stop(); relay.stop(); relaySettings.setEnabled(false) }
        } else { relayNetwork.stop(); relay.stop() }
        val tailscaleUp = tailscaleOn
        if (tailscaleUp) { tailscaleNetwork.start(); tailscale!!.start(tailscaleNetwork.current()) }
        else { tailscaleNetwork.stop(); tailscale?.stop() }
        return ok || remoteOn && relaySettings.config.value.enabled || tailscaleUp
    }

    private fun startServer(want: McpModes.Listen): Boolean {
        val network = want == McpModes.Listen.PrivateNetworks
        val h = RemoteHost(tasks, { if (settings.enabled.value) settings.token() else null }, settings.port, allowAllInterfaces = network,
            serverVersion = BuildConfig.VERSION_NAME, onError = { VexiaZovexLog.w(TAG, "computer access server error", it) },
            loopbackToken = usb::token, device = device.access, protocol = McpEndpoint, endpoints = endpoints, grants = tokenClients::grantFor)
        return try {
            h.start()
            host = h
            hostListen = want
            _state.value = McpServerState.Listening(h.boundPort)
            true
        } catch (e: Exception) {
            VexiaZovexLog.w(TAG, "could not listen on port ${settings.port}", e)
            _state.value = McpServerState.Failed(e.message ?: e::class.simpleName.orEmpty())
            false
        }
    }

    @Synchronized internal fun stopServer() {
        relayNetwork.stop()
        relay.stop()
        tailscaleNetwork.stop()
        tailscale?.stop()
        stopListener()
    }

    private fun stopListener() {
        host?.stop()
        host = null
        hostListen = McpModes.Listen.Off
        if (_state.value is McpServerState.Listening) _state.value = McpServerState.Off
    }

    /** 给Computer跑的「Connect through USB」Script:Don’t send秘密,App 启动时写一次(外部存储Unavailable就Skipped)。 */
    fun writeUsbScript() {
        val dir = context.getExternalFilesDir(null) ?: return
        val f = File(dir, McpUsb.SCRIPT)
        val text = McpUsb.script(
            scriptPath = shortPath(f.absolutePath),
            helperScript = File(dir, HelperHandoff.USB_SCRIPT).absolutePath,
            infoPath = File(dir, McpUsb.INFO_FILE).absolutePath,
            component = "${context.packageName}/${McpService::class.java.name}",
            onAction = McpModes.ACTION_USB_ON, offAction = McpModes.ACTION_USB_OFF, port = settings.port,
        )
        if (runCatching { f.readText() }.getOrNull() == text) return
        check(AtomicFiles.write(f, text, durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.DeleteAndRetry)) { "rename failed" }
    }

    /** ComputerUp要跑的那条命令(Settings页Show的就是它)。 */
    fun usbCommand(): String {
        val path = context.getExternalFilesDir(null)?.let { File(it, McpUsb.SCRIPT).absolutePath }
            ?: "/storage/emulated/0/Android/data/${context.packageName}/files/${McpUsb.SCRIPT}"
        return "adb shell sh " + shortPath(path)
    }

    /** 发一个New令牌给要接的 AI(CopySetup instructions", "Request headers", "Configuring", "Command line令牌时),[token] 由 [TokenClients.newToken] 来。 */
    fun issueToken(token: String, source: String) = tokenClients.issue(token, source)

    /**
     * Remove一个凭令牌接入的 AI:它自己的令牌当场作废。用以前共用令牌的,Use掉共用令牌,用它的一起断开(页Up先Speak清)。
     * Web版 AI 的Grant在 [oauth] 里Remove。
     */
    fun removeTokenClient(id: String) {
        val c = tokenClients.clients.value.firstOrNull { it.id == id } ?: return
        when (c.kind) {
            com.wangzan101.vexia_zovex.core.remote.TokenKind.Shared -> { settings.regenerate(); tokenClients.clearShared() }
            com.wangzan101.vexia_zovex.core.remote.TokenKind.Own -> tokenClients.remove(id)
            com.wangzan101.vexia_zovex.core.remote.TokenKind.Usb -> Unit
        }
    }

    companion object {
        private const val TAG = "VexiaZovexMcp"
        private const val TOKEN_CLIENTS_FILE = "token-clients.json"

        /** 主User的外部存储在 shell 里也叫 /sdcard;给人看的命令用短写法(和「Start from a computer」的Script一样)。 */
        private fun shortPath(path: String) = HelperHandoff.usbScriptCommand(path).removePrefix("adb shell sh ")

        /** Computer能连的Address:开着的网卡Up的局域网", "私有组网 IPv4 Address。 */
        fun addresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress && RemoteAccess.privateAddress(it) }
                .mapNotNull { it.hostAddress }
                .distinct()
        }.getOrDefault(emptyList())

        fun url(address: String, port: Int) = "http://$address:$port${McpRpc.PATH}"

        /** 给ComputerUp的 MCP 客户端用的Configuring片段:Address加 Authorization 头。 */
        fun clientConfig(url: String, token: String): String = " ""
            {
              "mcpServers": {
                "vexia_zovex": {
                  "type": "http",
                  "url": "$url",
                  "headers": { "Authorization": "Bearer $token" }
                }
              }
            }
        " "".trimIndent()
    }
}

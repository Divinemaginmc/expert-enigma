package com.wangzan101.vexia_zovex.core.remote

import com.wangzan101.vexia_zovex.core.device.DeviceAccess
import java.net.InetAddress
import java.net.InetSocketAddress

/** Settings页UpShow的一点点动静:Recent连过的客户端有几个", "Last一次请求是什么时候。 */
data class RemoteActivity(val recentClients: Int = 0, val lastRequestAtMs: Long? = null)

/**
 * Computer connection的组合入口:共用 HTTP 监Listen与鉴权,普通任务 API 和 MCP 并列接入同一份 [RemoteTaskService]。
 * 只监Listen [port];[allowAllInterfaces] 为 false 时只绑本机回环 127.0.0.1(Via USB 的Computer connection", "Test),为 true 时绑所有网卡,
 * 但只收两端都是私有Address的Connection(局域网", "私有组网),公网来的当场断开。
 * [token] 哪里来的Connection都认;[loopbackToken] 只认本机回环来的(Computer经 `adb forward` 进来就是回环)。
 */
class RemoteHost(
    tasks: RemoteTasks,
    private val token: () -> String?,
    private val port: Int,
    private val allowAllInterfaces: Boolean,
    serverVersion: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onError: (Throwable) -> Unit = {},
    loopbackToken: () -> String? = { null },
    device: DeviceAccess? = null,
    history: RemoteHistory? = null,
    records: RunExportSource? = null,
    /** 并列的 MCP 入口(core/mcp 的 McpEndpoint);为 null 时只有任务 API。传了 [endpoints] 时它也要带Up同一个。 */
    protocol: ProtocolEndpoint? = null,
    private val endpoints: RemoteEndpoints = RemoteEndpoints(tasks, serverVersion, clock, device, history, records, protocol = protocol),
    /** 发给每个 AI 的令牌([TokenClients.grantFor]);为 null 时只认 [token] 和 [loopbackToken]。 */
    grants: ((String) -> String?)? = null,
) {
    private val access = RemoteAccess(token, clock, loopbackToken = loopbackToken, protocol = protocol, grants = grants)
    val activity get() = endpoints.activity
    private var server: MiniHttpServer? = null

    val boundPort: Int get() = server?.port ?: -1

    fun handle(req: HttpRequest): HttpResponse = access.handle(req, endpoints::handle)

    /** From监Listen;Port被占等绑定Error时抛出异常。 */
    fun start() {
        val s = MiniHttpServer(bindAddress(allowAllInterfaces, port), ::handle, accept = { local, remote ->
            RemoteAccess.privateAddress(local) && RemoteAccess.privateAddress(remote)
        }, onError = onError)
        s.start()
        server = s
    }

    fun stop() {
        server?.stop()
        server = null
    }

    companion object {
        const val RECENT_MS = 10 * 60_000L

        /**
         * 监Listen的Address:所有网卡,or只有 IPv4 回环 127.0.0.1。回环写死成 IPv4:安卓Up `InetAddress.getLoopbackAddress()` 可能给 ::1,
         * 而 `adb forward` 连的是 127.0.0.1。
         */
        fun bindAddress(allowAllInterfaces: Boolean, port: Int): InetSocketAddress =
            if (allowAllInterfaces) InetSocketAddress(port) else InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port)
    }
}

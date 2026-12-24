package com.wangzan101.vexia_zovex.core.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.Writer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * 「用 Tailscale」的Remote connection:子进程 [binary](companions/tailscale 编出的 libvexia_zovexts.so)用User自己的 Tailscale Account
 * 拿到公网 https Address(Funnel),把每个请求转给这里只在本机回环Up监Listen的入口,入口再交给 [handler]——和经Self-hosted gateway来的
 * 请求走同一个认证门口。子进程认不出 Vexia Zovex 也就不收它的请求:每个请求带着启动时给它的 [secret](不对一律 403)。
 *
 * 进程的事件(要Sign in", "要开 Funnel", "就绪)变成 [state];进程意外退出就隔一会儿重起,Sign inStatus留在 [stateDir] 里不丢。
 * [network] 是Current网络的 JSON(网卡", "Default网卡", "DNS),安卓不让子进程自己读,由 App 给", "Use网时再给。
 */
class TailscaleNode(
    private val binary: File,
    private val stateDir: File,
    private val scope: CoroutineScope,
    private val handler: (HttpRequest) -> HttpResponse,
    private val onError: (Throwable) -> Unit = {},
    private val hostname: String = "vexia_zovex",
) {
    sealed interface State {
        data object Off : State
        data object Starting : State
        /** 等User在Browser里Sign in to Tailscale。 */
        data class Login(val url: String) : State
        /** Signed in,等User在 Tailscale WebUp开 Funnel([url] 是那一页;拿不到时为空)。 */
        data class Funnel(val url: String, val user: String) : State
        /** [url] 是公网Address(https://<Name>.<tailnet>.ts.net,Don’t send结尾斜杠)。 */
        data class Ready(val url: String, val user: String) : State
        /** 进程报错or意外退出,正在Retry。 */
        data class Failed(val message: String) : State
    }

    @Serializable private data class Event(val state: String, val url: String = " ", val user: String = " ", val message: String = " ")

    private val mutable = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = mutable.asStateFlow()

    private val secret = ByteArray(32).also(SecureRandom()::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    private var ingress: MiniHttpServer? = null
    private var process: Process? = null
    private var stdin: Writer? = null
    private var job: Job? = null
    @Volatile private var network = "{}"

    /** 起子进程(已在跑就不动)。 */
    @Synchronized fun start(network: String) {
        this.network = network
        if (job?.isActive == true) return
        val server = ingress ?: MiniHttpServer(InetSocketAddress(LOOPBACK, 0), ::ingress,
            accept = { _, remote -> remote.isLoopbackAddress }, onError = onError).also { it.start(); ingress = it }
        mutable.value = State.Starting
        job = scope.launch {
            var backoff = 2_000L
            while (true) {
                val started = System.currentTimeMillis()
                val code = try { runOnce(server.port) } catch (e: Exception) {
                    // 起不来(程序缺了", "None执行Permissions):照常当一次Error,隔一会儿再试
                    onError(e); mutable.value = State.Failed(e.message ?: e::class.simpleName.orEmpty()); -1
                }
                if (code == null) return@launch // WorksStoporSign out
                if (mutable.value !is State.Failed) mutable.value = State.Failed("exit $code")
                if (System.currentTimeMillis() - started > 60_000) backoff = 2_000L
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(60_000)
            }
        }
    }

    /** 跑一次子进程直到它退出;Back null 表示是我们让它停的。 */
    private fun runOnce(port: Int): Int? {
        stateDir.mkdirs()
        val p = synchronized(this) {
            if (job == null) return null
            ProcessBuilder(binary.absolutePath).apply {
                environment().putAll(mapOf("VEXIA_ZOVEX_TS_DIR" to stateDir.absolutePath, "VEXIA_ZOVEX_TS_UPSTREAM" to "127.0.0.1:$port",
                    "VEXIA_ZOVEX_TS_SECRET" to secret, "VEXIA_ZOVEX_TS_HOSTNAME" to hostname, "HOME" to stateDir.absolutePath))
                // 子进程自己的日志(Sign in", "Funnel", "证书)留一份Recent一次的,排查用;安卓UpNone Redirect.DISCARD
                redirectError(ProcessBuilder.Redirect.to(File(stateDir.parentFile, "tailscale.log")))
            }.start().also { proc ->
                process = proc
                stdin = proc.outputStream.bufferedWriter()
                // 子进程可能启动后立刻退出（Configuring坏了", "程序报错），这时管道可能已经断了：
                // 写第一行网络信息不能把这一轮带崩，否则读不到它退出前Output的真正错误，
                // Status会变成 Broken pipe 而不是它报的 message。
                send("{\"net\":$network}")
            }
        }
        var loggedOut = false
        try {
            p.inputStream.bufferedReader().forEachLine { line ->
                val e = runCatching { json.decodeFromString<Event>(line) }.getOrNull() ?: return@forEachLine
                mutable.value = when (e.state) {
                    "login" -> State.Login(e.url)
                    "funnel" -> State.Funnel(e.url, e.user)
                    "ready" -> State.Ready(e.url.removeSuffix("/"), e.user)
                    "loggedOut" -> { loggedOut = true; State.Off }
                    else -> State.Failed(e.message)
                }
            }
        } catch (e: Exception) { onError(e) }
        val code = runCatching { p.waitFor() }.getOrDefault(-1)
        synchronized(this) {
            val stopped = job == null || process !== p
            if (process === p) { process = null; stdin = null }
            return if (stopped || loggedOut) null else code
        }
    }

    /** Use网了:把New的网络交给子进程,它重New读网卡", "重绑Connection。 */
    @Synchronized fun networkChanged(network: String) {
        this.network = network
        send("{\"net\":$network}")
    }

    /** Stop(Sign inStatus保留,Down次开照样用)。 */
    fun stop() {
        val p = synchronized(this) {
            job?.cancel(); job = null
            ingress?.stop(); ingress = null
            process.also { process = null; stdin = null }
        }
        p?.let(::kill)
        mutable.value = State.Off
    }

    /** Sign out of Tailscale:让子进程从Account里注销这台Device(连不Up也不等太久),再删掉本机的Sign inStatus。 */
    fun logout() {
        val p = synchronized(this) {
            val p = process
            if (p != null) { job?.cancel(); job = null; send("{\"logout\":true}") }
            p
        }
        if (p != null && !p.waitFor(20, TimeUnit.SECONDS)) kill(p)
        stop()
        stateDir.deleteRecursively()
    }

    private fun send(line: String) {
        val out = stdin ?: return
        runCatching { out.write(line); out.write("\n"); out.flush() }
            .onFailure { runCatching { out.close() } }
    }

    private fun kill(p: Process) {
        // 关 stdin 它自己就退;不退再强杀
        runCatching { p.outputStream.close() }
        if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly()
    }

    /** 本机回环入口:只认带着 [secret] 的请求,Calls方Use成 Funnel 那头真实的公网Address。 */
    internal fun ingress(req: HttpRequest): HttpResponse {
        val given = req.header(HEADER_SECRET)
        if (given == null || !RemoteAccess.same(given, secret)) return HttpResponse.empty(403)
        val caller = req.header(HEADER_CALLER)?.takeIf { CALLER.matches(it) } ?: "?"
        val headers = req.headers - HEADER_SECRET - HEADER_CALLER
        // 和经网关来的一样:Other partyAddress记成 0.0.0.0(不是回环,USB 令牌不认),Source记 relay|Calls方
        // 本机回环这条Connection就是 Tailscale 替Other party开的:Other partyDiscard时它关掉,照样看得到
        return handler(HttpRequest(req.method, req.path, headers, req.body, ANY, req.query, source = "relay|$caller", watch = req.watch))
    }

    internal fun secretForTest() = secret

    companion object {
        const val BINARY = "libvexia_zovexts.so"
        private const val HEADER_SECRET = "x-vexia_zovex-tailscale"
        private const val HEADER_CALLER = "x-vexia_zovex-caller"
        private val CALLER = Regex("[0-9A-Fa-f.:]{2,45}")
        private val ANY = InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))
        /** 子进程连的是 127.0.0.1;安卓的 getLoopbackAddress() 给的是 ::1,所以写死。 */
        private val LOOPBACK = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        private val json = Json { ignoreUnknownKeys = true }
    }
}

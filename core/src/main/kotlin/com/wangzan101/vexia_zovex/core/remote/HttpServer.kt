package com.wangzan101.vexia_zovex.core.remote

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/** 一次 HTTP 请求。头名一律Small写;[remote] 是Other party的Address(限流", "近期Connection按它算)。 */
class HttpRequest(
    val method: String,
    val path: String,
    val headers: Map<String, String>,
    val body: ByteArray,
    val remote: InetAddress,
    val query: String = " ",
    /** Error冷却按它记。本地监Listen就是Other partyAddress;经网关转发的是网关看到的Calls方Address,与本地Address分开记。 */
    val source: String = remote.hostAddress ?: "?",
    /** 已认证Connection的任务归属;未经过 RemoteAccess 的适配器Calls只Use兼容作用域。 */
    val accessOwner: String? = null,
    /** 凭Web版 AI Grant来的:是哪个Grant过的客户端(编号和它报的Name);凭令牌来的为 null。 */
    val accessClient: RemoteOAuth.ClientRef? = null,
    /** 这次请求的Connection还在不在(Other partyDiscard时关掉Connection);经网关转来的NoneConnection可看,为 null。 */
    val watch: ConnectionWatch? = null,
    /** 凭自己的令牌([TokenClients] 发的)来的:是哪个 AI 的令牌(它的编号);别的令牌为 null。 */
    val accessGrant: String? = null,
) {
    fun header(name: String): String? = headers[name.lowercase()]
    /** 独立令牌用鉴权得到的编号认客户端。网关不转 User-Agent,同一Source可能有多个客户端。 */
    internal val grantKey: String? = accessGrant?.let { "grant:$it" }
    /** None独立令牌时,仍按Source和 User-Agent 记住握手时的Name。 */
    val connection: String get() = grantKey ?: header("user-agent")?.take(80)?.let { "$source|$it" } ?: source
    fun ownedBy(owner: String, client: RemoteOAuth.ClientRef? = null, grant: String? = null) =
        HttpRequest(method, path, headers, body, remote, query, source, owner, client, watch, grant)
    fun watched(watch: ConnectionWatch) = HttpRequest(method, path, headers, body, remote, query, source, accessOwner, accessClient, watch, accessGrant)
}

class HttpResponse(val status: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap()) {
    companion object {
        fun json(status: Int, text: String, extra: Map<String, String> = emptyMap()) =
            HttpResponse(status, text.toByteArray(Charsets.UTF_8), mapOf("Content-Type" to "application/json") + extra)

        fun empty(status: Int, extra: Map<String, String> = emptyMap()) = HttpResponse(status, ByteArray(0), extra)
    }
}

/** 请求本身不合 HTTP 规矩(太Large", "Format不对):直接回 [status] 并断开。 */
class HttpProtocolException(val status: Int, message: String) : IOException(message)

/**
 * 只为Computer connection用的极简 HTTP/1.1 Server:一个Port", "每个Connection一个线程", "Connection数有Up限,Request headers和正文都有LargeSmallUp限。
 * 只认 Content-Length 和 chunked 两种正文;不做 TLS(只在局域网和私有网络里用,靠Access token把关)。
 * [accept] 按两端Address决定收不收这个Connection(不收就当场关掉,不回任何字节)。
 */
class MiniHttpServer(
    private val bind: InetSocketAddress,
    private val handler: (HttpRequest) -> HttpResponse,
    private val accept: (local: InetAddress, remote: InetAddress) -> Boolean = { _, _ -> true },
    private val maxConnections: Int = 16,
    private val readTimeoutMs: Int = 30_000,
    private val onError: (Throwable) -> Unit = {},
) {
    private val running = AtomicBoolean(false)
    private val slots = Semaphore(maxConnections)
    private val open = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Socket, Boolean>())
    @Volatile private var server: ServerSocket? = null

    /** 实际监Listen的Port(给 0 时由系统挑)。 */
    val port: Int get() = server?.localPort ?: -1

    /** 绑定Port并From收Connection;绑定Error抛出异常(Port被占等)。 */
    @Synchronized fun start() {
        check(!running.get()) { "already running" }
        val s = ServerSocket()
        s.reuseAddress = true
        try { s.bind(bind, 32) } catch (e: IOException) { s.close(); throw e }
        server = s
        running.set(true)
        Thread({ acceptLoop(s) }, "remote-accept").apply { isDaemon = true }.start()
    }

    @Synchronized fun stop() {
        running.set(false)
        runCatching { server?.close() }
        server = null
        open.forEach { runCatching { it.close() } }
        open.clear()
    }

    private fun acceptLoop(s: ServerSocket) {
        while (running.get()) {
            val socket = try { s.accept() } catch (e: IOException) { if (running.get()) onError(e); break }
            if (!accept(socket.localAddress, socket.inetAddress)) { runCatching { socket.close() }; continue }
            if (!slots.tryAcquire()) {
                runCatching { socket.soTimeout = 2_000; write(socket.getOutputStream(), HttpResponse.empty(503), close = true); socket.close() }
                continue
            }
            open += socket
            Thread({
                try { serve(socket) } finally {
                    open -= socket
                    runCatching { socket.close() }
                    slots.release()
                }
            }, "remote-conn").apply { isDaemon = true }.start()
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = readTimeoutMs
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            while (running.get()) {
                val request = try { readRequest(input, socket.inetAddress, output) ?: return } catch (e: HttpProtocolException) {
                    write(output, HttpResponse.empty(e.status), close = true)
                    return
                }
                val watcher = Watcher(socket, input, readTimeoutMs)
                val response = try { handler(request.watched(watcher.watch)) } catch (e: Exception) { onError(e); HttpResponse.empty(500) }
                    finally { watcher.stop() }
                val close = request.header("connection")?.split(',')
                    ?.any { it.trim().equals("close", ignoreCase = true) } == true
                write(output, response, close, headOnly = request.method == "HEAD")
                if (close) return
            }
        } catch (_: SocketException) {
        } catch (_: java.net.SocketTimeoutException) {
        } catch (e: IOException) {
            onError(e)
        }
    }

    /**
     * 盯着一次请求的Connection:处理它的那段Time里,Other party关掉Connection(读到结尾)就算Discard了。要等的Calls问起时([ConnectionWatch.awaitGone])
     * 才开一个线程,一Small段一Small段地读;读到Other party又发来的字节(Next match请求)就放回去", "不再盯。处理完先Stop它,再接着读Next match请求。
     */
    private class Watcher(private val socket: Socket, private val input: BufferedInputStream, private val readTimeoutMs: Int) {
        @Volatile private var stopped = false
        private var thread: Thread? = null
        val watch = ConnectionWatch { w ->
            synchronized(this) {
                if (stopped || thread != null) return@synchronized
                thread = Thread({ loop(w) }, "remote-watch").apply { isDaemon = true; start() }
            }
        }

        private fun loop(w: ConnectionWatch) {
            try {
                socket.soTimeout = TICK_MS
                while (!stopped) {
                    input.mark(1)
                    val b = try { input.read() } catch (_: java.net.SocketTimeoutException) { continue }
                    if (b < 0) { w.markGone(); return }
                    input.reset()
                    return
                }
            } catch (_: IOException) {
                w.markGone()
            }
        }

        fun stop() {
            val t = synchronized(this) { stopped = true; thread } ?: return
            t.join()
            runCatching { socket.soTimeout = readTimeoutMs }
        }

        companion object {
            /** 一Small段读多久:Stop它最多多等这么久。 */
            const val TICK_MS = 100
        }
    }

    companion object {
        const val MAX_HEAD = 16 * 1024
        const val MAX_BODY = 256 * 1024

        /**
         * 读一个请求;Other party在请求From前关了Connection时Back null。Other party先问能不能发正文(`Expect: 100-continue`,
         * Command lineTools发稍Large的正文时会这样)而给了 [output] 时,先答一句「Resume」,免得它干等。
         */
        fun readRequest(input: InputStream, remote: InetAddress, output: OutputStream? = null): HttpRequest? {
            val head = readHead(input) ?: return null
            val lines = head.split("\r\n")
            val parts = lines.first().split(' ')
            if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw HttpProtocolException(400, "bad request line")
            val headers = HashMap<String, String>()
            for (line in lines.drop(1)) {
                if (line.isEmpty()) continue
                val colon = line.indexOf(':')
                if (colon <= 0) throw HttpProtocolException(400, "bad header")
                val name = line.substring(0, colon).trim().lowercase()
                val value = line.substring(colon + 1).trim()
                // 同名头合并;Content-Length 重复且不同时按坏请求
                headers[name] = headers[name]?.let { old ->
                    if (name == "content-length" && old != value) throw HttpProtocolException(400, "conflicting length")
                    if (name == "content-length") old else "$old, $value"
                } ?: value
            }
            if (output != null && headers["expect"].equals("100-continue", ignoreCase = true)) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                output.flush()
            }
            val body = when {
                headers["transfer-encoding"]?.lowercase()?.contains("chunked") == true -> readChunked(input)
                headers["content-length"] != null -> {
                    val n = headers["content-length"]!!.toLongOrNull() ?: throw HttpProtocolException(400, "bad length")
                    if (n < 0) throw HttpProtocolException(400, "bad length")
                    if (n > MAX_BODY) throw HttpProtocolException(413, "body too large")
                    readExactly(input, n.toInt())
                }
                else -> ByteArray(0)
            }
            val target = parts[1]
            return HttpRequest(parts[0], target.substringBefore('?'), headers, body, remote, target.substringAfter('?', " "))
        }

        private fun readHead(input: InputStream): String? {
            val buf = ByteArrayOutputStream()
            var matched = 0
            val end = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
            while (matched < 4) {
                val b = input.read()
                if (b < 0) {
                    if (buf.size() == 0) return null
                    throw HttpProtocolException(400, "truncated head")
                }
                // 两个请求之间多出来的空行Ignore
                if (buf.size() == 0 && (b == '\r'.code || b == '\n'.code)) continue
                buf.write(b)
                if (buf.size() > MAX_HEAD) throw HttpProtocolException(431, "head too large")
                matched = if (b.toByte() == end[matched]) matched + 1 else if (b.toByte() == end[0]) 1 else 0
            }
            return String(buf.toByteArray(), 0, buf.size() - 4, Charsets.ISO_8859_1)
        }

        private fun readExactly(input: InputStream, n: Int): ByteArray {
            val out = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = input.read(out, off, n - off)
                if (r < 0) throw HttpProtocolException(400, "truncated body")
                off += r
            }
            return out
        }

        private fun readLine(input: InputStream): String {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b < 0) throw HttpProtocolException(400, "truncated chunk")
                if (b == '\n'.code) return sb.toString().trimEnd('\r')
                sb.append(b.toChar())
                if (sb.length > 1024) throw HttpProtocolException(400, "chunk line too long")
            }
        }

        private fun readChunked(input: InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            while (true) {
                val size = readLine(input).substringBefore(';').trim().toIntOrNull(16) ?: throw HttpProtocolException(400, "bad chunk")
                // 按剩余额度检查,避免相加溢出后放行超Large分块并尝试分配内存。
                if (size < 0 || size > MAX_BODY - out.size()) throw HttpProtocolException(413, "body too large")
                if (size == 0) {
                    while (readLine(input).isNotEmpty()) Unit
                    return out.toByteArray()
                }
                out.write(readExactly(input, size))
                readLine(input)
            }
        }

        private val REASONS = mapOf(
            200 to "OK", 201 to "Created", 202 to "Accepted", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden",
            404 to "Not Found", 405 to "Method Not Allowed", 406 to "Not Acceptable", 409 to "Conflict", 413 to "Payload Too Large",
            415 to "Unsupported Media Type", 429 to "Too Many Requests", 431 to "Request Header Fields Too Large",
            500 to "Internal Server Error", 503 to "Service Unavailable",
        )

        /** HEAD 保留正文对应的响应头和长度，但不Send正文。 */
        fun write(output: OutputStream, r: HttpResponse, close: Boolean, headOnly: Boolean = false) {
            val head = StringBuilder("HTTP/1.1 ${r.status} ${REASONS[r.status] ?: "Status"}\r\n")
            r.headers.forEach { (k, v) -> head.append(k).append(": ").append(v).append("\r\n") }
            head.append("Content-Length: ").append(r.body.size).append("\r\n")
            head.append("Cache-Control: no-store\r\n")
            if (close) head.append("Connection: close\r\n")
            head.append("\r\n")
            output.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            if (!headOnly) output.write(r.body)
            output.flush()
        }
    }
}

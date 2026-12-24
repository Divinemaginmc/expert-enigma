package com.wangzan101.vexia_zovex.cap.web

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.core.workspace.SandboxTree
import com.wangzan101.vexia_zovex.core.workspace.GatedFile
import com.wangzan101.vexia_zovex.core.workspace.SandboxError
import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate
import com.wangzan101.vexia_zovex.core.cap.web.DownloadAddressPolicy
import com.wangzan101.vexia_zovex.core.cap.web.DownloadInfo
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * WebDownload:Files落在本Conversation workspaces的 downloads/ Down(Sandbox里看到的是 /workspace/downloads/<Name>)。
 * Workspace只是 App 私有Directory里的一个Device folders,Download不依赖Sandbox。Download的Files只Save,不Open", "不安装(APK 也一样)。
 *
 * - Name取 Content-Disposition(优先 filename*),否则取页面在链接Up给的Name(`<a download>`,由页面Script问来),再否则取URLLast一段
 *   (blob:/data: 的URL不算);Name的清洗见 [cleanName](Built-in browser的Download也用这一套),重名加「 (2)」。Name是Web给的,交给Model时标明是Web data。
 * - 落盘经 [gate]:在 downloads/ 里New(从不覆盖已有的Name),按句柄核实后在同一个句柄Up写;Error只删这个Files本身。
 *   downloads/ 被Use成链接(Sandbox里的命令做得到)时Refuse,标 unsafe_path。
 * - 请求带Up该URL的 Cookie(每次跳转都按跳转后的Address取)", "UA 与Source页;只取 http/https。
 *   每一跳都过 [addressRefusal](与 web_navigate 同一条规则,另外不许本机与局域网),跳到不许的Address标 blocked_redirect;
 *   域名解析到内网也Refuse([dns])。
 * - 单FilesUp限 [maxBytes],超出Medium止", "删掉半截Files", "标 too_large;blob:/data: 的ContentUp限 [maxBlobBytes]。
 * - 一个任务至多 [maxFiles] 个Files", "共 [maxTotalBytes](download_limit);一次Download(含所有跳转)至多 [timeoutMs](timed_out)。
 */
class WebDownloads(
    private val workspaceDir: File,
    private val gate: WorkspaceFileGate,
    /** Workspace所在那棵树的锁:Download落盘在它的License里写。 */
    private val tree: SandboxTree,
    http: OkHttpClient,
    private val cookies: (String) -> String?,
    private val scope: CoroutineScope,
    private val maxBytes: Long = 200L shl 20,
    private val maxBlobBytes: Long = 20L shl 20,
    private val maxFiles: Int = 50,
    private val maxTotalBytes: Long = 1L shl 30,
    private val timeoutMs: Long = 10 * 60_000L,
    /** 不能取的原因(null = 能取);Test里放行本机的TestServer器。 */
    private val addressRefusal: (String) -> String? = DownloadAddressPolicy::refusal,
    dns: Dns = DownloadAddressPolicy.guardedDns(),
) {
    private class Entry(val file: String, val mime: String?) {
        @Volatile var bytes = 0L
        @Volatile var status = RUNNING
        @Volatile var error: String? = null
        /** 写入用的句柄(已过关口核实);Until(DoneorError)时关掉。 */
        var gated: GatedFile? = null
        /** 占着任务额度(一个Files + [charged] 个已写的字节)。 */
        var counted = false
        var charged = 0L
    }

    private val entries = mutableListOf<Entry>()
    /** 额度:占着的Files数与已写字节数,都在 synchronized(entries) 里Change。 */
    private var files = 0
    private var totalBytes = 0L

    private val client = http.newBuilder()
        // 跳转自己一跳一跳走,每一跳都查Address
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(dns)
        // 跳转后的每一次请求都按它自己的Address带 Cookie
        .addNetworkInterceptor { chain ->
            val req = chain.request()
            val c = cookies(req.url.toString())
            chain.proceed(if (c.isNullOrEmpty()) req else req.newBuilder().header("Cookie", c).build())
        }
        .build()

    /** 正在问页面要Name", "还没登记的Download。 */
    private val naming = AtomicInteger()

    /**
     * 页面给Download起的Name(`<a download>`)只在页面里,Download监Listen拿不到:先用 [pageName] 问页面,问到(or问不到)后交给 [then] 登记。
     * 问Name的这一会儿也算Download已From,[awaitNamed] 等它们登记完。[then] 在写 `files/sandbox/` 的License里跑(见 SandboxTree)。
     */
    fun withPageName(pageName: suspend () -> String?, then: (String?) -> Unit) {
        naming.incrementAndGet()
        scope.launch {
            try {
                val name = try { pageName() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                tree.shared { then(name) }
            } finally {
                naming.decrementAndGet()
            }
        }
    }

    /** 等正在问Name的Download都登记Up,至多 [capMs]。 */
    suspend fun awaitNamed(capMs: Long) {
        withTimeoutOrNull(capMs) { while (naming.get() > 0) delay(NAMING_POLL_MS) }
    }

    /**
     * FromDownload [url];立即BackSandbox路径,Status先是 running。[suggested] 是页面给的Name。
     * [viaPage]:自己因 TLS / 握手一类的错误连不Up时(还没写进任何字节)Change由页面用Browser自己的网络栈去取(至多给的字节数);
     * 取到为 (Content, 类型),取不到为 null。不给就不Use。Calls方只在URL和页面同源时给它(页面那边也只取同源", "不跟随跳转);
     * Use路前再过一遍Address规则。
     */
    fun start(
        url: String, ua: String, contentDisposition: String?, mime: String?, referer: String?, suggested: String? = null,
        viaPage: (suspend (Long) -> Pair<ByteArray, String?>?)? = null,
    ): String {
        val name = fileName(contentDisposition, url, mime, suggested)
        if (WebUrlPolicy.checkNavigable(url) != null || !(url.startsWith("http://", true) || url.startsWith("https://", true))) {
            return failed(name, mime, "not_a_web_address")
        }
        addressRefusal(url)?.let { return failed(name, mime, "$BLOCKED_ADDRESS ($it)") }
        val entry = reserve(name, mime)
        if (entry.status == FAILED) return entry.file
        scope.launch {
            val unreached = try {
                tree.shared { fetch(url, ua, referer, entry) }
            } catch (e: CancellationException) {
                fail(entry, "cancelled")
                throw e
            } catch (e: Exception) {
                VexiaZovexLog.w(TAG, "download failed", e)
                networkError(e)
            }
            if (unreached != null) fallBack(entry, url, unreached, viaPage)
        }
        return entry.file
    }

    /**
     * 自己没连Up([reason] 带着真实的Error类型):是 TLS / 握手一类", "给了 [viaPage]", "Address仍过得了规则时Change由页面去取,
     * 取到就存Down;否则照原因记Error。
     */
    private suspend fun fallBack(entry: Entry, url: String, reason: String, viaPage: (suspend (Long) -> Pair<ByteArray, String?>?)?) {
        val usable = viaPage?.takeIf { reason.startsWith(TLS_ERROR) && addressRefusal(url) == null }
        val got = usable?.let { read ->
            try { read(maxBlobBytes) } catch (e: CancellationException) { fail(entry, "cancelled"); throw e } catch (e: Exception) { null }
        }
        if (got == null) return fail(entry, reason)
        if (got.first.size > maxBlobBytes) return fail(entry, TOO_LARGE)
        tree.shared { write(entry, got.first) }
    }

    /** 页面Script读出来的 blob: Content,or解出来的 data: Content,直接存Down。 */
    fun save(sourceUrl: String, contentDisposition: String?, mime: String?, bytes: ByteArray, suggested: String? = null): String {
        val name = localName(sourceUrl, contentDisposition, mime, suggested)
        if (bytes.size > maxBlobBytes) return failed(name, mime, TOO_LARGE)
        val entry = reserve(name, mime)
        if (entry.status == FAILED) return entry.file
        write(entry, bytes)
        return entry.file
    }

    /**
     * blob: Download:先登记(running),再由 [read] 让页面把Content读出来(至多 [maxBlobBytes]);读不出给原因。
     * [read] Back (Content, 页面报的类型) orError原因。
     */
    fun startFrom(
        sourceUrl: String, contentDisposition: String?, mime: String?, suggested: String? = null,
        read: suspend (Long) -> Pair<ByteArray, String?>?,
    ): String {
        val name = localName(sourceUrl, contentDisposition, mime, suggested)
        val entry = reserve(name, mime)
        if (entry.status == FAILED) return entry.file
        scope.launch {
            try {
                val got = read(maxBlobBytes) ?: return@launch fail(entry, "unreadable")
                if (got.first.size > maxBlobBytes) return@launch fail(entry, TOO_LARGE)
                tree.shared { write(entry, got.first) }
            } catch (e: CancellationException) {
                fail(entry, "cancelled")
                throw e
            } catch (e: BlobRefused) {
                fail(entry, e.reason)
            } catch (e: Exception) {
                VexiaZovexLog.w(TAG, "blob download failed", e)
                fail(entry, "unreadable")
            }
        }
        return entry.file
    }

    /** [startFrom] 的Read方报的明确原因(如 too_large)。 */
    class BlobRefused(val reason: String) : Exception(reason)

    private fun localName(sourceUrl: String, contentDisposition: String?, mime: String?, suggested: String?) =
        fileName(contentDisposition, sourceUrl.takeUnless { it.startsWith("blob:", true) || it.startsWith("data:", true) }.orEmpty(), mime, suggested)

    private fun write(entry: Entry, bytes: ByteArray) {
        try {
            if (!charge(entry, bytes.size.toLong())) return fail(entry, DOWNLOAD_LIMIT)
            entry.gated!!.write(bytes)
            entry.bytes = bytes.size.toLong()
            done(entry)
        } catch (e: IOException) {
            fail(entry, "write_failed")
        }
    }

    /** data: URL:按 base64 or百分号编码解出来存Down;解不出来记Error(见 [DataUrl])。 */
    fun dataUrl(url: String, contentDisposition: String?, suggested: String? = null): String =
        when (val content = DataUrl.decode(url, maxBlobBytes)) {
            is DataUrl.Content.Ok -> save(url, contentDisposition, content.mime, content.bytes, suggested)
            is DataUrl.Content.Failed -> failed(fileName(contentDisposition, " ", content.mime, suggested), content.mime, content.error)
        }

    fun list(): List<DownloadInfo> = synchronized(entries) {
        entries.map { DownloadInfo(it.file, it.bytes, it.mime, it.status, it.error) }
    }

    /** 这次之后NewFrom的Download;用来在触发Download的那次动作结果里提一句。 */
    fun count(): Int = synchronized(entries) { entries.size }

    fun since(count: Int): List<DownloadInfo> = list().drop(count)

    /**
     * 一跳一跳地取:每一跳先查Address;整个Download(含跳转与读正文)不超过 [timeoutMs]。
     * 连不Up(还没写进任何字节)时不记Error,Back原因交给Calls方Use路;其余情况自己记完,Back null。
     */
    private fun fetch(url: String, ua: String, referer: String?, entry: Entry): String? {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        var current = url.toHttpUrlOrNull() ?: return fail(entry, "not_a_web_address").let { null }
        var hops = 0
        while (true) {
            val left = (deadline - System.nanoTime()) / 1_000_000
            if (left <= 0) return fail(entry, TIMED_OUT).let { null }
            val req = Request.Builder().url(current).header("User-Agent", ua).apply { referer?.let { header("Referer", it) } }.build()
            val call = client.newCall(req)
            call.timeout().timeout(left, TimeUnit.MILLISECONDS)
            val resp = try {
                call.execute()
            } catch (e: IOException) {
                val reason = failureOf(e, hops, deadline)
                // TLS / 握手一类的错误", "而且还在第一跳:交给Calls方决定要不要Change由页面去取;Address被拒", "超时", "跳转后的错误照实记
                if (reason.startsWith(TLS_ERROR) && hops == 0) return reason
                return fail(entry, reason).let { null }
            }
            try {
                if (resp.isRedirect) {
                    val next = resp.header("Location")?.let { resp.request.url.resolve(it) } ?: return fail(entry, "http_${resp.code}").let { null }
                    if (++hops > MAX_REDIRECTS) return fail(entry, "too_many_redirects").let { null }
                    addressRefusal(next.toString())?.let { return fail(entry, "$BLOCKED_REDIRECT ($it)").let { null } }
                    current = next
                    continue
                }
                if (!resp.isSuccessful) return fail(entry, "http_${resp.code}").let { null }
                val body = resp.body ?: return fail(entry, "empty_response").let { null }
                if (body.contentLength() > maxBytes) return fail(entry, TOO_LARGE).let { null }
                val out = entry.gated ?: return null
                val input = body.byteStream()
                val buf = ByteArray(BUFFER)
                var total = 0L
                while (true) {
                    val n = try { input.read(buf) } catch (e: IOException) { return fail(entry, failureOf(e, hops, deadline)).let { null } }
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return fail(entry, TOO_LARGE).let { null }
                    if (!charge(entry, n.toLong())) return fail(entry, DOWNLOAD_LIMIT).let { null }
                    out.write(if (n == buf.size) buf else buf.copyOf(n))
                    entry.bytes = total
                    if (System.nanoTime() > deadline) return fail(entry, TIMED_OUT).let { null }
                }
                return done(entry).let { null }
            } finally {
                resp.close()
            }
        }
    }

    /** 被Address规则拦Down时带Up是哪个Address,例如 blocked_address (example.com resolves to 10.0.0.2, a local or private network address)。 */
    private fun failureOf(e: IOException, hops: Int, deadline: Long): String {
        val blocked = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<DownloadAddressPolicy.BlockedAddress>().firstOrNull()
        return when {
            blocked != null -> "${if (hops == 0) BLOCKED_ADDRESS else BLOCKED_REDIRECT} (${blocked.message})"
            System.nanoTime() >= deadline || e is java.io.InterruptedIOException -> TIMED_OUT
            else -> networkError(e)
        }
    }

    /**
     * 网络错误带Up真实的Error类型(最里层的原因),例如 tls_error (SSLHandshakeException: …)", "network_error (UnknownHostException: …);
     * 证书", "握手一类(SSLException)单独叫 tls_error。
     */
    private fun networkError(e: Throwable): String {
        val chain = generateSequence(e) { it.cause }.toList()
        val root = chain.last()
        val detail = root.message?.lineSequence()?.firstOrNull()?.take(MAX_ERROR_DETAIL)?.let { ": $it" }.orEmpty()
        val kind = if (chain.any { it is javax.net.ssl.SSLException }) TLS_ERROR else NETWORK_ERROR
        return "$kind (${root.javaClass.simpleName}$detail)"
    }

    /**
     * 占一个Name和一份额度:经关口在 downloads/ 里New空Files(不跟随链接", "不覆盖已有的),句柄留着写。
     * 额度不够orDirectory不安全时Back一条已Error的Records。
     */
    private fun reserve(name: String, mime: String?): Entry = synchronized(entries) {
        if (files >= maxFiles) return failedEntry(name, mime, DOWNLOAD_LIMIT)
        // 关口Refuse(downloads/ 被Use成链接等)or建不了:记 unsafe_path
        val opened = try {
            gate.createNumbered(workspaceDir, DIR, name, MAX_SAME_NAME)
        } catch (e: SandboxError) {
            null
        } catch (e: IOException) {
            null
        } ?: return failedEntry(name, mime, UNSAFE_PATH)
        files++
        Entry("$SANDBOX_DIR/${opened.first}", mime).also {
            it.gated = opened.second
            it.counted = true
            entries += it
        }
    }

    /** Remember [n] 个刚写的字节;任务总量超了为 false。 */
    private fun charge(entry: Entry, n: Long): Boolean = synchronized(entries) {
        if (totalBytes + n > maxTotalBytes) return false
        totalBytes += n
        entry.charged += n
        true
    }

    private fun done(entry: Entry) = synchronized(entry) {
        if (entry.status != RUNNING) return
        entry.status = DONE
        entry.gated?.close()
        entry.gated = null
    }

    private fun failed(name: String, mime: String?, error: String): String = failedEntry(name, mime, error).file

    private fun failedEntry(name: String, mime: String?, error: String): Entry =
        Entry("$SANDBOX_DIR/$name", mime).also { it.status = FAILED; it.error = error; synchronized(entries) { entries += it } }

    /** Error:删掉这个Download自己建的Files(句柄核实过的那个,Name被Use成别的就不动),退回额度。 */
    private fun fail(entry: Entry, error: String) {
        synchronized(entry) {
            if (entry.status != RUNNING) return
            entry.status = FAILED
            entry.error = error
            entry.gated?.let { g -> runCatching { g.delete() }; g.close() }
            entry.gated = null
        }
        synchronized(entries) {
            if (entry.counted) {
                entry.counted = false
                files--
                totalBytes -= entry.charged
            }
        }
    }

    companion object {
        const val RUNNING = "running"
        const val DONE = "done"
        const val FAILED = "failed"
        const val TOO_LARGE = "too_large"
        const val UNSAFE_PATH = "unsafe_path"
        const val BLOCKED_ADDRESS = "blocked_address"
        const val BLOCKED_REDIRECT = "blocked_redirect"
        const val DOWNLOAD_LIMIT = "download_limit"
        const val TIMED_OUT = "timed_out"
        const val NETWORK_ERROR = "network_error"
        const val TLS_ERROR = "tls_error"
        private const val MAX_ERROR_DETAIL = 120
        private const val MAX_REDIRECTS = 10
        /** Name是Web给的,交给Model前限长。 */
        const val MAX_NAME_CHARS = 80
        private const val TAG = "VexiaZovexDownloads"
        private const val DIR = "downloads"
        private const val SANDBOX_DIR = "/workspace/downloads"
        private const val BUFFER = 64 * 1024
        private const val MAX_SAME_NAME = 999
        private const val MAX_NAME_BYTES = 200
        private const val MAX_EXT_BYTES = 20
        private const val FALLBACK = "download"
        private const val NAMING_POLL_MS = 20L

        private val FILENAME_STAR = Regex(" ""filename\*\s*=\s*([^']*)'[^']*'([^;]+)" "", RegexOption.IGNORE_CASE)
        private val FILENAME_QUOTED = Regex(" ""filename\s*=\s*"((?:[^"\\]|\\.)*)" "" ", RegexOption.IGNORE_CASE)
        private val FILENAME_TOKEN = Regex(" ""filename\s*=\s*([^;\s]+)" "", RegexOption.IGNORE_CASE)
        /** 系统公共Directory(FAT 规则)不认的字符,Use成Down划线。 */
        private const val RESERVED_CHARS = ":*?\"<>|"
        /** 控制字符", "双向控制符与零宽字符:能把「exe」Show成「pdf」之类。 */
        private val UNSAFE_CHARS = Regex("[\\u0000-\\u001f\\u007f-\\u009f\\u061c\\u200b-\\u200f\\u202a-\\u202e\\u2066-\\u2069\\ufeff]")
        private val MIME_EXT = mapOf(
            "application/pdf" to "pdf", "text/csv" to "csv", "text/plain" to "txt", "application/json" to "json",
            "application/zip" to "zip", "image/png" to "png", "image/jpeg" to "jpg", "image/gif" to "gif", "image/webp" to "webp",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
            "application/vnd.ms-excel" to "xls", "application/msword" to "doc", "text/html" to "html",
        )

        /** Download的Files名:见类Speak明。[suggested] 是页面给的Name(`<a download>`),排在响应头之后", "URL之前。 */
        fun fileName(contentDisposition: String?, url: String, mime: String?, suggested: String? = null): String {
            val fromHeader = contentDisposition?.let { cd ->
                FILENAME_STAR.find(cd)?.let { m ->
                    val charset = m.groupValues[1].ifBlank { "UTF-8" }
                    runCatching { URLDecoder.decode(m.groupValues[2].trim().replace("+", "%2B"), charset) }.getOrNull()
                } ?: FILENAME_QUOTED.find(cd)?.groupValues?.get(1)?.replace(Regex(" ""\\(.)" ""), "$1")
                    ?: FILENAME_TOKEN.find(cd)?.groupValues?.get(1)
            }
            val fromUrl = runCatching { URI(url).rawPath }.getOrNull()?.substringAfterLast('/')
                ?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
            var name = clean(fromHeader ?: " ").ifEmpty { clean(suggested ?: " ") }.ifEmpty { clean(fromUrl ?: " ") }.ifEmpty { FALLBACK }
            if (!name.contains('.')) MIME_EXT[mime?.substringBefore(';')?.trim()?.lowercase()]?.let { name = "$name.$it" }
            return fitBytes(name)
        }

        /**
         * DownloadFiles名的清洗,Agent Download", "Web里点的Download", "Built-in browser交给系统Download的都用这一套:
         * 只留Last一段路径,去掉控制字符", "双向控制符与零宽字符,系统公共Directory不认的 `:*?"<>|` Use成Down划线,
         * 去掉首尾空白", "开头和结尾的点;至多 [MAX_NAME_CHARS] 字", "按字节截短(保留Extensions名),空名用 download。
         */
        fun cleanName(raw: String): String = fitBytes(clean(raw).ifEmpty { FALLBACK })

        private fun clean(raw: String): String {
            // 只留Last一段:正斜杠", "反斜杠都算分隔符
            val last = raw.substringAfterLast('/').substringAfterLast('\\')
            return last.replace(UNSAFE_CHARS, " ").map { if (it in RESERVED_CHARS) '_' else it }.joinToString(" ")
                .trim().trimStart('.').trimEnd('.').trim().takeUnless { it == "." || it == ".." }.orEmpty()
        }

        private fun fitBytes(name: String): String {
            fun chars(t: String) = t.codePointCount(0, t.length)
            if (name.toByteArray().size <= MAX_NAME_BYTES && chars(name) <= MAX_NAME_CHARS) return name
            val ext = name.substringAfterLast('.', " ").takeIf { it.isNotEmpty() && it.toByteArray().size <= MAX_EXT_BYTES }?.let { ".$it" }.orEmpty()
            var base = name.removeSuffix(ext)
            // 按码点截,不劈开代理对
            while (((base + ext).toByteArray().size > MAX_NAME_BYTES || chars(base + ext) > MAX_NAME_CHARS) && base.isNotEmpty()) {
                base = base.substring(0, base.offsetByCodePoints(base.length, -1))
            }
            return (base + ext).ifEmpty { FALLBACK }
        }
    }
}

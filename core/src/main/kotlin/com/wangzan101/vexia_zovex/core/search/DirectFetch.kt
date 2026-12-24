package com.wangzan101.vexia_zovex.core.search

import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.net.awaitBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException

/**
 * 不经任何Server", "直接用 HTTP 取一页,HTML 经 [HtmlReader] 读成Text;Plain text", "JSON", "XML 原样给。
 * 不Run scripts:非 2xx", "不是Web的Content", "要Run scripts才出Content(or被拦了)都算没取到,由 web_fetch 让ModelSwitchBrowser。
 * 正文短本身不算:本来就短的静态页照常给,见 [needsScripts]。
 */
class DirectFetch(private val client: OkHttpClient = NetProxy.shared.client()) : WebFetch {
    override suspend fun fetch(url: String): WebFetchResult {
        val target = WebFetch.parseUrl(url)
            ?: return WebFetchResult.Failure("invalid_url", "Enter an HTTP or HTTPS address.")
        val request = Request.Builder().url(target)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.5")
            .get().build()
        return try {
            client.newCall(request).awaitBody(TIMEOUT_SEC) { read(target.toString(), it) }
        } catch (e: IOException) {
            WebFetchResult.Failure("unreachable", "The page could not be reached (${e.javaClass.simpleName}).")
        }
    }

    private fun read(requested: String, response: Response): WebFetchResult {
        val final = response.request.url.toString()
        if (!response.isSuccessful) {
            return WebFetchResult.Failure("http_error", "The page returned HTTP ${response.code}.")
        }
        val body = response.body ?: return WebFetchResult.Failure("no_text", "The page returned no content.")
        val type = body.contentType()
        val mime = type?.let { "${it.type}/${it.subtype}".lowercase() }
        val source = body.source()
        // 超过Up限的Read only前面这些:长页的正文Large多在前面,整页报Error反而什么都拿不到;没读完的由 [WebPage.cut] 告诉Model
        val cut = source.request(MAX_BYTES + 1)
        val bytes = source.buffer.readByteArray(minOf(source.buffer.size, MAX_BYTES))
        return when {
            mime == null || mime == "text/html" || mime == "application/xhtml+xml" -> {
                val doc = Jsoup.parse(bytes.inputStream(), type?.charset()?.name(), final)
                // Script的迹象要在读正文之前看:读的时候 script", "noscript 会被拿掉
                val signs = ScriptSigns(doc.select("noscript").isNotEmpty(), doc.select("script").sumOf { it.data().length })
                val page = HtmlReader.read(doc)
                if (needsScripts(page.text, signs)) {
                    WebFetchResult.Failure(
                        "no_text",
                        "Only ${page.text.length} characters of text came back without running the page's scripts; " +
                            "the page probably needs JavaScript, a sign-in, or blocks plain fetches.",
                    )
                } else {
                    WebFetchResult.Success(WebPage(requested, final, page.title, page.text, page.links, cut))
                }
            }
            mime.startsWith("text/") || mime.endsWith("/json") || mime.endsWith("+json") || mime.endsWith("/xml") || mime.endsWith("+xml") -> {
                val text = String(bytes, type.charset() ?: Charsets.UTF_8).trim()
                if (text.isEmpty()) WebFetchResult.Failure("no_text", "The page returned no text.")
                else WebFetchResult.Success(WebPage(requested, final, " ", text, cut = cut))
            }
            else -> WebFetchResult.Failure("unsupported_content", "The address returned $mime, not a readable page.")
        }
    }

    internal data class ScriptSigns(val noscript: Boolean, val inlineScriptChars: Int)

    companion object {
        /**
         * 不Run scripts读出来的正文是不是没取到Content:一个字None;or者字少", "页面又显出要靠Script出Content的Look
         * (有 `<noscript>` Notes,or内联Script比正文还长,如单页Apply的壳", "人机Verify页)。字少但None这些迹象的是本来就短的页。
         */
        internal fun needsScripts(text: String, signs: ScriptSigns): Boolean =
            text.isEmpty() || (text.length < MIN_HTML_CHARS && (signs.noscript || signs.inlineScriptChars > text.length))

        /** Read only这么多字节:够一篇长文的 HTML,不把超LargeFiles整个拉Down来。 */
        private const val MAX_BYTES = 3L * 1024 * 1024
        /** HTML 读出来少于这么多字时,再看有None要靠Script的迹象(见 [needsScripts])。 */
        const val MIN_HTML_CHARS = 200
        private const val TIMEOUT_SEC = 30
        /** 不少网站Refuse认不出的客户端:按安卓Up的 Chrome 报。 */
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}

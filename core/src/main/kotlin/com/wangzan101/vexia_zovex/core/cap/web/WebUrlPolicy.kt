package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.tool.PACKAGE_NAME_RE
import java.net.URI
import java.net.URLDecoder
import com.wangzan101.vexia_zovex.core.net.UrlHost

/** 页面Think跳去 App 的链接;[packageName] 能从链接里解析出来", "且是合法Package名时才有。 */
data class ExternalLink(val url: String, val packageName: String?)

/** URL规则:能Open什么", "哪些是跳 App 的链接", "两个Address是否同一站点。 */
object WebUrlPolicy {
    /** Browser自身协议:既不能导航,也不是跳 App。 */
    private val BROWSER_SCHEMES = setOf("http", "https", "file", "content", "javascript", "data", "about", "blob")

    private val SCHEME_RE = Regex("^[A-Za-z][A-Za-z0-9+.-]*$")

    /** 号码类协议:冒号后面就是号码,全是数字(tel:10086)也不是「主机:Port」。 */
    private val NUMBER_SCHEMES = setOf("tel", "sms", "smsto", "mms", "mmsto", "callto", "fax", "wtai")

    /** Apply商店的WebAddress(主机, 路径前缀):Open它们的用意是装or开 App。 */
    private val STORE_PAGES = listOf(
        "play.google.com" to "/store/apps",
        "market.android.com" to "/details",
        "apps.apple.com" to "/",
        "itunes.apple.com" to "/",
    )

    /** null = 可以Open;否则是给Model的 invalid_arguments Speak明。 */
    fun checkNavigable(url: String): String? {
        val u = url.trim()
        if (u.isEmpty()) return "the URL is empty"
        val scheme = scheme(u) ?: return "the URL must start with http:// or https://"
        if (external(u) != null) return "this is a link that opens an app, so it is not opened in the browser; when the task needs that app, open it on the phone"
        if (scheme != "http" && scheme != "https") return "only http/https URLs can be opened, not $scheme:"
        if (host(u) == null) return "the URL has no domain"
        return null
    }

    /** intent:", "Custom协议", "Apply商店链接(含商店Web) → 跳 App 的链接;普通Web与Browser自身协议为 null。 */
    fun external(url: String): ExternalLink? {
        val u = url.trim()
        val scheme = scheme(u) ?: return null
        when (scheme) {
            "intent" -> {
                val pkg = u.substringAfter("#Intent;", " ").split(';')
                    .firstOrNull { it.startsWith("package=") }?.removePrefix("package=")
                return ExternalLink(u, validPackage(pkg))
            }
            "market" -> return ExternalLink(u, validPackage(queryParam(u, "id")))
            "http", "https" -> {
                val h = host(u) ?: return null
                val path = runCatching { URI(u).rawPath }.getOrNull().orEmpty().ifEmpty { "/" }
                if (STORE_PAGES.none { (sh, prefix) -> h == sh && path.startsWith(prefix) }) return null
                return ExternalLink(u, validPackage(queryParam(u, "id")))
            }
        }
        return if (scheme in BROWSER_SCHEMES) null else ExternalLink(u, null)
    }

    /**
     * 跳 App 的链接None App 接时Change去的Web:intent: 里网站给的 S.browser_fallback_url;只认 http(s),None为 null。
     * Apply商店的WebAddressNone:在Browser里Open它又会被认成跳 App。
     */
    fun fallbackUrl(link: ExternalLink): String? {
        val u = link.url.trim()
        val raw = when (scheme(u)) {
            "intent" -> u.substringAfter("#Intent;", " ").split(';')
                .firstOrNull { it.startsWith("S.browser_fallback_url=") }?.removePrefix("S.browser_fallback_url=")
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            else -> null
        }?.trim() ?: return null
        return raw.takeIf { scheme(it) in WEB_SCHEMES && host(it) != null }
    }

    private val WEB_SCHEMES = setOf("http", "https")

    /** Small写 ASCII 域名(International化域名转成 xn-- 形式),去掉Port和开头的 www.;解析不出为 null。 */
    fun host(url: String): String? = UrlHost.of(url)

    /** 两个Address是否同一站点,见 [UrlHost.sameSite]。 */
    fun sameSite(a: String, b: String): Boolean = UrlHost.sameSite(a, b)

    /** 可注册域名,见 [UrlHost.registrable]。 */
    fun registrable(host: String): String? = UrlHost.registrable(host)

    /** 同源:协议", "主机名", "Port都相同(缺省Port按协议补齐)。 */
    fun sameOrigin(a: String, b: String): Boolean {
        val oa = origin(a) ?: return false
        return oa == origin(b)
    }

    private fun origin(url: String): Triple<String, String, Int>? {
        val u = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = u.scheme?.lowercase() ?: return null
        val h = UrlHost.raw(url) ?: return null
        val port = u.port.takeIf { it >= 0 } ?: portOf(u.rawAuthority) ?: when (scheme) { "http" -> 80; "https" -> 443; else -> -1 }
        return Triple(scheme, h, port)
    }

    private fun portOf(authority: String?): Int? =
        authority?.substringAfterLast('@')?.substringAfterLast(']')?.substringAfter(':', " ")?.toIntOrNull()

    private fun validPackage(raw: String?): String? {
        val p = raw?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }?.trim() ?: return null
        return p.takeIf(PACKAGE_NAME_RE::matches)
    }

    /** 协议名(Small写);「example.com:8080」「localhost:3000」这类没写协议的不算。 */
    private fun scheme(url: String): String? {
        val i = url.indexOf(':')
        if (i <= 0) return null
        val s = url.substring(0, i)
        if (!SCHEME_RE.matches(s) || !s.all { it.code < 128 }) return null
        val rest = url.substring(i + 1)
        val portLike = rest.isNotEmpty() && rest.takeWhile { it != '/' }.all(Char::isDigit) && rest.first().isDigit()
        if ('.' in s || (portLike && s.lowercase() !in NUMBER_SCHEMES)) return null
        return s.lowercase()
    }

    private fun queryParam(url: String, name: String): String? =
        url.substringBefore('#').substringAfter('?', " ").split('&')
            .firstOrNull { it.startsWith("$name=") }?.removePrefix("$name=")?.takeIf { it.isNotBlank() }
}

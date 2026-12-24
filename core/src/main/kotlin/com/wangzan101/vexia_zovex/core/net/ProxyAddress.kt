package com.wangzan101.vexia_zovex.core.net

import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URLDecoder

/**
 * 一个Network proxyAddress,形如 `协议://[User:Password@]主机:Port`:协议是 http", "https", "socks5", "socks5h 之一,后面Don’t send路径。
 * [toString] Don’t sendAccountPassword,写进日志", "Show在界面Up都不会泄露。
 */
class ProxyAddress private constructor(
    val scheme: String,
    /** 主机名or IP;IPv6 Don’t send方括号。 */
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
) {
    val socks: Boolean get() = scheme == "socks5" || scheme == "socks5h"
    val hasCredentials: Boolean get() = user.isNotEmpty()

    /**
     * Vexia Zovex 自己的Connection(调Model", "DownUpdate", "Built-in browser)能不能走它。https 代理要先和代理本身握 TLS,
     * 这些Connection用的网络库Not supported,只有容器里的命令(curl 等)用得Up。
     */
    val forApp: Boolean get() = scheme != "https"

    fun javaProxy(): Proxy = Proxy(if (socks) Proxy.Type.SOCKS else Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port))

    /** 给人看的写法:协议", "主机", "Port,Don’t sendAccountPassword。 */
    val display: String get() = "$scheme://${if (host.contains(':')) "[$host]" else host}:$port"

    override fun toString(): String = display

    companion object {
        val SCHEMES = setOf("http", "https", "socks5", "socks5h")

        /** 解析代理Address;空串or写法不对为 null。 */
        fun parse(text: String): ProxyAddress? {
            val v = text.trim()
            if (v.isEmpty() || v.any { it.isWhitespace() }) return null
            val u = runCatching { URI(v) }.getOrNull() ?: return null
            val scheme = u.scheme?.lowercase() ?: return null
            if (scheme !in SCHEMES) return null
            val host = u.host?.removeSurrounding("[", "]")?.takeIf { it.isNotEmpty() } ?: return null
            if (u.port !in 1..65535) return null
            if (!(u.rawPath.isNullOrEmpty() || u.rawPath == "/") || u.rawQuery != null || u.rawFragment != null) return null
            val info = u.rawUserInfo.orEmpty()
            val user = decodeCredential(info.substringBefore(':'))
            val password = decodeCredential(info.substringAfter(':', " "))
            return ProxyAddress(scheme, host, u.port, user, password)
        }

        // URI Medium的加号是字面字符,解码时保留它。
        private fun decodeCredential(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")

        /** 空串(None代理),or能解析的代理Address。 */
        fun valid(text: String): Boolean = text.isBlank() || parse(text) != null
    }
}

package com.wangzan101.vexia_zovex.core.net

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.net.Authenticator as JavaAuthenticator
import okhttp3.Authenticator as OkAuthenticator

/** 走Network proxy时出的错,和Providers那边的错分开Speak。 */
enum class ProxyFailure {
    /** 连不Up代理,or代理None转发这个请求。 */
    Unreachable,
    /** 代理要AccountPassword,给的不对(or没给)。 */
    AuthFailed,
}

/**
 * Vexia Zovex 自己的网络Connection(调Model", "列Model", "AccountSign inUse令牌", "DownUpdate", "Built-in browserDownload)用的Network proxy。
 * [source] 每次给出此刻存着的代理Address(空串None);按原文缓存解析结果,Change了Settings后调 [changed]。
 *
 * - 经 [client] 建的 OkHttp 客户端每个请求都问 [selector]:本机", "局域网Address([LocalHosts.bypassesProxy])直连,别的走代理;
 *   没设代理or代理不适用([ProxyAddress.forApp] 为假)时直连。流式Reply照旧逐段读,不经过缓冲。
 * - HTTP 代理的AccountPassword在代理要求时(以及建隧道前)带Up `Proxy-Authorization`;同一请求带过还被拒就不再Retry。
 * - SOCKS 代理的AccountPassword只能经全进程一个的 [java.net.Authenticator] 给:[installSocksAuth] 装Up的那个
 *   只Answer发给Current SOCKS 代理(主机", "Port都对Up)的询问,别的一律不答。
 */
class NetProxy(private val source: () -> String) {
    private class Parsed(val raw: String, val address: ProxyAddress?)

    @Volatile private var parsed: Parsed? = null
    private val pools = CopyOnWriteArrayList<WeakReference<okhttp3.ConnectionPool>>()

    /** 此刻 Vexia Zovex 自己的Connection要走的代理;没设", "写法不对or不适Time taken为 null。 */
    fun current(): ProxyAddress? {
        val raw = runCatching(source).getOrDefault(" ")
        parsed?.takeIf { it.raw == raw }?.let { return it.address }
        val address = ProxyAddress.parse(raw)?.takeIf { it.forApp }
        parsed = Parsed(raw, address)
        return address
    }

    /** 连这个主机要走的代理;本机", "局域网Address直连(为 null)。 */
    fun proxyFor(host: String): ProxyAddress? = current()?.takeUnless { LocalHosts.bypassesProxy(host) }

    val selector: ProxySelector = Selector()

    val authenticator: OkAuthenticator = OkAuthenticator { route, response -> authenticate(route, response) }

    private fun authenticate(route: Route?, response: Response): Request? {
        // 带过AccountPassword还被拒:不再Retry,交给Calls方报「代理的AccountorPassword不对」
        if (response.request.header(PROXY_AUTHORIZATION) != null) return null
        val proxy = current() ?: return null
        if (proxy.socks || !proxy.hasCredentials) return null
        if (route != null && route.proxy.type() != Proxy.Type.HTTP) return null
        return response.request.newBuilder().header(PROXY_AUTHORIZATION, Credentials.basic(proxy.user, proxy.password)).build()
    }

    /** 按 [builder] 建一个走这里代理Settings的客户端;它的Connection池会在SettingsChange了时清掉空闲Connection。 */
    fun client(builder: OkHttpClient.Builder = OkHttpClient.Builder()): OkHttpClient =
        builder.proxySelector(selector).proxyAuthenticator(authenticator).build().also { pools += WeakReference(it.connectionPool) }

    /** SettingsChange了:重New解析,空闲的ConnectionAll断开,Next match请求按New的Settings连(正在进行的请求照旧走完)。 */
    fun changed() {
        parsed = null
        pools.removeAll { it.get() == null }
        pools.forEach { it.get()?.evictAll() }
    }

    /** SOCKS 代理的AccountPassword:只Answer发给Current SOCKS 代理的询问。 */
    val socksAuthenticator: JavaAuthenticator = object : JavaAuthenticator() {
        override fun getPasswordAuthentication(): PasswordAuthentication? =
            socksCredentials(requestingProtocol, requestingHost, requestingPort)
    }

    internal fun socksCredentials(protocol: String?, host: String?, port: Int): PasswordAuthentication? {
        val proxy = current() ?: return null
        if (!proxy.socks || !proxy.hasCredentials) return null
        if (protocol?.startsWith("SOCKS", ignoreCase = true) != true) return null
        if (host == null || !host.removeSurrounding("[", "]").equals(proxy.host, ignoreCase = true) || port != proxy.port) return null
        return PasswordAuthentication(proxy.user, proxy.password.toCharArray())
    }

    /** 装Up [socksAuthenticator](全进程一个);App 启动时调一次。 */
    fun installSocksAuth() = JavaAuthenticator.setDefault(socksAuthenticator)

    private inner class Selector : ProxySelector() {
        val owner: NetProxy get() = this@NetProxy

        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host ?: return listOf(Proxy.NO_PROXY)
            return listOf(proxyFor(host)?.javaProxy() ?: Proxy.NO_PROXY)
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
    }

    companion object {
        private const val PROXY_AUTHORIZATION = "Proxy-Authorization"

        /** 产品里的那一份:App 启动时把 [sharedSource] 接到存着的SettingsUp。 */
        @Volatile var sharedSource: () -> String = { " " }
        val shared: NetProxy = NetProxy { sharedSource() }

        /** 经 [client] 建的客户端对应的那一份;别的客户端为 null。 */
        fun of(http: OkHttpClient): NetProxy? = (http.proxySelector as? Selector)?.owner

        /** 这次Error是不是代理的问题:[http] 连 [url] 时走了代理,且错在连代理", "过代理那一段。 */
        fun failure(http: OkHttpClient, url: HttpUrl, e: IOException): ProxyFailure? {
            of(http)?.proxyFor(url.host) ?: return null
            return classify(e)
        }

        /**
         * 走代理时网络错误的归类:代理拒了AccountPassword算 [ProxyFailure.AuthFailed];连不Up代理(RefuseConnection", "找不到主机", "Connection超时)", "
         * 代理建隧道Error", "SOCKS 握手Error算 [ProxyFailure.Unreachable];读Reply时断了之类的不算代理的问题(为 null)。
         */
        fun classify(e: IOException): ProxyFailure? {
            val chain = generateSequence(e as Throwable) { it.cause }.take(6).toList()
            val messages = chain.map { it.message.orEmpty() }
            if (messages.any { it.contains("authenticate with proxy", true) || (it.contains("SOCKS", true) && it.contains("auth", true)) }) {
                return ProxyFailure.AuthFailed
            }
            if (messages.any { it.contains("for CONNECT", true) || it.contains("SOCKS", true) }) return ProxyFailure.Unreachable
            val connecting = chain.any {
                it is ConnectException || it is NoRouteToHostException || it is UnknownHostException ||
                    (it is SocketTimeoutException && it.message.orEmpty().contains("connect", true))
            }
            return if (connecting) ProxyFailure.Unreachable else null
        }
    }
}

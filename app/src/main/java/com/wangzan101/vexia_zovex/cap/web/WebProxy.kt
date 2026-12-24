package com.wangzan101.vexia_zovex.cap.web

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.wangzan101.vexia_zovex.core.net.LocalHosts
import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.net.ProxyAddress

/**
 * Built-in browser(本进程所有 WebView)的Network proxy,跟Settings › Network proxy 走同一个Address。
 * 安卓的 WebView 只有Supported「代理覆盖」(androidx.webkit 的 [ProxyController])时才能单独给 App 设代理;
 * Not supported的", "or代理是带AccountPassword的 SOCKS(Browser内核Not supported SOCKS 认证)时,Browser直连,Settings页写明。
 * 本机", "局域网Address照旧直连;HTTP 代理要AccountPassword时由 [credentialsFor] Answer(见 `WebTab`)。
 */
object WebProxy {
    /** Browser这边此刻的情况。 */
    enum class Mode {
        /** 没设代理(or代理只给容器用):直连。 */
        Off,
        /** Browser走代理。 */
        Applied,
        /** This phone的 WebView Not supported单独设代理:直连。 */
        Unsupported,
        /** 带AccountPassword的 SOCKS 代理Browser用不了:直连。 */
        SocksWithCredentials,
    }

    private const val TAG = "VexiaZovexWebProxy"
    @Volatile private var overridden = false

    /** 按此刻的Settings决定Browser怎么连(纯函数,便于Test)。 */
    fun mode(address: ProxyAddress?, supported: Boolean): Mode = when {
        address == null -> Mode.Off
        !supported -> Mode.Unsupported
        address.socks && address.hasCredentials -> Mode.SocksWithCredentials
        else -> Mode.Applied
    }

    /** Browser内核认的代理规则写法。SOCKS 有的内核只认 `socks://`,先试 `socks5://`。 */
    fun rules(address: ProxyAddress): List<String> {
        val host = if (address.host.contains(':')) "[${address.host}]" else address.host
        return if (address.socks) listOf("socks5://$host:${address.port}", "socks://$host:${address.port}")
        else listOf("http://$host:${address.port}")
    }

    /** WebView 支Not supported单独设代理;查询本身会加载 WebView,放在Background线程调。 */
    fun supported(): Boolean = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) }.getOrDefault(false)

    /** 此刻Browser这边的情况(会加载 WebView,放在Background线程调)。 */
    fun mode(): Mode = NetProxy.shared.current().let { mode(it, it != null && supported()) }

    /**
     * 按此刻的Settings给本进程的 WebView 设Up(or撤掉)代理。没设代理", "也没设过时什么都不做(不为此加载 WebView)。
     * 在主线程Up做;可以从任何线程调。
     */
    fun apply(context: Context) {
        val address = NetProxy.shared.current()
        if (address == null && !overridden) return
        Handler(Looper.getMainLooper()).post {
            runCatching { applyNow(address) }.onFailure { VexiaZovexLog.w(TAG, "proxy override failed: ${it.javaClass.simpleName}") }
        }
    }

    private fun applyNow(address: ProxyAddress?) {
        if (!supported()) return
        val controller = ProxyController.getInstance()
        if (mode(address, true) != Mode.Applied || address == null) {
            if (overridden) controller.clearProxyOverride({ it.run() }, {})
            overridden = false
            return
        }
        for (rule in rules(address)) {
            val config = ProxyConfig.Builder().addProxyRule(rule).bypassSimpleHostnames().apply {
                LocalHosts.BYPASS_RULES.forEach { addBypassRule(it) }
            }.build()
            val ok = runCatching { controller.setProxyOverride(config, { it.run() }, {}) }.isSuccess
            if (ok) {
                overridden = true
                return
            }
        }
    }

    /** Browser问AccountPassword时:问的是Current HTTP 代理才Answer,别的主机(网站自己的Sign in框)不答。 */
    fun credentialsFor(host: String?): Pair<String, String>? {
        val p = NetProxy.shared.current() ?: return null
        if (p.socks || !p.hasCredentials || host == null) return null
        if (!host.removeSurrounding("[", "]").equals(p.host, ignoreCase = true)) return null
        return p.user to p.password
    }
}

/** 每个标签的主文档最多替代理答三次;Down一次导航重New计数,Change对Settings后不必关掉标签。只在主线程Use。 */
internal class WebProxyAuth {
    private var answers = 0

    fun onPageStarted() { answers = 0 }

    fun credentialsFor(host: String?): Pair<String, String>? {
        val credentials = WebProxy.credentialsFor(host) ?: return null
        if (answers >= 3) return null
        answers++
        return credentials
    }
}

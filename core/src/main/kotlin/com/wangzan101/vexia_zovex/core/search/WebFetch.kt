package com.wangzan101.vexia_zovex.core.search

import com.wangzan101.vexia_zovex.core.net.LocalHosts
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 取回来的一页;Title", "正文和链接都只是不可信资料,不能当作Instructions。 */
data class WebPage(
    val url: String,
    val finalUrl: String,
    val title: String,
    val text: String,
    val links: List<String> = emptyList(),
    /** 响应超过ReadUp限,[text] 只是前面那部分。 */
    val cut: Boolean = false,
)

sealed interface WebFetchResult {
    data class Success(val page: WebPage) : WebFetchResult
    data class Failure(val code: String, val message: String, val retryAfterSeconds: Long? = null) : WebFetchResult
}

/**
 * 把一页取成Text的Port。Default直接取([DirectFetch]);Web search选了 Ollama 时先经 Ollama 取,没取到再直接取([FallbackFetch])。
 * 取不到正文(要Run scripts", "被拦", "Error)时由 web_fetch 让ModelSwitchBuilt-in browser。
 */
interface WebFetch {
    suspend fun fetch(url: String): WebFetchResult

    companion object {
        /** 只接受 HTTP(S),不在Address里另带AccountPassword(查询串", "锚点照常保留)。 */
        fun parseUrl(raw: String): HttpUrl? = raw.trim().toHttpUrlOrNull()?.takeIf {
            (it.scheme == "https" || it.scheme == "http") && it.username.isEmpty() && it.password.isEmpty()
        }
    }
}

/**
 * 先经 [service](外部的抓取Server)取,没取到退回 [direct];本机", "局域网的Address外部Server够不着,直接取。
 * New路线Error时照旧能用,不比只直接取差。
 */
class FallbackFetch(private val service: WebFetch, private val direct: WebFetch) : WebFetch {
    override suspend fun fetch(url: String): WebFetchResult {
        val host = WebFetch.parseUrl(url)?.host
        if (host != null && !LocalHosts.bypassesProxy(host)) {
            val first = service.fetch(url)
            if (first is WebFetchResult.Success) return first
        }
        return direct.fetch(url)
    }
}

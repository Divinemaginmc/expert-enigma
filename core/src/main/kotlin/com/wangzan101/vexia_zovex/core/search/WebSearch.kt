package com.wangzan101.vexia_zovex.core.search

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 一条WebSearch results;正文只是不可信资料,不能当作Instructions。 */
data class WebSearchHit(val title: String, val url: String, val snippet: String)

sealed interface WebSearchResult {
    data class Success(val hits: List<WebSearchHit>) : WebSearchResult
    data class Failure(val code: String, val message: String, val retryAfterSeconds: Long? = null) : WebSearchResult
}

/** Web searchPort。实现按User选的Providers提供(见 [WebSearchProvider]);NoneConfiguring时不会提供SearchTools。 */
interface WebSearch {
    suspend fun search(query: String, count: Int): WebSearchResult

    companion object {
        /** 一次最多要几条:各家Up限不同,统一按这个,免得把太多不可信Content送进ModelContext。 */
        const val MAX_COUNT = 10

        /** 只接受 HTTP(S),不在Address里另带 query or fragment", "Don’t sendAccountPassword,避免和请求参数冲突。 */
        fun parseEndpoint(raw: String): HttpUrl? = raw.trim().toHttpUrlOrNull()?.takeIf {
            (it.scheme == "https" || it.scheme == "http") && it.query == null && it.fragment == null &&
                it.username.isEmpty() && it.password.isEmpty()
        }
    }
}

package com.wangzan101.vexia_zovex.core.search

import com.wangzan101.vexia_zovex.core.model.ApiKeyText
import com.wangzan101.vexia_zovex.core.net.JsonHttp
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response

/**
 * 各家Search service商共用的那一段:发请求", "把常见的 HTTP StatusUse成给Model的Error", "读 JSON。
 * 各家特殊的Status由 [special] 先认:可以是一种Error(比如 SearXNG 的 403),也可以是结果(比如 Jina 零命Medium回的 422)。
 */
internal object SearchHttp {
    /** 一条摘要最多这么长:端点不可信,不能把整页正文塞进ModelContext。 */
    private const val MAX_SNIPPET_CHARS = 600

    fun json(body: JsonObject): RequestBody = JsonHttp.json(body)

    /**
     * 密钥里有Request headers放不Down的字符时直接给Model一个鉴权Error:不然 OkHttp 抛的异常信息会带Up整段密钥。
     * 合法时Back null。
     */
    fun unusableKey(key: String): WebSearchResult.Failure? =
        if (ApiKeyText.isHeaderLegal(key)) null
        else WebSearchResult.Failure("authentication_failed", "The configured API key contains unusable characters.")

    suspend fun call(
        client: OkHttpClient,
        request: Request,
        special: (Response) -> WebSearchResult? = { null },
        parse: (JsonObject) -> WebSearchResult,
    ): WebSearchResult = JsonHttp.call(
        client, request, "search", special = special,
        failure = { WebSearchResult.Failure(it.code, it.message, it.retryAfterSeconds) },
        parse = parse,
    )

    fun text(o: JsonObject, name: String): String = JsonHttp.text(o, name)

    /** NoneURL的结果不要;摘要截短。 */
    fun hit(title: String, url: String, snippet: String): WebSearchHit? =
        if (url.isBlank()) null else WebSearchHit(title, url, snippet.trim().let(::clip))

    /** 按码点截短:摘要From不可信端点,emoji 等代理对不能被切成半个字符。 */
    private fun clip(s: String): String =
        if (s.codePointCount(0, s.length) <= MAX_SNIPPET_CHARS) s
        else s.substring(0, s.offsetByCodePoints(0, MAX_SNIPPET_CHARS)) + "…"
}
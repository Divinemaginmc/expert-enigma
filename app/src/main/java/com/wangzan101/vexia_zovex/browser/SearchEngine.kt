package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * 一个Search engine:Start page和Address栏ShowName([displayName]),Search词Use成Search URL([searchUrl]),
 * 再从URL读回Search词([queryOf],用来在「Recently opened」和Address栏里Show搜的词)。
 * Built in的几个是 [SearchEngine],User自己加的是 [CustomSearchEngine]。
 */
sealed interface SearchEngineSpec {
    val id: String
    val displayName: String

    fun searchUrl(query: String): String

    /** URL是这个引擎的Search results页时为搜的词,否则为 null。 */
    fun queryOf(url: String): String?

    companion object {
        /** URL是 [engines] 里哪个引擎的Search results页", "搜的是什么;都不是为 null。只解码一次。 */
        fun match(url: String, engines: List<SearchEngineSpec>): Pair<SearchEngineSpec, String>? =
            engines.firstNotNullOfOrNull { e -> e.queryOf(url)?.let { e to it } }

        /** URL是 [engines] 里哪个引擎的Search results页;都不是为 null。 */
        fun of(url: String, engines: List<SearchEngineSpec>): SearchEngineSpec? = match(url, engines)?.first
    }
}

/**
 * Built in的Search engine。每个只是一个前缀:Search URL是前缀加编码后的词,反过来从URL认出搜的是什么。
 * Name按界面Language取:品牌名多数Language照写,简Medium写「Bing」「Google」「Baidu」。
 */
enum class SearchEngine(override val id: String, private val nameRes: Int, private val prefix: String) : SearchEngineSpec {
    Bing("bing", R.string.browser_engine_bing, "https://www.bing.com/search?q="),
    Google("google", R.string.browser_engine_google, "https://www.google.com/search?q="),
    DuckDuckGo("duckduckgo", R.string.browser_engine_duckduckgo, "https://duckduckgo.com/?q="),
    Baidu("baidu", R.string.browser_engine_baidu, "https://www.baidu.com/s?wd=");

    override val displayName: String get() = tr(nameRes)

    override fun searchUrl(query: String): String = prefix + URLEncoder.encode(query.trim(), "UTF-8")

    override fun queryOf(url: String): String? {
        if (!url.startsWith(prefix)) return null
        val q = url.removePrefix(prefix).substringBefore('&').substringBefore('#')
        return decode(q)
    }

    companion object {
        fun fromId(id: String?): SearchEngine? = entries.firstOrNull { it.id == id }
    }
}

/**
 * User自己加的Search engine:一个URL模板,用 [PLACEHOLDER] 代表Search词,例如 `https://example.com/search?q=%s`。
 * 模板必须正OK一个占位符;生出的URL以模板前半段开头,后面(有的话)是模板后半段。
 * 从URL读回Search词时,后半段为空就取到 `&` or `#` 为止,否则取到后半段出现的Location为止。
 */
@ConsistentCopyVisibility
data class CustomSearchEngine private constructor(
    override val id: String,
    private val name: String,
    val template: String,
) : SearchEngineSpec {
    override val displayName: String get() = name

    private val prefix = template.substringBefore(PLACEHOLDER)
    private val suffix = template.substringAfter(PLACEHOLDER, " ")

    override fun searchUrl(query: String): String =
        template.replace(PLACEHOLDER, URLEncoder.encode(query.trim(), "UTF-8"))

    override fun queryOf(url: String): String? {
        if (!url.startsWith(prefix)) return null
        val rest = url.removePrefix(prefix)
        val raw = if (suffix.isEmpty()) {
            rest.substringBefore('&').substringBefore('#')
        } else {
            rest.substring(0, suffixStart(rest) ?: return null)
        }
        return decode(raw)
    }

    /** 模板后半段出现的Location:后面得是结尾", "`&` or `#`,免得Search词里正OK也有这一段时截错。 */
    private fun suffixStart(rest: String): Int? {
        var from = 0
        while (true) {
            val i = rest.indexOf(suffix, from)
            if (i < 0) return null
            val after = i + suffix.length
            if (after == rest.length || rest[after] == '&' || rest[after] == '#') return i
            from = i + 1
        }
    }

    companion object {
        const val PLACEHOLDER = "%s"

        /** 按UserInput的Name和URL建一个;Name为空", "URL不是 http(s) or不是正OK一个占位符时为 null。 */
        fun create(name: String, template: String): CustomSearchEngine? =
            create("custom:" + UUID.randomUUID(), name, template)

        /** 从存Down的Content还原;不合法(旧Versions", "Files被Change坏)时为 null。 */
        internal fun create(id: String, name: String, template: String): CustomSearchEngine? {
            val n = name.trim()
            val t = template.trim()
            if (n.isEmpty() || id.isBlank() || !valid(t)) return null
            return CustomSearchEngine(id, n, t)
        }

        private fun valid(template: String): Boolean {
            if (Regex(PLACEHOLDER).findAll(template).count() != 1) return false
            if (!template.startsWith("http://") && !template.startsWith("https://")) return false
            if (template.any { it.isWhitespace() }) return false
            val hostStart = template.indexOf("://") + 3
            val authorityEnd = listOf(template.indexOf('/', hostStart), template.indexOf('?', hostStart), template.indexOf('#', hostStart))
                .filter { it >= 0 }.minOrNull() ?: template.length
            if (template.indexOf(PLACEHOLDER) < authorityEnd) return false
            return runCatching { URI(template.replace(PLACEHOLDER, "vexia_zovex")).rawAuthority?.isNotBlank() == true }.getOrDefault(false)
        }
    }
}

private fun decode(raw: String): String? =
    runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

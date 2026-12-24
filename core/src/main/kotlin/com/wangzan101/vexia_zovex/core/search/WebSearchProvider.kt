package com.wangzan101.vexia_zovex.core.search

/**
 * Web search由哪家Server提供。各家的请求方式和BackFormat各不相同,None通用约定,所以By provider分别实现,不设「Custom端点」:
 * 要接别的Search,可以Self-hosted SearXNG(它本身就能聚合几十个Search engine),or者接一个提供SearchTools的 MCP servers。
 * 几家托管的ServerAddress固定,只填密钥;SearXNG 填Instance URL", "不要密钥。[wire] 存进Settings,只能往后加", "不能Rename chator删。
 */
enum class WebSearchProvider(val wire: String) {
    /** Google Search grounding via Gemini API (`tools: [{googleSearch: {}}]`). */
    Google("google"),
    /** You.com:不填密钥走FreeAPI type(Daily 100 次),填了走付费API type。 */
    You("you"),
    /** Jina Search(s.jina.ai):必须有密钥。 */
    Jina("jina"),
    /** Exa Search(api.exa.ai):必须有密钥。 */
    Exa("exa"),
    /** DeepSeek Search(api.deepseek.com/v1/tools/search):必须有密钥,和Conversations用的是同一个 DeepSeek API key。 */
    DeepSeek("deepseek"),
    /** Self-hosted的 SearXNG 实例:填Instance URL,不要密钥;实例要Open JSON Output。 */
    SearXNG("searxng"),
    /** Ollama Web search(ollama.com/api/web_search):必须有密钥;选了它时 web_fetch 也先经 Ollama 读页面。 */
    Ollama("ollama");

    /** 要User填Address:SearXNG 的Instance URL。 */
    val needsEndpoint: Boolean get() = this == SearXNG

    /** 有密钥框。 */
    val takesKey: Boolean get() = this != SearXNG && this != Google

    /** 不填密钥不能用,也不让Save。 */
    val keyRequired: Boolean get() = this == Jina || this == Exa || this == DeepSeek || this == Ollama

    /** 照 [endpoint]", "[apiKey]", "[groundingAvailable] 这一家能不能用;能用为 null。 */
    fun problem(endpoint: String, apiKey: String, groundingAvailable: Boolean = true): Problem? = when {
        this == Google && !groundingAvailable -> Problem.UnsupportedProvider
        needsEndpoint && WebSearch.parseEndpoint(endpoint) == null -> Problem.Endpoint
        keyRequired && apiKey.isBlank() -> Problem.Key
        else -> null
    }

    enum class Problem { Endpoint, Key, UnsupportedProvider }

    companion object {
        /** Settings里存的Value;认不出时为 null。 */
        fun of(wire: String?): WebSearchProvider? = entries.firstOrNull { it.wire == wire }
    }
}

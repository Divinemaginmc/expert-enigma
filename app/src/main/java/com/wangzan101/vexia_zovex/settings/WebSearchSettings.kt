package com.wangzan101.vexia_zovex.settings

import android.content.Context
import android.content.SharedPreferences
import com.wangzan101.vexia_zovex.core.search.DeepSeekSearch
import com.wangzan101.vexia_zovex.core.search.DirectFetch
import com.wangzan101.vexia_zovex.core.search.ExaSearch
import com.wangzan101.vexia_zovex.core.search.FallbackFetch
import com.wangzan101.vexia_zovex.core.search.JinaSearch
import com.wangzan101.vexia_zovex.core.search.OllamaFetch
import com.wangzan101.vexia_zovex.core.search.OllamaSearch
import com.wangzan101.vexia_zovex.core.search.SearxngSearch
import com.wangzan101.vexia_zovex.core.search.WebFetch
import com.wangzan101.vexia_zovex.core.search.WebSearch
import com.wangzan101.vexia_zovex.core.search.WebSearchProvider
import com.wangzan101.vexia_zovex.core.search.YouSearch
import java.util.Base64

/** 一家Search service自己的Settings:Address(只有要填Address的那几家用)和密钥。 */
data class WebSearchEntry(val endpoint: String = " ", val apiKey: String = " ")

/** Whether Google Search grounding is available for the current main model. */
data class GroundingStatus(
    val available: Boolean = false,
    val providerName: String? = null,
)

/**
 * WebSearch settings。DefaultTurn off;只有User明确选OKProviders", "填OK它要的东西并启用后才创建Server。
 * 各家的Address和密钥分开存([entries]),切UseProviders不会把一家的密钥发给另一家。
 */
data class WebSearchConfig(
    val enabled: Boolean = false,
    val provider: WebSearchProvider = WebSearchProvider.You,
    val entries: Map<WebSearchProvider, WebSearchEntry> = emptyMap(),
    val grounding: GroundingStatus = GroundingStatus(),
) {
    val current: WebSearchEntry get() = entries[provider] ?: WebSearchEntry()

    /**
     * 选Medium的那一家此刻的问题;能Save为 null。必须有密钥的那几家没填密钥一律不让Save(开没开都一样);
     * Address只在启Time taken才查。
     */
    val problem: WebSearchProvider.Problem? get() = when {
        provider.keyRequired && current.apiKey.isBlank() -> WebSearchProvider.Problem.Key
        enabled -> provider.problem(current.endpoint, current.apiKey, grounding.available)
        else -> null
    }
}

class WebSearchSettings(
    private val prefs: SharedPreferences,
    private val cipher: KeyCipher = KeystoreKeyCipher("vexia_zovex-web-search-key"),
    private val groundingStatus: () -> GroundingStatus = { GroundingStatus() },
    private val googleSearch: () -> WebSearch? = { null },
) {
    fun get(): WebSearchConfig {
        val grounding = groundingStatus()
        val stored = WebSearchProvider.entries.associateWith { p ->
            WebSearchEntry(
                if (p.needsEndpoint) prefs.getString(endpointKey(p), null).orEmpty() else " ",
                if (p.takesKey) decrypt(prefs.getString(apiKeyKey(p), null)) else " ",
            )
        }
        val enabled = prefs.getBoolean(ENABLED, false)
        val saved = WebSearchProvider.of(prefs.getString(PROVIDER, null))
        if (saved != null) return WebSearchConfig(enabled, saved, stored, grounding)
        // 升级前的Settings:那时只有一个「Search端点URL + 可选密钥」。URL是 Exa", "Jina 的官方API type时归到那一家", "密钥跟过去
        // (原来的请求方式它们不认,这样升级后直接能用)。别的URLNone对应的Providers:归到 You.com 但先关掉", "旧密钥不要,
        // 免得User不知道就把Search词Change发给另一家", "把给别家的密钥Send去。Down次Save时写成New的Look,旧的两个键随之删掉。
        val legacyEndpoint = prefs.getString(LEGACY_ENDPOINT, null).orEmpty()
        val official = legacyOfficial(legacyEndpoint)
        return when {
            official != null -> WebSearchConfig(
                enabled,
                official,
                stored + (official to WebSearchEntry(apiKey = decrypt(prefs.getString(LEGACY_API_KEY, null)))),
                grounding,
            )
            legacyEndpoint.isNotBlank() -> WebSearchConfig(false, WebSearchProvider.You, stored, grounding)
            grounding.available -> WebSearchConfig(false, WebSearchProvider.Google, stored, grounding)
            else -> WebSearchConfig(enabled, WebSearchProvider.You, stored, grounding)
        }
    }

    @Synchronized
    fun set(config: WebSearchConfig) {
        require(config.problem == null) { "Invalid web search configuration: ${config.problem}" }
        val edit = prefs.edit().putBoolean(ENABLED, config.enabled).putString(PROVIDER, config.provider.wire)
            .remove(LEGACY_ENDPOINT).remove(LEGACY_API_KEY)
        for (p in WebSearchProvider.entries) {
            val entry = config.entries[p] ?: continue
            if (p.needsEndpoint) edit.putString(endpointKey(p), entry.endpoint.trim())
            if (p.takesKey) {
                val key = entry.apiKey.trim()
                if (key.isEmpty()) edit.remove(apiKeyKey(p))
                else edit.putString(apiKeyKey(p), Base64.getEncoder().encodeToString(cipher.encrypt(key.toByteArray(Charsets.UTF_8))))
            }
        }
        check(edit.commit()) { "Cannot save web search settings" }
    }

    /** 每次任务重读Settings;Turn off", "没填OKorConfiguring损坏时Back null,任务只会走Browser。 */
    fun service(): WebSearch? {
        val config = get()
        if (!config.enabled || config.problem != null) return null
        val entry = config.current
        return when (config.provider) {
            WebSearchProvider.Google -> if (config.grounding.available) googleSearch() else null
            WebSearchProvider.You -> YouSearch(entry.apiKey)
            WebSearchProvider.Jina -> JinaSearch(entry.apiKey)
            WebSearchProvider.Exa -> ExaSearch(entry.apiKey)
            WebSearchProvider.DeepSeek -> DeepSeekSearch(entry.apiKey)
            WebSearchProvider.SearXNG -> SearxngSearch(checkNotNull(WebSearch.parseEndpoint(entry.endpoint)))
            WebSearchProvider.Ollama -> OllamaSearch(entry.apiKey)
        }
    }

    /**
     * web_fetch 用的Read web page:一直能直接取;Web search开着且选的是 Ollama 时,先经 Ollama(同一个密钥)取,没取到再直接取。
     * 每次任务重读Settings。
     */
    fun fetch(): WebFetch {
        val config = get()
        val direct = DirectFetch()
        if (!config.enabled || config.problem != null || config.provider != WebSearchProvider.Ollama) return direct
        return FallbackFetch(OllamaFetch(config.current.apiKey), direct)
    }

    /** 升级前填的URL是不是 Exa", "Jina 的官方API type。 */
    private fun legacyOfficial(endpoint: String): WebSearchProvider? = when (WebSearch.parseEndpoint(endpoint)?.host) {
        "api.exa.ai" -> WebSearchProvider.Exa
        "s.jina.ai" -> WebSearchProvider.Jina
        else -> null
    }

    private fun decrypt(encoded: String?): String = encoded?.let {
        runCatching { String(cipher.decrypt(Base64.getDecoder().decode(it)), Charsets.UTF_8) }.getOrDefault(" ")
    }.orEmpty()

    companion object {
        private const val PREFS = "web_search"
        private const val ENABLED = "enabled"
        private const val PROVIDER = "provider"
        // 升级前只有一个端点URL和一个密钥;只在迁移时读,Save时删掉
        private const val LEGACY_ENDPOINT = "endpoint"
        private const val LEGACY_API_KEY = "api_key_encrypted"

        private fun endpointKey(p: WebSearchProvider) = "endpoint_${p.wire}"
        private fun apiKeyKey(p: WebSearchProvider) = "api_key_encrypted_${p.wire}"

        fun get(context: Context): WebSearchSettings {
            val app = context.applicationContext
            val providers = { (app as? ProviderStore.Owner)?.providers }
            return WebSearchSettings(
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                groundingStatus = { providers()?.groundingStatus() ?: GroundingStatus() },
                googleSearch = { providers()?.googleGroundingSearch() },
            )
        }
    }
}

package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.VideoBackend
import com.wangzan101.vexia_zovex.core.model.VideoBackends
import com.wangzan101.vexia_zovex.core.model.VideoCapabilities

/** 一家能Generate video的Providers,和它Speak的Video协议。 */
data class VideoProvider(val provider: Provider, val backend: VideoBackend)

/**
 * Generate video的那一家:Added的Providers([provider] 不为 null,Key 和Request headers取它),
 * or在Video页Add的Server([provider] 为 null,Key 取 [VideoSettings.serviceKey])。
 */
data class VideoTarget(val id: String, val baseUrl: String, val backend: VideoBackend, val provider: Provider? = null) {
    companion object {
        fun of(p: VideoProvider) = VideoTarget(p.provider.id, p.provider.baseUrl, p.backend, p.provider)
    }
}

/**
 * 存着的VideoChoose和Now的Providers对不对得Up。
 * 对不Up([Stale])时不清掉Choose(User把AddressChange回来就能接着用),但任务里不建GeneratePort", "Settings页Speak明原因,绝不把请求发给不Speak这种协议的Address。
 */
sealed interface VideoSelection {
    /** 还没选Providers。 */
    data object None : VideoSelection

    /** 选了能用的Providers,但还没填Model。 */
    data class NoModel(val target: VideoTarget) : VideoSelection

    data class Ready(val target: VideoTarget, val model: String, val capabilities: VideoCapabilities) : VideoSelection

    data class Stale(val reason: Reason) : VideoSelection

    enum class Reason {
        /** 选的Providers删掉了。 */
        ProviderRemoved,

        /** Providers还在,但AddressChange了,已经不Speak当初选的那种Video协议(or这个Versions不认那种协议)。 */
        NoLongerCompatible,
    }
}

/** 按 [VideoBackends] 的声明筛Providers", "核对存着的Choose;纯函数,不碰存储。 */
object VideoProviders {
    fun compatible(providers: List<Provider>): List<VideoProvider> =
        providers.mapNotNull { p -> VideoBackends.forBaseUrl(p.baseUrl)?.let { VideoProvider(p, it) } }

    /**
     * [services] 是在Video页Add的Server:它们的Address不必是官方的,协议用User选的那种;
     * Added的Providers仍只认 [VideoBackend.serves] 写明的Address。
     */
    fun resolve(choice: VideoChoice?, providers: List<Provider>, services: List<VideoService> = emptyList()): VideoSelection {
        choice ?: return VideoSelection.None
        val target = services.firstOrNull { it.id == choice.providerId }?.let { s ->
            val backend = VideoBackends.of(s.backendId) ?: return VideoSelection.Stale(VideoSelection.Reason.NoLongerCompatible)
            VideoTarget(s.id, s.baseUrl, backend)
        } ?: run {
            val provider = providers.firstOrNull { it.id == choice.providerId }
                ?: return VideoSelection.Stale(VideoSelection.Reason.ProviderRemoved)
            val backend = VideoBackends.of(choice.backendId)?.takeIf { it.serves(provider.baseUrl) }
                ?: return VideoSelection.Stale(VideoSelection.Reason.NoLongerCompatible)
            VideoTarget.of(VideoProvider(provider, backend))
        }
        val model = choice.model.trim()
        if (model.isEmpty()) return VideoSelection.NoModel(target)
        return VideoSelection.Ready(target, model, target.backend.capabilities(model))
    }
}

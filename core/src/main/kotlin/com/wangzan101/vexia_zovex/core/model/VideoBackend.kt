package com.wangzan101.vexia_zovex.core.model

import okhttp3.OkHttpClient

/**
 * 建一个Video model要的Connection信息:Address", "Key", "Model name", "Request headers都取自User选的那家Providers。
 * Key 只放在这里交给适配器,不进日志", "不进报错Text。
 * [nextKey] 不为 null 时适配器每次请求现取密钥池里的一把;[keyLedger] 是这把密钥被Up游Refuse(429/401/403)or用OK时的记账。
 */
class VideoEndpoint(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val http: OkHttpClient,
    val headers: Map<String, String> = emptyMap(),
    val nextKey: (() -> String?)? = null,
    val keyLedger: KeyLedger? = null,
)

/**
 * 一种VideoGenerateAPI type(协议)的声明:哪些ProvidersAddressSpeak这种协议", "每个ModelWhat it can do", "怎么建适配器。
 *
 * VideoGenerate是Providers的一项Capabilities,不是每家都有:Settings页只列 [serves] 认得的Providers,任务里也只给认得的建Port。
 * New接一家:写一个 [VideoModel] 适配器加一个 [VideoBackend],登记进 [VideoBackends.all];
 * Tools(`video_generate`)", "App 侧的GeneratePort和任务都NoneChange。Providers须主流可信(见Project规则)。
 */
interface VideoBackend {
    /** 存进Settings的Name;只能往后加,不Rename chat", "不删。 */
    val id: String

    /** Settings页ModelInput框的示例(Official documentation里的Model ID)。 */
    val modelHint: String

    /** Video model页直接列出来选的Model(Official documentation里的Model ID);列表外的User可以Typed in。 */
    val models: List<String> get() = listOf(modelHint)

    /** 只做Video", "NoneChatAPI type的那几家(如可灵)的官方Address:Video页里单独接它时用;其余为 null。 */
    val defaultBaseUrl: String? get() = null

    /** Providers的这个 Base URL Speak不Speak这种协议。只认Official documentation写明的Address,Custom URL", "Medium转一律不认。 */
    fun serves(baseUrl: String): Boolean

    /** [model] What it can do,照Official documentation逐个Model声明;认不出的Model(如Reasoning接入点 ID)给各Model都Supported的那部分。 */
    fun capabilities(model: String): VideoCapabilities

    fun create(endpoint: VideoEndpoint): VideoModel
}

/** Connected的VideoGenerate协议。 */
object VideoBackends {
    val all: List<VideoBackend> = listOf(ArkSeedance, OpenAiVideos, DashScopeWan, MiniMaxHailuo, ZhipuCogVideo, SiliconFlowVideo, KlingVideo)

    fun of(id: String?): VideoBackend? = all.firstOrNull { it.id == id }

    /** 这个ProvidersAddress能用哪种协议Generate video;都不认时为 null。 */
    fun forBaseUrl(baseUrl: String): VideoBackend? = all.firstOrNull { it.serves(baseUrl) }
}

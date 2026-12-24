package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.VideoBackends
import com.wangzan101.vexia_zovex.core.search.WebSearchProvider
import com.wangzan101.vexia_zovex.voice.model.VoiceVendor
import com.wangzan101.vexia_zovex.voice.model.VoiceVendors

/** 一家Providers能拿来做的事。View image是Model的本事(同一家有的Model能看", "有的不能),不在这里。 */
enum class Ability { Chat, Image, Video, Listen, Speak, Realtime, Search }

/**
 * 这家Images走哪种API type", "先给哪几个Model(照Official documentation写)。[presets] 不为 null 时只有这几个Chat预设的Address能Images
 * (比如套餐Address只能Chat)。
 */
data class ImageLine(val protocol: ImageProtocol, val models: List<String>, val presets: List<String>? = null)

/**
 * 一家Providers:Name", "What it can do", "每样怎么接。界面的「Providers」只认这张表:一家一行,写清这把 Key 能用来做什么;
 * 各Roles(Images", "Video", "Listen", "Speak", "Realtime", "Search)只列表里写明能做这件事的Providers,不再按API type类型猜。
 *
 * Data不搬家:ChatProviders仍存在 [ProviderStore],VoiceAccount在VoiceDirectory,Search密钥在Search settings;这里只把它们认成同一家。
 * - [presets]:这家的Chat预设(ProviderPresets 的 label);Added的Providers按Address认出预设,再认出是哪一家。
 * - [voice]:这家的VoiceAccount([VoiceVendors] 的 id)。VoiceAccount和Chat是不是同一把 Key 看 [VoiceVendor.chatAccounts]。
 * - [image]", "[video]:Images", "Video的API type;Video是 [VideoBackends] 的 id。
 * - [search]:WebSearch service。
 * - [separate]:要另开Account", "单独填一次的那几样(比如火山的Voice要 App ID 和 Token)。
 * - [keyUrl]:申请 Key 的页面。
 */
data class Vendor(
    val id: String,
    val name: String,
    val presets: List<String> = emptyList(),
    val voice: String? = null,
    val image: ImageLine? = null,
    val video: List<String> = emptyList(),
    val search: WebSearchProvider? = null,
    val separate: Set<Ability> = emptySet(),
    val keyUrl: String? = null,
) {
    val voiceVendor: VoiceVendor? get() = voice?.let(VoiceVendors::byId)

    /** 这个Added的Providers能不能照 [image] Images:套餐Address等不在 [ImageLine.presets] 里的不行。 */
    fun imageFor(p: Provider): ImageLine? = image?.takeIf { line ->
        line.presets == null || ProviderPresets.forBaseUrl(p.baseUrl)?.label in line.presets
    }

    /** 这家能做的事,按 [Ability] 的顺序。Voice按VoiceAccount里Built in的Model算(有Listen的才算能Listen)。 */
    val abilities: List<Ability> by lazy {
        val v = voiceVendor?.preview.orEmpty()
        buildList {
            if (presets.isNotEmpty()) add(Ability.Chat)
            if (image != null) add(Ability.Image)
            if (video.isNotEmpty()) add(Ability.Video)
            if (v.any { it.stt != null }) add(Ability.Listen)
            if (v.any { it.tts != null }) add(Ability.Speak)
            if (v.any { it.realtime != null }) add(Ability.Realtime)
            if (search != null) add(Ability.Search)
        }
    }

    fun can(a: Ability) = a in abilities

    /** 这一样和Chat用的是同一把 Key(加了ChatProviders就能用,None再填)。NoneChat的一家,各样都算单独接。 */
    fun sharesKey(a: Ability): Boolean = presets.isNotEmpty() && a !in separate && when (a) {
        Ability.Listen, Ability.Speak, Ability.Realtime -> voiceVendor?.chatAccounts?.isNotEmpty() == true
        else -> true
    }
}

object Vendors {
    private const val ARK_SEEDANCE = "ark-seedance"
    private const val OPENAI_VIDEOS = "openai-videos"
    private const val DASHSCOPE_WAN = "dashscope-wan"
    private const val MINIMAX_HAILUO = "minimax-hailuo"
    private const val ZHIPU_COGVIDEO = "zhipu-cogvideo"
    private const val SILICONFLOW_VIDEO = "siliconflow-video"
    private const val KLING = "kling"

    val all: List<Vendor> = listOf(
        Vendor("deepseek", "DeepSeek", presets = listOf("DeepSeek"), search = WebSearchProvider.DeepSeek,
            keyUrl = "https://platform.deepseek.com/api_keys"),
        Vendor("bailian", "通义千问 · Alibaba Cloud Bailian", presets = listOf("通义千问", "Alibaba Cloud Bailian Token Plan"), voice = "bailian",
            image = ImageLine(ImageProtocol.DashScope, listOf("wan2.7-image", "wan2.7-image-pro", "qwen-image-2.0", "qwen-image-2.0-pro"), listOf("通义千问")),
            video = listOf(DASHSCOPE_WAN),
            keyUrl = "https://bailian.console.aliyun.com/?tab=model#/api-key"),
        Vendor("ark", "火山方舟", presets = listOf("火山方舟", "火山方舟 Coding Plan", "火山方舟 Agent Plan"), voice = "volc",
            image = ImageLine(ImageProtocol.Seedream, listOf("doubao-seedream-5-5-261028"), listOf("火山方舟")),
            video = listOf(ARK_SEEDANCE), separate = setOf(Ability.Listen, Ability.Speak, Ability.Realtime),
            keyUrl = "https://console.volcengine.com/ark/region:ark+cn-beijing/apiKey"),
        Vendor("zhipu", "智谱", presets = listOf("智谱", "智谱 Coding Plan"), voice = "zhipu",
            image = ImageLine(ImageProtocol.Zhipu, listOf("glm-image", "cogview-4-250304", "cogview-3-flash"), listOf("智谱")),
            video = listOf(ZHIPU_COGVIDEO),
            keyUrl = "https://open.bigmodel.cn/usercenter/proj-mgmt/apikeys"),
        Vendor("kimi", "Kimi", presets = listOf("Kimi"), keyUrl = "https://platform.moonshot.cn/console/api-keys"),
        Vendor("siliconflow", "硅基流动", presets = listOf("硅基流动"), voice = "siliconflow",
            image = ImageLine(ImageProtocol.SiliconFlow, listOf("Qwen/Qwen-Image", "Kwai-Kolors/Kolors", "Qwen/Qwen-Image-Edit-2509")),
            video = listOf(SILICONFLOW_VIDEO),
            keyUrl = "https://cloud.siliconflow.cn/account/ak"),
        Vendor("minimax", "MiniMax", presets = listOf("MiniMax"), voice = "minimax",
            image = ImageLine(ImageProtocol.MiniMax, listOf("image-01")), video = listOf(MINIMAX_HAILUO),
            keyUrl = "https://platform.minimaxi.com/user-center/basic-information/interface-key"),
        Vendor("stepfun", "阶跃星辰", presets = listOf("阶跃星辰"), keyUrl = "https://platform.stepfun.com/interface-key"),
        Vendor("hunyuan", "腾讯混元 · 腾讯Cloud", presets = listOf("腾讯混元"), voice = "tencent",
            separate = setOf(Ability.Listen, Ability.Speak, Ability.Realtime)),
        Vendor("qianfan", "Baidu千帆", presets = listOf("Baidu千帆"), keyUrl = "https://console.bce.baidu.com/iam/#/iam/apikey/list"),
        Vendor("openai", "OpenAI", presets = listOf("OpenAI"), voice = "openai",
            image = ImageLine(ImageProtocol.OpenAiImages, listOf("gpt-image-1", "gpt-image-1-mini")),
            video = listOf(OPENAI_VIDEOS), keyUrl = "https://platform.openai.com/api-keys"),
        Vendor("gemini", "Google Gemini", presets = listOf("Gemini"), voice = "gemini",
            image = ImageLine(ImageProtocol.GeminiImage, listOf("gemini-2.5-flash-image")),
            search = WebSearchProvider.Google, keyUrl = "https://aistudio.google.com/apikey"),
        Vendor("anthropic", "Anthropic", presets = listOf("Anthropic"), keyUrl = "https://console.anthropic.com/settings/keys"),
        Vendor("xai", "xAI", presets = listOf("xAI"), image = ImageLine(ImageProtocol.Xai, listOf("grok-imagine-image-2.0")), keyUrl = "https://console.x.ai"),
        Vendor("mistral", "Mistral", presets = listOf("Mistral"), keyUrl = "https://console.mistral.ai/api-keys"),
        Vendor("groq", "Groq", presets = listOf("Groq"), voice = "groq", keyUrl = "https://console.groq.com/keys"),
        Vendor("openrouter", "OpenRouter", presets = listOf("OpenRouter"), keyUrl = "https://openrouter.ai/settings/keys"),
        Vendor("opencode", "OpenCode Go", presets = listOf("OpenCode Go")),
        Vendor("cloudflare", "Cloudflare Workers AI", presets = listOf("Cloudflare Workers AI")),
        Vendor("mimo", VoiceVendors.byId("mimo")?.name ?: "MiMo", voice = "mimo"),
        Vendor("xfyun", VoiceVendors.byId("xfyun")?.name ?: "xfyun", voice = "xfyun"),
        Vendor("azure", VoiceVendors.byId("azure")?.name ?: "Azure", voice = "azure"),
        Vendor("elevenlabs", "ElevenLabs", voice = "elevenlabs"),
        Vendor("deepgram", "Deepgram", voice = "deepgram"),
        Vendor("kling", "可灵", video = listOf(KLING), keyUrl = "https://app.klingai.com/global/dev/api-key"),
        Vendor("you", "You.com", search = WebSearchProvider.You, keyUrl = "https://you.com/platform"),
        Vendor("exa", "Exa", search = WebSearchProvider.Exa, keyUrl = "https://dashboard.exa.ai/api-keys"),
        Vendor("jina", "Jina", search = WebSearchProvider.Jina, keyUrl = "https://jina.ai/api-dashboard"),
        Vendor("ollama-cloud", "Ollama Web search", search = WebSearchProvider.Ollama, keyUrl = "https://ollama.com/settings/keys"),
    )

    fun byId(id: String?): Vendor? = all.firstOrNull { it.id == id }

    fun byPreset(label: String?): Vendor? = label?.let { l -> all.firstOrNull { l in it.presets } }

    fun byVoice(voiceVendorId: String?): Vendor? = all.firstOrNull { it.voice != null && it.voice == voiceVendorId }

    fun bySearch(p: WebSearchProvider?): Vendor? = all.firstOrNull { it.search != null && it.search == p }

    /** Added的ChatProviders是哪一家:按Address认出预设。Custom URL(Medium转", "Self-hosted)认不出,为 null。 */
    fun of(provider: Provider): Vendor? = byPreset(ProviderPresets.forBaseUrl(provider.baseUrl)?.label)

    /** 能做 [a] 的Providers。 */
    fun offering(a: Ability): List<Vendor> = all.filter { it.can(a) }
}

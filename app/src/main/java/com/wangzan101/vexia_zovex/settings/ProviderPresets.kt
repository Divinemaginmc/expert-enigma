package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.PromptCaching
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Add model时的常用Providers模板:只预填API type类型", "Base URL 和Capabilities的初始勾选,
 * Model name和 Key 由User填,Capabilities也可以Change。
 * [sessionHeader] 是Providers要求放Conversations会话号的Request headers名(见 [com.wangzan101.vexia_zovex.core.model.ModelSession]);不要的为 null。
 * [selfHosted] 是User自己机器Up跑的Server:[baseUrl] 只是本机的DefaultPort,表单里让UserChange成那台机器的Address,Key 可以不填。
 * [familyTokens] 是这家自己的Model name里都有的词(Small写):Key Down列出的还有别家的Model时,Default先试自家的(见 [ModelOptions.candidates]);
 * 托管多家Model的", "自己跑的不给。
 */
data class ProviderPreset(
    val label: String,
    val kind: ProviderConfig.Kind,
    val baseUrl: String,
    val capabilities: Capabilities,
    val sessionHeader: String? = null,
    val selfHosted: Boolean = false,
    val familyTokens: List<String> = emptyList(),
    /**
     * 这家Official documentation写明的思考档位:列表API type不回档位时(OpenAI-compatible协议Large多如此),界面Up按它给可选档。
     * 只填Official documentation确认过的Value,不猜;照Providers写明的顺序。
     */
    val reasoningLevels: List<String> = emptyList(),
    /** AddressMedium含有需要User替Use的参数(如 {account_id})orProviders要求填入个性化端点:界面UpAllowEditAddress。 */
    val urlEditable: Boolean = false,
)

object ProviderPresets {
    private fun caps(vision: Boolean = false, context: Int = 64_000, caching: PromptCaching = PromptCaching.Implicit) =
        Capabilities(toolCalls = true, vision = vision, contextTokens = context, reasoning = false, promptCaching = caching)

    /** Base URL 对得Up的模板(Add时选了别的模板", "orTest里直接给Address时,按Address补UpCapabilities的初始Value);None为 null。 */
    fun forBaseUrl(url: String): ProviderPreset? {
        val raw = url.trim().trimEnd('/')
        val normalized = Provider.cleanBaseUrl(url) ?: raw
        return all.firstOrNull { preset ->
            preset.baseUrl.isNotEmpty() && (
                raw == preset.baseUrl.trimEnd('/') ||
                normalized == preset.baseUrl.trimEnd('/') ||
                (preset.baseUrl.contains('{') && (matchesTemplate(preset.baseUrl, raw) || matchesTemplate(preset.baseUrl, normalized)))
            )
        }
    }

    private fun matchesTemplate(template: String, url: String): Boolean {
        val parts = template.split("{account_id}")
        if (parts.size != 2) return false
        val prefix = parts[0]
        val suffix = parts[1].trimEnd('/')
        val trimmed = url.trim().trimEnd('/')
        if (!trimmed.startsWith(prefix) || !trimmed.endsWith(suffix)) return false
        val middle = trimmed.substring(prefix.length, trimmed.length - suffix.length)
        return middle.isNotEmpty() && !middle.contains('/')
    }

    /**
     * 主机名和哪个Providers模板的Address一样(路径可以不同):Custom填了某家的官方Address时,建议Switch那个模板。
     * 自己跑的Server(Address on this network)不算。认不出AddressorNone对得Up的为 null。
     */
    fun forHost(url: String): ProviderPreset? {
        val host = url.trim().toHttpUrlOrNull()?.host ?: return null
        // 智谱的Standard API 和 Coding Plan 同主机不同路径；共同路径More的是更具体的预设。
        return all.filter { !it.selfHosted && it.baseUrl.isNotEmpty() && it.baseUrl.toHttpUrlOrNull()?.host == host }
            .maxByOrNull { pathOverlap(it.baseUrl, url) }
    }

    val all: List<ProviderPreset> = listOf(
        // V4 起两个Model(deepseek-flash / deepseek-v4-pro)Context都是 1M:窗口还按旧Default 64k 时,
        // 压缩会频繁Change写请求前缀,Providers的前缀缓存整段失效,同一任务的花费能差OK几倍
        // 思考档位按Official documentation(create-chat-completion):reasoning_effort 可能的Value是 none/low/high/max,
        // none 关掉思考,其余开;省略时Server端Default thinking 开。不填 minimal/medium/xhigh:官方Speak它们只是别名
        ProviderPreset("DeepSeek", ProviderConfig.Kind.OpenAiCompat, "https://api.deepseek.com", caps(context = 1_000_000),
            familyTokens = listOf("deepseek"), reasoningLevels = listOf("none", "low", "high", "max")),
        // 这家的 OpenAI-compatibleAPI typeUp,不少Model(如 qwen3.5 系列)只有显式缓存:不标就从不复用
        ProviderPreset("通义千问", ProviderConfig.Kind.OpenAiCompat, "https://dashscope.aliyuncs.com/compatible-mode/v1", caps(caching = PromptCaching.Explicit), familyTokens = listOf("qwen")),
        // 百炼 Token Plan(订阅套餐):Key 是 sk-sp- 开头,和按量计费的 Key", "Address互不通用,必须PairingUse;
        // OpenAI-compatibleAddress见百炼 Token Plan Fast速入门。一个 Key 能用千问", "DeepSeek", "Kimi", "GLM 等,Model列不出时Typed in(如 qwen3.7-plus)
        ProviderPreset("Alibaba Cloud Bailian Token Plan", ProviderConfig.Kind.OpenAiCompat, "https://token-plan.cn-beijing.maas.aliyuncs.com/compatible-mode/v1", caps(), familyTokens = listOf("qwen")),
        ProviderPreset("Kimi", ProviderConfig.Kind.OpenAiCompat, "https://api.moonshot.cn/v1", caps(), familyTokens = listOf("kimi", "moonshot")),
        ProviderPreset("智谱", ProviderConfig.Kind.OpenAiCompat, "https://open.bigmodel.cn/api/paas/v4", caps(), familyTokens = listOf("glm")),
        // Coding Plan 的 Key 和Standard API 分开；OpenAI Chat Completion 专用Address见智谱的 Coding Plan 接入指南。
        ProviderPreset("智谱 Coding Plan", ProviderConfig.Kind.OpenAiCompat, "https://open.bigmodel.cn/api/coding/paas/v4", caps(), familyTokens = listOf("glm")),
        // 托管多家开源Model,能不Can see imagesBy model定
        ProviderPreset("硅基流动", ProviderConfig.Kind.OpenAiCompat, "https://api.siliconflow.cn/v1", caps()),
        // 豆Package:Model name填Model ID orReasoning接入点 ID(ep-…);这家不一定提供列ModelAPI type,列不出时Typed in
        ProviderPreset("火山方舟", ProviderConfig.Kind.OpenAiCompat, "https://ark.cn-beijing.volces.com/api/v3", caps(vision = true, context = 128_000), familyTokens = listOf("doubao")),
        // 火山方舟的两种订阅套餐,Address和Up面按量计费的分开(填成 /api/v3 不扣套餐额度", "另外计费)。
        // Coding Plan 用方舟 API key;Agent Plan 是它的升级版(多了生图", "Video", "Voice),用套餐页里的专属 Key,两种 Key 不通用。
        // OpenAI-compatibleAddress见火山方舟文档「Coding Plan / Agent Plan 接入OtherTools」。官方没写列ModelAPI type,列不出时Typed in(如 ark-code-latest)
        ProviderPreset("火山方舟 Coding Plan", ProviderConfig.Kind.OpenAiCompat, "https://ark.cn-beijing.volces.com/api/coding/v3", caps(context = 128_000), familyTokens = listOf("doubao")),
        ProviderPreset("火山方舟 Agent Plan", ProviderConfig.Kind.OpenAiCompat, "https://ark.cn-beijing.volces.com/api/plan/v3", caps(context = 128_000), familyTokens = listOf("doubao")),
        // 国内站;思考Default写在Reply正文的 <think> 里,原样留在历史Medium
        ProviderPreset("MiniMax", ProviderConfig.Kind.OpenAiCompat, "https://api.minimax.cn/v1", caps(vision = true, context = 200_000), familyTokens = listOf("minimax")),
        ProviderPreset("阶跃星辰", ProviderConfig.Kind.OpenAiCompat, "https://api.stepfun.com/v1", caps(), familyTokens = listOf("step")),
        // 混元的NewModel在 TokenHub Up(旧的 api.hunyuan.cloud.tencent.com 不再UpNewModel)
        ProviderPreset("腾讯混元", ProviderConfig.Kind.OpenAiCompat, "https://tokenhub.tencentmaas.com/v1", caps(context = 256_000), familyTokens = listOf("hunyuan")),
        // Key 是控制台Generate的 bce-v3/… 那一串,照 Bearer 发
        ProviderPreset("Baidu千帆", ProviderConfig.Kind.OpenAiCompat, "https://qianfan.baidubce.com/v2", caps(), familyTokens = listOf("ernie")),
        ProviderPreset("OpenRouter", ProviderConfig.Kind.OpenAiCompat, "https://openrouter.ai/api/v1", caps()),
        // 订阅制,一个 Key 用多家Model;各Model走哪种协议", "哪个Address由Model list逐个写明,这里的API type类型只是没写明时的退路。
        // 每个请求都要带Conversations的会话号,Don’t send就Refuse(HTTP 400)
        ProviderPreset("OpenCode Go", ProviderConfig.Kind.OpenAiCompat, "https://opencode.ai/zen/go/v1", caps(), sessionHeader = "x-opencode-session"),
        ProviderPreset("Anthropic", ProviderConfig.Kind.Anthropic, "https://api.anthropic.com", caps(vision = true, context = 200_000), familyTokens = listOf("claude")),
        ProviderPreset("Gemini", ProviderConfig.Kind.Gemini, "https://generativelanguage.googleapis.com", caps(vision = true, context = 128_000), familyTokens = listOf("gemini")),
        // 官方 API 走 Responses:New的主力Model callsTools必须用 Responses,Chat Completions 带Tools会被拒。列Model同样是 GET /models
        ProviderPreset("OpenAI", ProviderConfig.Kind.OpenAiResponses, "https://api.openai.com/v1", caps(vision = true, context = 400_000), familyTokens = listOf("gpt")),
        ProviderPreset("xAI", ProviderConfig.Kind.OpenAiCompat, "https://api.x.ai/v1", caps(vision = true, context = 256_000), familyTokens = listOf("grok"), sessionHeader = "x-grok-conv-id"),
        // 列ModelAPI type写明每个Model能不能CallsTools", "View image和Context长度
        ProviderPreset("Mistral", ProviderConfig.Kind.OpenAiCompat, "https://api.mistral.ai/v1", caps(vision = true, context = 128_000), familyTokens = listOf("mistral")),
        ProviderPreset("Groq", ProviderConfig.Kind.OpenAiCompat, "https://api.groq.com/openai/v1", caps(context = 128_000)),
        // Cloudflare Workers AI: OpenAI-compatible端点,AddressMedium的 {account_id} 需替Use为User的 Cloudflare Account ID
        ProviderPreset("Cloudflare Workers AI", ProviderConfig.Kind.OpenAiCompat, "https://api.cloudflare.com/client/v4/accounts/{account_id}/ai/v1", caps(vision = true, context = 128_000), familyTokens = listOf("llama-3.3", "gpt-oss", "llama-4", "llama", "gemma", "mistral"), urlEditable = true),
        // 自己机器Up跑的:Address是本机的DefaultPort,跑在ComputerUp时Change成Computer的局域网Address;不要 Key
        ProviderPreset("Ollama", ProviderConfig.Kind.OpenAiCompat, "http://127.0.0.1:11434/v1", caps(), selfHosted = true),
        ProviderPreset("LM Studio", ProviderConfig.Kind.OpenAiCompat, "http://127.0.0.1:1234/v1", caps(), selfHosted = true),
        ProviderPreset("Custom", ProviderConfig.Kind.OpenAiCompat, " ", caps()),
    )

    val custom: ProviderPreset get() = all.last()

    /** 同主机有多家预设时，按逐段路径相同的长度挑更贴近的一个；根Address并列时保持预设顺序。 */
    private fun pathOverlap(presetUrl: String, inputUrl: String): Int {
        val preset = presetUrl.trimEnd('/').toHttpUrlOrNull()?.pathSegments?.filter { it.isNotBlank() } ?: return 0
        val input = inputUrl.trim().toHttpUrlOrNull()?.pathSegments?.filter { it.isNotBlank() } ?: return 0
        return preset.indices.count { preset[it] == input.getOrNull(it) }
    }
}

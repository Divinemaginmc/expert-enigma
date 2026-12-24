package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.agent.ContextLimits
import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptSession
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ClientHeaders
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.ModelEndpoint
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelProtocol
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.OpenAiServiceTier
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 一个Model接入:属于哪个Providers([providerId])", "Model name", "Capabilities。API type类型", "Address和Name照抄所属Providers(建Model时用);
 * Key 存在ProvidersUp。这是存储内部的一层:User选「哪个Roles用哪个Model」or把Model加进组,Configuring随Choose建;没人用", "也不在任何组里就删。
 */
data class ProviderConfig(
    val id: String,
    val kind: Kind,
    val baseUrl: String,
    val model: String,
    val capabilities: Capabilities,
    /** 界面UpShow的Name。 */
    val name: String = " ",
    /** 所属 [Provider] 的 id;为空时由 [ProviderStore.save] 按API type类型", "Address和Name归到对应Providers。 */
    val providerId: String = " ",
) {
    /**
     * API type类型。[OpenAiResponses] 用在Model list给某个Model写明 Responses 协议时", "预设「OpenAI」,以及AddCustomProviders时选了它;
     * [ChatGpt] 是用 ChatGPT AccountSign in", "用套餐额度Calls的那一家:Credentials是Sign in(见 [ChatGptSession]),不是 API key。
     * [Xai] 同样是AccountSign in(Device码),Credentials是Sign in不是 API key,Calls xAI 自己的 Responses API type。
     */
    enum class Kind {
        OpenAiCompat, Anthropic, Gemini, OpenAiResponses, ChatGpt, Xai;

        /**
         * 这个API type类型发请求走哪种协议。用它筛掉API type写明了Not supported的Model,见 [com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupViewModel]
         * 的试Calls。AccountSign in的两家(ChatGpt", "Xai)都走 Responses;这两家不走那张表单的试Calls(Sign in时已经核对过),
         * 所以这里只求写对,不影响筛谁。
         */
        val protocol: ModelProtocol
            get() = when (this) {
                OpenAiCompat -> ModelProtocol.ChatCompletions
                Anthropic -> ModelProtocol.Messages
                Gemini -> ModelProtocol.GenerateContent
                OpenAiResponses, ChatGpt, Xai -> ModelProtocol.Responses
            }

        companion object {
            /** Model单独指定的协议用哪种API type类型的适配器。 */
            fun of(protocol: ModelProtocol): Kind = when (protocol) {
                ModelProtocol.ChatCompletions -> OpenAiCompat
                ModelProtocol.Messages -> Anthropic
                ModelProtocol.GenerateContent -> Gemini
                ModelProtocol.Responses -> OpenAiResponses
            }

            /** AddCustomProviders时可选的API type类型(填Address和 API key 的)。Responses 排Last,和 README 里的次序一致。 */
            val withApiKey: List<Kind> = listOf(OpenAiCompat, Anthropic, Gemini, OpenAiResponses)
        }
    }
}

/**
 * 一个Connected的Providers:Name", "API type类型", "Address;Key 单独加密Save。
 * [models] 是Recent一次列出的Model(「Test and save」orRefresh时Remember,和Configuring存在同一个Files里);
 * 为 null 表示还没列过,空列表表示列过但Server不提供列表(or一个也None)。
 * [sessionHeader] 是它要求放Conversations会话号的Request headers名(From预设,见 [ProviderPreset.sessionHeader]);不要的为 null。
 * [verifiedModels] 是在这家试Calls(见 [ProviderStore.probe])得到过Reply的Model name:不提供列表的Providers,Model name是Typed in的,
 * 没在这里的就没核实过(旧Versions存Down的都None,那时不提供列表的Providers不试Calls)。
 * [typedModels] 是UserTyped in", "试CallsPass后加进来的Model name(列表里None", "or这家列不出Model):Refresh列表不丢,选Model时标「Typed in」。
 * [savedUntested] 是UserSkippedTest直接存Down的一家(见 [ProviderStore.connect]):既没列过Model", "也没试Calls过,
 * 所以 [models] 是空列表", "[verifiedModels] 是空的,但那些「这家不提供列表」的Speak法对它不成立。
 * 之后OK列过一次Modelor试Pass一次就清掉(见 [ProviderStore.rememberModels]", "[ProviderStore.markVerified])。
 */
data class Provider(
    val id: String,
    val name: String,
    val kind: ProviderConfig.Kind,
    val baseUrl: String,
    val models: List<ListedModel>? = null,
    val sessionHeader: String? = null,
    val verifiedModels: Set<String> = emptySet(),
    val typedModels: Set<String> = emptySet(),
    /**
     * Key 是怎么来的:用AccountGrantUse来的(目前只有 [ProviderStore.OPENROUTER_SIGN_IN])为那一家的Mark,User自己填的为 null。
     * 标了的ProvidersDetails里是AccountSign in的Look(Sign out", "到Other party页面删 Key),不是「Change Key」。
     */
    val signIn: String? = null,
    val savedUntested: Boolean = false,
    /** 按Model name保留，Roles切Use后也能找回。 */
    val contextSettings: Map<String, ModelContextSettings> = emptyMap(),
    /** UserSpeak的某个Model能不Can see images(按Model name):比列表和预设初Value都算数,见 [ModelOptions.seesImages]。 */
    val visionOverrides: Map<String, Boolean> = emptyMap(),
    /** OpenAI 直连和 ChatGPT Sign in的速度档位，按Model nameSave。 */
    val serviceTiers: Map<String, OpenAiServiceTier> = emptyMap(),
    /** User标为 TTS 的Model name，独立于ConversationsRoles和ProvidersModel list。 */
    val ttsModels: Set<String> = emptySet(),
    /**
     * User给这个Account起的备注(如「工作」「个人」),只用来Show,界面Up写成「Name(备注)」(见 ModelsCopy.providerName)。
     * 不进 [key]", "不进 id,也不参与找同一家Providers:Change备注不会NewProviders,也碰不到 Key。没起为 null;存之前经 [cleanNickname]。
     */
    val nickname: String? = null,
) {
    val key: String get() = ProviderConnection.keyOf(kind, baseUrl, name)

    companion object {
        /** 备注最多几个字(按码点算)。 */
        const val MAX_NICKNAME = 32

        /** 备注统一这样Edit:去掉控制字符和首尾空白,截到 [MAX_NICKNAME] 个字;空的算没起(null)。 */
        fun cleanNickname(raw: String?): String? {
            val text = raw?.filterNot { it.isISOControl() }?.trim()?.ifEmpty { null } ?: return null
            val n = text.codePointCount(0, text.length)
            return if (n <= MAX_NICKNAME) text else text.substring(0, text.offsetByCodePoints(0, MAX_NICKNAME)).trimEnd()
        }

        /** EditUser填的ProvidersEndpoint:去掉首尾空白与结尾多余斜杠,校验为带主机名且不含查询参数or片段的 http/https Address;非法Back null。 */
        fun cleanBaseUrl(raw: String): String? {
            val trimmed = raw.trim().ifEmpty { return null }
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) return null
            val afterScheme = trimmed.substringAfter("://")
            if (afterScheme.isEmpty() || afterScheme.startsWith("/") || afterScheme.startsWith("\\")) return null
            if (trimmed.contains("{account_id}")) return null
            val url = trimmed.toHttpUrlOrNull() ?: return null
            if (url.host.isBlank()) return null
            if (url.query != null || url.fragment != null) return null
            return url.toString().trimEnd('/')
        }
    }

    fun supportsServiceTier(model: String, endpoint: ModelEndpoint? = models?.firstOrNull { it.id == model }?.endpoint): Boolean {
        if (kind != ProviderConfig.Kind.OpenAiResponses && kind != ProviderConfig.Kind.ChatGpt) return false
        if (endpoint != null && endpoint.protocol != ModelProtocol.Responses) return false
        val url = (endpoint?.adapterBaseUrl ?: baseUrl).toHttpUrlOrNull()
        return url?.isHttps == true && url.host == "api.openai.com"
    }

    internal fun requestedServiceTier(model: String, endpoint: ModelEndpoint?): OpenAiServiceTier? =
        serviceTiers[model]?.takeIf { supportsServiceTier(model, endpoint) }

    /**
     * [model] 在这家还没TestPass:这家NoneReady的列表(不提供,orSkippedTest存Down时没列过),Model name是Typed in的,又没在
     * [verifiedModels] 里。AccountSign in的那几家Model name是固定的,不算。Providers页对这样In use的Model给「Test again」。
     */
    fun untested(model: String): Boolean =
        kind != ProviderConfig.Kind.ChatGpt && kind != ProviderConfig.Kind.Xai && models?.isEmpty() == true && model !in verifiedModels
}

/** 就地修ChangeProvidersEndpoint的结果。 */
enum class BaseUrlUpdate { Updated, Unchanged, Invalid, Unsupported, Duplicate, SaveFailed }

/** OkHttp 把超时Use算为 Int 毫秒，秒数必须在Use算后仍能存Down。 */
internal val MODEL_READ_TIMEOUT_SECONDS = 1..(Int.MAX_VALUE / 1_000)

/** Model请求的全局Default读超时(秒);单个Model没配读超时时用它。 */
internal const val DEFAULT_MODEL_READ_TIMEOUT_SECONDS = 120

/** 各Roles备援链最长几位。 */
internal const val MAX_FALLBACKS = 8

/**
 * 临时:真机Verify「折叠后任务还能干完」之前,给所有Model每 16 轮折一次历史(超出 keepRecent 后);
 * VerifyPass后Change为Settings项orBy model调,再删掉这个常量。
 */
internal const val TEMP_COMPACTION_EVERY_ROUNDS = 16

/** 留空的窗口沿用所选ModelConfiguring，留空的触发点交给核心Automatic计算，留空的读超时用全局Default(120 秒)。 */
data class ModelContextSettings(val windowTokens: Int? = null, val triggerTokens: Int? = null, val readTimeoutSeconds: Int? = null) {
    fun limits(modelWindow: Int): ContextLimits = ContextLimits.of(windowTokens ?: modelWindow, triggerTokens)

    fun validFor(modelWindow: Int): Boolean = (windowTokens == null || windowTokens > 0) &&
        (triggerTokens == null || (triggerTokens > 0 && triggerTokens == limits(modelWindow).trigger)) &&
        (readTimeoutSeconds == null || readTimeoutSeconds in MODEL_READ_TIMEOUT_SECONDS)
}

/** Conversations里对Main model的覆盖：一个具体Modelor一个Model groups；null 表示Follow global。 */
sealed interface ModelChoice {
    data class Model(val configId: String) : ModelChoice
    data class Group(val groupId: String) : ModelChoice
}

/** 一个Roles选了什么:一个具体Model", "一个Model groups", "Use main model,orNone(只有View image可以None)。 */
sealed interface RoleChoice {
    /** 用 [configId] 这条ModelConfiguring。 */
    data class Model(val configId: String) : RoleChoice
    /** 用 [groupId] 这个Model groups(按组Members和Strategy路由)。 */
    data class Group(val groupId: String) : RoleChoice
    data object SameAsMain : RoleChoice
    data object Off : RoleChoice
}

/**
 * 三个Roles各选了什么,都是User明Speak的,None按Capabilities推断的Default分配。
 * [main] 是Main model的Configuring id,[mainGroup] 是Main model组的 id,最多一个非空;都为 null 表示还没选。
 * View imageDefaultNone,轻量DefaultUse main model。所有角色 (Main, Vision, Light) 都有独立的备援链 (Waterfall Chain)。
 */
data class RoleChoices(
    val main: String? = null,
    val mainGroup: String? = null,
    val vision: RoleChoice = RoleChoice.Off,
    val light: RoleChoice = RoleChoice.SameAsMain,
    /** Main model的备援Configuring id(Project 3),按接手顺序;Main modelError时Use不Use由 Failover 的决策表定。 */
    val mainFallbacks: List<String> = emptyList(),
    /** 视觉Model的备援Configuring id，按接手顺序。 */
    val visionFallbacks: List<String> = emptyList(),
    /** Light model的备援Configuring id，按接手顺序。 */
    val lightFallbacks: List<String> = emptyList(),
    /** 按RolesSave,同一个Model可在不同Roles选不同档位;「Use main model」连同它的档位一起跟随。 */
    val reasoningEfforts: Map<ModelRole, String> = emptyMap(),
) {
    /** Get指定角色的备援Configuring列表 */
    fun fallbacks(role: ModelRole): List<String> = when (role) {
        ModelRole.Main -> mainFallbacks
        ModelRole.Vision -> visionFallbacks
        ModelRole.Light -> lightFallbacks
    }

    /** Update指定角色的备援Configuring列表 */
    fun withFallbacks(role: ModelRole, list: List<String>): RoleChoices = when (role) {
        ModelRole.Main -> copy(mainFallbacks = list)
        ModelRole.Vision -> copy(visionFallbacks = list)
        ModelRole.Light -> copy(lightFallbacks = list)
    }

    /** Main model选了None:具体ModelorModel groups都算。 */
    val hasMain: Boolean get() = main != null || mainGroup != null

    /** 这个Roles的Choose;Main model没选时为 null。 */
    operator fun get(role: ModelRole): RoleChoice? = when (role) {
        ModelRole.Main -> mainGroup?.let(RoleChoice::Group) ?: main?.let(RoleChoice::Model)
        ModelRole.Vision -> vision
        ModelRole.Light -> light
    }

    /** 这个Roles实际用的Configuring id:「Use main model」取Main model的;组", "None", "orMain model not chosen yet时为 null。 */
    fun resolveConfig(role: ModelRole): String? = when (val c = get(role)) {
        is RoleChoice.Model -> c.configId
        RoleChoice.SameAsMain -> resolveConfig(ModelRole.Main)
        is RoleChoice.Group, RoleChoice.Off, null -> null
    }

    /** 两个Roles是否解析到同一条Configuringor同一个Model groups;任一Roles没配时不算相同。 */
    fun sameModel(first: ModelRole, second: ModelRole): Boolean {
        resolveConfig(first)?.let { return it == resolveConfig(second) }
        val g = resolveGroup(first) ?: return false
        return g == resolveGroup(second)
    }

    /** 这个Roles实际用的组 id:「Use main model」取Main model的;具体Model", "None", "orMain model not chosen yet时为 null。 */
    fun resolveGroup(role: ModelRole): String? = when (val c = get(role)) {
        is RoleChoice.Group -> c.groupId
        RoleChoice.SameAsMain -> resolveGroup(ModelRole.Main)
        is RoleChoice.Model, RoleChoice.Off, null -> null
    }

    /** 有RolesIn use的Configuring id;其余的Configuring没人用,会被删掉。 */
    val referenced: Set<String> get() = ModelRole.entries.mapNotNull(::resolve).toSet() + mainFallbacks + visionFallbacks + lightFallbacks

    /** 兼容旧Calls方:这个Roles实际用的Configuring id。 */
    fun resolve(role: ModelRole): String? = resolveConfig(role)

    /** Change一个Roles;这个Roles不接受的Choose(Main model只能是具体Modelor组,轻量不能None)Back null。 */
    fun with(role: ModelRole, choice: RoleChoice): RoleChoices? = (when (role) {
        ModelRole.Main -> when (choice) {
            is RoleChoice.Model -> copy(main = choice.configId, mainGroup = null)
            is RoleChoice.Group -> copy(main = null, mainGroup = choice.groupId)
            RoleChoice.SameAsMain, RoleChoice.Off -> null
        }
        ModelRole.Vision -> copy(vision = choice)
        ModelRole.Light -> if (choice == RoleChoice.Off) null else copy(light = choice)
    })?.let { next ->
        if (get(role) == choice) next else next.copy(reasoningEfforts = reasoningEfforts - role)
    }

    fun reasoningEffort(role: ModelRole): String? = when (get(role)) {
        is RoleChoice.Model, is RoleChoice.Group -> reasoningEfforts[role]
        RoleChoice.SameAsMain -> reasoningEfforts[ModelRole.Main]
        else -> null
    }

    /**
     * 指向 [validConfigs] / [validGroups] 之外的Choose退回Default:Main model变成没选,View imageNone,轻量Use main model。
     * 组为空", "or组里NoneReadyMembers时由Calls方把它从 [validGroups] 里拿掉。
     */
    fun keepOnly(validConfigs: Set<String>, validGroups: Set<String> = emptySet()): RoleChoices {
        fun RoleChoice.gone() = when (this) {
            is RoleChoice.Model -> configId !in validConfigs
            is RoleChoice.Group -> groupId !in validGroups
            else -> false
        }
        val mainModel = main?.takeIf { it in validConfigs }
        val mainGroupId = mainGroup?.takeIf { it in validGroups }
        return RoleChoices(
            main = mainModel,
            mainGroup = if (mainModel == null) mainGroupId else null,
            vision = if (vision.gone()) RoleChoice.Off else vision,
            light = if (light.gone()) RoleChoice.SameAsMain else light,
            mainFallbacks = mainFallbacks.filter { it in validConfigs },
            visionFallbacks = visionFallbacks.filter { it in validConfigs },
            lightFallbacks = lightFallbacks.filter { it in validConfigs },
            reasoningEfforts = reasoningEfforts.filterKeys { role ->
                when (val c = get(role)) {
                    is RoleChoice.Model -> c.configId in validConfigs
                    is RoleChoice.Group -> c.groupId in validGroups
                    else -> false
                }
            },
        )
    }
}

/**
 * 建一个Model客户端时额外给的:[headers] 每个请求都带(客户端标识", "会话号,见 [ClientHeaders]);
 * [maxOutputTokens] 限制Reply长度(Connection test", "主动Capabilities的短Reply用),null 按适配器Default(Model资料写明的Up限orDefaultValue,见 [com.wangzan101.vexia_zovex.core.model.OutputLimit]);[reasoningEffort] 是这个Roles选的Thinking effort;
 * [thinkingTypes] 是Model list写明这个Model接受的思考方式(见 [ListedModel.thinkingTypes]),没Speak为 null;
 * [readTimeoutSeconds] 是这条Configuring单独的读超时,慢速本地Reasoning(#295)可调Large,null 用全局Default(120 秒)。
 * [promptCacheKey] 是这次请求所属Conversations的会话号([com.wangzan101.vexia_zovex.core.model.ModelSession.id]),Chat Completions 和 Responses
 * 发作 `prompt_cache_key`,让同一段Conversations的请求落到同一处", "命MediumNotes词缓存;null 不发。
 */
data class ClientSetup(
    val headers: Map<String, String> = emptyMap(),
    val maxOutputTokens: Int? = null,
    val reasoningEffort: String? = null,
    val thinkingTypes: List<String>? = null,
    val readTimeoutSeconds: Int? = null,
    val serviceTier: OpenAiServiceTier? = null,
    val promptCacheKey: String? = null,
)

/** 「Test and save」试Calls(见 [ProviderStore.probe])的结果。 */
sealed interface ProbeResult {
    /** Model calls了试用的Tools:API type通,也会CallsTools。 */
    data object ToolCalled : ProbeResult
    /** API type通,Model只回了话", "没CallsTools:Vexia Zovex 干活靠Tools,这个Model当不了Main model。 */
    data object NoToolCall : ProbeResult
    /** 请求Error;[error] 带着Server端的报错。 */
    data class Failed(val error: ModelError) : ProbeResult
}

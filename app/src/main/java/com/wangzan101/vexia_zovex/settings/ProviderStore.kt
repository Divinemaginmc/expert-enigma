package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.redactProviderHeaderErrors
import android.content.Context
import com.wangzan101.vexia_zovex.core.agent.GroupWeights
import com.wangzan101.vexia_zovex.core.agent.ModelHealthRegistry
import com.wangzan101.vexia_zovex.core.agent.StickyTable
import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptAuth
import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptTokens
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.ClientHeaders
import com.wangzan101.vexia_zovex.core.model.providerHeadersRedirectInterceptor
import com.wangzan101.vexia_zovex.core.model.ModelCatalog
import com.wangzan101.vexia_zovex.core.model.ModelEndpoint
import com.wangzan101.vexia_zovex.core.model.ModelGroup
import com.wangzan101.vexia_zovex.core.model.ModelListResult
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.model.oauth.AccountTokens
import com.wangzan101.vexia_zovex.core.model.oauth.OpenRouterAuth
import com.wangzan101.vexia_zovex.core.model.oauth.XaiAuth
import com.wangzan101.vexia_zovex.core.model.usage.ProactiveBudget
import com.wangzan101.vexia_zovex.core.model.usage.UsageSink
import com.wangzan101.vexia_zovex.core.model.usage.metered
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient

/**
 * Providers", "ModelConfiguring的存取与RolesChoose。Configuring存成 JSON Files,API key 经 [KeyCipher] 加密后另存一个Files,每个Providers一份。
 *
 * User管三层:连了哪些Providers", "每个Roles([RoleChoices])用哪个ModelorModel groups", "Model groups里有哪些Model。
 * ModelConfiguring([ProviderConfig])是内部的一层:选Modelor用进组时当场建,NoneRoles", "也None组再用它就删掉
 * (见 [prune];Key By provider存,删Configuring不动 Key)。选具体Model时把对应的CapabilitiesMark记为 true(见 [choose])。
 *
 * 旧Versions的Files:只有ModelConfiguring", "Key 按Configuring id 存的,读入时按 [ProviderConnection.keyOf] 归成Providers,
 * Key 取那组里任一条的,原来按Configuring id 存的 Key 清掉(见 [migrate]);Roles只记了显式指定的,
 * 读入时把那时实际Worked的分配一次写明(见 [migrateRoles])。已迁移OK不再动,重复执行None副作用。
 *
 * 拿来Calls的Model只从 [modelFor] 出去,出去前一律套Up计量(见 [metered]),每次Calls都记到 [usage]:
 * 谁Calls", "Calls几次都None各自记账。
 */
class ProviderStore(
    dir: File,
    internal val cipher: KeyCipher,
    internal val usage: UsageSink = UsageSink { _, _ -> },
    internal val newId: () -> String = { UUID.randomUUID().toString() },
    /** 发给ModelServer的 User-Agent;App 给 `Vexia Zovex/<Versions>`。 */
    internal val userAgent: String = "Vexia Zovex",
    /** 列Model:API type类型", "Address", "Key", "每个请求都带的头。 */
    internal val modelLister: suspend (ProviderConfig.Kind, String, String?, Map<String, String>) -> ModelListResult = ::listAvailable,
    /** 「Sign in with ChatGPT」的GrantServer(Use令牌", "Refresh", "注销)。 */
    val chatGptAuth: ChatGptAuth = defaultChatGptAuth,
    /** xAI 订阅Sign in(Device码", "Refresh)。 */
    val xaiAuth: XaiAuth = defaultXaiAuth,
    /** OpenRouter AccountGrant(Use Key)。 */
    val openRouterAuth: OpenRouterAuth = defaultOpenRouterAuth,
    /** 主动CapabilitiesToday已Report的 Token(各Providers合计)", "它的每日预算", "Today已Send的请求数;每次请求前Realtime读。 */
    internal val proactiveUsage: () -> Long = { 0L },
    internal val proactiveLimit: () -> Long = { ProactiveBudget.DEFAULT_DAILY_LIMIT },
    internal val proactiveCalls: () -> Long = { 0L },
    /** 角色和组以外仍拥有Configuring的外部Quoted；组合根只提供 id 集，不让Settings层依赖Chator界面。 */
    internal val externalConfigReferences: () -> Set<String> = { emptySet() },
    /**
     * 建可Calls的Model:Configuring", "Key", "Providers列表里给这个Model单独指定的API type(None为 null,按Configuring的API type类型和Address)", "Request headers等。
     * 为 null 时用Built in的适配器(Test里Use成假的)。
     */
    modelFactory: ((ProviderConfig, String?, ModelEndpoint?, ClientSetup) -> ChatModel)? = null,
) {
    internal val modelFactory: (ProviderConfig, String?, ModelEndpoint?, ClientSetup) -> ChatModel = modelFactory ?: ::buildModel
    /** 每个 ChatGPT Providers一份:同一时刻只有一个在Use令牌。 */
    internal val chatGptTokens = mutableMapOf<String, ChatGptTokens>()
    /** 每个订阅Account一份,和 ChatGPT 一样同一时刻只有一个在Use令牌。 */
    internal val accountTokens = mutableMapOf<String, AccountTokens>()
    internal val configFile = File(dir, CONFIG_FILE)
    internal val keyFile = File(dir, KEY_FILE)
    internal val headerFile = File(dir, HEADER_FILE)
    internal val chatGptHostFile = File(dir, CHATGPT_HOST_FILE)
    internal val json = Json { ignoreUnknownKeys = true }

    internal val _providers = MutableStateFlow<List<Provider>>(emptyList())
    /** Connected的Providers,按Connection的先后。 */
    val providers: StateFlow<List<Provider>> = _providers.asStateFlow()

    // Use Key 时Providers列表可能没变，额度页用Versions号作废旧结果。
    internal val _providerKeyRevisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    internal val providerKeyRevisions = _providerKeyRevisions.asStateFlow()

    internal val _configs = MutableStateFlow<List<ProviderConfig>>(emptyList())
    val configs: StateFlow<List<ProviderConfig>> = _configs.asStateFlow()

    internal val _roles = MutableStateFlow(RoleChoices())
    /** 三个Roles各选了什么;指向的Configuring都在 [configs] 里。 */
    val roles: StateFlow<RoleChoices> = _roles.asStateFlow()

    internal val _groups = MutableStateFlow<List<ModelGroup>>(emptyList())
    /** Model groups,按创建/Save的先后。 */
    val groups: StateFlow<List<ModelGroup>> = _groups.asStateFlow()

    /** 组Members健康Status,进程内共享:同一Providers的同一Model冷却一次就够。 */
    internal val health = ModelHealthRegistry()
    /** 同一Conversations固定Members,进程内;重启Clear。 */
    internal val sticky = StickyTable()
    /** 加权轮询的累计Value,按组共享;每个任务New池时沿用。 */
    internal val weights = GroupWeights()

    /** Providers id → 加密后的 Key。 */
    internal var keys: Map<String, String> = emptyMap()
    internal val headerSecrets = ProviderHeaderSecrets(headerFile, cipher)

    init {
        dir.mkdirs()
        headerSecrets.load()
        load()
    }

    fun list(): List<ProviderConfig> = _configs.value

    fun provider(id: String): Provider? = _providers.value.firstOrNull { it.id == id }

    internal fun ProviderConfig.canUseForChat(): Boolean = model.isNotBlank()

    internal sealed interface GroundingTarget {
        val providerName: String

        class Gemini(
            override val providerName: String,
            val baseUrl: String,
            val apiKey: String,
            val model: String,
            val sessionHeader: String?,
            /** 这把密钥出自哪家Providers:Search接地按它的密钥池轮Use。 */
            val providerId: String,
        ) : GroundingTarget

        class Unsupported(override val providerName: String) : GroundingTarget
    }

    internal fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content
    internal fun JsonObject.positiveInt(k: String) = (this[k] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }

    /** 给出进程里那一份的 Application。 */
    interface Owner {
        val providers: ProviderStore
    }

    /**
     * SaveUser选定的ModelRoles。
     */
    @Synchronized
    fun use(role: ModelRole, providerId: String, model: String, caps: Capabilities): Boolean {
        val p = provider(providerId) ?: return false
        val name = model.trim()
        if (name.isEmpty()) return false
        val existing = _configs.value.firstOrNull { it.providerId == p.id && it.model == name }
        val config = existing ?: ProviderConfig(newId(), p.kind, p.baseUrl, name, caps, p.name, p.id)
        val selected = if (role == ModelRole.Main) config.copy(capabilities = config.capabilities.copy(toolCalls = true)) else config
        var roles = _roles.value.with(role, RoleChoice.Model(config.id)) ?: return false
        roles.main?.let { roles = roles.copy(mainFallbacks = roles.mainFallbacks - it) }
        val configs = if (existing == null) _configs.value + selected else _configs.value.map {
            if (it.id == existing.id) selected else it
        }
        // NoneRoles", "组orConversationsQuoted的Configuring删掉(和 [prune] 一样)
        val used = roles.referenced + _groups.value.flatMap { g -> g.members.map { it.configId } } + externalConfigReferences()
        return saveRoleSelection(_providers.value, configs.filter { it.id in used }, roles)
    }

    companion object {
        internal const val CONFIG_FILE = "providers.json"
        internal const val KEY_FILE = "provider-keys.json"
        internal const val HEADER_FILE = "provider-headers.json"
        internal const val CHATGPT_HOST_FILE = "chatgpt-host.json"

        /** 各家预设沿用的旧ContextDefaultValue;预设Change了Default后,存着这个Value的Configuring由 [repairStaleContextDefaults] 跟Up去。 */
        internal const val LEGACY_DEFAULT_CONTEXT_TOKENS = 64_000

        /** `uses` 里每个Roles的 `use`:具体Model(另记 `config`)", "Model groups(另记 `group`)", "Use main model", "None。旧Versions的Files里只有 `roles`。 */
        internal const val USE_MODEL = "model"
        internal const val USE_GROUP = "group"
        internal const val USE_MAIN = "main"
        internal const val USE_NONE = "none"

        // 连Providers的客户端都经 NetProxy 建:走Settings › Network proxy,本机", "局域网Address(Local models)直连
        internal val http by lazy {
            NetProxy.shared.client(
                OkHttpClient.Builder()
                    .readTimeout(DEFAULT_MODEL_READ_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    .addInterceptor { chain -> redactProviderHeaderErrors(chain) }
                    .addNetworkInterceptor { chain -> providerHeadersRedirectInterceptor(chain) },
            )
        }

        /** 和ConversationsModel共用的Connection池;同一Providers的Other请求(如Voice转写)也用它。 */
        val modelHttp: OkHttpClient get() = http

        /** 列Model", "AccountSign inUse令牌用的:读超时短一些,同样走Network proxy。 */
        internal val shortHttp by lazy {
            NetProxy.shared.client(
                OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS)
                    .addInterceptor { chain -> redactProviderHeaderErrors(chain) }
                    .addNetworkInterceptor { chain -> providerHeadersRedirectInterceptor(chain) },
            )
        }

        internal val catalog by lazy { ModelCatalog(shortHttp) }

        internal val defaultChatGptAuth by lazy { ChatGptAuth(shortHttp) }
        internal val defaultOpenRouterAuth by lazy { OpenRouterAuth(shortHttp) }
        internal val defaultXaiAuth by lazy { XaiAuth(shortHttp) }

        /** ChatGPT Providers的Name(品牌名,不随界面Language变)。 */
        const val CHATGPT_NAME = "ChatGPT"
        /** Sign in with xAI的Providers的Name(品牌名,不随界面Language变)。和填 Key 的「xAI」预设不是同一家。 */
        const val XAI_NAME = "xAI / Grok"
        /** 用 OpenRouter AccountGrant的Providers:Name和预设一样,[Provider.signIn] 标成这个。 */
        const val OPENROUTER_NAME = "OpenRouter"
        const val OPENROUTER_SIGN_IN = "openrouter"
        /** ErrorSpeak明里怎么Nickname这家的Sign in。 */
        internal const val XAI_ACCOUNT = "xAI"

        /**
         * 试Calls:临时Configuring的 id", "系统Notes", "那句话", "试用的Tools", "ReplyUp限。
         * Up限留得够一次Tool calling,连同必须先Think一Think的Model的思考(Messages", "generateContent 把思考也算在Up限里)。
         */
        internal const val PROBE_ID = "probe"
        internal const val PROBE_SYSTEM = "This is a connection test. Call the get_time tool now. Do not answer with text."
        internal const val PROBE_TEXT = "What time is it? Use the get_time tool."
        internal val PROBE_TOOL = ToolSpec("get_time", "Returns the current time.", " ""{"type":"object","properties":{}}" "")
        internal const val PROBE_MAX_TOKENS = 1024

        /**
         * 列Model的API type:OpenAI-compatible", "Responses", "ChatGPT 和 xAI 都是 `GET {base}/models`(Bearer;订阅Sign in的 [apiKey] 是Access token)。
         * [headers] 每个请求都带(见 [ClientHeaders])。
         */
        suspend fun listAvailable(kind: ProviderConfig.Kind, baseUrl: String, apiKey: String?, headers: Map<String, String>): ModelListResult =
            when (kind) {
                ProviderConfig.Kind.OpenAiCompat, ProviderConfig.Kind.OpenAiResponses, ProviderConfig.Kind.ChatGpt, ProviderConfig.Kind.Xai ->
                    catalog.openAiCompat(baseUrl, apiKey, headers)
                ProviderConfig.Kind.Anthropic -> catalog.anthropic(baseUrl, apiKey.orEmpty(), headers)
                ProviderConfig.Kind.Gemini -> catalog.gemini(baseUrl, apiKey.orEmpty(), headers)
            }

        /**
         * Calls这个Model用哪种适配器", "交给它什么 Base URL。建Model([buildModel])和给思考档位([ReasoningOptions])都按它。
         * 订阅Sign in(xAI)固定走这一家的API type,不跟Model list里写的别的协议走,免得把订阅转去另一个API type。
         */
        internal fun adapterFor(cfg: ProviderConfig, endpoint: ModelEndpoint?): Pair<ProviderConfig.Kind, String> =
            if (endpoint == null || cfg.kind == ProviderConfig.Kind.Xai) cfg.kind to cfg.baseUrl
            else ProviderConfig.Kind.of(endpoint.protocol) to endpoint.adapterBaseUrl

        /** 产品里的那份(App 建):Configuring在 files/settings Down,Key 用 Android 密钥库加密,用量记到 [usage]。 */
        fun create(
            context: Context, usage: UsageSink, userAgent: String,
            proactiveUsage: () -> Long = { 0L }, proactiveLimit: () -> Long = { ProactiveBudget.DEFAULT_DAILY_LIMIT },
            proactiveCalls: () -> Long = { 0L }, externalConfigReferences: () -> Set<String> = { emptySet() },
        ): ProviderStore =
            ProviderStore(File(context.applicationContext.filesDir, "settings"), KeystoreKeyCipher(), usage,
                userAgent = userAgent, proactiveUsage = proactiveUsage, proactiveLimit = proactiveLimit,
                proactiveCalls = proactiveCalls, externalConfigReferences = externalConfigReferences)

        /** App 内共用的那份(经 [Owner] 给出)。 */
        fun get(context: Context): ProviderStore = (context.applicationContext as? Owner)?.providers
            ?: error("the Application (${context.applicationContext.javaClass.name}) must implement ProviderStore.Owner to give the model settings")
    }
}

package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.ApiKeyText
import com.wangzan101.vexia_zovex.core.model.KeyPoolManager
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.GeminiTtsModel
import com.wangzan101.vexia_zovex.core.model.OpenAiSpeechModel
import com.wangzan101.vexia_zovex.core.model.TtsCapabilities
import com.wangzan101.vexia_zovex.core.model.TtsModel
import com.wangzan101.vexia_zovex.core.model.GeminiImageModel
import com.wangzan101.vexia_zovex.core.model.ImageCapabilities
import com.wangzan101.vexia_zovex.core.model.ImageModel
import com.wangzan101.vexia_zovex.core.model.OpenAiImagesModel
import com.wangzan101.vexia_zovex.core.model.VideoEndpoint
import com.wangzan101.vexia_zovex.core.model.VideoModel
import com.wangzan101.vexia_zovex.core.model.ListFailure
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelCatalog
import com.wangzan101.vexia_zovex.core.model.ModelEndpoint
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelListResult
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.ModelSession
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.search.GoogleGroundingSearch
import com.wangzan101.vexia_zovex.core.search.WebSearch
import com.wangzan101.vexia_zovex.core.model.usage.ProactiveBudget
import com.wangzan101.vexia_zovex.core.proactive.ProactiveCall
import com.wangzan101.vexia_zovex.core.proactive.TargetedModel
import com.wangzan101.vexia_zovex.core.proactive.TriageTarget
import com.wangzan101.vexia_zovex.core.model.usage.Tariffs
import com.wangzan101.vexia_zovex.core.model.usage.UsagePurpose
import com.wangzan101.vexia_zovex.core.model.usage.UsageSource
import com.wangzan101.vexia_zovex.core.model.usage.metered
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.TimeUnit
import com.wangzan101.vexia_zovex.settings.ProviderStore.GroundingTarget
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.http
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.modelHttp
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.PROBE_ID
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.PROBE_SYSTEM
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.PROBE_TEXT
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.PROBE_TOOL
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.PROBE_MAX_TOKENS
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.adapterFor
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.get

// Providers存储:主动任务计量", "Search接地", "Voice与图像Model", "探测与列Model
/**
 * 主动Capabilities用的Model:Light model,None时Use main model;用量记在 [UsagePurpose.Proactive] 名Down。
 * 每次请求前只查主动Capabilities自己的每日预算(见 [ProactiveBudget]),不查也不占Providers的每日预算。
 */
fun ProviderStore.proactiveModel(session: ModelSession = ModelSession.fresh(), call: ProactiveCall = ProactiveCall.Triage): ChatModel? =
    proactiveTargeted(call, session)?.model

/** [proactiveModel] 实际会用的Providers和Model(同样先轻量", "后Main model);不建Model", "不读 Key。界面据此请User确认。 */
fun ProviderStore.proactiveTarget(): TriageTarget? = proactiveConfig()?.let { (_, cfg) -> targetOf(cfg) }

/**
 * 主动Capabilities的Model(同 [proactiveModel]),连同建它用的那条Configuring对应的Providers和Model:两样出自同一次读Configuring。
 * 发请求前对着这个目标查Approve,Medium间Use了Model也不会把NotificationsText发给没Approve过的那个。
 * [call] 是这次要发哪一种请求:ReplyUp限跟着它定(见 [ProactiveModelSetup])。NoneDefaultValue:漏了它,Reply长的那几种就会悄悄用Up短Up限。
 */
fun ProviderStore.proactiveTargeted(call: ProactiveCall, session: ModelSession = ModelSession.fresh()): TargetedModel? =
    proactiveConfig()?.let { (role, cfg) ->
        TargetedModel(targetOf(cfg), meteredWith(cfg, role, session, UsagePurpose.Proactive, { checkProactiveBudget() }, call, { _, started -> checkProactiveRetry(started) }))
    }

/** 主动Capabilities用的那条Configuring和它的Roles:Light model,None时Use main model。Read only一次Configuring。 */
internal fun ProviderStore.proactiveConfig(): Pair<ModelRole, ProviderConfig>? =
    configFor(ModelRole.Light)?.let { ModelRole.Light to it } ?: configFor(ModelRole.Main)?.let { ModelRole.Main to it }

internal fun ProviderStore.targetOf(cfg: ProviderConfig) = TriageTarget(cfg.providerId, provider(cfg.providerId)?.name ?: cfg.name, cfg.model)

/** 用 [cfg](已按 [role] 取出的那条Configuring)建Model,套OK计量。[effortOverride] 为组里Members各自的思考档位。 */
internal fun ProviderStore.meteredWith(
    cfg: ProviderConfig, role: ModelRole, session: ModelSession, purpose: UsagePurpose, beforeCall: (UsageSource) -> Unit,
    call: ProactiveCall = ProactiveCall.Triage,
    beforeRetry: (UsageSource, Int) -> Unit = { _, _ -> },
    effortOverride: String? = null,
    useRoleEffort: Boolean = true,
): ChatModel {
    val p = provider(cfg.providerId)
    val listed = listedOf(cfg)
    val source = UsageSource(cfg.providerId, p?.name ?: cfg.name, cfg.model, purpose,
        tariff = Tariffs.forEndpoint(adapterFor(cfg, listed?.endpoint).second))
    val settings = p?.contextSettings?.get(cfg.model)
    val configured = if (settings == null) cfg.copy(capabilities = cfg.capabilities.copy(
        compactionEveryRounds = TEMP_COMPACTION_EVERY_ROUNDS,
    )) else cfg.copy(capabilities = cfg.capabilities.copy(
        contextTokens = settings.windowTokens ?: cfg.capabilities.contextTokens,
        compactionTriggerTokens = settings.triggerTokens,
        compactionEveryRounds = TEMP_COMPACTION_EVERY_ROUNDS,
    ))
    val roleEffort = if (useRoleEffort) effortOverride ?: _roles.value.reasoningEffort(role) else effortOverride
    // 主动Capabilities:思考取Providers写明的最Low档;Reply短的那两种请求另设Up限(见 ProactiveModelSetup)
    val (effort, cap) = if (purpose == UsagePurpose.Proactive) {
        ProactiveModelSetup.of(adapterFor(cfg, listed?.endpoint).first, ReasoningOptions.of(cfg, listed), roleEffort, call)
    } else roleEffort to null
    val key = apiKey(cfg.id)
    return modelFactory(configured, key, listed?.endpoint, ClientSetup(
        headers(p?.sessionHeader, session, p?.id), maxOutputTokens = cap, reasoningEffort = effort,
        thinkingTypes = listed?.thinkingTypes, readTimeoutSeconds = settings?.readTimeoutSeconds,
        serviceTier = p?.requestedServiceTier(cfg.model, listed?.endpoint),
        promptCacheKey = session.id,
    )).metered(source, usage, beforeRetry = beforeRetry, beforeCall = beforeCall)
}

/**
 * 主动Capabilities的Calls只查它自己的每日预算:整份的硬Up限(Token Up限,和跟着它算的请求次数Up限,见 [ProactiveBudget.check])。
 * 判定只用其Medium的一部分,那是 [com.wangzan101.vexia_zovex.proactive.TriageRunner] 自己先停,不在这里。
 */
internal fun ProviderStore.checkProactiveBudget() = ProactiveBudget.check(proactiveUsage(), proactiveLimit(), proactiveCalls())

/**
 * 同一次Calls里再发一个请求之前:这次Calls已经Send的 [started] 个还没记进账本,加Up再查。
 * 不然只剩Last一次额度时,一次Calls里的兼容Retry会把次数Up限顶过去。
 */
internal fun ProviderStore.checkProactiveRetry(started: Int) =
    ProactiveBudget.check(proactiveUsage(), proactiveLimit(), proactiveCalls() + started)

/** Returns a stored Gemini Developer API key (`Kind.Gemini` only). */
fun ProviderStore.geminiDeveloperApiKey(): String? = synchronized(this) { geminiDeveloperKey()?.second }

/**
 * Decision model没单独填 Key 时借用 Gemini Providers的密钥池:现取一把", "被拒记账UseDown一把。
 * 借哪一家和 [geminiDeveloperApiKey] 同一处决定;NoneReady的 Gemini Providers为 null。
 */
fun ProviderStore.geminiDeveloperKeyRotation(): ProviderKeyRotation? =
    synchronized(this) { geminiDeveloperKey()?.first }?.let(::keyRotation)

/**
 * 借哪一家 Gemini Providers的哪把密钥:Main model那家是 Gemini 就用它,否则按顺序找第一家。
 * 存着多把 Key(逗号", "分号", "Use行连起来,Settings页和Paste都可能是这些写法)时只取池里的一把,
 * 不把整串当成一把Send去;NoneReady的为 null。
 * 取出来的那一把还要像是真的 Key(None空格", "制表符之类):那是Paste时没分开的整串,
 * 不能把其Medium半截当成一把Send去,这一家就None。
 */
private fun ProviderStore.geminiDeveloperKey(): Pair<String, String>? {
    fun stored(providerId: String): String? =
        providerKeys(providerId).firstOrNull()?.takeIf { key -> key.all { ch -> ch.code in 33..126 } }
    val mainCfg = configFor(ModelRole.Main)
    if (mainCfg?.kind == ProviderConfig.Kind.Gemini) stored(mainCfg.providerId)?.let { return mainCfg.providerId to it }
    return _providers.value.asSequence()
        .filter { it.kind == ProviderConfig.Kind.Gemini }
        .firstNotNullOfOrNull { p -> stored(p.id)?.let { p.id to it } }
}

internal fun ProviderStore.resolveGrounding(): GroundingTarget? {
    val cfg = configFor(ModelRole.Main) ?: return null
    val p = provider(cfg.providerId)
    val providerName = p?.name?.ifBlank { null } ?: ProviderConnection.displayName(cfg)
    val endpoint = listedOf(cfg)?.endpoint
    val (kind, baseUrl) = adapterFor(cfg, endpoint)
    return when (kind) {
        ProviderConfig.Kind.Gemini -> {
            val key = apiKey(cfg.id)?.trim().orEmpty()
            val cleanModel = cfg.model.trim().removePrefix("models/").trim()
            val cleanBase = baseUrl.trim()
            val validUrl = cleanBase.isNotEmpty() &&
                cleanModel.isNotEmpty() &&
                (cleanBase.trimEnd('/') + "/v1beta/models/$cleanModel:generateContent").toHttpUrlOrNull() != null
            if (key.isBlank() || !ApiKeyText.isHeaderLegal(key) || !validUrl) {
                GroundingTarget.Unsupported(providerName)
            } else {
                GroundingTarget.Gemini(providerName, cleanBase, key, cfg.model, p?.sessionHeader, cfg.providerId)
            }
        }
        else -> GroundingTarget.Unsupported(providerName)
    }
}

/** Whether Google Search grounding is available for the active main model. */
fun ProviderStore.groundingStatus(): GroundingStatus = when (val target = resolveGrounding()) {
    null -> GroundingStatus(available = false, providerName = null)
    is GroundingTarget.Unsupported -> GroundingStatus(available = false, providerName = target.providerName)
    is GroundingTarget.Gemini -> GroundingStatus(available = true, providerName = target.providerName)
}

/** Builds a Google Search grounding client for the main model, or null when unsupported/unconfigured. */
fun ProviderStore.googleGroundingSearch(session: ModelSession = ModelSession.fresh()): WebSearch? =
    when (val target = resolveGrounding()) {
        null, is GroundingTarget.Unsupported -> null
        is GroundingTarget.Gemini -> {
            val pool = keyRotation(target.providerId)
            GoogleGroundingSearch.forGemini(
                baseUrl = target.baseUrl,
                apiKey = target.apiKey,
                model = target.model,
                client = http,
                headers = headers(target.sessionHeader, session, target.providerId),
                keySupplier = pool?.nextKey,
                keyLedger = pool?.keyLedger,
            )
        }
    }

/**
 * Voice model:Address", "Key", "Request headers取这家Providers;不套ConversationsModel的计量(Read aloud用量由Calls方另记)。
 * Providers不存在orAddress不合法时为 null。合成比一句话慢，读超时放到 120 秒。
 */
fun ProviderStore.ttsModel(choice: VoiceChoice, capabilities: TtsCapabilities): TtsModel? {
    val p = provider(choice.providerId) ?: return null
    val model = choice.model.trim()
    if (p.baseUrl.trim().toHttpUrlOrNull() == null) return null
    val client = modelHttp.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
    // Providers存着多把 Key 时每次合成现取池里的一把,被拒(429/401/403)记账UseDown一把
    val pool = keyRotation(p.id)
    val key = pool?.nextKey?.invoke() ?: providerKeys(p.id).firstOrNull()
    val header = headers(p.sessionHeader, ModelSession.fresh(), p.id)
    return when (choice.protocol) {
        TtsProtocol.OpenAiSpeech -> OpenAiSpeechModel(p.baseUrl, key, model, capabilities, client, header,
            keySupplier = pool?.nextKey, keyLedger = pool?.keyLedger)
        TtsProtocol.GeminiTts -> GeminiTtsModel(p.baseUrl, key.orEmpty(), model, capabilities, client, header,
            keySupplier = pool?.nextKey, keyLedger = pool?.keyLedger)
        TtsProtocol.AndroidSystem -> null
    }
}

/**
 * 这家Providers能不能Images。认得出是哪一家([Vendors.of])时照Providers表:表里写了Images才算(只能Chat的一家不会被当成能Images);
 * 认不出的Custom URL(Medium转", "Self-hosted)可能转发Images,API typeSpeak OpenAI / Gemini 的照旧给User选。
 */
fun Provider.canGenerateImages(): Boolean = Vendors.of(this)?.let { it.imageFor(this) != null }
    ?: (kind == ProviderConfig.Kind.OpenAiCompat || kind == ProviderConfig.Kind.Gemini || kind == ProviderConfig.Kind.OpenAiResponses)

/** 已有ProvidersImages走哪种API type:Providers表写明的那种;Custom URL Gemini 走 Gemini 图像,Other走 OpenAI Images。 */
fun Provider.imageProtocol(): ImageProtocol = Vendors.of(this)?.imageFor(this)?.protocol
    ?: if (kind == ProviderConfig.Kind.Gemini) ImageProtocol.GeminiImage else ImageProtocol.OpenAiImages

/**
 * ImagesGenerate用的Model。[choice] 指向User在Images页Add的Server时，Address", "Key 取那个Server([settings]);
 * 否则取Added的Providers(Address", "Key", "Request headers)。不套ConversationsModel的计量(Images用量由Calls方另记)。
 * ServerorModel缺失", "Providers不能Images时为 null。图比一句话慢,读超时放到 180 秒。
 */
fun ProviderStore.imageModel(choice: ImageChoice, capabilities: ImageCapabilities, settings: ImageModelSettings? = null): ImageModel? {
    if (choice.model.isBlank()) return null
    val client = modelHttp.newBuilder().readTimeout(180, TimeUnit.SECONDS).build()
    settings?.service(choice.providerId)?.let { service ->
        val key = settings.serviceKey(service.id)
        val header = headers(null, ModelSession.fresh())
        return when (service.protocol) {
            ImageProtocol.OpenAiImages -> OpenAiImagesModel(service.baseUrl, key, choice.model, capabilities, client, header)
            ImageProtocol.GeminiImage -> GeminiImageModel(service.baseUrl, key.orEmpty(), choice.model, capabilities, client, header)
            else -> com.wangzan101.vexia_zovex.core.model.VendorImageModel(service.protocol.dialect!!, service.baseUrl, key, choice.model, capabilities, client, header)
        }
    }
    val p = provider(choice.providerId)?.takeIf { it.canGenerateImages() } ?: return null
    // Providers存着多把 Key 时每次Generate现取池里的一把,被拒(429/401/403)记账UseDown一把;整串连起来的 Key 绝不当成一把Send去
    val pool = keyRotation(p.id)
    val key = pool?.nextKey?.invoke() ?: providerKeys(p.id).firstOrNull()
    val header = headers(p.sessionHeader, ModelSession.fresh(), p.id)
    return when (p.imageProtocol()) {
        ImageProtocol.OpenAiImages -> OpenAiImagesModel(p.baseUrl, key, choice.model, capabilities, client, header,
            keySupplier = pool?.nextKey, keyLedger = pool?.keyLedger)
        ImageProtocol.GeminiImage -> GeminiImageModel(p.baseUrl, key.orEmpty(), choice.model, capabilities, client, header,
            keySupplier = pool?.nextKey, keyLedger = pool?.keyLedger)
        else -> com.wangzan101.vexia_zovex.core.model.VendorImageModel(p.imageProtocol().dialect!!, p.baseUrl, key, choice.model, capabilities, client, header,
            keySupplier = pool?.nextKey, keyLedger = pool?.keyLedger)
    }
}

/**
 * VideoGenerate用的Model:只有Choose对得Up一家能Generate video的Server([VideoProviders.resolve] 为 Ready)才建。
 * Added的Providers取它的Address", "Key", "Request headers;在Video页Add的Server取 [settings] 里存的Address和 Key。
 * 协议和ModelCapabilities由选Medium的 [com.wangzan101.vexia_zovex.core.model.VideoBackend] 决定。
 * 不套ConversationsModel的计量。None Key or Key 含有不能放进Request headers的字符时为 null。Submit和轮询都是短请求,结果另行Download。
 */
fun ProviderStore.videoModel(choice: VideoChoice?, settings: VideoSettings? = null): VideoModel? {
    val ready = VideoProviders.resolve(choice, providers.value, settings?.state?.value?.services.orEmpty())
        as? VideoSelection.Ready ?: return null
    val target = ready.target
    val p = target.provider
    val pool = p?.let { keyRotation(it.id) }
    val raw = if (p == null) settings?.serviceKey(target.id) else pool?.nextKey?.invoke() ?: providerKeys(p.id).firstOrNull()
    val key = raw?.trim()?.takeIf { it.isNotEmpty() && ApiKeyText.isHeaderLegal(it) } ?: return null
    val client = modelHttp.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
    val header = headers(p?.sessionHeader, ModelSession.fresh(), p?.id)
    return target.backend.create(VideoEndpoint(target.baseUrl.trim(), key, ready.model, client, header, pool?.nextKey, pool?.keyLedger))
}

/**
 * User确认Test指定Model后，按真实任务的适配器和Request headers建出 [model]，
 * 带一个None参数的Tools([PROBE_TOOL])", "请它Calls;Reply限得很短(协议Allow的话,见 [buildModel])。
 * 回了Tool calling为 [ProbeResult.ToolCalled],只回了话为 [ProbeResult.NoToolCall],请求Error带着Server端的报错原样Back。
 * 不计量:这几个 token 不属于任何Roles。会话号用New的,不属于任何Conversations。超时由Calls方管。
 */
suspend fun ProviderStore.probe(
    kind: ProviderConfig.Kind, baseUrl: String, apiKey: String?, sessionHeader: String?,
    model: String, endpoint: ModelEndpoint?, caps: Capabilities,
    providerId: String = " ",
): ProbeResult {
    val probeKey = apiKey?.let { KeyPoolManager.shared.parseKeys(it).firstOrNull() ?: it }
    val cfg = ProviderConfig(PROBE_ID, kind, baseUrl, model, caps.copy(toolCalls = true), providerId = providerId)
    val session = ModelSession.fresh()
    val m = modelFactory(cfg, probeKey, endpoint, ClientSetup(
        headers(sessionHeader, session, providerId), PROBE_MAX_TOKENS, promptCacheKey = session.id,
    ))
    return try {
        val reply = m.complete(PROBE_SYSTEM, listOf(Message(Role.User, listOf(Part.Text(PROBE_TEXT)), Author.Vexia Zovex)), listOf(PROBE_TOOL))
        if (reply.parts.any { it is Part.ToolCall }) ProbeResult.ToolCalled else ProbeResult.NoToolCall
    } catch (e: ModelError) {
        ProbeResult.Failed(e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ProbeResult.Failed(ModelError.BadResponse(e.message.orEmpty(), e))
    }
}

/** ProvidersRecent一次列出的这个Model(单独指定的API type", "写明的思考方式等);每次建Model时现查,重New列过就用New的。 */
internal fun ProviderStore.listedOf(cfg: ProviderConfig): ListedModel? =
    provider(cfg.providerId)?.models?.firstOrNull { it.id == cfg.model }

/** 列出这个Providers的ReadyModel(见 [ModelCatalog]);不属于任何Conversations,声明了会话头的用New的会话号。 */
suspend fun ProviderStore.listModels(
    kind: ProviderConfig.Kind, baseUrl: String, apiKey: String?, sessionHeader: String? = null, providerId: String? = null,
): ModelListResult {
    val probeKey = apiKey?.let { KeyPoolManager.shared.parseKeys(it).firstOrNull() ?: it }
    val listed = modelLister(kind, baseUrl, probeKey, headers(sessionHeader, ModelSession.fresh(), providerId))
    // 这家不提供列表", "or列出来是空的:用Built in的这家Model清单。Key 不对", "连不Up这类Error照实Speak,不拿清单盖过去
    val noList = (listed as? ModelListResult.Failed)?.reason == ListFailure.NotSupported || (listed as? ModelListResult.Ok)?.models?.isEmpty() == true
    if (!noList) return listed
    return com.wangzan101.vexia_zovex.core.model.ModelFacts.listed(baseUrl)?.let { ModelListResult.Ok(it, fromCatalog = true) } ?: listed
}

/** 重New列一个ConnectedProviders的Model:用存着的 Key;订阅Sign in用Access token(Fast过期先UseNew的)。 */
suspend fun ProviderStore.listModels(p: Provider): ModelListResult {
    if (p.kind != ProviderConfig.Kind.ChatGpt && p.kind != ProviderConfig.Kind.Xai) {
        val key = activeApiKey(p.id) ?: providerKeys(p.id).firstOrNull()
        return listModels(p.kind, p.baseUrl, key, p.sessionHeader, p.id)
    }
    val token = try {
        if (p.kind == ProviderConfig.Kind.ChatGpt) tokensFor(p.id).get(fresh = false) else accountTokensFor(p.id).get(fresh = false)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: ModelError.SignInExpired) {
        return ModelListResult.Failed(ListFailure.Auth)
    } catch (e: ModelError) {
        return ModelListResult.Failed(if (e is ModelError.Network || e is ModelError.Proxy) ListFailure.of(e) else ListFailure.Server)
    }
    val base = provider(p.id)?.baseUrl ?: p.baseUrl
    return listModels(p.kind, base, token, p.sessionHeader, p.id)
}

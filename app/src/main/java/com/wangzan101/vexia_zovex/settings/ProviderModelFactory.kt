package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.ProviderRequestHeaders
import com.wangzan101.vexia_zovex.core.agent.GroupPool
import com.wangzan101.vexia_zovex.core.agent.PoolMember
import com.wangzan101.vexia_zovex.core.agent.RetryingChatModel
import com.wangzan101.vexia_zovex.core.model.MemberKey
import com.wangzan101.vexia_zovex.core.model.ModelGroup
import com.wangzan101.vexia_zovex.core.model.AnthropicModel
import com.wangzan101.vexia_zovex.core.model.BearerToken
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.ClientHeaders
import com.wangzan101.vexia_zovex.core.model.GeminiModel
import com.wangzan101.vexia_zovex.core.model.ModelEndpoint
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelFacts
import com.wangzan101.vexia_zovex.core.model.OutputLimit
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.ModelSession
import com.wangzan101.vexia_zovex.core.model.OpenAiCompatModel
import com.wangzan101.vexia_zovex.core.model.ResponsesModel
import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.core.model.usage.UsagePurpose
import com.wangzan101.vexia_zovex.core.model.usage.UsageSource
import com.wangzan101.vexia_zovex.core.model.usage.metered
import java.util.concurrent.TimeUnit
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.http
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.XAI_ACCOUNT
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.adapterFor
import com.wangzan101.vexia_zovex.settings.ProviderStore.Companion.get

// Providers存储:按Roles", "Configuring与Model groups造出可Calls的Model及备用链
/**
 * 这个Roles实际用的Configuring;没选", "None时为 null。View imageMark按当Down推出来,不看存着的列表Data有None写:
 * 单独选作Vision model时总是 true;组Members和别的Roles按 [ModelOptions.seesImages]——User在这个ModelUpSpeak过的为准,
 * 没Speak过而View image也用这条Configuring(选了同一个Model,or「Use main model」)的,同样算能看,Screenshot直接附给它,不必另调一次View image。
 */
fun ProviderStore.configFor(role: ModelRole): ProviderConfig? = configFor(role, _roles.value)

/** 按一份有效的角色Choose解析代表Configuring；Conversations覆盖不会写回全局角色。 */
internal fun ProviderStore.configFor(role: ModelRole, choices: RoleChoices): ProviderConfig? {
    // 组按「排在最前的启用Members」给界面一个代表;真正的路由在 primaryModelFor 里按Members走
    val id = choices.resolveConfig(role)
        ?: choices.resolveGroup(role)?.let(::group)?.enabledMembers?.firstOrNull()?.configId ?: return null
    val cfg = configById(id) ?: return null
    val visionConfigId = choices.resolveConfig(ModelRole.Vision)
    return cfg.withEffectiveVision(provider(cfg.providerId), visionConfigId,
        forceVision = role == ModelRole.Vision && visionConfigId != null)
}

/** 一个覆盖此刻是否仍能当Main model；失效覆盖保留在Conversations旁Files里，仅解析时退回全局。 */
fun ProviderStore.usableMainChoice(choice: ModelChoice?): ModelChoice? = when (choice) {
    is ModelChoice.Model -> choice.takeIf { c ->
        _configs.value.any { it.id == c.configId && it.canUseForChat() && it.capabilities.toolCalls }
    }
    is ModelChoice.Group -> choice.takeIf { groupUsable(it.groupId, ModelRole.Main) }
    null -> null
}

/**
 * Main model", "SameAsMain", "备援和Notes元Data共用的唯一覆盖解析入口。
 * [mainEffort] 是Conversations自己选的主Model thinking档位，替Use全局的Main model档位（「Use main model」的Roles跟着它）；null Follow global。
 * [effortCap] 再把每个RolesLast的档位过一遍（如 AI calls把较慢的档位压Low）；没设档位的Roles传进去是 null。
 */
internal fun ProviderStore.effectiveRoles(
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    effortCap: ((String?) -> String?)? = null,
): RoleChoices {
    val current = _roles.value.let { r ->
        if (mainEffort == null) r else r.copy(reasoningEfforts = r.reasoningEfforts + (ModelRole.Main to mainEffort))
    }.let { r ->
        if (effortCap == null) r
        else r.copy(reasoningEfforts = ModelRole.entries.mapNotNull { role -> effortCap(r.reasoningEfforts[role])?.let { role to it } }.toMap())
    }
    return when (val usable = usableMainChoice(mainOverride)) {
        is ModelChoice.Model -> current.copy(main = usable.configId, mainGroup = null)
        is ModelChoice.Group -> current.copy(main = null, mainGroup = usable.groupId)
        null -> current
    }
}

/** Main model在它那家还没TestPass时给出那一家；Use与本次运行相同的覆盖解析。 */
fun ProviderStore.untestedMainProvider(mainOverride: ModelChoice? = null): Provider? {
    val choices = effectiveRoles(mainOverride)
    val cfg = configFor(ModelRole.Main, choices) ?: return null
    val candidates = choices.resolveGroup(ModelRole.Main)?.let(::group)?.enabledMembers
        ?.mapNotNull { m -> _configs.value.firstOrNull { it.id == m.configId } } ?: listOf(cfg)
    return candidates.firstNotNullOfOrNull { c -> provider(c.providerId)?.takeIf { it.untested(c.model) } }
}

/**
 * 这个Roles用的Model,自带这个Roles的备援链和Retry:App 里建可CallsModel的唯一入口(主动Capabilities走 [proactiveModel])。
 * 一次性的Calls(通话摘要", "Mini apps", "教 Vexia Zovex", "Apply分类……)直接拿它用:一时的故障(限流", "5xx", "网络)先在同一个ModelUpRetry,
 * Discard后Use备援链Up的Next match,规则和任务主循环同一套([RetryingChatModel])。没选", "None时为 null。
 * 自己管备援链和Retry的(任务主循环", "前台)用 [primaryModelFor],免得Retry套两层。
 */
fun ProviderStore.modelFor(
    role: ModelRole,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
): ChatModel? {
    val primary = primaryModelFor(role, session, mainOverride, mainEffort) ?: return null
    return RetryingChatModel(listOf(primary) + fallbackChain(role, session, mainOverride, mainEffort))
}

/**
 * 这个Roles选的那一个Model本身,套OK计量,Don’t send备援和Retry;没选", "None时为 null。用量记在 [role] 名Down:「Use main model」的View image", "轻量Calls
 * 记作View image", "轻量,Providers和Model是Main model那条Configuring的。只给自己组备援链", "自己Retry的地方用(任务Fast照", "前台);别处用 [modelFor]。
 * 选了Model groups时Back [GroupPool]:Members各自计量,组本身只负责Choose和转移。
 * [session] 是这次Calls属于的Conversations(同一段Conversations里建的Model都给同一个);Providers声明了会话头的,每个请求都带Up它。
 */
fun ProviderStore.primaryModelFor(
    role: ModelRole,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    effortCap: ((String?) -> String?)? = null,
): ChatModel? {
    val choices = effectiveRoles(mainOverride, mainEffort, effortCap)
    // None论组FromConversations覆盖还是全局Settings，都必须满足这个Roles（例如 Vision 至少一个MembersCan see images）。
    choices.resolveGroup(role)?.let(::group)?.let { group ->
        if (!groupUsable(group, role)) return null
        return groupModelFor(role, group, session, choices)
    }
    val cfg = configFor(role, choices) ?: return null
    val effort = choices.reasoningEffort(role)?.takeIf { ReasoningOptions.of(cfg, listedOf(cfg))?.levels?.contains(it) == true }
    return meteredWith(cfg, role, session, UsagePurpose.of(role), {},
        effortOverride = effort, useRoleEffort = false)
}

/**
 * [primaryModelFor] 这个Roles建出来的Model,一次请求最多等多久(毫秒):Configuring单独设了读超时的按它(慢速本地Reasoning可调Large,#295),
 * 没设的是全局Default;选了Model groups时取启用Members里最长的(转移到哪个Members都等得起)。解析和 [primaryModelFor] 一样,建不出Model时为 null。
 */
fun ProviderStore.readTimeoutMsFor(role: ModelRole): Long? {
    val choices = effectiveRoles()
    val configs = choices.resolveGroup(role)?.let(::group)?.let { g ->
        if (!groupUsable(g, role)) return null
        g.members.filter { it.enabled }.mapNotNull { m -> _configs.value.firstOrNull { it.id == m.configId }?.takeIf { provider(it.providerId) != null } }
    } ?: listOfNotNull(configFor(role, choices))
    return configs.maxOfOrNull { cfg ->
        val seconds = provider(cfg.providerId)?.contextSettings?.get(cfg.model)?.readTimeoutSeconds?.takeIf { it in MODEL_READ_TIMEOUT_SECONDS }
        (seconds ?: DEFAULT_MODEL_READ_TIMEOUT_SECONDS) * 1_000L
    }
}

/** 按组的Members顺序建出每个Members;Members的ContextSettings", "思考档位", "Request headers都按各自的Configuring来。 */
internal fun ProviderStore.groupModelFor(
    role: ModelRole,
    group: ModelGroup,
    session: ModelSession,
    choices: RoleChoices = _roles.value,
): ChatModel? {
    val visionConfigId = choices.resolveConfig(ModelRole.Vision)
    val members = group.members.filter { it.enabled }.mapNotNull { m ->
        val raw = configById(m.configId) ?: return@mapNotNull null
        val p = provider(raw.providerId) ?: return@mapNotNull null
        val cfg = raw.withEffectiveVision(p, visionConfigId)
        val effort = memberReasoningEffort(cfg, p, m.reasoningEffort ?: choices.reasoningEffort(role))
        val model = meteredWith(cfg, role, session, UsagePurpose.of(role), {},
            effortOverride = effort, useRoleEffort = false)
        PoolMember(
            key = MemberKey(p.id, cfg.model), model = model, priority = m.priority,
            weight = m.weight.takeIf { it > 0 } ?: 1, costRank = m.costRank, providerName = p.name,
        )
    }
    if (members.isEmpty()) return null
    return GroupPool(
        group, members, health, sticky,
        stickyKey = "${group.id}/${session.id}",
        weightedWeights = weights.forGroup(group.id),
    )
}

/** MembersNot supported角色选的档位时传 null,免得把一个Providers不认的ValueSend去。 */
internal fun ProviderStore.memberReasoningEffort(cfg: ProviderConfig, p: Provider, effort: String?): String? {
    if (effort == null) return null
    val levels = ReasoningOptions.of(cfg, listedOf(cfg))?.levels ?: return null
    return effort.takeIf { it in levels }
}

/** [configId] 这条Configuring本身(不按Roles推View imageMark);不存在为 null。 */
fun ProviderStore.configById(configId: String): ProviderConfig? = _configs.value.firstOrNull { it.id == configId }

/** 只有直接承担View image请求的单Model强制View image。选组时仍逐个判断Members,以便路由Skipped不Can see images的Model。 */
internal fun ProviderConfig.withEffectiveVision(
    provider: Provider?, visionConfigId: String? = null, forceVision: Boolean = false,
): ProviderConfig {
    val sees = forceVision || ModelOptions.seesImages(capabilities.vision,
        provider?.visionOverrides?.get(model), usedForVision = visionConfigId == id)
    return if (sees == capabilities.vision) this else copy(capabilities = capabilities.copy(vision = sees))
}

/**
 * 按Configuring id 建一个当指定角色用的Model(备援链用):计量", "每日预算检查都和该角色同一条路。
 * Configuring不存在为 null。
 */
fun ProviderStore.modelForRoleConfig(
    role: ModelRole,
    configId: String,
    session: ModelSession = ModelSession.fresh(),
    roleEffort: String? = _roles.value.reasoningEffort(role),
): ChatModel? {
    val raw = configById(configId) ?: return null
    if (!raw.canUseForChat() && configId !in _roles.value.referenced) return null
    val p = provider(raw.providerId)
    val source = UsageSource(raw.providerId, p?.name ?: raw.name, raw.model, UsagePurpose.of(role))
    val listed = listedOf(raw)
    val settings = p?.contextSettings?.get(raw.model)
    val adjusted = raw.withEffectiveVision(p, _roles.value.resolveConfig(ModelRole.Vision), forceVision = role == ModelRole.Vision)
    val configured = if (settings == null) adjusted.copy(capabilities = adjusted.capabilities.copy(
        compactionEveryRounds = TEMP_COMPACTION_EVERY_ROUNDS,
    )) else adjusted.copy(capabilities = adjusted.capabilities.copy(
        contextTokens = settings.windowTokens ?: adjusted.capabilities.contextTokens,
        compactionTriggerTokens = settings.triggerTokens,
        compactionEveryRounds = TEMP_COMPACTION_EVERY_ROUNDS,
    ))
    val effort = roleEffort?.takeIf { ReasoningOptions.of(configured, listed)?.levels?.contains(it) == true }
    val key = apiKey(raw.id)
    return modelFactory(configured, key, listed?.endpoint, ClientSetup(
        headers(p?.sessionHeader, session, p?.id), reasoningEffort = effort, thinkingTypes = listed?.thinkingTypes,
        readTimeoutSeconds = settings?.readTimeoutSeconds,
        serviceTier = p?.requestedServiceTier(raw.model, listed?.endpoint),
        promptCacheKey = session.id,
    )).metered(source, usage)
}

/**
 * 按指定角色的备援链顺序BackBackup models。
 * Configuring没了", "建不出的位子Skipped,链短一点照样能跑。
 */
fun ProviderStore.fallbackChain(
    role: ModelRole,
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
    effortCap: ((String?) -> String?)? = null,
): List<ChatModel> {
    val models = ArrayList<ChatModel>()
    val choices = effectiveRoles(mainOverride, mainEffort, effortCap)
    val rolePrimaryId = choices.resolve(role)
    for (id in choices.fallbacks(role)) {
        if (id == rolePrimaryId) continue
        val m = modelForRoleConfig(role, id, session, choices.reasoningEffort(role)) ?: continue
        models += m
    }
    return models
}

/** 按 [RoleChoices.mainFallbacks] 的顺序BackBackup models。 */
fun ProviderStore.mainFallbackChain(
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
): List<ChatModel> = fallbackChain(ModelRole.Main, session, mainOverride, mainEffort)

/** 视觉Model备援链；SameAsMain 按本次有效Main model排除主Configuring自身。 */
fun ProviderStore.visionFallbackChain(
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
): List<ChatModel> = fallbackChain(ModelRole.Vision, session, mainOverride, mainEffort)

/** Light model备援链；SameAsMain 按本次有效Main model排除主Configuring自身。 */
fun ProviderStore.lightFallbackChain(
    session: ModelSession = ModelSession.fresh(),
    mainOverride: ModelChoice? = null,
    mainEffort: String? = null,
): List<ChatModel> = fallbackChain(ModelRole.Light, session, mainOverride, mainEffort)

fun ProviderStore.mainProviderId(mainOverride: ModelChoice? = null): String? =
    configFor(ModelRole.Main, effectiveRoles(mainOverride))?.providerId

internal fun ProviderStore.headers(
    sessionHeader: String?, session: ModelSession, providerId: String? = null,
): Map<String, String> {
    val defaults = ClientHeaders.of(userAgent, sessionHeader, session)
    val provider = providerId?.let(::provider) ?: return defaults
    val custom = ProviderHttpHeaders.templates(
        providerHeaders(provider.id), allowApiKey = provider.kind in ProviderConfig.Kind.withApiKey,
    )
    return if (custom.isEmpty()) defaults else ProviderRequestHeaders(provider.baseUrl, defaults, custom)
}

/** Keep templates intact until the request has selected one key from the pool. */
fun ProviderStore.clientHeaders(p: Provider): Map<String, String> = headers(p.sessionHeader, ModelSession.fresh(), p.id)

/** Model单独指定了API type的,按它的协议选适配器", "用它的Address;否则按Configuring的API type类型和Address。Key 都用Providers的。 */
/**
 * Request headers四种协议一样带。ReplyUp限([ClientSetup.maxOutputTokens],Connection test", "主动Capabilities的短Reply用)只给 Messages(本来就必填)
 * 和 generateContent;没给的按适配器自己的取法([OutputLimit]):Model的ReplyUp限从Built inModel资料([ModelFacts.outputTokens],
 * By providerAddress查)补进Capabilities里,四个适配器和Context预留都用它。
 * 读超时([ClientSetup.readTimeoutSeconds])Configuring了的按它派生 client(共享Connection池与代理),慢速本地Reasoning可调Large(#295);
 * 没Configuring用全局Default(120 秒)。派生只在建Model时发生一次,不影响别的Model。
 * 每个适配器外面套 [PageValues.rendering]:Mini apps页面填进目标的Value存的是带不可见Mark的原字,发给Providers前才在这一处Package成不可信Data。
 */
internal fun ProviderStore.buildModel(cfg: ProviderConfig, apiKey: String?, endpoint: ModelEndpoint?, setup: ClientSetup): ChatModel =
    PageValues.rendering(adapter(cfg, apiKey, endpoint, setup))

private fun ProviderStore.adapter(cfg: ProviderConfig, apiKey: String?, endpoint: ModelEndpoint?, setup: ClientSetup): ChatModel {
    val (kind, adapterBase) = adapterFor(cfg, endpoint)
    // 订阅Sign in用ProvidersCurrent的Address(Sign in时可能Use过),Configuring里存的是Add时的
    val baseUrl = if (cfg.kind == ProviderConfig.Kind.Xai) {
        provider(cfg.providerId)?.baseUrl?.takeIf { it.isNotBlank() } ?: adapterBase
    } else adapterBase
    val defaultHttp = http
    val http = setup.readTimeoutSeconds
        ?.takeIf { it in MODEL_READ_TIMEOUT_SECONDS }
        ?.let { seconds -> defaultHttp.newBuilder().readTimeout(seconds.toLong(), TimeUnit.SECONDS).build() }
        ?: defaultHttp
    val pool = keyRotation(cfg.providerId)
    val caps = cfg.capabilities.let { c ->
        if (c.maxOutputTokens != null) c
        else c.copy(maxOutputTokens = provider(cfg.providerId)?.baseUrl?.let { ModelFacts.outputTokens(it, cfg.model) })
    }
    return when (kind) {
        ProviderConfig.Kind.OpenAiCompat ->
            OpenAiCompatModel(
                baseUrl, apiKey, cfg.model, caps, http, endpoint?.reasoningField, setup.headers,
                reasoningEffort = setup.reasoningEffort,
                keySupplier = pool?.nextKey,
                keyLedger = pool?.keyLedger,
                promptCacheKey = setup.promptCacheKey,
            )
        ProviderConfig.Kind.Anthropic -> AnthropicModel(
            baseUrl, apiKey.orEmpty(), cfg.model, caps, http,
            maxTokens = setup.maxOutputTokens,
            headers = setup.headers, reasoningEffort = setup.reasoningEffort, thinkingTypes = setup.thinkingTypes,
            keySupplier = pool?.nextKey,
            keyLedger = pool?.keyLedger,
        )
        ProviderConfig.Kind.Gemini ->
            GeminiModel(
                baseUrl, apiKey.orEmpty(), cfg.model, caps, http, setup.headers, setup.maxOutputTokens,
                reasoningEffort = setup.reasoningEffort,
                keySupplier = pool?.nextKey,
                keyLedger = pool?.keyLedger,
            )
        ProviderConfig.Kind.OpenAiResponses ->
            ResponsesModel(baseUrl, BearerToken.fixed(apiKey), cfg.model, caps, http, headers = setup.headers,
                reasoningEffort = setup.reasoningEffort, serviceTier = setup.serviceTier,
                keySupplier = pool?.nextKey,
                keyLedger = pool?.keyLedger, promptCacheKey = setup.promptCacheKey)
        ProviderConfig.Kind.ChatGpt ->
            ResponsesModel(baseUrl, tokensFor(cfg.providerId), cfg.model, caps, http, chatGptPlan = true, headers = setup.headers,
                reasoningEffort = setup.reasoningEffort, serviceTier = setup.serviceTier, promptCacheKey = setup.promptCacheKey)
        ProviderConfig.Kind.Xai ->
            ResponsesModel(baseUrl, accountTokensFor(cfg.providerId), cfg.model, caps, http, headers = setup.headers,
                reasoningEffort = setup.reasoningEffort, accountLogin = XAI_ACCOUNT, promptCacheKey = setup.promptCacheKey)
    }
}

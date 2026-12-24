package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.ListedModel
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// Providers存储:Connection", "记住Model", "VerifyStatus与RemoveProviders
/**
 * New增or替Use同 id 的ModelConfiguring(New增的要再交给 [choose],否则Down次读入时没人用会被删掉)。
 * Configuring挂到 [ProviderConfig.providerId] 指的ProvidersDown(API type类型", "Address", "Name以Providers的为准);
 * 没指or指的不存在,就按API type类型", "Address和Name找对应的Providers,找不到New一个。
 * [apiKey] 是那个Providers的 Key:null 表示不Change,空串表示Clear。
 */
fun ProviderStore.save(cfg: ProviderConfig, apiKey: String?) {
    synchronized(this) {
        val p = provider(cfg.providerId) ?: findOrAddProvider(ProviderConnection.displayName(cfg), cfg.kind, cfg.baseUrl)
        val attached = cfg.copy(providerId = p.id, kind = p.kind, baseUrl = p.baseUrl, name = p.name)
        val list = _configs.value
        val i = list.indexOfFirst { it.id == cfg.id }
        if (attached.id in _roles.value.referenced && !attached.canUseForChat()) {
            require(list.getOrNull(i)?.let { it.providerId == p.id && it.model == attached.model } == true)
        }
        _configs.value = if (i >= 0) list.toMutableList().also { it[i] = attached } else list + attached
        if (apiKey != null) setKey(p.id, apiKey)
        writeConfig()
    }
}

/**
 * 「Test and save」连Up了一个Providers:存Down它(Name", "API type类型", "Address", "Key)和列出的Model。
 * API type类型", "Address和Name都相同的Providers已经有了,就Update那一个(Use Key", "Use列表),不重复Add。
 * [apiKey] 为 null 时不Change已存的 Key。[verified] 是这次试Calls得到Reply的Model name,记进 [Provider.verifiedModels];
 * [typed] 是其MediumUserTyped in的,记进 [Provider.typedModels]。
 * [signIn] 是 Key 的来历(见 [Provider.signIn]):User自己填 Key 的为 null,Grant来的为那一家的Mark。
 * 两种来历各是各的Providers(Address", "Name一样也不合并):Grant不会顶掉User自己填的 Key,Sign out也只删Grant来的那把。
 * [untested] 为真是UserSkippedTest直接存Down的(见 [Provider.savedUntested]):一个Model都没列", "也没试Calls。
 * 已经有这一家", "而且它列过Modelor核实过时,不会因为这个参数被重New标成没测过。
 */
fun ProviderStore.connect(
    name: String, kind: ProviderConfig.Kind, baseUrl: String, apiKey: String?, models: List<ListedModel>,
    sessionHeader: String? = ProviderPresets.forBaseUrl(baseUrl)?.sessionHeader,
    verified: Set<String> = emptySet(),
    signIn: String? = null,
    typed: Set<String> = emptySet(),
    untested: Boolean = false,
    nickname: String? = null,
): Provider {
    return synchronized(this) {
        val found = findOrAddProvider(name, kind, baseUrl, signIn)
        // SkippedTest时None列表可存:这家之前列过的留着,不要用空表把已有的列表盖掉
        val listed = if (untested && models.isEmpty()) found.models ?: models else models
        val p = found.copy(
            models = listed, sessionHeader = sessionHeader,
            verifiedModels = found.verifiedModels + verified, typedModels = found.typedModels + typed,
            // 这次没测", "这家也None核实过的Model", "也没列过列表,才是「没测过」;别的情况一律按测过
            savedUntested = untested && verified.isEmpty() && found.verifiedModels.isEmpty() && listed.isEmpty(),
            // 这次没填备注就留着原来的;备注不参与找同一家(见 [Provider.nickname])
            nickname = Provider.cleanNickname(nickname) ?: found.nickname,
        )
        _providers.value = _providers.value.map { if (it.id == p.id) p else it }
        repairUnavailableReasoningEfforts()
        if (apiKey != null) setKey(p.id, apiKey)
        writeConfig()
        return p
    }
}

/** Change这家的备注(见 [Provider.nickname]);空的就是去掉备注。和其它Change动一样在锁里Change", "写同一个ConfiguringFiles。 */
fun ProviderStore.setProviderNickname(providerId: String, nickname: String?) {
    synchronized(this) {
        val p = provider(providerId) ?: return
        val clean = Provider.cleanNickname(nickname)
        if (p.nickname == clean) return
        _providers.value = _providers.value.map {
            if (it.id == providerId) it.copy(nickname = clean) else it
        }
        writeConfig()
    }
}

/**
 * 这家能否就地ChangeEndpoint:AccountGrantSign in的Providers(ChatGPT", "xAI", "OAuth Sign in的如 OpenRouter)由Sign in流程托管Address,不能Change。
 * [updateProviderBaseUrl] 和Details页Address行是否可点都只看这一处。
 */
val Provider.canEditBaseUrl: Boolean
    get() = kind != ProviderConfig.Kind.ChatGpt && kind != ProviderConfig.Kind.Xai && signIn == null

/**
 * 就地修ChangeSavedProviders的Endpoint;保留Providers id", "Key 池", "ModelChoose", "备援链", "Model groups与Model级Settings,
 * 同步Clear旧缓存Model条目Up绑定的单Model端点,并按NewAddress重算预设会话头。
 * 不能ChangeAddress的Providers见 [canEditBaseUrl]。
 */
fun ProviderStore.updateProviderBaseUrl(providerId: String, rawBaseUrl: String): BaseUrlUpdate {
    val clean = Provider.cleanBaseUrl(rawBaseUrl) ?: return BaseUrlUpdate.Invalid
    return synchronized(this) {
        val current = provider(providerId) ?: return BaseUrlUpdate.Unsupported
        if (!current.canEditBaseUrl) return BaseUrlUpdate.Unsupported
        if (ProviderConnection.normalizeUrl(current.baseUrl) == clean) {
            return BaseUrlUpdate.Unchanged
        }
        val oldHost = current.baseUrl.trim().toHttpUrlOrNull()?.host
        val newHost = clean.toHttpUrlOrNull()?.host
        val updatedName = if (oldHost != null && newHost != null && current.name == oldHost) newHost else current.name
        val nextKey = ProviderConnection.keyOf(current.kind, clean, updatedName)
        if (_providers.value.any { it.id != providerId && it.key == nextKey && it.signIn == current.signIn }) {
            return BaseUrlUpdate.Duplicate
        }
        val updatedModels = current.models?.map { if (it.endpoint != null) it.copy(endpoint = null) else it }
        val updatedSessionHeader = ProviderPresets.forBaseUrl(clean)?.sessionHeader
        val updatedProvider = current.copy(
            baseUrl = clean,
            name = updatedName,
            models = updatedModels,
            sessionHeader = updatedSessionHeader,
        )
        val updatedProviders = _providers.value.map { if (it.id == providerId) updatedProvider else it }
        val updatedConfigs = _configs.value.map { c ->
            if (c.providerId == providerId) c.copy(baseUrl = clean, name = updatedName) else c
        }
        try {
            writeAtomically(configFile, configJson(providers = updatedProviders, configs = updatedConfigs))
        } catch (_: Exception) {
            return BaseUrlUpdate.SaveFailed
        }
        _providers.value = updatedProviders
        _configs.value = updatedConfigs
        health.clearProvider(providerId)
        BaseUrlUpdate.Updated
    }
}

/** RememberProvidersRecent一次列出的Model。列出来了,就Speak明「没测过」不再成立(SkippedTest存Down的那家在这里清掉Mark)。 */
fun ProviderStore.rememberModels(providerId: String, models: List<ListedModel>) {
    synchronized(this) {
        if (provider(providerId) == null) return
        _providers.value = _providers.value.map {
            if (it.id == providerId) it.copy(models = models, savedUntested = false) else it
        }
        repairUnavailableReasoningEfforts()
        writeConfig()
    }
}

/**
 * Remember [model] 在这家试Calls得到了Reply(见 [Provider.verifiedModels])。
 * 试Pass了就Speak明「没测过」不再成立,SkippedTest存Down的那家在这里清掉Mark——这个Model本来就在
 * [Provider.verifiedModels] 里时也要清,不能直接Back。
 */
fun ProviderStore.markVerified(providerId: String, model: String) {
    synchronized(this) {
        val p = provider(providerId) ?: return
        if (model in p.verifiedModels && !p.savedUntested) return
        _providers.value = _providers.value.map {
            if (it.id == providerId) it.copy(verifiedModels = it.verifiedModels + model, savedUntested = false) else it
        }
        writeConfig()
    }
}

/** RememberUser在这家Typed in的 [model](见 [Provider.typedModels])。 */
fun ProviderStore.markTyped(providerId: String, model: String) {
    synchronized(this) {
        val p = provider(providerId) ?: return
        if (model in p.typedModels) return
        _providers.value = _providers.value.map { if (it.id == providerId) it.copy(typedModels = it.typedModels + model) else it }
        writeConfig()
    }
}

/**
 * 删掉一个Providers:它Down面的ModelConfiguring和 Key 一起删。用着它的Roles退回Default(Main model变成没选,View imageNone,轻量Use main model);
 * 界面UpDelete前已经Speak明哪些Roles要重New选。删的是 ChatGPT 的,连注册到的 client_id 一起忘掉(本机标识留着):
 * Down次Sign in重New注册,可以New codeAccount。
 */
fun ProviderStore.removeProvider(providerId: String) {
    synchronized(this) {
        if (provider(providerId)?.kind == ProviderConfig.Kind.ChatGpt) {
            forgetChatGptClient()
        }
        _providers.value = _providers.value.filterNot { it.id == providerId }
        val gone = _configs.value.filter { it.providerId == providerId }.map { it.id }.toSet()
        _configs.value = _configs.value.filterNot { it.providerId == providerId }
        // 组失去这些Members;Members全没了的组删掉,用它的Roles退回Default
        _groups.value = _groups.value
            .map { g -> g.copy(members = g.members.filterNot { it.configId in gone }) }
            .filter { it.members.isNotEmpty() }
        repairGroupRoles()
        _roles.value = _roles.value.keepOnly(_configs.value.map { it.id }.toSet(), usableGroupIds())
        prune()
        if (providerId in keys) setKey(providerId, " ")
        clearProviderHeaders(providerId)
        _providerKeyRevisions.value -= providerId
        writeConfig()
    }
}

internal fun ProviderStore.findOrAddProvider(name: String, kind: ProviderConfig.Kind, baseUrl: String, signIn: String? = null): Provider {
    val key = ProviderConnection.keyOf(kind, baseUrl, name)
    _providers.value.firstOrNull { it.key == key && it.signIn == signIn }?.let { return it }
    val p = Provider(newId(), name.trim(), kind, baseUrl.trim(), signIn = signIn)
    _providers.value = _providers.value + p
    return p
}

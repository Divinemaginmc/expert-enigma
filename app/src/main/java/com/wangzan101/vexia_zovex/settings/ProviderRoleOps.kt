package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.ModelGroup
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.OpenAiServiceTier
import kotlinx.serialization.json.add
import java.io.IOException

// Providers存储:RolesChoose", "备用链", "Model groups与各ModelSettings
/**
 * 定一个Roles:User选什么就是什么,不看CapabilitiesMark。选具体Model当Main model时把Tool callingMark记为 true(运行时据此发Tools定义);
 * View imageMark不Change存着的,在 [configFor] 里按当Down的Choose推出来,Use走了就跟着回去。之后没人用的Configuring删掉。
 * Configuring不存在", "Model name为空or这个Roles不接受这种Choose(见 [RoleChoices.with])时Back false。
 */
fun ProviderStore.choose(role: ModelRole, choice: RoleChoice): Boolean {
    return synchronized(this) {
        if (choice is RoleChoice.Model && configById(choice.configId)?.canUseForChat() != true) return false
        if (choice is RoleChoice.Group && !groupUsable(choice.groupId, role)) return false
        val next = _roles.value.with(role, choice) ?: return false
        if (choice is RoleChoice.Model) {
            _configs.value = _configs.value.map { c ->
                if (c.id != choice.configId) c
                else if (role == ModelRole.Main) c.copy(capabilities = c.capabilities.copy(toolCalls = true))
                else c
            }
        }
        _roles.value = next
        dropMainFromFallbacks()
        prune()
        writeConfig()
        return true
    }
}

/**
 * 把Providers [providerId] Down的 [model] 备成一条Configuring(None就按 [caps] 建;Tool callingMark记为 true,它要能当Main model用),
 * BackConfiguring id;不派给任何Roles。Providers不存在Back null。
 */
fun ProviderStore.ensureConfigId(providerId: String, model: String, caps: Capabilities): String? {
    return synchronized(this) {
        val p = provider(providerId) ?: return null
        val name = model.trim()
        if (name.isEmpty()) return null
        val existing = _configs.value.firstOrNull { it.providerId == p.id && it.model == name }
        if (existing != null) {
            if (!existing.capabilities.toolCalls) {
                _configs.value = _configs.value.map { c ->
                    if (c.id == existing.id) c.copy(capabilities = c.capabilities.copy(toolCalls = true)) else c
                }
                writeConfig()
            }
            return existing.id
        }
        val id = newId()
        save(ProviderConfig(id, p.kind, p.baseUrl, name, caps.copy(toolCalls = true), p.name, p.id), null)
        return id
    }
}

/** 备援链里混进的角色自身Configuring清掉。 */
internal fun ProviderStore.dropRoleFromFallbacks(role: ModelRole) {
    val roleId = _roles.value.resolve(role) ?: return
    val current = _roles.value.fallbacks(role)
    if (roleId !in current) return
    _roles.value = _roles.value.withFallbacks(role, current.filter { it != roleId })
}

internal fun ProviderStore.dropMainFromFallbacks() {
    dropRoleFromFallbacks(ModelRole.Main)
}

/** [providerId] Down的 [model] 是不是CurrentMain model(备援Typed in时挡Down用,MK-1 D1)。 */
fun ProviderStore.isMainModel(providerId: String, model: String): Boolean =
    configFor(ModelRole.Main)?.let { it.providerId == providerId && it.model == model } == true

/**
 * Change指定角色备援链的第 [slot] 位: [configId] 为 null 是撤掉这一位(后面的往前补);
 * 已在链里的Configuring是移动到目标位(不重复占位);NewConfiguring在目标位有空位时替Use", "链未满时接在末尾
 * (Medium间有空槽也照接,不留空位)。链最长 [MAX_FALLBACKS]。
 */
fun ProviderStore.setFallback(role: ModelRole, slot: Int, configId: String?): Boolean {
    return synchronized(this) {
        if (slot < 0 || slot >= MAX_FALLBACKS) return false
        if (configId != null && configById(configId)?.canUseForChat() != true) return false
        val current = _roles.value.fallbacks(role)
        val next = when {
            configId == null -> if (slot in current.indices) current.toMutableList().apply { removeAt(slot) } else return true
            configId in current -> {
                val rest = current.filter { it != configId }
                rest.toMutableList().apply { add(minOf(slot, rest.size), configId) }
            }
            slot in current.indices -> current.toMutableList().apply { this[slot] = configId }
            current.size < MAX_FALLBACKS -> current + configId
            else -> return false
        }
        if (next == current) return true
        _roles.value = _roles.value.withFallbacks(role, next)
        dropRoleFromFallbacks(role)
        prune()
        writeConfig()
        return true
    }
}

/**
 * 备援链里第 [from] 位挪到第 [to] 位,其余按原来的先后排;越界为 null,原地不动Back原链。
 * 纯函数,[ProviderStore.moveFallback]", "Voice备援链(`VoiceFallbacks.moved`)和界面的Move up/Move down都按它算。
 */
internal fun <T> movedFallbacks(chain: List<T>, from: Int, to: Int): List<T>? {
    if (from !in chain.indices || to !in chain.indices) return null
    if (from == to) return chain
    return chain.toMutableList().apply { add(to, removeAt(from)) }
}

/**
 * 在 [role] 的备援链里把第 [from] 位挪到第 [to] 位(Move up/Move down是相邻两位),只Change这一个Roles的链。
 * 越界Back false", "什么也不Change;和 [setFallback] 一样在锁里Change", "写同一个ConfiguringFiles。
 */
fun ProviderStore.moveFallback(role: ModelRole, from: Int, to: Int): Boolean {
    return synchronized(this) {
        val current = _roles.value.fallbacks(role)
        val next = movedFallbacks(current, from, to) ?: return false
        if (next == current) return true
        _roles.value = _roles.value.withFallbacks(role, next)
        writeConfig()
        return true
    }
}

/** 这个组;不存在为 null。 */
fun ProviderStore.group(id: String): ModelGroup? = _groups.value.firstOrNull { it.id == id }

/** 这个Roles绑定的组;没绑组", "or组已不存在时为 null。 */
fun ProviderStore.groupFor(role: ModelRole): ModelGroup? = _roles.value.resolveGroup(role)?.let(::group)

/**
 * 组能不能被 [role] 选Medium:Main model要求全员SupportedTools,View image要求至少一个MembersCan see images,轻量不强制。
 * 组为空", "orMembers指向的Configuring已经不在时按Unavailable算。
 */
fun ProviderStore.groupUsable(groupId: String, role: ModelRole): Boolean =
    group(groupId)?.let { groupUsable(it, role) } == true

/** 一个组能不能用于某个Roles;UI 用它给组列表打标。 */
fun ProviderStore.groupUsable(group: ModelGroup, role: ModelRole): Boolean =
    group.usableFor(role) { id ->
        configById(id)?.let { cfg -> cfg.withEffectiveVision(provider(cfg.providerId)).capabilities }
    }

/**
 * New增or替Use同 id 的组。Members指向的Configuring必须都在;Main model的组必须全员SupportedTools,View image的组至少要有一个Can see images。
 * 不满足时Back false,不Change已有的组。
 */
fun ProviderStore.saveGroup(group: ModelGroup): Boolean {
    return synchronized(this) {
        if (group.members.any { m -> _configs.value.none { it.id == m.configId } }) return false
        // New加进来的Members要有Ready的ModelConfiguring;旧Settings里已经在组里的留着,由User在ProvidersDetails里解决
        val before = group(group.id)?.members?.mapTo(hashSetOf()) { it.configId }.orEmpty()
        if (group.members.any { m -> m.configId !in before && configById(m.configId)?.canUseForChat() != true }) return false
        // 只看显式绑定的角色;Vision/Light 的「Use main model」不算自己In use这个组,不能拿它来拦Save
        val usedRoles = ModelRole.entries.filter { role -> (_roles.value[role] as? RoleChoice.Group)?.groupId == group.id }
        if (usedRoles.any { role -> !groupUsable(group, role) }) return false
        val i = _groups.value.indexOfFirst { it.id == group.id }
        _groups.value = if (i >= 0) _groups.value.toMutableList().also { it[i] = group } else _groups.value + group
        repairGroupRoles()
        _roles.value = _roles.value.keepOnly(_configs.value.map { it.id }.toSet(), usableGroupIds())
        prune()
        writeConfig()
        return true
    }
}

/** 删掉一个组;用它当Main model/View image/轻量的Roles退回Default。MembersConfiguring没人再Time taken一起删。 */
fun ProviderStore.deleteGroup(groupId: String) {
    synchronized(this) {
        _groups.value = _groups.value.filterNot { it.id == groupId }
        _roles.value = _roles.value.keepOnly(_configs.value.map { it.id }.toSet(), usableGroupIds())
        prune()
        writeConfig()
    }
}

/** 建组/加Members时用:有这个Providers的这个Model的Configuring就复用,None就按 [caps] 建一条(不选Roles)。 */
fun ProviderStore.ensureConfig(providerId: String, model: String, caps: Capabilities): String? {
    return synchronized(this) {
        val p = provider(providerId) ?: return null
        if (model.isBlank()) return null
        _configs.value.firstOrNull { it.providerId == p.id && it.model == model }?.let { return it.id }
        val id = newId()
        save(ProviderConfig(id, p.kind, p.baseUrl, model, caps, p.name, p.id), null)
        return id
    }
}

internal fun ProviderStore.usableGroupIds(): Set<String> = _groups.value.filter { g ->
    g.enabledMembers.any { m -> _configs.value.any { it.id == m.configId } }
}.map { it.id }.toSet()

/** 组失去MembersorCapabilities变化后,把显式绑在它Up面", "却已经不满足角色要求的Roles退回Default。 */
internal fun ProviderStore.repairGroupRoles() {
    var roles = _roles.value
    for (role in ModelRole.entries) {
        val choice = roles[role]
        if (choice !is RoleChoice.Group || groupUsable(choice.groupId, role)) continue
        roles = when (role) {
            ModelRole.Main -> roles.copy(main = null, mainGroup = null)
            ModelRole.Vision -> roles.copy(vision = RoleChoice.Off)
            ModelRole.Light -> roles.copy(light = RoleChoice.SameAsMain)
        }
    }
    _roles.value = roles
}

/** 只Change这个Roles;Not supported的协议", "跟随Main model的Rolesor列表明确Not supported的档位不接受。 */
fun ProviderStore.setReasoningEffort(role: ModelRole, effort: String?): Boolean {
    return synchronized(this) {
        if (_roles.value[role] !is RoleChoice.Model && _roles.value[role] !is RoleChoice.Group) return false
        val cfgs = groupFor(role)?.enabledMembers?.mapNotNull { m -> _configs.value.firstOrNull { it.id == m.configId } }
            ?: listOfNotNull(configFor(role))
        if (cfgs.isEmpty()) return false
        if (effort != null && cfgs.none { cfg ->
                val options = ReasoningOptions.of(cfg, listedOf(cfg))
                options != null && effort in options.levels
            }) return false
        _roles.value = _roles.value.copy(reasoningEfforts =
            if (effort == null) _roles.value.reasoningEfforts - role else _roles.value.reasoningEfforts + (role to effort))
        writeConfig()
        return true
    }
}

fun ProviderStore.setModelContext(configId: String, settings: ModelContextSettings): Boolean {
    return synchronized(this) {
        val cfg = _configs.value.firstOrNull { it.id == configId } ?: return false
        val p = provider(cfg.providerId) ?: return false
        if (!settings.validFor(cfg.capabilities.contextTokens)) return false
        val saved = if (settings == ModelContextSettings()) p.contextSettings - cfg.model
            else p.contextSettings + (cfg.model to settings)
        return saveProviderSettings(p.copy(contextSettings = saved))
    }
}

fun ProviderStore.setModelServiceTier(providerId: String, model: String, tier: OpenAiServiceTier?): Boolean {
    return synchronized(this) {
        val p = provider(providerId) ?: return false
        if (model.isBlank() || !p.supportsServiceTier(model)) return false
        val tiers = if (tier == null) p.serviceTiers - model else p.serviceTiers + (model to tier)
        return saveProviderSettings(p.copy(serviceTiers = tiers))
    }
}

internal fun ProviderStore.saveProviderSettings(p: Provider): Boolean {
    val updated = _providers.value.map { if (it.id == p.id) p else it }
    try {
        writeAtomically(configFile, configJson(updated))
    } catch (_: Exception) {
        return false
    }
    _providers.value = updated
    return true
}

/** RememberUserSpeak的 [model] 能不Can see images(见 [Provider.visionOverrides]);Providers不存在时Back false。 */
fun ProviderStore.setModelVision(providerId: String, model: String, sees: Boolean): Boolean {
    return synchronized(this) {
        val p = provider(providerId) ?: return false
        _providers.value = _providers.value.map { if (it.id == p.id) p.copy(visionOverrides = p.visionOverrides + (model to sees)) else it }
        repairGroupRoles()
        writeConfig()
        return true
    }
}

internal fun ProviderStore.saveRoleSelection(
    providers: List<Provider>, configs: List<ProviderConfig>, roles: RoleChoices, groups: List<ModelGroup> = _groups.value,
): Boolean {
    try {
        writeAtomically(configFile, configJson(providers, configs, roles, groups))
    } catch (_: IOException) {
        return false
    }
    _providers.value = providers
    _configs.value = configs
    _groups.value = groups
    _roles.value = roles
    return true
}

/** Vision model的「Vision grounding verified」(Developer options里Change);View imageUse main model时Change的是Main model那条Configuring。NoneVision model时不动。 */
fun ProviderStore.setVisionGroundingVerified(verified: Boolean) {
    synchronized(this) {
        // View image是具体Model时Change那一条;是组(含「Use main model」跟到主组)时Change组里所有启用Members
        val ids = _roles.value.resolveConfig(ModelRole.Vision)?.let { setOf(it) }
            ?: groupFor(ModelRole.Vision)?.enabledMembers?.map { it.configId }?.toSet()
            ?: return
        _configs.value = _configs.value.map { c ->
            if (c.id in ids) c.copy(capabilities = c.capabilities.copy(groundingVerified = verified)) else c
        }
        writeConfig()
    }
}

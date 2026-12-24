package com.wangzan101.vexia_zovex.chat

import com.wangzan101.vexia_zovex.core.model.ModelGroup
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.settings.ModelChoice
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.RoleChoices
import com.wangzan101.vexia_zovex.settings.effectiveRoles

/**
 * 用量面板「the current model」区要Show的Content:Main model的Show名,和它相关的Providers(余额By provider查)。
 */
data class CurrentModelAllowance(
    val modelLabel: String,
    val providers: List<Provider>,
)

/**
 * Main model是具体Model时Show它的Model标识（和Settings里Model行的口径一致，见 [com.wangzan101.vexia_zovex.settings.ui.models.ModelsCopy.modelLine]；
 * `ProviderConfig.name` 在 `use()` 建的Configuring里就是Providers名，不能当Model name用），余额只查它Providers一家;
 * 是Model groups时Show组名,余额按启用Members的Providers去重Show。没Choose main model", "Quoted的ConfiguringorProviders
 * 已不在(删了 Key", "prune 了Configuring)时Back null,面板不Show这个区。
 */
fun currentModelAllowance(
    roles: RoleChoices, configs: List<ProviderConfig>, groups: List<ModelGroup>, providers: List<Provider>,
): CurrentModelAllowance? {
    val configId = roles.resolveConfig(ModelRole.Main)
    if (configId != null) {
        val config = configs.firstOrNull { it.id == configId } ?: return null
        val provider = providers.firstOrNull { it.id == config.providerId } ?: return null
        return CurrentModelAllowance(config.model, listOf(provider))
    }
    val groupId = roles.resolveGroup(ModelRole.Main) ?: return null
    val group = groups.firstOrNull { it.id == groupId } ?: return null
    val used = group.enabledMembers
        .mapNotNull { member -> configs.firstOrNull { it.id == member.configId } }
        .mapNotNull { config -> providers.firstOrNull { it.id == config.providerId } }
        .distinctBy { it.id }
    if (group.name.isBlank() && used.isEmpty()) return null
    return CurrentModelAllowance(group.name, used)
}

/**
 * 本Conversations此刻的Main model:[mainOverride] 是Conversations自己存的Choose(Input框Up方的Main model入口),跟任务启动时
 * 走同一个解析入口(`ProviderStore.effectiveRoles`)——面板Show的Model必须和这个ConversationsDown一次任务
 * 真正用的一致;Choose已失效(Configuring被删", "组Unavailable)时由它退回全局Main model。
 */
fun currentModelAllowance(store: ProviderStore, mainOverride: ModelChoice? = null): CurrentModelAllowance? =
    currentModelAllowance(store.effectiveRoles(mainOverride), store.configs.value, store.groups.value, store.providers.value)

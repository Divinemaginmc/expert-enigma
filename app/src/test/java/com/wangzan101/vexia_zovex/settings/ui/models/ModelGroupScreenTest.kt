package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.GroupMember
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.ModelGroup
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderPresets
import com.wangzan101.vexia_zovex.settings.RoleChoices
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** AddMembers弹窗的可选Model:去掉已在组里的,按Model nameorProviders名筛选。 */
class ModelGroupScreenTest {
    @get:Rule val texts = EnglishTexts()

    private val caps = Capabilities(toolCalls = true, vision = false, contextTokens = 64_000, reasoning = false)
    private val ds = Provider(
        "p1", "DeepSeek", ProviderConfig.Kind.OpenAiCompat, "https://api.deepseek.com",
        listOf(ListedModel("deepseek-chat"), ListedModel("deepseek-reasoner")),
    )
    private val qw = Provider(
        "p2", "通义千问", ProviderConfig.Kind.OpenAiCompat, "https://dashscope.aliyuncs.com/compatible-mode/v1",
        listOf(ListedModel("qwen-max"), ListedModel("qwen-plus")),
        nickname = "主力Account",
    )
    private val cfgDsChat = ProviderConfig("c1", ds.kind, ds.baseUrl, "deepseek-chat", caps, ds.name, ds.id)
    private val cfgDsReasoner = ProviderConfig("c2", ds.kind, ds.baseUrl, "deepseek-reasoner", caps, ds.name, ds.id)
    private val cfgQwenMax = ProviderConfig("c3", qw.kind, qw.baseUrl, "qwen-max", caps, qw.name, qw.id)

    private fun ui(
        providers: List<Provider> = listOf(ds, qw),
        configs: List<ProviderConfig> = listOf(cfgDsChat, cfgDsReasoner, cfgQwenMax),
        roles: RoleChoices = RoleChoices(),
        groups: List<ModelGroup> = emptyList(),
    ) = ModelSetupUi(AddForm.of(ProviderPresets.all.first()), providers = providers, configs = configs, roles = roles, groups = groups)

    @Test fun availableOptionsExcludeUsedModelsAndDropExhaustedProviders() {
        val existing = listOf(GroupMember(cfgDsChat.id), GroupMember(cfgDsReasoner.id))
        val available = availableGroupMemberOptions(ui(), existing)
        assertEquals(listOf("p2"), available.map { it.first.id })
        assertEquals(listOf("qwen-max", "qwen-plus"), available.single().second.map { it.id })
    }

    @Test fun availableOptionsFilterByModelIdAndProviderName() {
        val byModel = availableGroupMemberOptions(ui(), emptyList(), query = "REASONER")
        assertEquals(listOf("p1"), byModel.map { it.first.id })
        assertEquals(listOf("deepseek-reasoner"), byModel.single().second.map { it.id })

        val byNickname = availableGroupMemberOptions(ui(), emptyList(), query = "主力Account")
        assertEquals(listOf("p2"), byNickname.map { it.first.id })
        assertEquals(listOf("qwen-max", "qwen-plus"), byNickname.single().second.map { it.id })
    }
}

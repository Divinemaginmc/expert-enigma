package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.chatgpt.signInWithChatGpt
import com.wangzan101.vexia_zovex.core.model.ApiKeyText
import com.wangzan101.vexia_zovex.core.model.ModelGroup
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.net.LocalHosts
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.ModelOption
import com.wangzan101.vexia_zovex.settings.ModelOptions
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderHttpHeader
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderConnection
import com.wangzan101.vexia_zovex.settings.ProviderPreset
import com.wangzan101.vexia_zovex.settings.ProviderPresets
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.RoleChoice
import com.wangzan101.vexia_zovex.settings.RoleChoices
import com.wangzan101.vexia_zovex.settings.SignInTarget
import com.wangzan101.vexia_zovex.settings.configFor
import com.wangzan101.vexia_zovex.settings.markVerified
import com.wangzan101.vexia_zovex.settings.openRouterAccount
import com.wangzan101.vexia_zovex.settings.rememberModels
import com.wangzan101.vexia_zovex.settings.withEffectiveVision
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import com.wangzan101.vexia_zovex.voice.SystemCapability
import com.wangzan101.vexia_zovex.voice.model.VoiceCatalogSnapshot

/** 列Model(「Test and save」orRefresh一个Providers)的进度。 */
sealed interface ListState {
    data object Idle : ListState
    data object Running : ListState
    data class Failed(val message: String) : ListState
}

/** Sign in with ChatGPT的Account:[email] From核对过的 ID 令牌(可能为空);Sign out后 [signedIn] 为假。 */
data class ChatGptAccount(val email: String, val signedIn: Boolean)

/**
 * 除 ChatGPT 以外Sign in with an account的几家:xAI / Grok 走Device码(Browser里核对短码),OpenRouter 走官方的 PKCE Grant(本机回调Use Key)。
 * ChatGPT 的Sign in另有一套(见 [ModelSetupViewModel.signInWithChatGpt]),界面Up和它们并排。
 */
enum class AccountProvider(val target: SignInTarget) {
    Xai(SignInTarget.Xai), OpenRouter(SignInTarget.OpenRouter);

    companion object {
        fun of(target: SignInTarget): AccountProvider? = entries.firstOrNull { it.target == target }
    }
}

/** 一家AccountSign in的Account。[label] 是给人看的Account名(邮箱等,可能为空);Sign out后 [signedIn] 为假。None这家Providers时为 null。 */
data class SubscriptionAccount(val label: String, val signedIn: Boolean)

/**
 * 正在进行or刚Error的AccountSign in。没在Sign in", "也NoneError时 [provider] 为 null。
 * Device码Sign in时 [userCode] 是给User看的短码,[openUrl] 是核对过主机的Verify页,[expiresAtMs] 是短码失效的Time。
 */
data class AccountSignInUi(
    val provider: AccountProvider? = null,
    val running: Boolean = false,
    val userCode: String = " ",
    val openUrl: String = " ",
    val expiresAtMs: Long = 0,
    val failure: String? = null,
)

/**
 * Sign in with an account要用到的系统Capabilities:在Browser里OpenGrant页", "Sign in完回到 Vexia Zovex", "本机回调收到后Browser里Show的Web。
 * 界面给出(要 Context);Test里不给,就不能Sign in。
 */
interface SignInBrowser {
    fun open(url: String)
    fun returnToApp()
    /** 回调处理完之后回给Browser的Web:[failure] 为 null 是Sign inOK,否则是Error的原因(和界面Up同一句)。 */
    fun page(failure: String?): String
}

/** 校验ProvidersEndpoint：空", "协议非 http/https", "Not filled in Cloudflare Account", "orFormat非法时BackNotes。 */
internal fun baseUrlProblem(raw: String): String? {
    val trimmed = raw.trim()
    return when {
        trimmed.isEmpty() -> tr(R.string.model_need_url)
        !trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true) ->
            tr(R.string.model_url_scheme)
        trimmed.contains("{account_id}") -> tr(R.string.model_url_account_id)
        Provider.cleanBaseUrl(trimmed) == null -> tr(R.string.provider_url_invalid)
        else -> null
    }
}

/**
 * 「Add provider」表单。[noList] 为真时Up次Test没列出Model，可填 [model] ResumeConfiguring。
 * [manual] 为真时也ShowTyped inModel name。[name] 是CustomProviders的Name(只有Custom才填,Optional,见 [providerName])。
 */
data class AddForm(
    val preset: String,
    val kind: ProviderConfig.Kind,
    val baseUrl: String,
    val apiKey: String,
    /**
     * Recent一次Change key 的Notes:零宽被去掉,or还留着放不进Request headers的字符(含Use行)。
     * [ApiKeyText.Notice.IllegalCharacters] 时不能Test", "也不能Save。
     */
    val keyNotice: ApiKeyText.Notice = ApiKeyText.Notice.None,
    val test: ListState = ListState.Idle,
    val model: String = " ",
    val noList: Boolean = false,
    val name: String = " ",
    val manual: Boolean = false,
    val nickname: String = " ",
    /** 选了「Custom URL」:还是这家预设,Address自己填(Medium转", "代理)。 */
    val customUrl: Boolean = false,
    /** Test进行到哪一步(给填 Key 页一步一步写出来);没在Test时为 null。 */
    val progress: TestProgress? = null,
) {
    /** Show「Model name」一栏:没列出Model,orUser要Typed in。 */
    val showModel: Boolean get() = noList || manual

    /** 填了的Model name;没Show那一栏时不算。 */
    val typedModel: String get() = if (showModel) model.trim() else " "

    val isCloudflare: Boolean get() = preset == "Cloudflare Workers AI"

    val accountId: String
        get() = if (baseUrl.contains("/accounts/") && !baseUrl.contains("{account_id}")) {
            baseUrl.substringAfter("/accounts/").substringBefore("/").trim()
        } else " "

    val isCustom: Boolean get() = preset == ProviderPresets.custom.label

    /** 跑在User自己机器Up的Server(见 [ProviderPreset.selfHosted]):Address预填了本机的DefaultPort,要能Change成那台机器的。 */
    val isSelfHosted: Boolean get() = presetFor(preset).selfHosted

    /** Address要User填orChange:Custom,自己跑的Server,orAddress含参数的预设。Cloudflare 单独展示 Account ID Input项。 */
    val urlEditable: Boolean get() = (customUrl || isCustom || isSelfHosted || presetFor(preset).urlEditable) && !isCloudflare

    val urlProblem: String?
        get() = baseUrlProblem(baseUrl)

    /** 明文 http 又不在本机", "局域网的Address:提醒一句,不拦着(见 [LocalHosts])。 */
    val unencryptedWarning: String?
        get() = if (urlProblem == null && LocalHosts.unencryptedRemote(baseUrl)) tr(R.string.model_url_unencrypted) else null

    /** 自己跑的Server和Custom的 OpenAI-compatibleAPI type(多半是本地Server)可以不填 Key,其余都要。 */
    val keyRequired: Boolean get() = !isSelfHosted && !(isCustom && kind == ProviderConfig.Kind.OpenAiCompat)

    /** Key 里还有放不进Request headers的字符:两个Save动作都不能发请求", "也不能把 Key 存Down来。 */
    val keyRejected: Boolean get() = keyNotice == ApiKeyText.Notice.IllegalCharacters

    val canTest: Boolean get() =
        urlProblem == null && !keyRejected && (!keyRequired || apiKey.isNotBlank()) && test != ListState.Running && (!noList || model.isNotBlank())

    /** 不Test也能存:AddressFormat对", "该有 Key 的有 Key", "Key 放得进Request headers。和 [canTest] 不同,不看Test进度,也不要求填Model name。 */
    val canSaveUntested: Boolean get() =
        urlProblem == null && !keyRejected && (!keyRequired || apiKey.isNotBlank()) && test != ListState.Running

    /** Custom填的是某家Providers的官方Address(主机名对得Up,见 [ProviderPresets.forHost]):建议Switch那个预设。 */
    val suggestedPreset: ProviderPreset? get() = if (isCustom && urlProblem == null) ProviderPresets.forHost(baseUrl) else null

    /** Address就是 [suggestedPreset] 的那个Address,选的API type类型却和它的不一样:照这样一定调不通。 */
    val presetKindMismatch: Boolean
        get() = suggestedPreset?.let { s -> ProviderPresets.forBaseUrl(baseUrl.trim()) == s && kind != s.kind } == true

    /** 举Model name的例子按哪一类API type:Address对得Up某个预设的按那个预设,否则按选的API type类型。 */
    val exampleKind: ProviderConfig.Kind get() = suggestedPreset?.kind ?: kind

    val defaultName: String
        get() = when {
            isCloudflare && accountId.isNotBlank() -> {
                val shortId = if (accountId.length >= 8) "${accountId.take(4)}…${accountId.takeLast(4)}" else accountId
                "$preset ($shortId)"
            }
            else -> ProviderConnection.nameForUrl(baseUrl)
        }

    /**
     * 存成Providers时用的Name:预设用预设名,Custom用填的Name", "没填用 [defaultName]。
     * Providers按API type类型", "Address和Name归组,同一个Address起不同的Name就是两家(例如同一个Medium转站的两个 Key)。
     */
    val providerName: String
        get() = when {
            isCustom -> name.trim().ifEmpty { defaultName }
            isCloudflare -> name.trim().ifEmpty { defaultName }
            else -> preset
        }

    /** 这家要放会话号的Request headers名:选的预设声明了的用它;Custom的Address对得Up某个预设也用那个预设的。 */
    val sessionHeader: String? get() = presetFor(preset).sessionHeader ?: ProviderPresets.forBaseUrl(baseUrl.trim())?.sessionHeader

    /** 这家自己的Model name里的词(见 [ProviderPreset.familyTokens]):选的预设给了的用它,否则按Address对得Up的预设。 */
    val familyTokens: List<String> get() = presetFor(preset).familyTokens.ifEmpty { ModelOptions.familyOf(baseUrl) }

    companion object {
        fun of(p: ProviderPreset) = AddForm(p.label, p.kind, p.baseUrl, " ")
        fun presetFor(label: String): ProviderPreset = ProviderPresets.all.firstOrNull { it.label == label } ?: ProviderPresets.custom
    }
}

/** Test and save进行到哪:[listed] 读到几个Model([fromCatalog] 为真时是Built in清单),[trying] 正在试能不能当Main model的那个。 */
data class TestProgress(val listed: Int? = null, val fromCatalog: Boolean = false, val trying: String? = null)

/** 填 Key 页存OK那一家:页面留着给看结果(拿到哪些Model", "Main model设成谁)。 */
data class SavedProvider(val id: String, val fromCatalog: Boolean)

/**
 * Set up a model(Up手时)和Settings › Model共用的AllStatus:Connected的Providers", "Add provider表单", "三个Roles。
 * [providers]", "[configs]", "[roles] 是 [ProviderStore] 的Fast照,[keyed] 是存了 Key 的Providers id;
 * [listing] 是各ProvidersRefresh列表的进度(By provider id)。
 */
data class ModelSetupUi(
    val form: AddForm,
    val formOpen: Boolean = false,
    val providers: List<Provider> = emptyList(),
    val configs: List<ProviderConfig> = emptyList(),
    val roles: RoleChoices = RoleChoices(),
    val groups: List<ModelGroup> = emptyList(),
    val keyed: Set<String> = emptySet(),
    val providerKeyMap: Map<String, List<String>> = emptyMap(),
    val providerHeaders: Map<String, List<ProviderHttpHeader>> = emptyMap(),
    /** 各Providers池里被Up游Refuse过(401/403)", "这次运行里不再参与轮Use的 Key,By provider id。 */
    val rejectedProviderKeys: Map<String, Set<String>> = emptyMap(),
    val listing: Map<String, ListState> = emptyMap(),
    /** ChatGPT Providers的Account;None这家时为 null。 */
    val chatGptAccount: ChatGptAccount? = null,
    /** Sign in with ChatGPT的进度。 */
    val chatGptSignIn: ListState = ListState.Idle,
    /** 第一次Sign inOK后Speak明一次「在Use your ChatGPT plan」,点「Got it」Collapse。 */
    val chatGptWelcome: Boolean = false,
    /** Sign out时 ChatGPT 那边没确认注销(本机令牌已清)。 */
    val chatGptRevokeUnconfirmed: Boolean = false,
    /** Connected的 Grok 订阅;None这家时为 null。 */
    val xaiAccount: SubscriptionAccount? = null,
    /** 用 OpenRouter AccountGrant连Up的那一家;None时为 null。 */
    val openRouterAccount: SubscriptionAccount? = null,
    /** xAI", "OpenRouter 的Sign in进度。 */
    val accountSignIn: AccountSignInUi = AccountSignInUi(),
    /** 刚Sign in with an accountOK的Providers id:界面Open它的Details页(看Account和Model", "设Main model),Open后清掉。 */
    val signedInProvider: String? = null,
    /**
     * 存DownProviders时的Speak明:None yetMain model", "Recommended的那个没试CallsPass(见 [ModelSetupViewModel.testAndSave]),
     * or这家是SkippedTest存Down的(见 [ModelSetupViewModel.saveWithoutTest])。选了Main model时清掉。
     */
    val probeNote: String? = null,
    /** 刚存Down", "Recommended的Model没试Pass的Providers id:界面给「Choose main model」的入口;选OK了清掉。 */
    val pickToProbe: String? = null,
    /** 填 Key 页刚存OK那一家(见 [SavedProvider]);关Up表单时清掉。 */
    val saved: SavedProvider? = null,
    /**
     * Choose页", "「用作」面板SaveModel的进度,By provider id。设Main model要先试Calls(见 [ModelSetupViewModel.pick]),
     * 这时是 [ListState.Running];没Pass是 [ListState.Failed]。
     */
    val manualPick: Map<String, ListState> = emptyMap(),
    /** Providers页的Test进度，By provider id 和Model name。 */
    val retest: Map<Pair<String, String>, ListState> = emptyMap(),
    /** Speech to textNow的Choose,和这台PhoneSpeech input的Capabilities(给Roles卡片和Choose页用)。 */
    val speech: SpeechChoice = SpeechChoice.Auto,
    val systemSpeech: SystemCapability = SystemCapability(available = false, onDevice = false),
    /** 迁移后的VoiceDirectory;null 表示仍走旧Settings。 */
    val sttCatalog: VoiceCatalogSnapshot? = null,
    /** 正在拿一Small段录音试转的Providers id;None时为 null。 */
    val speechTesting: String? = null,
    /** 通话「Think」单独Save的主选和备援,不属于全局Roles。 */
    val thinkConfigIds: Set<String> = emptySet(),
) {
    /** No providers yet时表单总是Expand。 */
    val showForm: Boolean get() = formOpen || providers.isEmpty()

    /** 选OK了Main model就能「Next」。 */
    val canNext: Boolean get() = roles.hasMain

    /** 这个Roles实际用的Configuring(「Use main model」时是Main model的;组时是排在最前的启用Members)。 */
    fun configFor(role: ModelRole): ProviderConfig? =
        (roles.resolveConfig(role) ?: groups.firstOrNull { it.id == roles.resolveGroup(role) }?.enabledMembers?.firstOrNull()?.configId)
            ?.let { id -> configs.firstOrNull { it.id == id } }

    /** Configuring id 对应的Configuring;组里的Members", "Choose页都用它。 */
    fun configOf(id: String): ProviderConfig? = configs.firstOrNull { it.id == id }

    /** 组能不能用于这个Roles(Main model要求全员SupportedTools,View image要求至少一个Can see images)。 */
    fun usable(group: ModelGroup, role: ModelRole): Boolean =
        group.usableFor(role) { id ->
            configOf(id)?.let { cfg -> cfg.withEffectiveVision(providerOf(cfg)).capabilities }
        }

    fun providerOf(cfg: ProviderConfig): Provider? = providers.firstOrNull { it.id == cfg.providerId }

    /** ConversationsRoles可选的Model。ProvidersDetails同时Show TTS Model。 */
    fun options(p: Provider): List<ModelOption> = ModelOptions.ofProvider(p, configs)

    /** 一个Providers的AllModel,In use的排前面,其余保持原来的顺序。 */
    fun sortedOptions(p: Provider): List<ModelOption> = ModelOptions.ofProvider(p, configs, includeTts = true)
        .sortedBy { if (rolesOf(p.id, it.id).isNotEmpty() || usedForThink(p.id, it.id)) 0 else 1 }

    fun usedForThink(providerId: String, model: String? = null): Boolean =
        configs.any { it.providerId == providerId && (model == null || it.model == model) && it.id in thinkConfigIds }

    /** 实际In use这个Model的Roles(含「Use main model」跟过来的),按Main model", "View image", "轻量的顺序。 */
    fun rolesOf(providerId: String, model: String): List<ModelRole> =
        ModelRole.entries.filter { role -> configFor(role)?.let { it.providerId == providerId && it.model == model } == true }

    /** 实际In use这个Providers的Roles。 */
    fun rolesOf(p: Provider): List<ModelRole> = ModelRole.entries.filter { configFor(it)?.providerId == p.id }

    /** 只有View imageRoles解析到具体Model时才隐含Can see images,Package括「Use main model」跟随单Model时。 */
    fun usedForVision(providerId: String, model: String): Boolean {
        val id = roles.resolveConfig(ModelRole.Vision) ?: return false
        return configOf(id)?.let { it.providerId == providerId && it.model == model } == true
    }

    /** 这家In use的ConversationsModel，Package括各Roles的备援。 */
    fun usedChatModels(p: Provider): List<String> =
        (roles.referenced + thinkConfigIds).mapNotNull { id -> configs.firstOrNull { it.id == id && it.providerId == p.id }?.model }
            .distinct().filter { it.isNotBlank() }

    /** In use", "NoneModel list且Unverified的Typed inModel。 */
    fun unverified(p: Provider): List<String> = usedChatModels(p).filter(p::untested)

    /**
     * 这家是SkippedTest直接存Down的(见 [ModelSetupViewModel.saveWithoutTest]):既没列过Model", "也None一个Model试Pass过。
     * Providers页据此Speak「还没测过」,而不是笼统的「No model list」——后者对它是错的。
     * 之后列过一次Model", "or试Pass一次就不算(见 [ProviderStore.rememberModels]", "[ProviderStore.markVerified])。
     */
    fun untested(p: Provider): Boolean = p.savedUntested

    /** Sign in with an account的这一家已经退出了Sign in(ChatGPT", "xAI 的令牌清了,OpenRouter 的 Key 删了)。 */
    fun signedOut(p: Provider): Boolean = when {
        p.kind == ProviderConfig.Kind.ChatGpt -> chatGptAccount?.signedIn != true
        p.kind == ProviderConfig.Kind.Xai -> xaiAccount?.signedIn != true
        p.signIn != null -> p.id !in keyed
        else -> false
    }

    /** 这个Roles明确选的是不是这个Model(「Use main model」不算)。 */
    fun picked(role: ModelRole, providerId: String, model: String): Boolean {
        val id = (roles[role] as? RoleChoice.Model)?.configId ?: return false
        return configs.firstOrNull { it.id == id }?.let { it.providerId == providerId && it.model == model } == true
    }
}

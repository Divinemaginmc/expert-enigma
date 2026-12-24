package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.settings.ChatGptSignIns
import com.wangzan101.vexia_zovex.settings.ProviderPresets
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.SignInTarget
import com.wangzan101.vexia_zovex.settings.accountSession
import com.wangzan101.vexia_zovex.settings.chatGptProvider
import com.wangzan101.vexia_zovex.settings.chatGptSession
import com.wangzan101.vexia_zovex.settings.hasKey
import com.wangzan101.vexia_zovex.settings.openRouterAccount
import com.wangzan101.vexia_zovex.settings.providerKeys
import com.wangzan101.vexia_zovex.settings.providerHeaders
import com.wangzan101.vexia_zovex.settings.rejectedProviderKeys
import com.wangzan101.vexia_zovex.settings.xaiProvider
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import com.wangzan101.vexia_zovex.voice.SpeechSettings
import com.wangzan101.vexia_zovex.voice.SystemCapability
import com.wangzan101.vexia_zovex.voice.model.SttSelectionController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Set up a model的Status与动作。Add provider时「Test and save」列出Model就存Down这家;None yetMain model时再让Recommended的一个试Calls,通了才当Main model。
 * Change了Providers", "Addressor Key,Running的Test作废。Roles:从所有ConnectedProviders记住的Model里选;Main model要先试CallsPass
 * (试Pass过的不再试),View image", "轻量", "备援选Medium即Worked;View image还可以「Use main model」「None」,轻量可以「Use main model」。
 * 首次Up手和Settings › Model共用。
 */
class ModelSetupViewModel(
    internal val store: ProviderStore,
    internal val scope: CoroutineScope,
    internal val io: CoroutineDispatcher = Dispatchers.IO,
    internal val browser: SignInBrowser? = null,
    /** Sign in跑在哪:界面给的是 App 那一份(退到Background", "界面重建都不断,期间开前台Server);Test里就用 [scope]。 */
    internal val signIns: ChatGptSignIns = ChatGptSignIns(scope),
    /** Speech to text的Choose;Test和Up手流程不传,卡片就不出现。 */
    internal val speech: SpeechSettings? = null,
    internal val systemSpeech: () -> SystemCapability = { SystemCapability(available = false, onDevice = false) },
    internal val stt: SttSelectionController? = null,
    /** 统一VoiceDirectory的Account管理:DeleteProviders时一并清掉依赖它的Speech models;Test和Up手流程可不传。 */
    internal val voiceAccounts: com.wangzan101.vexia_zovex.voice.model.VoiceAccountManager? = null,
) {
    internal val _state = MutableStateFlow(snapshot(ModelSetupUi(AddForm.of(ProviderPresets.all.first()))))
    val state: StateFlow<ModelSetupUi> = _state.asStateFlow()

    internal val _speechProbe = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Providers id -> 选它的Speech models时试转没Pass的原因(用现有的Speak法);选通了or重New选时清掉。 */
    val speechProbe: StateFlow<Map<String, String>> = _speechProbe.asStateFlow()

    internal var testJob: Job? = null
    internal val refreshJobs = mutableMapOf<String, Job>()

    init {
        // 别处(Developer options等)Change了存储时跟着Update
        scope.launch { merge(store.providers, store.configs, store.roles, store.groups, store.rejectedProviderKeys).collect { sync() } }
        speech?.let { s -> scope.launch { s.choice.collect { sync() } } }
        stt?.let { controller -> scope.launch { controller.catalog.state.collect { sync() } } }
        voiceAccounts?.let { accounts -> scope.launch { accounts.catalogState.collect { sync() } } }
        // Sign in在别处Until(NotificationsUpCancel了)or界面重建前就From了:跟着它的进度
        scope.launch {
            signIns.running.collect { running ->
                val prompt = signIns.devicePrompt
                val target = signIns.target
                _state.update {
                    when {
                        running && target == SignInTarget.ChatGpt && it.chatGptSignIn == ListState.Idle ->
                            it.copy(chatGptSignIn = ListState.Running)
                        !running && it.chatGptSignIn == ListState.Running -> snapshot(it.copy(chatGptSignIn = ListState.Idle))
                        running && AccountProvider.of(target) != null -> it.copy(
                            accountSignIn = it.accountSignIn.copy(
                                provider = AccountProvider.of(target),
                                running = true,
                                userCode = prompt?.userCode ?: it.accountSignIn.userCode,
                                openUrl = prompt?.openUrl ?: it.accountSignIn.openUrl,
                                expiresAtMs = prompt?.expiresAtMs ?: it.accountSignIn.expiresAtMs,
                            ),
                        )
                        !running && it.accountSignIn.running -> snapshot(it.copy(accountSignIn = AccountSignInUi()))
                        else -> it
                    }
                }
            }
        }
        // Device码的短码可能在界面重建之后才来
        scope.launch {
            signIns.device.collect { prompt ->
                if (prompt == null) return@collect
                val provider = AccountProvider.of(signIns.target) ?: return@collect
                _state.update {
                    it.copy(accountSignIn = it.accountSignIn.copy(
                        provider = provider, running = true,
                        userCode = prompt.userCode, openUrl = prompt.openUrl, expiresAtMs = prompt.expiresAtMs,
                    ))
                }
            }
        }
        // AccountSign in的结果交给Now这个界面(Sign in可能是重建前的那个界面From的)
        scope.launch {
            signIns.outcome.collect { o ->
                if (o == null) return@collect
                val provider = AccountProvider.of(o.target) ?: return@collect
                _state.update {
                    if (o.providerId != null) snapshot(it.copy(accountSignIn = AccountSignInUi(), formOpen = false, signedInProvider = o.providerId))
                    else it.copy(accountSignIn = AccountSignInUi(provider = provider, failure = o.failure))
                }
                signIns.consumeOutcome(o)
            }
        }
    }

    internal fun snapshot(ui: ModelSetupUi): ModelSetupUi {
        val providers = store.providers.value
        return ui.copy(
            providers = providers, configs = store.configs.value, roles = store.roles.value, groups = store.groups.value,
            thinkConfigIds = voiceAccounts?.catalogState?.value?.selections?.referencedProviderConfigIds().orEmpty(),
            keyed = providers.filter { store.hasKey(it.id) }.map { it.id }.toSet(),
            providerKeyMap = providers.associate { it.id to store.providerKeys(it.id) },
            providerHeaders = providers.associate { it.id to store.providerHeaders(it.id) },
            rejectedProviderKeys = store.rejectedProviderKeys.value,
            chatGptAccount = store.chatGptProvider()?.let { p ->
                store.chatGptSession(p.id).let { ChatGptAccount(it?.email.orEmpty(), it?.signedIn == true) }
            },
            xaiAccount = store.xaiProvider()?.let { p ->
                store.accountSession(p.id).let { SubscriptionAccount(it?.label.orEmpty(), it?.signedIn == true) }
            },
            openRouterAccount = store.openRouterAccount()?.let { p -> SubscriptionAccount(" ", store.hasKey(p.id)) },
            speech = speech?.choice?.value ?: SpeechChoice.Auto,
            systemSpeech = systemSpeech(),
            sttCatalog = stt?.takeIf { it.migrated }?.catalog?.state?.value,
        )
    }

    internal fun sync() = _state.update(::snapshot)

    // ---------- Add provider ----------

    /**
     * 试Calls的Conclusion:Pass", "[model] 没CallsTools", "Error([message] 是给人看的原因)。
     */
    internal sealed interface ProbeOutcome {
        data object Passed : ProbeOutcome
        data class NoToolCall(val model: String) : ProbeOutcome
        data class Failed(val message: String) : ProbeOutcome
    }

    companion object {
        /** User指定Model的试Calls最多等多久。 */
        const val PROBE_TIMEOUT_MS = 20_000L

        /** CustomProviders的Name最多几个字(Providers列表一行放得Down)。 */
        const val MAX_NAME = 32
    }
}

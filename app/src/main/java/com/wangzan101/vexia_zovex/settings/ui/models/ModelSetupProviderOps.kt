package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.core.model.ListFailure
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.ModelListResult
import com.wangzan101.vexia_zovex.settings.BaseUrlUpdate
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderHttpHeader
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.accountSession
import com.wangzan101.vexia_zovex.settings.addProviderKey
import com.wangzan101.vexia_zovex.settings.chatGptSession
import com.wangzan101.vexia_zovex.settings.configById
import com.wangzan101.vexia_zovex.settings.hasKey
import com.wangzan101.vexia_zovex.settings.listModels
import com.wangzan101.vexia_zovex.settings.rememberModels
import com.wangzan101.vexia_zovex.settings.reactivateProviderKeys
import com.wangzan101.vexia_zovex.settings.removeProvider
import com.wangzan101.vexia_zovex.settings.removeProviderKey
import com.wangzan101.vexia_zovex.settings.setProviderNickname
import com.wangzan101.vexia_zovex.settings.signOutAccount
import com.wangzan101.vexia_zovex.settings.signOutChatGpt
import com.wangzan101.vexia_zovex.settings.updateProviderBaseUrl
import com.wangzan101.vexia_zovex.settings.updateProviderKey
import com.wangzan101.vexia_zovex.settings.setProviderHeaders
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.chat.ui.isActive

// ModelSettings:Refresh列表", "Use Key", "Change备注与RemoveProviders
/** Change这家的备注(见 [com.wangzan101.vexia_zovex.settings.Provider.nickname]);空的就是去掉。 */
fun ModelSetupViewModel.renameProvider(providerId: String, nickname: String?) {
    store.setProviderNickname(providerId, nickname)
    sync()
}

fun ModelSetupViewModel.saveProviderHeaders(
    providerId: String, headers: List<ProviderHttpHeader>, onResult: (Boolean) -> Unit,
) {
    scope.launch {
        try {
            withContext(io) { store.setProviderHeaders(providerId, headers) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onResult(false)
            return@launch
        }
        refreshJobs.remove(providerId)?.cancel()
        _state.update { ui ->
            snapshot(ui.copy(
                listing = ui.listing - providerId,
                retest = ui.retest.filterKeys { it.first != providerId },
            ))
        }
        onResult(true)
    }
}

/** 就地修Change这家的Endpoint；ChangeOK后Cancel旧的列表请求并按NewAddress重New拉取。 */
fun ModelSetupViewModel.updateBaseUrl(providerId: String, baseUrl: String): BaseUrlUpdate {
    val result = store.updateProviderBaseUrl(providerId, baseUrl)
    if (result == BaseUrlUpdate.Updated) {
        refreshJobs.remove(providerId)?.cancel()
        sync()
        refresh(providerId)
    }
    return result
}

/** 重New列一次这个Providers的Model并Remember;Error时Remember原因。 */
fun ModelSetupViewModel.refresh(providerId: String) {
    val p = store.provider(providerId) ?: return
    if (refreshJobs[providerId]?.isActive == true) return
    _state.update { it.copy(listing = it.listing + (providerId to ListState.Running)) }
    refreshJobs[providerId] = scope.launch {
        val r = listSafely { store.listModels(p) }
        val models: List<ListedModel>? = when (r) {
            is ModelListResult.Ok -> r.models
            is ModelListResult.Failed -> if (r.reason == ListFailure.NotSupported) emptyList() else null
        }
        if (models != null) withContext(io) { store.rememberModels(p.id, models) }
        val after = if (r is ModelListResult.Failed && models == null) ListState.Failed(listMessage(r)) else ListState.Idle
        _state.update { snapshot(it.copy(listing = it.listing + (providerId to after))) }
    }
}

/** Choose页", "Providers页Open时:还没记住列表的Providers列一次。 */
fun ModelSetupViewModel.ensureListed() {
    _state.value.providers.filter { it.models == null && _state.value.listing[it.id] == null && listable(it) }.forEach { refresh(it.id) }
}

/** 退出了Sign in的列不了Model,等再Sign in。 */
internal fun ModelSetupViewModel.listable(p: Provider) = if (p.signIn != null) store.hasKey(p.id) else when (p.kind) {
    ProviderConfig.Kind.ChatGpt -> store.chatGptSession(p.id)?.signedIn == true
    ProviderConfig.Kind.Xai -> store.accountSession(p.id)?.signedIn == true
    else -> true
}

/**
 * Use Key,然后用New Key 重New列一次Model。零宽先去掉;Use行和其它放不进Request headers的字符不Save", "不列Model。
 */
fun ModelSetupViewModel.changeKey(providerId: String, apiKey: String) {
    val k = headerKey(apiKey) ?: return
    if (k.isEmpty()) return
    scope.launch {
        try {
            withContext(io) { store.updateProviderKey(providerId, k) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(listing = it.listing + (providerId to ListState.Failed(listFailureText(e)))) }
            return@launch
        }
        refreshJobs.remove(providerId)?.cancel()
        refresh(providerId)
        sync()
    }
}

fun ModelSetupViewModel.addProviderKey(providerId: String, apiKey: String) {
    val k = headerKey(apiKey) ?: return
    if (k.isEmpty()) return
    scope.launch {
        try {
            withContext(io) { store.addProviderKey(providerId, k) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(listing = it.listing + (providerId to ListState.Failed(listFailureText(e)))) }
            return@launch
        }
        refreshJobs.remove(providerId)?.cancel()
        refresh(providerId)
        sync()
    }
}

fun ModelSetupViewModel.removeProviderKey(providerId: String, keyToRemove: String) {
    scope.launch {
        try {
            withContext(io) { store.removeProviderKey(providerId, keyToRemove) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(listing = it.listing + (providerId to ListState.Failed(listFailureText(e)))) }
            return@launch
        }
        refreshJobs.remove(providerId)?.cancel()
        refresh(providerId)
        sync()
    }
}

/** 让这家被Up游Refuse过的 Key 重New参与轮Use:不马Up发请求,轮到它们时再试;池里的Status变了,界面跟着Update。 */
fun ModelSetupViewModel.reactivateProviderKeys(providerId: String) {
    store.reactivateProviderKeys(providerId)
    sync()
}

/** 删Providers前Preview它名Down的Speech modelsCapabilitiesQuoted;Delete面板靠它Speak清影响。 */
fun ModelSetupViewModel.providerVoiceUsage(providerId: String): List<com.wangzan101.vexia_zovex.voice.model.VoiceModelRef> =
    voiceAccounts?.providerVoiceUsage(providerId) ?: emptyList()

/** 删掉Providers和它的 Key;用着它的Roles退回Default,依赖它的Speech models一并清掉。 */
fun ModelSetupViewModel.removeProvider(providerId: String) {
    scope.launch {
        withContext(io) {
            // ChatGPT 的先在Server端注销Sign in,再删
            when (store.provider(providerId)?.kind) {
                ProviderConfig.Kind.ChatGpt -> store.signOutChatGpt(providerId)
                ProviderConfig.Kind.Xai -> store.signOutAccount(providerId)
                else -> Unit
            }
            // OpenRouter Grant来的 Key 随Providers一起删;OpenRouter 那边的 Key 要User自己到 Keys 页面删
            store.removeProvider(providerId)
            voiceAccounts?.deleteProviderWithVoiceUsage(providerId) { store.configById(it) != null }
        }
        _state.update { snapshot(it.copy(listing = it.listing - providerId)) }
    }
}

package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.ApiKeyText
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.KeyPoolManager
import com.wangzan101.vexia_zovex.core.model.ListFailure
import com.wangzan101.vexia_zovex.core.model.ModelEndpoint
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelListResult
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.ModelOptions
import com.wangzan101.vexia_zovex.settings.ProbeResult
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderPresets
import com.wangzan101.vexia_zovex.settings.connect
import com.wangzan101.vexia_zovex.settings.isMainModel
import com.wangzan101.vexia_zovex.settings.listModels
import com.wangzan101.vexia_zovex.settings.markTyped
import com.wangzan101.vexia_zovex.settings.markVerified
import com.wangzan101.vexia_zovex.settings.probe
import com.wangzan101.vexia_zovex.settings.providerKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupViewModel.ProbeOutcome
import com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupViewModel.Companion.PROBE_TIMEOUT_MS
import com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupViewModel.Companion.MAX_NAME

// ModelSettings:Add provider表单", "TestSave与Model探测
fun ModelSetupViewModel.openForm() = _state.update { it.copy(formOpen = true) }

fun ModelSetupViewModel.closeForm() {
    testJob?.cancel()
    _state.update { it.copy(formOpen = false, saved = null, form = AddForm.of(ProviderPresets.all.first())) }
}

/** 「Custom URL」:还是这家,Address从Current的Change起(Medium转", "代理)。 */
fun ModelSetupViewModel.useCustomUrl() = edit { it.copy(customUrl = true, noList = false) }

fun ModelSetupViewModel.selectPreset(label: String) {
    val p = AddForm.presetFor(label)
    if (p.label == _state.value.form.preset && !_state.value.form.customUrl) return
    val form = _state.value.form
    edit { AddForm.of(p).copy(apiKey = form.apiKey, keyNotice = form.keyNotice) }
}

// Use了API type类型orAddress,Up次「没列出Model」就不作数了,要重New列
fun ModelSetupViewModel.setKind(kind: ProviderConfig.Kind) = edit { it.copy(kind = kind, noList = false) }

fun ModelSetupViewModel.setBaseUrl(url: String) = edit { it.copy(baseUrl = url, noList = false) }

fun ModelSetupViewModel.setAccountId(input: String) {
    val trimmed = input.trim()
    val accountId = when {
        trimmed.contains("/accounts/") -> trimmed.substringAfter("/accounts/").substringBefore("/").trim()
        trimmed.contains("dash.cloudflare.com/") -> trimmed.substringAfter("dash.cloudflare.com/").substringBefore("/").trim()
        else -> trimmed
    }
    val newUrl = if (accountId.isBlank()) {
        "https://api.cloudflare.com/client/v4/accounts/{account_id}/ai/v1"
    } else {
        "https://api.cloudflare.com/client/v4/accounts/$accountId/ai/v1"
    }
    setBaseUrl(newUrl)
}

/** Pasteor逐字Change key:去掉零宽;Use行和其它放不进Request headers的字符原样留Down并立刻标出来。 */
fun ModelSetupViewModel.setApiKey(key: String) {
    val accepted = ApiKeyText.accept(key)
    edit { it.copy(apiKey = accepted.text, keyNotice = accepted.notice) }
}

fun ModelSetupViewModel.setModel(model: String) = edit { it.copy(model = model) }

/** 「Enter a model name yourself」:Open时ShowModel name一栏;Collapse时清掉填的(没列出Model时那一栏一直在)。 */
fun ModelSetupViewModel.setManual(on: Boolean) = edit { it.copy(manual = on, model = if (on || it.noList) it.model else " ") }

// 按字符(码点)截,不把 emoji 截成半个
fun ModelSetupViewModel.setName(name: String) = edit {
    val n = name.codePointCount(0, name.length)
    it.copy(name = if (n <= MAX_NAME) name else name.substring(0, name.offsetByCodePoints(0, MAX_NAME)))
}

fun ModelSetupViewModel.setNickname(nickname: String) = edit { it.copy(nickname = nicknameInput(nickname)) }

/** Input备注时按字符(码点)截到 [Provider.MAX_NICKNAME];首尾空白存的时候才去(见 [Provider.cleanNickname])。 */
internal fun nicknameInput(text: String): String {
    val n = text.codePointCount(0, text.length)
    return if (n <= Provider.MAX_NICKNAME) text else text.substring(0, text.offsetByCodePoints(0, Provider.MAX_NICKNAME))
}

/** Connection信息变了:Running的Test和Up次的Error原因作废。 */
internal fun ModelSetupViewModel.edit(change: (AddForm) -> AddForm) {
    testJob?.cancel()
    _state.update { it.copy(form = change(it.form).copy(test = ListState.Idle)) }
}

/**
 * Test and save:列得出Model就存Down这家Providers和列表。列不出(不提供列表", "列表API type报错", "列表是空的)时:
 * 没填Model name就请UserTyped in;Typed in了的就试Calls填的那一个,通了照样存Down(没PassSpeak原因", "不存),也可以 [saveWithoutTest] 先存Down。
 * 已经有Main model时只列Model", "不发Conversations请求。None yetMain model时(首次Up手", "第一家)挑一个候选:Typed in了Model name的用它,
 * 否则按 [ModelOptions.defaultMain],再不行用第一个ConversationsModel(标为 TTS 的不算);让它Calls一次Tools(见 [verifyMain]),
 * 通了当Main model;没PassProviders照样存Down", "不定Main model,Speak明原因并给「Choose main model」的入口([ModelSetupUi.pickToProbe])。
 */
fun ModelSetupViewModel.testAndSave(stay: Boolean = false) {
    val f = _state.value.form
    if (!f.canTest) return
    val key = headerKey(f.apiKey) ?: return rejectKey()
    testJob?.cancel()
    _state.update { it.copy(form = it.form.copy(test = ListState.Running, progress = null), probeNote = null, pickToProbe = null) }
    testJob = scope.launch {
        val baseUrl = Provider.cleanBaseUrl(f.baseUrl) ?: f.baseUrl.trim()
        val typed = f.typedModel
        val listed = listSafely { store.listModels(f.kind, baseUrl, key.ifEmpty { null }, f.sessionHeader) }
        val models = (listed as? ModelListResult.Ok)?.models.orEmpty()
        val fromCatalog = (listed as? ModelListResult.Ok)?.fromCatalog == true
        if (models.isNotEmpty()) progress { TestProgress(listed = models.size, fromCatalog = fromCatalog) }
        // 列不出Model:不提供列表", "列表API type报错", "列出来是空的,一视同仁。Typed in了Model name的不卡在列表Up,
        // 直接试Calls填的这一个,通了照样存Down(任何ProvidersCouldn’t list models都能手动加);没填的停在这里请UserTyped in
        var typedProbe: ProbeOutcome? = null
        if (models.isEmpty()) {
            if (typed.isEmpty()) {
                _state.update {
                    it.copy(form = if (listed is ModelListResult.Failed && listed.reason != ListFailure.NotSupported) {
                        it.form.copy(test = ListState.Failed(listMessage(listed)), manual = true)
                    } else it.form.copy(test = ListState.Idle, noList = true))
                }
                return@launch
            }
            val caps = ProviderPresets.forBaseUrl(baseUrl)?.capabilities ?: AddForm.presetFor(f.preset).capabilities
            val outcome = probeModel(f.kind, baseUrl, key.ifEmpty { null }, f.sessionHeader, typed, null, caps, f.exampleKind)
            if (outcome is ProbeOutcome.Failed) {
                _state.update { it.copy(form = it.form.copy(test = ListState.Failed(outcome.message))) }
                return@launch
            }
            typedProbe = outcome
        }
        val saved = try {
            withContext(io) {
                store.connect(
                    f.providerName, f.kind, baseUrl, key, models, f.sessionHeader,
                    verified = setOfNotNull(typed.takeIf { typedProbe != null }),
                    typed = setOfNotNull(typed.takeIf { it.isNotEmpty() && models.none { model -> model.id == it } }),
                    nickname = f.nickname,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(form = it.form.copy(test = ListState.Failed(listFailureText(e)))) }
            return@launch
        }
        var note: String? = null
        if (!store.roles.value.hasMain && typedProbe != null) {
            // 列不出Model时Typed in的那个刚试过:会CallsTools就当Main model,不再试第二次
            if (typedProbe == ProbeOutcome.Passed) {
                val options = ModelOptions.ofProvider(saved, store.list())
                withContext(io) { store.provider(saved.id)?.let { use(ModelRole.Main, it, typed, options) } }
            } else {
                note = tr(R.string.model_saved_no_main, tr(R.string.model_probe_no_tools_pick, typed))
            }
        } else if (!store.roles.value.hasMain) {
            val options = ModelOptions.ofProvider(saved, store.list())
            // Typed in的是列表里写明 Vexia Zovex 调不了的(不在 options 里)就不试它
            val candidate = typed.takeIf { t -> t.isNotBlank() && (models.none { it.id == t } || options.any { it.id == t }) }
                ?: ModelOptions.defaultMain(options, f.familyTokens) ?: options.firstOrNull()?.id
            if (candidate != null) {
                progress { it?.copy(trying = candidate) ?: TestProgress(trying = candidate) }
                val problem = verifyMain(saved, candidate)
                if (problem == null) {
                    withContext(io) { store.provider(saved.id)?.let { use(ModelRole.Main, it, candidate, options) } }
                } else {
                    note = tr(R.string.model_saved_no_main, problem)
                }
            }
        }
        _state.update {
            snapshot(it.copy(
                // 填 Key 页留着,给看存Down了哪些Model;别处照旧Collapse表单
                form = if (stay) it.form.copy(test = ListState.Idle, progress = null) else AddForm.of(ProviderPresets.all.first()),
                formOpen = stay, saved = if (stay) SavedProvider(saved.id, fromCatalog) else null,
                probeNote = note, pickToProbe = saved.id.takeIf { note != null },
            ))
        }
    }
}

private fun ModelSetupViewModel.progress(change: (TestProgress?) -> TestProgress) =
    _state.update { it.copy(form = it.form.copy(progress = change(it.form.progress))) }

/**
 * 不Test,直接Save:只按填的API type类型", "Address和 Key 存Down这家Providers,不列Model", "不试Calls(见 [AddForm.canSaveUntested])。
 * 存Down的这家带着 [Provider.savedUntested]，Providers页提供RefreshDirectory的入口。
 *
 * Typed in了Model name([AddForm.typedModel])时,只把它记为Typed in——列表里None它", "or这家列不出Model,Refresh列表也不会丢。
 *
 * 列表参数给的是空列表(「列过但一个也None」)而不是 null:这样「没列出Model」这件事和 [Provider.savedUntested]
 * 一起把两种情形分清楚了——真的None列表,还是这次没去列。
 */
fun ModelSetupViewModel.saveWithoutTest() {
    val f = _state.value.form
    if (!f.canSaveUntested) return
    val key = headerKey(f.apiKey) ?: return rejectKey()
    testJob?.cancel()
    _state.update { it.copy(form = it.form.copy(test = ListState.Running, progress = null), probeNote = null, pickToProbe = null) }
    testJob = scope.launch {
        val baseUrl = Provider.cleanBaseUrl(f.baseUrl) ?: f.baseUrl.trim()
        val typed = f.typedModel
        try {
            withContext(io) {
                store.connect(
                    f.providerName, f.kind, baseUrl, key.ifEmpty { null }, emptyList(), f.sessionHeader, untested = true,
                    nickname = f.nickname,
                ).also { p -> if (typed.isNotEmpty()) store.markTyped(p.id, typed) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(form = it.form.copy(test = ListState.Failed(listFailureText(e)))) }
            return@launch
        }
        _state.update {
            snapshot(it.copy(
                form = AddForm.of(ProviderPresets.all.first()), formOpen = false,
                probeNote = tr(R.string.model_saved_untested, f.providerName),
            ))
        }
    }
}

/**
 * 拿去放进Request headers的 Key:再收一次(零宽去掉),首尾空白去掉。Use行算放不进头。
 * 还含有放不进头的字符时为 null,Calls方不能发请求", "也不能Save。
 */
internal fun ModelSetupViewModel.headerKey(raw: String): String? {
    val accepted = ApiKeyText.accept(raw)
    if (accepted.notice == ApiKeyText.Notice.IllegalCharacters) return null
    val key = accepted.text.trim()
    if (key.isEmpty()) return " "
    val parsed = KeyPoolManager.shared.parseKeys(key)
    return if (parsed.isNotEmpty() && parsed.all { ApiKeyText.isHeaderLegal(it) }) key else null
}

/** 表单Up的 Key 放不进Request headers:标红,停在表单Up,不发请求。 */
internal fun ModelSetupViewModel.rejectKey() {
    _state.update { it.copy(form = it.form.copy(keyNotice = ApiKeyText.Notice.IllegalCharacters, test = ListState.Idle)) }
}

/** 列Model。头Value仍让 OkHttp 抛时收成Error结果,不让异常逃出协程把进程打掉。Messages里Don’t send头的原文。 */
internal suspend fun ModelSetupViewModel.listSafely(block: suspend () -> ModelListResult): ModelListResult = try {
    withContext(io) { block() }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    listFailure(e)
}

internal fun ModelSetupViewModel.listFailure(e: Exception): ModelListResult.Failed = when (e) {
    is ModelError.IllegalHeader, is IllegalArgumentException -> ModelListResult.Failed(ListFailure.IllegalKey)
    else -> ModelListResult.Failed(ListFailure.of(e), e.message.orEmpty())
}

internal fun ModelSetupViewModel.listMessage(r: ModelListResult.Failed): String = ModelsCopy.listFailure(r)

/** 列Model以外的Error给人看的一句。头Value不合法时不把异常原文(可能含 Key)露出去。 */
internal fun ModelSetupViewModel.listFailureText(e: Exception): String = when (e) {
    is ModelError.IllegalHeader, is IllegalArgumentException -> tr(R.string.model_key_illegal_chars)
    else -> e.message.orEmpty()
}

/**
 * 让 [model] Calls一次Tools,和真实任务走同一条建Model的路(Request headers", "会话号都一样):Key 不对", "少了Providers要的Request headers", "
 * Model name不对", "Model不会CallsTools,这里就露出来,不等到第一个任务。超过 [PROBE_TIMEOUT_MS] 没回算Error,Server端的报错原样带Up;
 * 找不到Model时Speak明是哪个，以及 [exampleKind] 这一类API type的Model name示例。
 */
internal suspend fun ModelSetupViewModel.probeModel(
    kind: ProviderConfig.Kind, baseUrl: String, key: String?, sessionHeader: String?,
    model: String, endpoint: ModelEndpoint?, caps: Capabilities, exampleKind: ProviderConfig.Kind,
    providerId: String = " ",
): ProbeOutcome {
    val result = try {
        withContext(io) {
            withTimeout(PROBE_TIMEOUT_MS) {
                store.probe(kind, baseUrl, key, sessionHeader, model, endpoint, caps, providerId)
            }
        }
    } catch (e: TimeoutCancellationException) {
        return ProbeOutcome.Failed(tr(R.string.model_probe_timeout, model, (PROBE_TIMEOUT_MS / 1000).toInt()))
    }
    return when (result) {
        ProbeResult.ToolCalled -> ProbeOutcome.Passed
        ProbeResult.NoToolCall -> ProbeOutcome.NoToolCall(model)
        is ProbeResult.Failed -> when (val e = result.error) {
            is ModelError.ModelNotAvailable -> {
                val detail = e.detail.ifEmpty { e.message.orEmpty() }
                ProbeOutcome.Failed(tr(R.string.model_probe_not_available, model, detail))
            }
            is ModelError.ToolsUnsupported -> ProbeOutcome.Failed(tr(R.string.model_probe_no_tools_pick, model))
            is ModelError.ModelNotFound -> ProbeOutcome.Failed(
                tr(R.string.model_probe_not_found, model, ModelSetupCopy.modelExample(exampleKind)),
            )
            // 代理那一段的问题:Speak是代理,不Speak成ModelorProviders不行
            is ModelError.Proxy -> ProbeOutcome.Failed(tr(R.string.model_probe_failed, model, proxyReason(e)))
            is ModelError.IllegalHeader -> ProbeOutcome.Failed(tr(R.string.model_key_illegal_chars))
            else -> ProbeOutcome.Failed(tr(R.string.model_probe_failed, model, e.message.orEmpty()))
        }
    }
}

/**
 * 已连Up的Providers里试Calls [model]:用存着的 Key", "Request headers,Capabilities按已有的Configuringor预设。
 */
internal suspend fun ModelSetupViewModel.probeSaved(p: Provider, model: String): ProbeOutcome {
    val stored = store.provider(p.id)
        ?: return ProbeOutcome.Failed(tr(R.string.model_probe_not_found, model, ModelSetupCopy.modelExample(p.kind)))
    val options = ModelOptions.ofProvider(stored, store.list())
    val caps = options.firstOrNull { it.id == model }?.capabilities ?: ModelOptions.baseOf(stored)
    val listed = stored.models?.firstOrNull { it.id == model }
    val example = ProviderPresets.forHost(stored.baseUrl)?.kind ?: stored.kind
    return probeModel(
        stored.kind, stored.baseUrl, store.providerKeys(p.id).firstOrNull(), stored.sessionHeader, model, listed?.endpoint, caps, example,
        providerId = stored.id,
    )
}

/**
 * 设Main model前的把关:让 [model] Calls一次Tools,只回话", "不CallsTools也算没Pass(Main model要会CallsTools)。
 * [Provider.verifiedModels] 只Speak明Reply过,不作为Skipped的依据;已经是Main model不再测。
 * Pass时记为核实过。Back没Pass的原因,Pass为 null。
 */
internal suspend fun ModelSetupViewModel.verifyMain(p: Provider, model: String): String? {
    // verifiedModels 只Speak明Reply过(转写", "NoneToolsReply也算),不能证明会CallsTools;只有已经是Main model的不再测
    if (store.isMainModel(p.id, model)) return null
    return when (val outcome = probeSaved(p, model)) {
        ProbeOutcome.Passed -> {
            withContext(io) { store.markVerified(p.id, model) }
            null
        }
        is ProbeOutcome.NoToolCall -> tr(R.string.model_probe_no_tools_pick, model)
        is ProbeOutcome.Failed -> outcome.message
    }
}

/**
 * Choose页里Typed in的Model name,View image", "轻量和备援也先试Calls这一个(Main model走 [verifyMain]):Typed in错了这里就露出来,不等到任务Error。
 * 只回话", "不CallsTools也算没Pass,View image例外(View image不靠Tools)。Pass(含只回话的View image)时记为核实过。Back没Pass的原因,Pass为 null。
 */
internal suspend fun ModelSetupViewModel.verifyTyped(p: Provider, model: String, role: ModelRole): String? =
    when (val outcome = probeSaved(p, model)) {
        ProbeOutcome.Passed -> {
            withContext(io) { store.markVerified(p.id, model) }
            null
        }
        is ProbeOutcome.NoToolCall -> if (role == ModelRole.Vision) {
            withContext(io) { store.markVerified(p.id, model) }
            null
        } else tr(R.string.model_probe_no_tools_pick, model)
        is ProbeOutcome.Failed -> outcome.message
    }

package com.wangzan101.vexia_zovex.mcp.ui

import com.wangzan101.vexia_zovex.core.cap.mcp.McpCatalog
import com.wangzan101.vexia_zovex.core.cap.mcp.McpPreset
import com.wangzan101.vexia_zovex.settings.McpServerConfig
import com.wangzan101.vexia_zovex.settings.McpServerStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Steer式接入的Connection阶段。Directory浏览与Connection编排的Status机,UI Read only这份Status", "不自行拼装 URL/header/argv。 */
sealed interface McpConnectStage {
    /** 正在浏览Directory(or未Open任何预设)。 */
    data object Browsing : McpConnectStage

    /** On某个预设:填字段 / Grant / 确认 stdio Package / WaitConnection。 */
    data class Form(
        val preset: McpPreset,
        val values: Map<String, String>,
        val secretValues: Map<String, String>,
        val connecting: Boolean,
        val needsPackageConsent: Boolean,
        val error: String?,
    ) : McpConnectStage

    /** ConnectionOK并启用;tools From真实ToolsDirectory。 */
    data class Connected(val config: McpServerConfig, val tools: List<String>) : McpConnectStage
}

/**
 * 把Directory预设编排成现有 [McpServerStore] 的Connection路径:填字段 →(必要时Grant/确认Package)→ Connection并ReadTools。
 * 秘密只经 store 的加密存储,不进这份Status之外的任何日志or普通Configuring。
 */
class McpConnectorState(
    private val store: McpServerStore,
    private val catalog: McpCatalog,
    private val scope: CoroutineScope,
) {
    private val _stage = MutableStateFlow<McpConnectStage>(McpConnectStage.Browsing)
    val stage: StateFlow<McpConnectStage> = _stage.asStateFlow()

    /** Running的Connection/Grant任务;Test用 join Wait落定,UI 用 [cancel] Medium止。 */
    internal var inFlight: Job? = null
        private set

    /** Open预设,只呈现该预设声明的字段;stdio 含Package且尚未确认时进入Unknown。Open again同一预设保留未Submit的非秘密草稿,秘密草稿丢弃。 */
    fun openPreset(id: String) {
        cancel()
        val preset = catalog.presets.find { it.id == id } ?: return
        val needsConsent = preset.packageSpec?.let { !store.packageAccepted(it) } == true
        val existing = _stage.value as? McpConnectStage.Form
        val savedValues = store.servers.value.firstOrNull { it.presetId == id }?.fieldValues.orEmpty()
        _stage.value = if (existing?.preset?.id == id) {
            existing.copy(connecting = false, error = null, needsPackageConsent = needsConsent, secretValues = emptyMap())
        } else {
            McpConnectStage.Form(
                preset = preset,
                values = savedValues,
                secretValues = emptyMap(),
                connecting = false,
                needsPackageConsent = needsConsent,
                error = null,
            )
        }
    }

    /** Update字段:秘密字段与普通字段分开存放,秘密永不进入普通Configuring。 */
    fun updateField(id: String, value: String) {
        val form = _stage.value as? McpConnectStage.Form ?: return
        val isSecret = form.preset.fields.any { it.id == id && it.secret }
        _stage.value = if (isSecret) {
            form.copy(secretValues = form.secretValues + (id to value), error = null)
        } else {
            form.copy(values = form.values + (id to value), error = null)
        }
    }

    /** 确认 stdio Package(名 + 精确Versions + Source)后ResumeConnection。 */
    fun confirmPackage() {
        val form = _stage.value as? McpConnectStage.Form ?: return
        form.preset.packageSpec?.let { store.acceptPackage(it) }
        _stage.value = form.copy(needsPackageConsent = false, error = null)
        connect()
    }

    /** None认证 / API key / stdio(已确认Package)的Connection入口。OAuth 用 [authorize]。 */
    fun connect() {
        val form = _stage.value as? McpConnectStage.Form ?: return
        val preset = form.preset
        val spec = preset.packageSpec
        if (spec != null && !store.packageAccepted(spec)) {
            _stage.value = form.copy(needsPackageConsent = true, error = null)
            return
        }
        launch(form) {
            store.connectPreset(preset.id, form.values, form.secretValues).fold(
                onSuccess = { result ->
                    val saved = store.servers.value.firstOrNull { it.presetId == preset.id }
                    if (saved != null) {
                        McpConnectStage.Connected(saved, result.tools)
                    } else {
                        store.presetConfig(preset.id, form.values).fold(
                            onSuccess = { config -> McpConnectStage.Connected(config, result.tools) },
                            onFailure = { form.copy(connecting = false, error = it.message) },
                        )
                    }
                },
                onFailure = { form.copy(connecting = false, error = it.message) },
            )
        }
    }

    /** OAuth:SaveConfiguring后走现有发现/注册/PKCE 流程;回调拿到令牌后AutomaticReadToolsDirectory。Retry/重NewGrant复用同一 config id,不产生重复条目。 */
    fun authorize(openBrowser: (String) -> Unit) {
        val form = _stage.value as? McpConnectStage.Form ?: return
        val preset = form.preset
        launch(form) {
            val config = store.presetConfig(preset.id, form.values).getOrElse {
                return@launch form.copy(connecting = false, error = it.message)
            }
            val saved = store.savePreset(config).getOrElse {
                return@launch form.copy(connecting = false, error = it.message)
            }
            store.authorize(saved, openBrowser).getOrElse {
                store.setEnabled(saved.id, false)
                return@launch form.copy(connecting = false, error = it.message)
            }
            store.test(saved).fold(
                onSuccess = { McpConnectStage.Connected(saved, it.tools) },
                onFailure = {
                    store.setEnabled(saved.id, false)
                    form.copy(connecting = false, error = it.message)
                },
            )
        }
    }

    /** Error后Retry:走原预设的Current字段与已确认Status。 */
    fun retry() = connect()

    /**
     * 只替Use [secrets] Medium非空字段的秘密;空Value保留原秘密。只写加密存储,不进普通Configuring。
     * 未在预设Fast照里声明的字段被Ignore,防止把任意键写成秘密。
     */
    fun replaceSecrets(config: McpServerConfig, secrets: Map<String, String>) {
        val declared = config.presetSnapshot?.fields?.filter { it.secret }?.map { it.id }?.toSet()
        secrets.forEach { (fieldId, value) ->
            if (value.isNotBlank() && (declared == null || fieldId in declared)) {
                store.setSecret(config.id, fieldId, value)
            }
        }
    }

    /** CancelRunning的Connection/Download;草稿(非秘密Input)保留在 Form 里。 */
    fun cancel() {
        inFlight?.cancel()
        inFlight = null
        val form = _stage.value as? McpConnectStage.Form ?: return
        if (form.connecting) _stage.value = form.copy(connecting = false)
    }

    /** BackDirectory浏览。 */
    fun close() {
        cancel()
        _stage.value = McpConnectStage.Browsing
    }

    private fun launch(form: McpConnectStage.Form, block: suspend () -> McpConnectStage) {
        if (form.connecting || inFlight?.isActive == true) return
        inFlight = scope.launch {
            _stage.value = form.copy(connecting = true, error = null)
            val result = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 缺失必填字段等预检错误也以Error态呈现,不冒泡崩溃。
                form.copy(connecting = false, error = e.message ?: e.javaClass.simpleName)
            }
            _stage.value = if (result is McpConnectStage.Form) {
                // Connection期间字段仍可Edit;落Scheduled把Current草稿(非秘密Value + 秘密Value + Package确认态)带回来,别用Tap瞬间的旧Fast照覆盖Edit。
                val current = _stage.value as? McpConnectStage.Form
                result.copy(
                    values = current?.values ?: result.values,
                    secretValues = current?.secretValues ?: result.secretValues,
                    needsPackageConsent = current?.needsPackageConsent ?: result.needsPackageConsent,
                )
            } else {
                result
            }
        }
    }
}

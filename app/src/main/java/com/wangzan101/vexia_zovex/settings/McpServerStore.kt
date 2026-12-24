package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.cap.mcp.HttpMcpEndpoint
import com.wangzan101.vexia_zovex.core.cap.mcp.LegacySseMcpEndpoint
import com.wangzan101.vexia_zovex.core.cap.mcp.McpCatalog
import com.wangzan101.vexia_zovex.core.cap.mcp.McpEndpoint
import com.wangzan101.vexia_zovex.core.cap.mcp.McpOAuth
import com.wangzan101.vexia_zovex.core.cap.mcp.McpRpcEndpoint
import com.wangzan101.vexia_zovex.core.cap.mcp.ResilientMcpEndpoint
import com.wangzan101.vexia_zovex.core.cap.mcp.McpOAuthException
import com.wangzan101.vexia_zovex.core.cap.mcp.McpOAuthTokens
import com.wangzan101.vexia_zovex.core.cap.mcp.McpPackageSpec
import com.wangzan101.vexia_zovex.core.cap.mcp.McpPreset
import com.wangzan101.vexia_zovex.core.cap.mcp.McpPresetResolver
import com.wangzan101.vexia_zovex.core.cap.mcp.McpStdioLauncher
import com.wangzan101.vexia_zovex.core.cap.mcp.StdioMcpEndpoint
import com.wangzan101.vexia_zovex.core.cap.mcp.parseStdioCommand
import com.wangzan101.vexia_zovex.core.cap.mcp.McpClientException
import com.wangzan101.vexia_zovex.core.cap.mcp.McpConnection
import com.wangzan101.vexia_zovex.core.cap.mcp.McpTrust
import com.wangzan101.vexia_zovex.core.net.LocalHosts
import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.model.oauth.LoopbackCallback
import com.wangzan101.vexia_zovex.core.run.ResourceScope
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.core.workspace.SandboxError
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.mcp.McpPackageConsent
import com.wangzan101.vexia_zovex.mcp.McpPackageProvisioner
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.Closeable
import java.io.IOException
import java.nio.file.Files
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** 外部 MCP server 的一条Configuring;token 不在这个对象里,单独加密存。 */
@Serializable
data class McpServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    /** restricted | trust-annotations */
    val trust: String = "restricted",
    val timeoutSec: Int = 60,
    val previewChars: Int = 4000,
    val maxCostUnits: Long? = null,
    val allowLocalHttp: Boolean = false,
    /** streamable-http | http-sse(2024-11-05 旧版) | stdio(Sandbox里的本地进程) */
    val transport: String = "streamable-http",
    /** stdio 的Command line;不经过 shell,按 argv 直接执行。 */
    val command: String = " ",
    /** token | oauth(token 是手动 Bearer/Custom头;oauth 走 OAuth 2.1 Sign in) */
    val auth: String = "token",
    /** 只暴露这些Tools;null 表示All。 */
    val allowedTools: List<String>? = null,
    /** 非密的Custom request headers;Authorization 另存。 */
    val headers: Map<String, String> = emptyMap(),
    /** 预设 id(From the directory);null 表示CustomConfiguring。 */
    val presetId: String? = null,
    /** None秘密的ConnectionFast照;DirectoryUpdate不Change变已有Configuring的Address", "transport", "认证目的地or命令。 */
    val presetSnapshot: McpPreset? = null,
    /** 只存非秘密字段Value;秘密字段走 [McpFieldSecrets]。 */
    val fieldValues: Map<String, String> = emptyMap(),
)

data class McpHealth(val ok: Boolean, val message: String?, val tools: List<String>, val atMs: Long)

data class McpConnections(
    val connections: List<McpConnection>,
    val close: () -> Unit,
    val failures: List<Pair<String, String>> = emptyList(),
)

data class McpTestResult(val serverName: String?, val instructions: String?, val tools: List<String>)

/**
 * 外部 MCP server 的Settings:Configuring存 `files/settings/mcp-servers.json`,token 用 [KeyCipher] 加密另存。
 * [connectionsFor] 在任务From时Connection所有启用项(整段有总时限),Error", "超时的不影响Other任务/Other server。
 */
class McpServerStore(
    private val dir: File,
    private val cipher: KeyCipher,
    private val http: OkHttpClient = NetProxy.shared.client(
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(70, TimeUnit.SECONDS),
    ),
    /** stdio server 只能由Sandbox启动;为 null 时 stdio Configuring会报Unavailable。 */
    private val stdio: McpStdioLauncher? = null,
    /** Built in预设Directory;Test注入临时Directory,App 资产加载在别处接线。UI 用同一份实例取Directory。 */
    val catalog: McpCatalog = McpCatalog.Empty,
    /** stdio 预设含Package时的安装/缓存;为 null 时这类预设报Unavailable。 */
    private val packageProvisioner: McpPackageProvisioner? = null,
    /** stdio PackageDownload确认;已确认的「Package名 + 精确Versions + Source」持久化,重装 App 后仍有效,不需重复确认。 */
    val packageConsent: McpPackageConsent = McpPackageConsent(File(dir, "mcp-package-consent.json")),
) {
    private val file = File(dir, "mcp-servers.json")
    private val secretsFile = File(dir, "mcp-server-secrets.bin")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
    private val _servers = MutableStateFlow(loadServers())
    val servers: StateFlow<List<McpServerConfig>> = _servers.asStateFlow()
    // 启动时只取界面摘要。暂时读不到不妨碍OpenSettings,但空摘要绝不能拿来写回。
    private val _savedTokenIds = MutableStateFlow(emptySet<String>())
    init {
        try { loadSecrets() } catch (_: IOException) { /* Down次Read时再取摘要 */ }
    }
    /** Current在本机加密存储里Save了CustomAccess token的 server id 集合（不含 OAuth 与预设字段秘密）。 */
    val savedTokenIds: StateFlow<Set<String>> = _savedTokenIds.asStateFlow()
    private val oauth = McpOAuth(http)
    private val tokenJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val fieldSecrets = McpFieldSecrets(::loadSecrets, ::saveSecrets)
    private val resolver = McpPresetResolver()
    private val _health = MutableStateFlow<Map<String, McpHealth>>(emptyMap())
    /** Recent一次Connection/Test的结果;只在进程内,不落盘。 */
    val health: StateFlow<Map<String, McpHealth>> = _health.asStateFlow()

    @Synchronized fun add(name: String, url: String, token: String? = null): Result<McpServerConfig> =
        add(McpServerConfig(name = name.trim(), url = url.trim()), token)

    @Synchronized fun add(config: McpServerConfig, token: String? = null): Result<McpServerConfig> {
        validate(config)?.let { return Result.failure(IllegalArgumentException(it)) }
        if (_servers.value.any { it.id == config.id }) return Result.failure(IllegalArgumentException("duplicate server id"))
        val next = _servers.value + config
        return try {
            // 先写Credentials,ConfiguringLast落盘。两份都OK后才让界面和任务看到NewServer器。
            if (token.isNullOrBlank()) {
                saveConfigs(next)
            } else {
                val previous = loadSecrets()
                val updated = previous + (config.id to token.trim())
                writeSecrets(updated)
                try {
                    saveConfigs(next)
                } catch (failure: Exception) {
                    // 回滚也Error时仍不发布Configuring,并保留两次错误供诊断。
                    try { writeSecrets(previous) } catch (rollback: Exception) { failure.addSuppressed(rollback) }
                    throw failure
                }
                _savedTokenIds.value = tokenIdsFrom(updated)
            }
            _servers.value = next
            Result.success(config)
        } catch (failure: Exception) {
            Result.failure(java.io.IOException("Could not save MCP server. Please retry.", failure))
        }
    }

    @Synchronized fun update(config: McpServerConfig): Result<McpServerConfig> {
        validate(config)?.let { return Result.failure(IllegalArgumentException(it)) }
        val previous = _servers.value.firstOrNull { it.id == config.id }
        val next = _servers.value.map { if (it.id == config.id) config else it }
        saveConfigs(next)
        _servers.value = next
        if (previous != null && connectionChanged(previous, config)) {
            _health.update { it - config.id }
        }
        return Result.success(config)
    }

    private fun connectionChanged(old: McpServerConfig, new: McpServerConfig): Boolean =
        old.url != new.url || old.transport != new.transport || old.command != new.command ||
            old.auth != new.auth || old.headers != new.headers ||
            old.allowLocalHttp != new.allowLocalHttp || old.allowedTools != new.allowedTools ||
            old.fieldValues != new.fieldValues

    @Synchronized fun remove(id: String) {
        val secrets = loadSecrets()
        val next = _servers.value.filterNot { it.id == id }
        saveConfigs(next)
        _servers.value = next
        _health.update { it - id }
        val kept = secrets.filterKeys { it != id && it != "oauth:$id" && !it.startsWith("field:$id:") }
        if (kept.size != secrets.size) saveSecrets(kept)
    }

    @Synchronized fun setEnabled(id: String, enabled: Boolean) {
        val next = _servers.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveConfigs(next)
        _servers.value = next
    }

    @Synchronized fun token(id: String): String? = loadSecrets()[id]?.takeIf { it.isNotBlank() }

    @Synchronized fun hasToken(id: String): Boolean = id in _savedTokenIds.value

    @Synchronized fun setToken(id: String, token: String?) {
        val secrets = loadSecrets().toMutableMap()
        val normalized = token?.trim()?.takeIf { it.isNotEmpty() }
        val changed = if (normalized == null) {
            secrets.remove(id) != null
        } else {
            secrets.put(id, normalized) != normalized
        }
        if (changed) {
            saveSecrets(secrets)
            _health.update { it - id }
        }
    }

    /** Clear指定外部 MCP server Saved的Access token，并Clear过期的Connection健康缓存。 */
    @Synchronized fun clearToken(id: String) = setToken(id, null)

    @Synchronized fun secret(configId: String, fieldId: String): String? = fieldSecrets.get(configId, fieldId)

    @Synchronized fun setSecret(configId: String, fieldId: String, value: String?) = fieldSecrets.set(configId, fieldId, value)

    @Synchronized fun secrets(configId: String): Map<String, String> = fieldSecrets.all(configId)

    /** Build a config from a catalog preset and its non-secret field values. Secrets are supplied later. */
    fun presetConfig(presetId: String, values: Map<String, String>): Result<McpServerConfig> {
        val preset = catalog.presets.find { it.id == presetId }
            ?: return Result.failure(IllegalArgumentException("unknown MCP preset $presetId"))
        val secretIds = preset.fields.filter { it.secret }.map { it.id }.toSet()
        val leaked = secretIds.intersect(values.keys)
        if (leaked.isNotEmpty()) {
            return Result.failure(IllegalArgumentException("secret fields must be supplied separately: ${leaked.sorted().joinToString()}"))
        }
        val resolved = resolver.resolveStructure(preset, values)
        val nonSecret = preset.fields.filter { !it.secret }.map { it.id }.toSet()
        return Result.success(
            McpServerConfig(
                name = preset.name,
                url = resolved.url,
                transport = preset.transport,
                command = resolved.argv.joinToString(" "),
                auth = preset.auth,
                headers = preset.headers,
                presetId = preset.id,
                presetSnapshot = preset,
                fieldValues = values.filterKeys { it in nonSecret },
            ),
        )
    }

    /**
     * 按预设 id New增or替Use:Retry/重NewGrant时复用已有Configuring id,不产生重复条目(秘密仍归同一 config id)。
     * 复用 id 也避免同一预设反复Add后出现多个 disabled 副本。
     */
    @Synchronized fun savePreset(config: McpServerConfig): Result<McpServerConfig> {
        validate(config)?.let { return Result.failure(IllegalArgumentException(it)) }
        val existing = config.presetId?.let { pid -> _servers.value.firstOrNull { it.presetId == pid } }
        val effective = if (existing != null) config.copy(id = existing.id) else config
        val next = if (existing != null) _servers.value.map { if (it.id == existing.id) effective else it } else _servers.value + effective
        saveConfigs(next)
        _servers.value = next
        if (existing != null) dropStaleSecrets(existing, effective)
        return Result.success(effective)
    }

    /**
     * Directory里预设Use了形态(如本地Package → 官方Remote OAuth)后按同一 id 替Use:NewFast照不声明的字段秘密删掉,
     * 否则 resolver 会永远报「Unknown字段」;Connection目标(Address/传输/认证)变了,发给旧目标的令牌也一并作废。
     */
    private fun dropStaleSecrets(old: McpServerConfig, new: McpServerConfig) {
        val declared = new.presetSnapshot?.fields?.map { it.id }?.toSet() ?: return
        (fieldSecrets.all(new.id).keys - declared).forEach { fieldSecrets.set(new.id, it, null) }
        val sameTarget = old.url == new.url && old.command == new.command &&
            old.transport == new.transport && old.auth == new.auth
        if (!sameTarget) {
            setToken(new.id, null)
            clearOAuth(new.id)
        }
    }

    /**
     * Connect a preset for the first time: save its config and secrets, then run the normal
     * connection test. On failure the config is kept but disabled, so the user can edit and retry.
     */
    suspend fun connectPreset(
        presetId: String,
        values: Map<String, String>,
        secrets: Map<String, String>,
    ): Result<McpTestResult> {
        val config = presetConfig(presetId, values).getOrElse { return Result.failure(it) }
        val saved = savePreset(config).getOrElse { return Result.failure(it) }
        // 只写该预设声明的秘密字段(非空);Unknown字段不落进加密存储,避免 resolver 永久报「Unknown字段」。
        val declared = saved.presetSnapshot?.fields?.filter { it.secret }?.map { it.id }?.toSet()
        secrets.forEach { (fieldId, value) ->
            if (value.isNotBlank() && (declared == null || fieldId in declared)) setSecret(saved.id, fieldId, value)
        }
        val result = test(saved)
        if (result.isFailure) setEnabled(saved.id, false)
        return result
    }

    /** Resolve a saved preset config from its snapshot plus current field secrets (never the live catalog). */
    private fun resolvedPreset(config: McpServerConfig): com.wangzan101.vexia_zovex.core.cap.mcp.ResolvedMcpPreset? {
        val snapshot = config.presetSnapshot ?: return null
        return resolver.resolve(snapshot, config.fieldValues + fieldSecrets.all(config.id))
    }

    /** 把 provisioner Back的可执行Directory前缀和预设声明的 argv(首个元素是可执行名)拼成最终 argv。 */
    private fun composeArgv(prefix: List<String>, command: List<String>): List<String> =
        if (prefix.isEmpty() || command.isEmpty()) command
        else listOf(prefix.first() + "/" + command.first()) + command.drop(1)

    /** UI 在User确认Download后Calls;绑定Package名 + 精确Versions + Source。 */
    fun acceptPackage(spec: McpPackageSpec) = packageConsent.accept(spec)

    /** 该Package(名 + 精确Versions + Source)是否已确认。 */
    fun packageAccepted(spec: McpPackageSpec): Boolean = packageConsent.accepted(spec)

    fun validate(config: McpServerConfig): String? {
        if (config.name.isBlank()) return "name is required"
        if (config.previewChars <= 0) return "previewChars must be greater than zero"
        // 和各传输的客户端一致:stdio 最长 3600 s,HTTP/SSE 最长 600 s
        val maxTimeoutSec = if (config.transport == "stdio") 3600 else 600
        if (config.timeoutSec !in 1..maxTimeoutSec) return "timeout must be 1..$maxTimeoutSec seconds"
        config.presetSnapshot?.let { snapshot ->
            val secretIds = snapshot.fields.filter { it.secret }.map { it.id }.toSet()
            val leaked = secretIds.intersect(config.fieldValues.keys)
            if (leaked.isNotEmpty()) return "secret fields must not be stored in plain field values: ${leaked.sorted().joinToString()}"
            val declared = snapshot.fields.map { it.id }.toSet()
            val undeclared = config.fieldValues.keys - declared
            if (undeclared.isNotEmpty()) return "undeclared field values: ${undeclared.sorted().joinToString()}"
        } ?: run {
            if (config.fieldValues.isNotEmpty()) return "field values require a preset snapshot"
        }
        if (config.transport == "stdio") {
            if (config.command.isBlank()) return "command is required"
            if (config.command.length > 4000) return "command is too long"
            if (config.command.any { it == '\n' || it == '\u0000' }) return "command must be one line"
            return null
        }
        val url = config.url.toHttpUrlOrNull() ?: return "invalid URL"
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return "URL must not contain user info"
        if (isBlockedHost(url.host)) return "this host is not allowed"
        if (url.scheme == "http") {
            if (!config.allowLocalHttp) return "HTTP is only allowed for local/private servers after enabling it"
            if (!isLocalHost(url.host)) return "HTTP is only allowed for local/private hosts"
        } else if (url.scheme != "https") {
            return "URL must be https (or http for a local server)"
        }
        return null
    }

    suspend fun test(config: McpServerConfig, workspace: String = SETTINGS_WORKSPACE): Result<McpTestResult> {
        validate(config)?.let { return Result.failure(IllegalArgumentException(it)) }
        val endpoint = openOnce(config, workspace).getOrElse { e ->
            _health.update { it + (config.id to healthFailure(e)) }
            return Result.failure(e)
        }
        return try {
            val name = when (endpoint) {
                is HttpMcpEndpoint -> endpoint.serverName
                is LegacySseMcpEndpoint -> endpoint.serverName
                is StdioMcpEndpoint -> endpoint.serverName
                else -> null
            }
            val instructions = when (endpoint) {
                is HttpMcpEndpoint -> endpoint.instructions
                is LegacySseMcpEndpoint -> endpoint.instructions
                is StdioMcpEndpoint -> endpoint.instructions
                else -> null
            }
            val result = McpTestResult(name, instructions, endpoint.tools().map { it.name })
            _health.update { it + (config.id to McpHealth(true, null, result.tools, System.currentTimeMillis())) }
            Result.success(result)
        } finally {
            (endpoint as? Closeable)?.close()
        }
    }

    /** Refresh所有启用 server 的Status(并行)。 */
    suspend fun testAll() = coroutineScope {
        _servers.value.filter { it.enabled }.map { config -> async { test(config) } }.awaitAll()
    }

    /**
     * 任务开头用:连Up的归 [owner](任务的 [ResourceScope]),任务收尾关作用域时一起关掉;
     * Cancel落在Connecting途or刚连Up", "还没交回时也不漏(stdio server 的进程和Sandbox租约跟着放掉)。
     */
    suspend fun connectionsFor(
        owner: ResourceScope,
        resultStore: com.wangzan101.vexia_zovex.core.cap.mcp.McpResultStore? = null,
        workspace: String = SETTINGS_WORKSPACE,
        budgetMs: Long = CONNECT_BUDGET_MS,
    ): McpConnections = owner.acquire(Dispatchers.IO, { c: McpConnections -> c.close() }) { connections(resultStore, workspace, budgetMs) }

    /**
     * 并行Connection所有启用项;单个Error只Records,不抛。整段最多等 [budgetMs]:到点还没连Up的这次不接,
     * 记成Error(健康Status里写明超时),不拖住任务开头;已经连Up的照常用。被Cancel时连Up的也关掉再抛。
     */
    suspend fun connections(
        resultStore: com.wangzan101.vexia_zovex.core.cap.mcp.McpResultStore? = null,
        workspace: String = SETTINGS_WORKSPACE,
        budgetMs: Long = CONNECT_BUDGET_MS,
    ): McpConnections {
        val enabled = _servers.value.filter { it.enabled }
        val done = ConcurrentHashMap<String, Result<McpConnection>>()
        try {
            withTimeoutOrNull(budgetMs) {
                coroutineScope {
                    enabled.map { config -> async { done[config.id] = attempt(config, resultStore, workspace) } }.awaitAll()
                }
            }
        } catch (e: Throwable) {
            done.values.forEach { r -> r.getOrNull()?.let { (it.endpoint as? Closeable)?.let { c -> runCatching { c.close() } } } }
            throw e
        }
        val late = "did not connect within ${(budgetMs + 999) / 1000} s; skipped for this task"
        val attempts = enabled.map { config ->
            config to (done[config.id] ?: Result.failure<McpConnection>(McpClientException(late)).also {
                _health.update { h -> h + (config.id to McpHealth(false, late, emptyList(), System.currentTimeMillis())) }
            })
        }
        val connected = attempts.mapNotNull { (c, r) -> r.getOrNull()?.let { c to it } }
        val failures = attempts.mapNotNull { (c, r) -> r.exceptionOrNull()?.let { c.id to (it.message ?: it.javaClass.simpleName) } }
        val closed = java.util.concurrent.atomic.AtomicBoolean(false)
        return McpConnections(
            connections = connected.map { it.second },
            // 任务收尾和它的 ResourceScope 都会关;只关一次
            close = {
                if (closed.compareAndSet(false, true)) connected.forEach { (it.second.endpoint as? Closeable)?.let { c -> runCatching { c.close() } } }
            },
            failures = failures,
        )
    }

    /** 连一个 server 并Remember健康Status。 */
    private suspend fun attempt(
        config: McpServerConfig,
        resultStore: com.wangzan101.vexia_zovex.core.cap.mcp.McpResultStore?,
        workspace: String,
    ): Result<McpConnection> {
        val result = try {
            // Saved的旧Configuring也要逐个校验,避免连Up后构造 McpConnection 时Interrupt整组。
            validate(config)?.let { throw IllegalArgumentException(it) }
            open(config, workspace)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        val connection: Result<McpConnection> = result.map { endpoint ->
            McpConnection(
                endpoint = endpoint,
                resultStore = resultStore,
                maxCostUnits = config.maxCostUnits,
                previewChars = config.previewChars,
                trust = if (config.trust == "trust-annotations") McpTrust.TrustAnnotations else McpTrust.Restricted,
                allowedTools = config.allowedTools?.toSet(),
                displayName = config.name,
            )
        }
        _health.update {
            it + (config.id to connection.fold(
                onSuccess = { c -> McpHealth(true, null, c.endpoint.tools().map { t -> t.name }, System.currentTimeMillis()) },
                onFailure = { e -> McpHealth(false, e.message ?: e.javaClass.simpleName, emptyList(), System.currentTimeMillis()) },
            ))
        }
        return connection
    }

    /**
     * 任务里用的Connection:Connecting途断了(SSE 流断", "stdio 进程退出", "会话 404)时Down一次Calls先Reconnect握手,
     * 不让之后每次Calls都等满超时。
     */
    private suspend fun open(config: McpServerConfig, workspace: String): Result<McpEndpoint> =
        openOnce(config, workspace).map { first ->
            ResilientMcpEndpoint(first) { openOnce(config, workspace).getOrThrow() }
        }

    /** 连一次;HTTP 两种传输的Request headers(含 OAuth 令牌)每次请求时现取,过期按已有逻辑Refresh。 */
    private suspend fun openOnce(
        config: McpServerConfig,
        workspace: String,
    ): Result<McpRpcEndpoint> = try {
        when (config.transport) {
            "stdio" -> {
                val launcher = stdio ?: throw IllegalStateException("stdio MCP servers are not available on this build")
                val resolved = if (config.presetId != null) resolvedPreset(config) else null
                val spec = config.presetSnapshot?.packageSpec
                val argv = if (spec != null) {
                    val provisioner = packageProvisioner
                        ?: throw SandboxError("mcp_package_unavailable", "Package installation is not available on this device.", recoverable = true)
                    composeArgv(
                        provisioner.prepare(workspace, spec, packageConsent.accepted(spec)),
                        resolved?.argv ?: emptyList(),
                    )
                } else {
                    resolved?.argv ?: parseStdioCommand(config.command)
                }
                val environment = resolved?.environment ?: emptyMap()
                StdioMcpEndpoint.connect(
                    serverId = config.id, command = argv, launcher = launcher, workspace = workspace,
                    environment = environment, timeoutSec = config.timeoutSec,
                    clientName = "Vexia Zovex", clientVersion = BuildConfig.VERSION_NAME,
                ).map { it as McpRpcEndpoint }
            }
            "http-sse" -> LegacySseMcpEndpoint.connect(
                serverId = config.id, url = config.url, http = http,
                timeoutSec = config.timeoutSec,
                clientName = "Vexia Zovex", clientVersion = BuildConfig.VERSION_NAME,
                headerSource = { authHeaders(config) },
            ).map { it as McpRpcEndpoint }
            else -> HttpMcpEndpoint.connect(
                serverId = config.id, url = config.url, http = http,
                timeoutSec = config.timeoutSec,
                clientName = "Vexia Zovex", clientVersion = BuildConfig.VERSION_NAME,
                headerSource = { authHeaders(config) },
            ).map { it as McpRpcEndpoint }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun authHeaders(config: McpServerConfig): Map<String, String> {
        if (config.transport == "stdio") return emptyMap()
        // Preset with declared fields: resolve Bearer, secret headers and non-secret headers from
        // the saved snapshot + current secrets, so no secret ever lives in the plain config.
        if (config.auth == "fields") {
            return resolvedPreset(config)?.headers ?: config.headers
        }
        return buildMap {
            putAll(config.headers)
            if (config.auth == "oauth") {
                var tokens = oauthTokens(config.id) ?: throw McpOAuthException("oauth_login_required")
                if (!tokens.isFresh()) {
                    tokens = oauth.refresh(tokens)
                    setOAuthTokens(config.id, tokens)
                }
                put("Authorization", "Bearer ${tokens.accessToken}")
            } else if (config.auth == "token") {
                token(config.id)?.let { put("Authorization", "Bearer $it") }
            }
        }
    }

    @Synchronized fun oauthTokens(id: String): McpOAuthTokens? =
        loadSecrets()["oauth:$id"]?.let { runCatching { tokenJson.decodeFromString<McpOAuthTokens>(it) }.getOrNull() }

    @Synchronized fun setOAuthTokens(id: String, tokens: McpOAuthTokens) {
        val secrets = loadSecrets().toMutableMap()
        secrets["oauth:$id"] = tokenJson.encodeToString(tokens)
        saveSecrets(secrets)
    }

    @Synchronized fun clearOAuth(id: String) {
        val secrets = loadSecrets().toMutableMap()
        if (secrets.remove("oauth:$id") != null) saveSecrets(secrets)
    }

    /**
     * OAuth 2.1 Sign in:发现GrantServer器 → 动态注册本机回调 → OpenBrowser → 等回调Use令牌。
     * [openBrowser] 在Sign inFrom时Calls一次(由 UI Open系统Browser);整个流程最多等 5 分钟。
     */
    suspend fun authorize(config: McpServerConfig, openBrowser: (String) -> Unit): Result<McpOAuthTokens> {
        validate(config)?.let { return Result.failure(IllegalArgumentException(it)) }
        val serverUrl = config.url.toHttpUrlOrNull() ?: return Result.failure(IllegalArgumentException("invalid URL"))
        return try {
            val callback = withContext(Dispatchers.IO) { LoopbackCallback.open() }
            Result.success(callback.use { cb ->
                val server = oauth.discover(serverUrl)
                val redirect = cb.redirectUri(LoopbackCallback.HOST)
                val registration = oauth.register(server, redirect)
                val attempt = oauth.newAttempt(redirect)
                openBrowser(oauth.authorizeUrl(server, registration, attempt, server.resource))
                var tokens: McpOAuthTokens? = null
                var failure: Exception? = null
                cb.await(
                    timeoutMs = 5 * 60_000L,
                    accept = { it["state"] == attempt.state },
                ) { params ->
                    try {
                        val error = oauth.readCallbackError(params, attempt)
                        if (error != null) {
                            failure = error
                            oauthPage(false)
                        } else {
                            tokens = oauth.exchange(server, registration, oauth.readCode(params, attempt), attempt, server.resource)
                            tokens?.let { setOAuthTokens(config.id, it) }
                            oauthPage(true)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failure = e
                        oauthPage(false)
                    }
                } ?: throw McpOAuthException("oauth_timeout")
                failure?.let { throw it }
                tokens ?: throw McpOAuthException("oauth_no_token")
            })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun healthFailure(e: Throwable): McpHealth =
        McpHealth(false, e.message ?: e.javaClass.simpleName, emptyList(), System.currentTimeMillis())

    /** 回调后Browser里Show的那一页,按界面Language写。 */
    internal fun oauthPage(ok: Boolean): String {
        val text = tr(if (ok) R.string.mcp_oauth_page_ok else R.string.mcp_oauth_page_failed)
        return "<html><body><h3>Vexia Zovex</h3><p>$text</p></body></html>"
    }

    private fun loadServers(): List<McpServerConfig> = runCatching {
        if (!file.isFile) emptyList()
        else json.decodeFromString<List<McpServerConfig>>(file.readText())
    }.getOrDefault(emptyList())

    private fun saveConfigs(configs: List<McpServerConfig>) = atomicWrite(file) { json.encodeToString(configs) }

    /** 只有确认Files不存在才从空表From。ReadError必须Medium止本次修Change,Down次Actions重NewRead。 */
    private fun loadSecrets(): Map<String, String> {
        val secrets = try {
            if (Files.notExists(secretsFile.toPath())) emptyMap() else readSecrets()
        } catch (_: Exception) {
            // 解析异常可能带有原始Content,不能把异常Messages展示给User。
            throw IOException("Could not read MCP credentials. Please retry.")
        }
        _savedTokenIds.value = tokenIdsFrom(secrets)
        return secrets
    }

    private fun readSecrets(): Map<String, String> {
        val text = cipher.decrypt(secretsFile.readBytes()).decodeToString(throwOnInvalidSequence = true)
        return Json.parseToJsonElement(text).jsonObject.mapValues { (_, value) ->
            require(value is JsonPrimitive && value.isString)
            value.content
        }
    }

    private fun writeSecrets(secrets: Map<String, String>) {
        val text = JsonObject(secrets.mapValues { JsonPrimitive(it.value) }).toString()
        atomicWriteBytes(secretsFile) { cipher.encrypt(text.toByteArray(Charsets.UTF_8)) }
    }

    private fun saveSecrets(secrets: Map<String, String>) {
        writeSecrets(secrets)
        _savedTokenIds.value = tokenIdsFrom(secrets)
    }

    private fun tokenIdsFrom(secrets: Map<String, String>): Set<String> =
        secrets.entries
            .filter { (k, v) -> !k.startsWith("oauth:") && !k.startsWith("field:") && v.isNotBlank() }
            .mapTo(mutableSetOf()) { it.key }

    private fun atomicWrite(target: File, text: () -> String) {
        atomicWriteBytes(target) { text().toByteArray(Charsets.UTF_8) }
    }

    private fun atomicWriteBytes(target: File, bytes: () -> ByteArray) {
        dir.mkdirs()
        AtomicFiles.write(target, bytes(), durable = false)
    }

    private fun isLocalHost(host: String): Boolean = LocalHosts.isPrivateOrMesh(host)

    companion object {
        /** Settings页Test stdio server 时用的SandboxWorkspace;任务里用Conversations ID。 */
        const val SETTINGS_WORKSPACE = "mcp-settings"
        /**
         * 任务开头Connection外部 server 最多等这么久(所有 server 一起算)。单个 server 自己的超时可以长到几分钟,
         * 那是给Tool calling的;开头只是握手,慢的这次先不接,不让任务一直停在「Preparing」。Sandbox里的 stdio server 要起 PRoot,留得宽一点。
         */
        const val CONNECT_BUDGET_MS = 15_000L
    }

    private fun isBlockedHost(host: String): Boolean =
        host == "169.254.169.254" || host == "metadata.google.internal" ||
            host.startsWith("169.254.") || host == "0.0.0.0" || host == "::" || host == "[::]" ||
            host.startsWith("fd00:ec2:") || host.startsWith("fe80:")
}

package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.remote.RemoteOwnership
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/**
 * Computer connection(MCP)的Settings:开关和Port存成一个Small JSON Files(读不懂按关着);
 * Access token和Providers的 Key 一样经 [KeyCipher] 加密后另存一个Files,第一次要Time takenGenerate。
 * Default关着。
 */
class McpSettings(
    private val dir: File, private val cipher: KeyCipher, private val random: SecureRandom = SecureRandom(),
    /** 旧版按令牌摘要记任务归属:启动时把Current令牌的摘要交出去,迁到网络令牌位(同 [McpUsbSettings])。 */
    migrateTaskOwner: (String) -> Unit = {},
) {
    private val file = File(dir, "mcp.json")
    private val tokenFile = File(dir, "mcp-token.bin")
    private val _enabled: MutableStateFlow<Boolean>
    @Volatile private var cachedToken: String? = null

    /** 监Listen的Port;Files里没写就用 [DEFAULT_PORT]。 */
    val port: Int get() = portValue

    @Volatile private var portValue: Int

    init {
        val o = runCatching { Json.parseToJsonElement(file.readText()) as? JsonObject }.getOrNull()
        _enabled = MutableStateFlow((o?.get("enabled") as? JsonPrimitive)?.booleanOrNull ?: false)
        portValue = (o?.get("port") as? JsonPrimitive)?.intOrNull?.takeIf { it in PORT_RANGE } ?: DEFAULT_PORT
        if (tokenFile.isFile) runCatching { token() }.getOrNull()?.let { migrateTaskOwner(RemoteOwnership.of(it)) }
    }

    /** New codeListening port(Computer connection开着时由Calls方重绑并重写Connection信息);[port] 必须在 [PORT_RANGE] 里。 */
    @Synchronized fun setPort(port: Int) {
        require(port in PORT_RANGE) { "port must be in $PORT_RANGE" }
        if (port == portValue) return
        portValue = port
        save()
    }

    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    @Synchronized fun setEnabled(on: Boolean) {
        _enabled.value = on
        save()
    }

    /** Current的Access token;None yet(or读不出来)就Generate一个存Down。 */
    @Synchronized fun token(): String {
        cachedToken?.let { return it }
        val stored = runCatching { if (tokenFile.isFile) String(cipher.decrypt(tokenFile.readBytes()), Charsets.UTF_8) else null }.getOrNull()
        return stored?.takeIf { it.length >= MIN_TOKEN }?.also { cachedToken = it } ?: regenerate()
    }

    /** New codeNew令牌:旧的当场失效,连着的ComputerChangeUpNew的才能再用;已交的任务仍归网络令牌位,New令牌照样看得到。 */
    @Synchronized fun regenerate(): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        dir.mkdirs()
        AtomicFiles.write(tokenFile, cipher.encrypt(token.toByteArray(Charsets.UTF_8)), durable = false)
        cachedToken = token
        return token
    }

    @Synchronized private fun save() {
        dir.mkdirs()
        AtomicFiles.write(file, buildJsonObject {
            put("enabled", _enabled.value); put("port", port)
        }.toString(), durable = false)
    }

    companion object {
        const val DEFAULT_PORT = 8765
        /** PortAllow的范围;Read和写入同一套。 */
        val PORT_RANGE = 1024..65535
        private const val MIN_TOKEN = 32
    }
}

package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.mcp.McpUsb
import com.wangzan101.vexia_zovex.core.remote.RemoteOwnership
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/**
 * Via USB 的Computer connection(Computer用 adb Open的那种)的开关和令牌。和局域网那种([McpSettings])各管各的,令牌也各用各的。
 *
 * - Open时Generate一个New令牌;已经开着再Open沿用原来的(Computer重跑一次命令,已经配OK不失效)。
 * - 监Listen起来后 [publish] 把Connection信息写到 [infoFile](外部FilesDirectory,安卓 11 起只有 Vexia Zovex 和 shell 读得到)。
 * - 关掉时忘掉令牌(Down次OpenUseNew的)", "删掉Connection信息Files。
 * - 不跨重启:开关记着是哪次开机([bootId])Open的,Use了一次开机就当关着,顺手清掉Up次留Down的Files。
 *
 * 令牌同时以明文写在Connection信息Files里(Computer要读),所以 App 自己的私有Directory里也存明文,不另加密。
 */
class McpUsbSettings(
    private val dir: File,
    private val bootId: () -> String,
    private val infoFile: () -> File?,
    private val random: SecureRandom = SecureRandom(),
    migrateTaskOwner: (String) -> Unit = {},
) {
    private val file = File(dir, "mcp-usb.json")
    private val _enabled = MutableStateFlow(false)
    @Volatile private var token: String? = null

    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    init {
        val o = runCatching { Json.parseToJsonElement(file.readText()) as? JsonObject }.getOrNull()
        val boot = (o?.get("boot") as? JsonPrimitive)?.content
        val t = (o?.get("token") as? JsonPrimitive)?.content?.takeIf { it.length >= MIN_TOKEN }
        // 旧版用令牌摘要作为归属，在ClearUp次开机的令牌前先迁移它的任务。
        if (t != null) migrateTaskOwner(RemoteOwnership.of(t))
        if (boot != null && boot == bootId() && t != null) {
            token = t
            _enabled.value = true
        } else {
            file.delete()
            runCatching { infoFile()?.delete() }
        }
    }

    /** 开着时的令牌;关着为 null。 */
    fun token(): String? = token

    /** Open;已经开着就沿用原来的令牌。Back此刻的令牌。 */
    @Synchronized fun enable(): String {
        token?.let { return it }
        val t = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        dir.mkdirs()
        AtomicFiles.write(file, buildJsonObject { put("boot", bootId()); put("token", t) }.toString(), durable = false)
        token = t
        _enabled.value = true
        return t
    }

    /** 关掉:令牌当场作废,Connection信息Files删掉。 */
    @Synchronized fun disable() {
        token = null
        _enabled.value = false
        file.delete()
        unpublish()
    }

    /** 监Listen起来了:把Connection信息写给Computer(先写临时Files再Rename chat,Computer正在读时不会读到半截)。关着时什么也不做。 */
    @Synchronized fun publish(port: Int) {
        val t = token ?: return
        val f = infoFile() ?: return
        f.parentFile?.mkdirs()
        val ok = AtomicFiles.write(f, McpUsb.info(port, t, bootId()), durable = false,
            move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.DeleteAndRetry)
        check(ok) { "rename failed" }
    }

    /** 没在监Listen(没开起来", "关了):删掉Connection信息Files,Computer那边的Script就知道没开成。 */
    @Synchronized fun unpublish() {
        runCatching { infoFile()?.delete() }
    }

    private companion object {
        const val MIN_TOKEN = 32
    }
}

package com.wangzan101.vexia_zovex.settings

import android.content.Context
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * Settings › Environment variables:Name=Value 的键Value对,PluginsScript和Notes词钩子跑起来时经它拿到(如 `VEXIA_ZOVEX_TRANSLATE_BASE/KEY/MODEL`)。
 * Value可能含密钥,但按「功能前置", "安全后置」暂存明文;加密留作后置项。
 */
class EnvVarStore(private val dir: File) {
    private val file = File(dir, FILE)
    @Volatile private var cached: Map<String, String>? = null
    private val _changes = MutableStateFlow(emptyMap<String, String>())

    /** 给Settings页观察的CurrentValue;每次Change动后Update。 */
    val changes: StateFlow<Map<String, String>> get() = _changes.asStateFlow()

    @Synchronized fun all(): Map<String, String> {
        cached?.let { return it }
        val m = runCatching { read() }.getOrDefault(emptyMap())
        cached = m
        _changes.value = m
        return m
    }

    /** 存Down [k]=[v];[v] 为空等于删掉这一条。从 [previousKey] Rename chat时在同一次写入里去掉旧名。 */
    fun set(k: String, v: String, previousKey: String? = null) {
        synchronized(this) {
            val next = all().toMutableMap()
            if (previousKey != null && previousKey != k) next.remove(previousKey)
            if (v.isEmpty()) next.remove(k) else next[k] = v
            write(next)
        }
    }

    fun remove(k: String) {
        synchronized(this) {
            val next = all().toMutableMap()
            next.remove(k)
            write(next)
        }
    }

    fun clear() {
        synchronized(this) { write(emptyMap()) }
    }

    private fun read(): Map<String, String> {
        if (!file.isFile) return emptyMap()
        val obj = Json.parseToJsonElement(file.readText()) as? JsonObject ?: return emptyMap()
        return obj.entries.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap()
    }

    private fun write(m: Map<String, String>) {
        dir.mkdirs()
        val obj = buildJsonObject { m.forEach { (k, v) -> put(k, v) } }
        AtomicFiles.write(file, obj.toString(), durable = false)
        cached = m
        _changes.value = m
    }

    companion object {
        private const val FILE = "env-vars.json"
        private val Json = Json { ignoreUnknownKeys = true }

        @Volatile private var instance: EnvVarStore? = null

        fun get(context: Context): EnvVarStore = instance ?: synchronized(this) {
            instance ?: EnvVarStore(File(context.applicationContext.filesDir, "settings")).also { instance = it }
        }
    }
}

package com.wangzan101.vexia_zovex.about

import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * 一个 GitHub Download镜像。[prefix] 形如 `https://ghfast.top/`,完整Address是 prefix + 官方AttachmentsAddress。
 * User可Rename chat", "ChangeAddress", "调顺序", "增删;GitHub official始终排在Last兜底,不在这个列表里。
 */
@Serializable
data class UpdateMirror(val id: String, val name: String, val prefix: String)

/** Update走的镜像Settings:总开关和按顺序尝试的列表。 */
@Serializable
data class MirrorSettings(val enabled: Boolean = false, val mirrors: List<UpdateMirror> = emptyList()) {
    companion object {
        val OFF = MirrorSettings()
    }
}

/** Save镜像列表没Pass时的原因。界面只在写入OK后Change列表。 */
enum class UpdateMirrorError { InvalidName, InvalidPrefix, Duplicate, TooMany, SaveFailed, Unreadable }

/**
 * User可管理的Update镜像列表。镜像DownloadDefaultOpen。Files还不存在时写入 [UpdateMirrors.PRESETS] 一次;
 * 旧Versions存Down的Files(None [DEFAULT_ON_KEY])读到时把开关Open一次并Remember,之后User再关就一直关着。
 * 之后User的增删Change", "排序就是这份列表本身,升级 App 不会把UserChange过的顺序盖掉。
 * 读不出来时不覆盖原Files,要等User明确Use default。
 */
class UpdateMirrorStore(
    private val file: File,
    private val ids: () -> String = { UUID.randomUUID().toString() },
) {
    private val _mirrors = MutableStateFlow<List<UpdateMirror>>(emptyList())
    private val _enabled = MutableStateFlow(false)
    private val _unreadable = MutableStateFlow(false)
    private var loaded = false
    private var attempted = false

    val mirrors: StateFlow<List<UpdateMirror>> = _mirrors.asStateFlow()
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** 已有Files读不出来。此时不能增删Change,避免用空列表盖掉还没读到的Content。 */
    val unreadable: StateFlow<Boolean> = _unreadable.asStateFlow()

    @Synchronized
    fun ensureLoaded() {
        if (loaded || attempted) return
        attempted = true
        when (val read = read()) {
            Read.Missing -> {
                val seeded = presets()
                // 写不进去也先把预设放进内存:Download和Check for updates照样能用,Down次Change动再写。
                write(true, seeded)
                publish(true, seeded)
            }
            is Read.Ok -> if (read.defaultOnApplied) publish(read.enabled, read.mirrors) else {
                // DefaultOpen之前的旧Files:Open一次。写不进去也先在内存里Open,Down次Change动再写。
                write(true, read.mirrors)
                publish(true, read.mirrors)
            }
            Read.Failed -> {
                _mirrors.value = emptyList()
                _enabled.value = false
                _unreadable.value = true
                loaded = true
            }
        }
    }

    /** Download和Check for updates取这一份:开关和列表一起读,保证是同一次Settings。 */
    @Synchronized
    fun snapshot(): MirrorSettings {
        ensureLoaded()
        return MirrorSettings(_enabled.value, _mirrors.value)
    }

    @Synchronized
    fun setEnabled(on: Boolean): UpdateMirrorError? {
        guard()?.let { return it }
        if (_enabled.value == on) return null
        return commit(on, _mirrors.value)
    }

    @Synchronized
    fun add(name: String, prefix: String): UpdateMirrorError? {
        guard()?.let { return it }
        val prefixValue = UpdateMirrors.normalizePrefix(prefix) ?: return UpdateMirrorError.InvalidPrefix
        val nameValue = displayName(name, prefixValue) ?: return UpdateMirrorError.InvalidName
        if (_mirrors.value.size >= UpdateMirrors.MAX) return UpdateMirrorError.TooMany
        if (_mirrors.value.any { it.prefix.equals(prefixValue, ignoreCase = true) }) return UpdateMirrorError.Duplicate
        return commit(_enabled.value, _mirrors.value + UpdateMirror(ids(), nameValue, prefixValue))
    }

    @Synchronized
    fun update(id: String, name: String, prefix: String): UpdateMirrorError? {
        guard()?.let { return it }
        val prefixValue = UpdateMirrors.normalizePrefix(prefix) ?: return UpdateMirrorError.InvalidPrefix
        val nameValue = displayName(name, prefixValue) ?: return UpdateMirrorError.InvalidName
        val index = _mirrors.value.indexOfFirst { it.id == id }
        if (index < 0) return null
        if (_mirrors.value.anyIndexed { i, m -> i != index && m.prefix.equals(prefixValue, ignoreCase = true) }) {
            return UpdateMirrorError.Duplicate
        }
        return commit(
            _enabled.value,
            _mirrors.value.mapIndexed { i, mirror -> if (i == index) mirror.copy(name = nameValue, prefix = prefixValue) else mirror },
        )
    }

    @Synchronized
    fun delete(id: String): UpdateMirrorError? {
        guard()?.let { return it }
        if (_mirrors.value.none { it.id == id }) return null
        return commit(_enabled.value, _mirrors.value.filterNot { it.id == id })
    }

    /** 按拖动From时看到的完整 ID 列表排序,避免并发增删时丢失镜像。 */
    @Synchronized
    fun reorder(ids: List<String>): UpdateMirrorError? {
        guard()?.let { return it }
        val current = _mirrors.value
        if (ids.size != current.size || ids.toSet() != current.map { it.id }.toSet()) return UpdateMirrorError.SaveFailed
        val byId = current.associateBy { it.id }
        val reordered = ids.map { byId.getValue(it) }
        return if (reordered == current) null else commit(_enabled.value, reordered)
    }

    /** User明确要回预设时Calls;读不出来的旧Files也在这里被Use掉。 */
    @Synchronized
    fun resetDefaults(): UpdateMirrorError? = commit(_enabled.value, presets())

    private fun presets() = UpdateMirrors.PRESETS.map { UpdateMirror(ids(), it.name, it.prefix) }

    private fun guard(): UpdateMirrorError? {
        ensureLoaded()
        return if (_unreadable.value) UpdateMirrorError.Unreadable else null
    }

    private fun publish(enabled: Boolean, mirrors: List<UpdateMirror>) {
        _enabled.value = enabled
        _mirrors.value = mirrors
        _unreadable.value = false
        loaded = true
    }

    private fun commit(enabled: Boolean, mirrors: List<UpdateMirror>): UpdateMirrorError? {
        if (!write(enabled, mirrors)) return UpdateMirrorError.SaveFailed
        publish(enabled, mirrors)
        return null
    }

    private fun read(): Read {
        if (!file.exists()) return Read.Missing
        if (!file.isFile) return Read.Failed
        return try {
            val o = Json.parseToJsonElement(file.readText()) as? JsonObject ?: return Read.Failed
            val enabled = (o["enabled"] as? JsonPrimitive)?.booleanOrNull ?: false
            val array = o["mirrors"] as? JsonArray ?: JsonArray(emptyList())
            val mirrors = array.mapNotNull { element ->
                val m = element as? JsonObject ?: return@mapNotNull null
                val id = text(m, "id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = text(m, "name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val prefix = text(m, "prefix")?.let(UpdateMirrors::normalizePrefix) ?: return@mapNotNull null
                UpdateMirror(id, name, prefix)
            }.distinctBy { it.id }
            Read.Ok(enabled, mirrors, o.containsKey(DEFAULT_ON_KEY))
        } catch (_: SerializationException) {
            Read.Failed
        } catch (_: IOException) {
            Read.Failed
        }
    }

    private fun write(enabled: Boolean, mirrors: List<UpdateMirror>): Boolean {
        val parent = file.parentFile ?: return false
        if (!parent.isDirectory && !parent.mkdirs()) return false
        return try {
            val json = storageJson.encodeToString(Stored(enabled, mirrors))
            // 先写临时Files再Rename chat,写到一半被杀不会留Down半个Files。目标已存在时Rename chat会Error,这时再覆盖写。
            AtomicFiles.write(file, json, durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
            file.isFile
        } catch (_: IOException) {
            false
        }
    }

    private sealed interface Read {
        data object Missing : Read
        data class Ok(val enabled: Boolean, val mirrors: List<UpdateMirror>, val defaultOnApplied: Boolean) : Read
        data object Failed : Read
    }

    /** 空Name用主机名;太长Back空(Calls方报 [UpdateMirrorError.InvalidName])。 */
    private fun displayName(name: String, prefix: String): String? {
        val trimmed = name.trim()
        if (trimmed.codePointCount(0, trimmed.length) > UpdateMirrors.NAME_MAX) return null
        return trimmed.ifEmpty { UpdateMirrors.host(prefix) }
    }

    /** 存盘Format:[defaultOnApplied] 表示「DefaultOpen」已经对这份FilesWorked过。 */
    @Serializable
    private data class Stored(val enabled: Boolean, val mirrors: List<UpdateMirror>, val defaultOnApplied: Boolean = true)

    companion object {
        const val FILE = "update-mirrors.json"
        private const val DEFAULT_ON_KEY = "defaultOnApplied"
        private val storageJson = Json { encodeDefaults = true }

        private fun text(o: JsonObject, key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

        private inline fun <T> List<T>.anyIndexed(predicate: (Int, T) -> Boolean): Boolean =
            indices.any { predicate(it, this[it]) }
    }
}

/** 镜像Address的规则", "预设,以及一次Update要尝试的完整Address列表。 */
object UpdateMirrors {
    /** 再多会让一次检查同时打出去太多请求。 */
    const val MAX = 8
    const val NAME_MAX = 40

    /**
     * 预设:2026-11-15 实测能Download Vexia Zovex 发布Attachments的Server。Address只保留协议", "主机和路径,末尾补斜杠;
     * 完整DownloadAddress是 `prefix + https://github.com/...`。前两个还能用于Check for updates(一个走 API,一个走发布页)。
     */
    val PRESETS = listOf(
        UpdateMirror("preset-gh-proxy", "GH-Proxy", "https://gh-proxy.com/"),
        UpdateMirror("preset-ghfast", "GhFast", "https://ghfast.top/"),
        UpdateMirror("preset-ghproxy-net", "GhProxy.net", "https://ghproxy.net/"),
    )

    /**
     * 把UserInput的镜像Address规范成 `https://主机[:Port][/路径]/`:
     * 只接受 HTTPS,Don’t sendAccountPassword", "查询串和片段;不合法时Back空。
     */
    fun normalizePrefix(raw: String): String? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        if (!url.isHttps) return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (url.query != null || url.fragment != null) return null
        if (url.host.isBlank()) return null
        val base = url.newBuilder().query(null).fragment(null).build().toString()
        return base.trimEnd('/') + "/"
    }

    fun host(prefix: String): String = prefix.toHttpUrlOrNull()?.host.orEmpty()

    /**
     * 一次Update按顺序尝试的完整Address:User镜像(Turn on时,按列表顺序)在前,GitHub official永远Last。
     * Turn off镜像or列表为空时只有官方Address。
     */
    fun candidates(officialUrl: String, settings: MirrorSettings): List<String> = buildList {
        if (settings.enabled) settings.mirrors.forEach { add(it.prefix + officialUrl) }
        add(officialUrl)
    }.distinct()
}

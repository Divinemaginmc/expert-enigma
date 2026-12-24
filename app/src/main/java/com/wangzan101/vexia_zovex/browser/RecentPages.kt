package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/** Recently opened的一页:URL", "Title(读不到时为空)", "Open的Time。 */
data class RecentPage(val url: String, val title: String, val openedAtMs: Long)

/**
 * Browser页的History:User在 Vexia Zovex 的Browser页里Open过的Web,Recent的在前,至多 [limit] 条。
 * 同一URL(不计 # 后面的部分)只留一条,再Open时挪到最前", "TitleUse成New的。
 * Start page只列Recent [START_LIMIT] 条,历史页列All。
 * 存在 App 私有Directory的一个 JSON Files里;Files坏了就从空表重NewFrom。
 */
class RecentPages(dir: File, private val limit: Int = LIMIT, private val clock: () -> Long = System::currentTimeMillis) {
    private val file = File(dir, FILE)
    private val _entries = MutableStateFlow(load())

    /** Recent的在前。 */
    val entries: StateFlow<List<RecentPage>> = _entries.asStateFlow()

    @Synchronized
    fun add(url: String, title: String?) {
        val key = key(url)
        if (key.isEmpty()) return
        val page = RecentPage(url.trim(), title?.trim().orEmpty(), clock())
        val rest = _entries.value.filter { key(it.url) != key }
        save((listOf(page) + rest).take(limit))
    }

    /** Current页Title后到时补Up:只Change已有的那一条,不挪Location。 */
    @Synchronized
    fun retitle(url: String, title: String) {
        val key = key(url)
        val t = title.trim()
        if (t.isEmpty() || _entries.value.none { key(it.url) == key && it.title != t }) return
        save(_entries.value.map { if (key(it.url) == key) it.copy(title = t) else it })
    }

    /** 删掉一条;None这一条时为 false。 */
    @Synchronized
    fun remove(url: String): Boolean {
        val key = key(url)
        val rest = _entries.value.filter { key(it.url) != key }
        if (rest.size == _entries.value.size) return false
        save(rest)
        return true
    }

    @Synchronized
    fun clear() {
        save(emptyList())
    }

    private fun key(url: String) = url.trim().substringBefore('#')

    private fun load(): List<RecentPage> {
        if (!file.isFile) return emptyList()
        return try {
            (Json.parseToJsonElement(file.readText()) as? JsonArray)?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val url = (o["url"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
                RecentPage(url, (o["title"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty(), (o["at"] as? JsonPrimitive)?.longOrNull ?: 0L)
            }.orEmpty().take(limit)
        } catch (e: SerializationException) {
            emptyList()
        }
    }

    private fun save(list: List<RecentPage>) {
        _entries.value = list
        file.parentFile?.mkdirs()
        val json = JsonArray(list.map { buildJsonObject { put("url", it.url); put("title", it.title); put("at", it.openedAtMs) } }).toString()
        // 先写临时Files再Rename chat,写到一半被杀不会留Down半个Files
        AtomicFiles.write(file, json, durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
    }

    companion object {
        /** History最多留这么多条。 */
        const val LIMIT = 500
        /** Start page「Recently opened」只列这么多条。 */
        const val START_LIMIT = 10
        private const val FILE = "browser_recent.json"
    }
}

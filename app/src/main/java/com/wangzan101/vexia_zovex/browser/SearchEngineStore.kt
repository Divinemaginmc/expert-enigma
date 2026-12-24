package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/** Browser可选的Search engine:Current选的和User自己加的。 */
data class SearchEngineChoices(val selected: SearchEngineSpec, val custom: List<CustomSearchEngine>) {
    /** Choose列表里的All:Built in在前,Custom在后。 */
    val all: List<SearchEngineSpec> get() = SearchEngine.entries + custom
}

/**
 * User在Start page选的Search engine和Custom的Search engine,Down次Open还是这样。
 * 存在 App 私有Directory的一个 JSON Files里;Files不存在", "坏了or认不出来时用 [SearchEngine.Bing]", "NoneCustom。
 */
class SearchEngineStore(dir: File) {
    private val file = File(dir, FILE)
    private val _choices = MutableStateFlow(load())

    val choices: StateFlow<SearchEngineChoices> = _choices.asStateFlow()

    @Synchronized
    fun set(engine: SearchEngineSpec) {
        val c = _choices.value
        if (c.selected.id == engine.id) return
        _choices.value = c.copy(selected = engine)
        save(_choices.value)
    }

    /** 加一个Custom search engine并Use成它;同一个 id 已经有了就不动。 */
    @Synchronized
    fun addCustom(engine: CustomSearchEngine) {
        val c = _choices.value
        if (c.custom.any { it.id == engine.id }) return
        _choices.value = SearchEngineChoices(engine, c.custom + engine)
        save(_choices.value)
    }

    /** 删掉一个Custom search engine;删的是Current选的就Use回Bing。 */
    @Synchronized
    fun removeCustom(id: String) {
        val c = _choices.value
        val rest = c.custom.filterNot { it.id == id }
        if (rest.size == c.custom.size) return
        val selected = if (c.selected.id == id) SearchEngine.Bing else c.selected
        _choices.value = SearchEngineChoices(selected, rest)
        save(_choices.value)
    }

    private fun load(): SearchEngineChoices {
        if (!file.isFile) return SearchEngineChoices(SearchEngine.Bing, emptyList())
        return runCatching {
            val root = Json.parseToJsonElement(file.readText()) as? JsonObject ?: return@runCatching null
            val custom = (root["custom"] as? JsonArray)?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val id = (o["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
                val name = (o["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
                val template = (o["template"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
                CustomSearchEngine.create(id, name, template)
            }.orEmpty().distinctBy { it.id }
            val selectedId = (root["selected"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            SearchEngineChoices(custom.firstOrNull { it.id == selectedId } ?: SearchEngine.fromId(selectedId) ?: SearchEngine.Bing, custom)
        }.getOrNull() ?: SearchEngineChoices(SearchEngine.Bing, emptyList())
    }

    private fun save(choices: SearchEngineChoices) {
        runCatching {
            file.parentFile?.mkdirs()
            val json = buildJsonObject {
                put("selected", choices.selected.id)
                put(
                    "custom",
                    JsonArray(
                        choices.custom.map { e ->
                            buildJsonObject {
                                put("id", e.id)
                                put("name", e.displayName)
                                put("template", e.template)
                            }
                        },
                    ),
                )
            }.toString()
            // 先写临时Files再Rename chat,写到一半被杀不会留Down半个Files
            AtomicFiles.write(file, json, durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
        }
    }

    private companion object {
        const val FILE = "browser_search_engines.json"
    }
}

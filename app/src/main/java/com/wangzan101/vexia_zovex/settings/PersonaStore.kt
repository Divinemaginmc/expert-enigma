package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.prompt.PersonaPrompt
import com.wangzan101.vexia_zovex.core.prompt.PersonaStyle
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * 一份Persona:Name", "简介", "一组选项和一段Notes词正文。选项和正文由 [com.wangzan101.vexia_zovex.core.prompt.PersonaPrompt] 拼进系统Notes词,
 * 固定头尾由代码写死。PersonaDon’t sendTools", "Permissions", "MemoryorModel,也不参与它们的Choose。
 */
@Serializable
data class Persona(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = " ",
    val prompt: String,
    /** 界面Up选的选项;旧Files里None这一项时全是DefaultValue。 */
    val style: PersonaStyle = PersonaStyle.DEFAULT,
    /** Nickname:助理的自称;空着就是Default的 Vexia Zovex。进Notes词前由 [PersonaPrompt.nickname] 清洗。 */
    val nickname: String = " ",
    /** 每次Save +1;v1 只保留最New正文,旧修订不保留。 */
    val revision: Int = 1,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** v1 不发Built in示例;字段预留给以后随Package发布。 */
    val builtin: Boolean = false,
)

/** 这一套的自称:清洗过的Nickname,没填就是 Vexia Zovex。 */
val Persona.assistant: String get() = PersonaPrompt.nickname(nickname)

/** 这一套实际Up什么都不Change:选项全Default", "NoneInstructions", "Nickname也是Default的。 */
val Persona.changesNothing: Boolean
    get() = style.isDefault && prompt.isBlank() && assistant == PersonaPrompt.DEFAULT_NICKNAME

@Serializable
private data class PersonaFile(
    val version: Int = 1,
    val personas: List<Persona> = emptyList(),
    /** Settings里选的", "NowIn use的那一套的 id;None为 null(旧FilesNone这一项,等于NoneIn use的)。 */
    val active: String? = null,
)

/**
 * PersonaSettings:`files/settings/personas.json`。原子写", "带Versions号,读不懂时把原Files另存成 `.bad-<Time>` 并当空列表。
 * 除了Persona列表,还记着Settings里选的「In use的那一套」([activeId]);它和列表在同一次写盘里一起落Down,
 * 所以不会出现In use的指向一个已经不在的Persona。
 * 不含密钥,不加密;同一进程一份,由 [com.wangzan101.vexia_zovex.VexiaZovexApp] 给出。
 */
class PersonaStore(private val dir: File) {
    private val file = File(dir, "personas.json")
    // coerceInputValues:选项里不认识的取Value(以后的Versions", "手Change的Files)按Default读,不让整份Files被当成坏Files
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val _personas: MutableStateFlow<List<Persona>>
    private val _activeId: MutableStateFlow<String?>

    init {
        val loaded = load()
        _personas = MutableStateFlow(loaded.personas)
        _activeId = MutableStateFlow(loaded.active)
    }

    val personas: StateFlow<List<Persona>> = _personas.asStateFlow()

    /** Settings里选的In use的那一套的 id;None选", "or选的那一套被删了为 null。 */
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    /** In use的那一套;None为 null(Vexia Zovex 按平常的方式Talk)。 */
    fun active(): Persona? = get(_activeId.value)

    /** 选用一套([id] 必须在列表里),or传 null 回到NoneIn use的。写进去了Back true。 */
    @Synchronized fun setActive(id: String?): Boolean {
        if (id != null && get(id) == null) return false
        if (id == _activeId.value) return true
        return runCatching { save(_personas.value, id); true }.getOrDefault(false)
    }

    fun get(id: String?): Persona? = id?.takeIf(ID::matches)?.let { key -> _personas.value.firstOrNull { it.id == key } }

    @Synchronized fun add(
        name: String, description: String, prompt: String, style: PersonaStyle = PersonaStyle.DEFAULT,
    ): Result<Persona> = runCatching {
        val now = System.currentTimeMillis()
        val persona = Persona(
            name = name.trim(), description = description.trim(), prompt = prompt.trim(), style = style,
            createdAt = now, updatedAt = now,
        )
        validate(persona)
        checkRoom()
        save(_personas.value + persona)
        persona
    }

    /**
     * ChangeIn use的那一套,当场写Down去。None yetIn use的时,用 [defaultName] New一套并设为In use(同一次写盘),
     * UserNone先「建一个Persona」再调;但Change完仍然什么都不Change变(选项全Default", "Instructions为空", "Nickname是Default的)时不建,免得留Down一套空的。
     */
    @Synchronized fun editActive(defaultName: String, change: (Persona) -> Persona): Result<Persona> = runCatching {
        val current = active()
        if (current != null) return@runCatching update(change(current)).getOrThrow()
        val now = System.currentTimeMillis()
        val created = change(Persona(name = defaultName.trim().take(PersonaPrompt.MAX_NAME), prompt = " ", createdAt = now, updatedAt = now))
        if (created.changesNothing) return@runCatching created
        validate(created)
        checkRoom()
        save(_personas.value + created, created.id)
        created
    }

    /** New一套全Default的并设为In use:UserNew就是为了马Up去调,全Default的一套不会让 Vexia Zovex 变样。 */
    @Synchronized fun create(name: String): Result<Persona> = runCatching {
        val now = System.currentTimeMillis()
        val persona = Persona(name = name.trim(), prompt = " ", createdAt = now, updatedAt = now)
        validate(persona)
        checkRoom()
        save(_personas.value + persona, persona.id)
        persona
    }

    @Synchronized fun rename(id: String, name: String): Result<Persona> = runCatching {
        update((get(id) ?: error("persona not found")).copy(name = name.trim())).getOrThrow()
    }

    @Synchronized fun update(persona: Persona): Result<Persona> = runCatching {
        validate(persona)
        val existing = _personas.value.firstOrNull { it.id == persona.id } ?: error("persona not found")
        // Content没变就不写", "不涨修订号(界面Up点了Now已经选着的那一档)
        if (persona.copy(revision = existing.revision, createdAt = existing.createdAt, updatedAt = existing.updatedAt, builtin = existing.builtin) == existing) {
            return@runCatching existing
        }
        val next = persona.copy(
            revision = existing.revision + 1,
            createdAt = existing.createdAt,
            updatedAt = System.currentTimeMillis(),
            builtin = existing.builtin,
        )
        save(_personas.value.map { if (it.id == persona.id) next else it })
        next
    }

    /** Make a copy,Name由界面给(各Language的「副本」写法不一样),太长就截;Copy出来的不是In use的。 */
    @Synchronized fun duplicate(id: String, name: (String) -> String = { "$it (copy)" }): Result<Persona> = runCatching {
        val source = get(id) ?: error("persona not found")
        val now = System.currentTimeMillis()
        val copy = source.copy(
            id = UUID.randomUUID().toString(), name = name(source.name).trim().take(PersonaPrompt.MAX_NAME),
            revision = 1, createdAt = now, updatedAt = now, builtin = false,
        )
        validate(copy)
        checkRoom()
        save(_personas.value + copy)
        copy
    }

    @Synchronized fun delete(id: String): Boolean {
        val existing = get(id) ?: return false
        if (existing.builtin) return false
        val next = _personas.value.filterNot { it.id == id }
        // 删的正是In use的那一套:同一次写盘里把In use的清掉
        return runCatching { save(next, _activeId.value.takeIf { it != id }); true }.getOrDefault(false)
    }

    private fun checkRoom() = check(_personas.value.size < MAX_PERSONAS) { "too many personas" }

    private fun validate(persona: Persona) {
        require(ID.matches(persona.id)) { "invalid persona id" }
        require(persona.name.isNotBlank()) { "name is required" }
        require(persona.name.length <= PersonaPrompt.MAX_NAME) { "name is too long" }
        require(persona.description.length <= MAX_DESCRIPTION) { "description is too long" }
        require(persona.prompt.length <= PersonaPrompt.MAX_PROMPT_CHARS) { "prompt is too long" }
        require(PersonaPrompt.nicknameAccepted(persona.nickname)) { "nickname has characters that cannot be used" }
    }

    @Synchronized private fun save(list: List<Persona>, active: String? = _activeId.value) {
        dir.mkdirs()
        val text = json.encodeToString(PersonaFile(personas = list, active = active))
        AtomicFiles.write(file, text, durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
        _personas.value = list
        _activeId.value = active
    }

    private class Loaded(val personas: List<Persona>, val active: String?)

    private fun load(): Loaded {
        if (!file.isFile) return Loaded(emptyList(), null)
        return runCatching {
            val stored = json.decodeFromString<PersonaFile>(file.readText())
            val personas = stored.personas.filter { ID.matches(it.id) }
            // In use的必须指向列表里还在的一套(手Change的Files", "旧Versions留Down的悬空 id 都当None)
            Loaded(personas, stored.active?.takeIf { id -> personas.any { it.id == id } })
        }.getOrElse {
            // 读不懂的旧Files留着,别被Down一次Save直接盖掉
            runCatching { AtomicFiles.quarantine(file, AtomicFiles.Quarantine.RenameBad, dedupe = false) }
            Loaded(emptyList(), null)
        }
    }

    companion object {
        const val MAX_DESCRIPTION = 160
        /** 最多存这么多套;够用,又不至于让列表没法看。 */
        const val MAX_PERSONAS = 20
        private val ID = Regex("[A-Za-z0-9_-]{1,64}")

        fun isValidId(id: String?): Boolean = id != null && ID.matches(id)
    }
}

package com.wangzan101.vexia_zovex.core.learn.memory

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一次变更;[undoToken] 交给 [MemoryStore.undo] 可Restore到变更之前。 */
sealed interface Change {
    val undoToken: String

    data class Added(val item: MemoryItem, override val undoToken: String) : Change
    data class Updated(val item: MemoryItem, val before: MemoryItem, override val undoToken: String) : Change
    data class Forgot(val before: MemoryItem, override val undoToken: String) : Change
}

/** 整份读写;加密落盘由 app 层实现。 */
interface MemoryPersistence {
    fun load(): List<MemoryItem>
    fun save(items: List<MemoryItem>)
}

/** [code]:`sensitive`(只有没让记的Automatic提取会碰到)|`too_long`|`memory_full`|`not_found`|`duplicate_id`|`unavailable`(MemoryFiles暂时读不出)。 */
class MemoryRejected(val code: String) : Exception(code)

/**
 * Memory的唯一写入口。所有写方法共用一把锁:并行任务的写入串行化。
 * User没开口让记的(Automatic提取)写入前过 [SensitiveFilter];User亲口让记", "让Change的([userAsked])照存——User的要求就是依据。
 * 每次变更整份落盘;Undo令牌只在内存里保留Recent [UNDO_KEEP] 个。
 */
class MemoryStore(
    private val persistence: MemoryPersistence,
    val clock: () -> Long,
    private val ids: () -> String,
    val limit: Int = 500,
    /**
     * User让 Vexia Zovex 记一件事", "而Content里有User自己没Speak过的具体Value时:false(Default)不收;true 照存,Source记成 `inferred`
     * (见 [MemorySource])。由「Memory与Skills」里的开关定,每次Save时现读。
     */
    val inferenceAllowed: () -> Boolean = { false },
) {
    private val lock = Any()
    // 读不出(密钥库一时Unavailable)时先当空的用,但不许写:写了就会用空表盖掉真正的MemoryFiles
    @Volatile private var loaded = false
    private val _items = MutableStateFlow(tryLoad() ?: emptyList())
    val items: StateFlow<List<MemoryItem>> = _items.asStateFlow()

    /** MemoryFiles这次读到了None;false 时写入一律Refuse(`unavailable`),[reloadIfNeeded] Down次再试。 */
    val available: Boolean get() = loaded

    /** 之前没读出来就再读一次(每个任务From", "每次写入前Calls);读到Back true。 */
    fun reloadIfNeeded(): Boolean = synchronized(lock) {
        if (loaded) return true
        val got = tryLoad() ?: return false
        _items.value = got
        true
    }

    // How-tos(User亲口要求「以后都这样做」)不再等批准:以前存成待批准的读进来就按Worked处理
    private fun tryLoad(): List<MemoryItem>? = try {
        persistence.load().map { if (it.status == MemoryStatus.pending) it.copy(status = MemoryStatus.active) else it }.also { loaded = true }
    } catch (e: Exception) {
        null
    }

    // Insert顺序即New旧顺序,超出时丢最旧的
    private val undos = LinkedHashMap<String, Change>()

    fun add(kind: MemoryKind, content: String, keywords: List<String>, source: MemorySource, userAsked: Boolean = false): Result<Change.Added> = synchronized(lock) {
        if (!reloadIfNeeded()) return Result.failure(MemoryRejected("unavailable"))
        val text = clean(content)
        val kws = cleanKeywords(keywords)
        check(text, kws, source, userAsked)?.let { return Result.failure(it) }
        if (_items.value.size >= limit) return Result.failure(MemoryRejected("memory_full"))
        val now = clock()
        val id = ids()
        if (_items.value.any { it.id == id }) return Result.failure(MemoryRejected("duplicate_id"))
        val item = MemoryItem(
            id = id, kind = kind, content = text, keywords = kws, source = source,
            status = MemoryStatus.active,
            createdAt = now, updatedAt = now,
        )
        commit(_items.value + item)
        Result.success(remember { Change.Added(item, it) })
    }

    /**
     * [keywords]/[source] 为 null 时沿用原Value;Change了Content时 [MemoryItem.replaces] RememberChange之前那份。[userAsked] 同 [add]。
     */
    fun update(id: String, content: String, keywords: List<String>?, source: MemorySource?, userAsked: Boolean = false): Result<Change.Updated> = synchronized(lock) {
        if (!reloadIfNeeded()) return Result.failure(MemoryRejected("unavailable"))
        val matches = _items.value.filter { it.id == id }
        if (matches.size > 1) return Result.failure(MemoryRejected("duplicate_id"))
        val before = matches.singleOrNull() ?: return Result.failure(MemoryRejected("not_found"))
        val text = clean(content)
        val kws = keywords?.let(::cleanKeywords) ?: before.keywords
        val src = source ?: before.source
        check(text, kws, src, userAsked)?.let { return Result.failure(it) }
        val item = before.copy(
            content = text, keywords = kws, source = src, updatedAt = clock(),
            // 还在待批准时再Change,replaces 仍是Up一次批准过的那份(New条目None,为 null):「不要」只回到批准过的Content
            replaces = when {
                before.status == MemoryStatus.pending -> before.replaces
                text != before.content -> before.content
                else -> before.replaces
            },
        )
        commit(_items.value.map { if (it.id == id) item else it })
        Result.success(remember { Change.Updated(item, before, it) })
    }

    fun forget(id: String): Result<Change.Forgot> = synchronized(lock) {
        if (!reloadIfNeeded()) return Result.failure(MemoryRejected("unavailable"))
        val matches = _items.value.filter { it.id == id }
        if (matches.size > 1) return Result.failure(MemoryRejected("duplicate_id"))
        val before = matches.singleOrNull() ?: return Result.failure(MemoryRejected("not_found"))
        commit(_items.value.filter { it.id != id })
        Result.success(remember { Change.Forgot(before, it) })
    }

    /**
     * 令牌Unknown", "过期or已用过 → false。Undo只在条目仍是这次Change后的Look时才做(之后又被Change过/忘掉 → false),
     * 免得把后来的Change动一并抹掉;New增的Undo也一样,条目在New增之后被Change过就不整条删掉。落盘Error时抛出,令牌保留可Retry。
     */
    fun undo(token: String): Boolean = synchronized(lock) {
        val change = undos[token] ?: return false
        val cur = _items.value
        val next = when (change) {
            is Change.Added -> {
                // New增之后又被Change过(批准后又被ModelChange成待批准", "User在Settings里Change了Content)就不删:删了会把这些Change动
                // 连同原来批准过的How-tos一起抹掉;只看和 [Change.Updated] 同样的字段
                val now = cur.find { it.id == change.item.id }
                if (now != null && (now.content != change.item.content || now.keywords != change.item.keywords || now.source != change.item.source)) return false
                cur.filter { it.id != change.item.id }
            }
            is Change.Updated -> {
                // 只看这次Change动的字段;之后的Use计数", "Pin不算「又被Change过」,Restore时也保留
                val now = cur.find { it.id == change.item.id }
                if (now == null || now.content != change.item.content || now.keywords != change.item.keywords || now.source != change.item.source) return false
                val restored = change.before.copy(useCount = now.useCount, lastUsedAt = now.lastUsedAt, pinned = now.pinned)
                cur.map { if (it.id == restored.id) restored else it }
            }
            is Change.Forgot -> cur.filter { it.id != change.before.id } + change.before
        }
        commit(next)
        undos.remove(token)
        true
    }

    fun setPinned(id: String, pinned: Boolean): Unit = synchronized(lock) {
        if (!loaded) return
        val cur = _items.value
        if (cur.none { it.id == id }) return
        commit(cur.map { if (it.id == id) it.copy(pinned = pinned) else it })
    }

    fun markUsed(ids: List<String>): Unit = synchronized(lock) {
        if (ids.isEmpty() || !loaded) return
        val set = ids.toSet()
        val now = clock()
        commit(_items.value.map { if (it.id in set) it.copy(useCount = it.useCount + 1, lastUsedAt = now) else it })
    }

    /** User要AllClear:读不出的原Files也一并用空表覆盖,这正是User的意思。 */
    fun clearAll(): Unit = synchronized(lock) {
        undos.clear()
        loaded = true
        commit(emptyList())
    }

    private fun check(content: String, keywords: List<String>, source: MemorySource, userAsked: Boolean): MemoryRejected? {
        if (content.isEmpty() || content.length > MAX_CONTENT) return MemoryRejected("too_long")
        if (userAsked) return null
        val texts = listOf(content) + keywords + listOfNotNull(source.quote)
        if (texts.any { SensitiveFilter.hit(it) != null }) return MemoryRejected("sensitive")
        return null
    }

    private fun cleanKeywords(keywords: List<String>) =
        keywords.map(::clean).filter { it.isNotEmpty() }.distinct().take(MAX_KEYWORDS)

    private fun commit(next: List<MemoryItem>) {
        // 兜底:任何写入都不能在没读到原Files时发生
        check(loaded) { "memory not loaded" }
        persistence.save(next)
        _items.value = next
    }

    private fun <C : Change> remember(make: (String) -> C): C {
        val change = make(ids())
        undos[change.undoToken] = change
        while (undos.size > UNDO_KEEP) undos.remove(undos.keys.first())
        return change
    }

    companion object {
        const val MAX_CONTENT = 200
        const val MAX_KEYWORDS = 8
        const val UNDO_KEEP = 50
        private val WHITESPACE = Regex("\\s+")

        // Use行", "连续空白压成一个空格:Memory块按行编号,Content里不能有Use行
        private fun clean(content: String) = WHITESPACE.replace(content.trim(), " ")

        /** Input框里的字数按存进去的Look算([clean] 之后),免得和实际能不能存对不Up。 */
        fun storedLength(content: String): Int = clean(content).length
    }
}

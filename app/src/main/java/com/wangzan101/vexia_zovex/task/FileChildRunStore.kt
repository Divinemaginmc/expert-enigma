package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.run.ChildPhase
import com.wangzan101.vexia_zovex.core.run.ChildRecord
import com.wangzan101.vexia_zovex.core.run.ChildRunStore
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** 子 Run 的独立账本；重启时Running的子 Run 变成Unknown，绝不Automatic重跑or给User单独投递。 */
class FileChildRunStore(
    private val file: File,
    /** 已Until的子 Run 最多保留的条数；Running的一律保留。 */
    private val maxEnded: Int = LEDGER_MAX_ENDED,
) : ChildRunStore {
    private val records = linkedMapOf<String, ChildRecord>()

    init {
        if (file.isFile) runCatching { Json.decodeFromString<List<ChildRecord>>(file.readText()) }.onSuccess { loaded ->
            loaded.forEach { records[it.id] = if (it.phase == ChildPhase.Running) it.copy(phase = ChildPhase.Unknown) else it }
            if (loaded.any { it.phase == ChildPhase.Running }) persist()
        }.onFailure { AtomicFiles.quarantine(file, AtomicFiles.Quarantine.CopyCorrupt) }
    }

    @Synchronized override fun save(record: ChildRecord) {
        // 先写盘再Change内存(和运行账本", "送达账本一样):写Error时内存仍和盘Up一致
        val next = LinkedHashMap(records).apply { put(record.id, record) }
        // Running的不能丢；已Until的只留Recent的，账本才不会随UseNone限增长
        val retained = retainRecent(next, maxEnded, listOf(record.id)) { it.phase != ChildPhase.Running }
        persist(retained.values.toList())
        records.clear()
        records.putAll(retained)
    }
    @Synchronized override fun get(id: String) = records[id]
    @Synchronized override fun all() = records.values.toList()

    private fun persist(all: List<ChildRecord> = records.values.toList()) {
        file.parentFile?.mkdirs()
        val ok = AtomicFiles.write(file, Json.encodeToString(all), durable = true, move = AtomicFiles.Move.Rename)
        check(ok) { "child run store rename failed" }
    }
}

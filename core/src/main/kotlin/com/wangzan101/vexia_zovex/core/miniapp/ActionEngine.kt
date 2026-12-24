package com.wangzan101.vexia_zovex.core.miniapp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.ZoneId

/** 一次动作的结果。 */
sealed interface ActionResult {
    /** 写进去了：[batch] 是Undo编号，[rows] 是受影响的 _id；[note] 是附带的Speak明：Undo时Speak明Skipped了什么，Script动作时是Script给的 message。 */
    data class Wrote(val batch: Long, val op: String, val rows: List<Long>, val note: String? = null) : ActionResult

    /** 查询or汇总的结果；[total] 是不截断时的行数。 */
    data class Rows(val columns: List<String>, val rows: List<List<JsonElement>>, val total: Int) : ActionResult

    /** 没执行，库没动；[code] 给程序分辨，[message] 是一句英文。 */
    data class Rejected(val code: String, val message: String) : ActionResult

    /** ask_vexia_zovex", "ai", "script 这几种不由引擎执行，原样交回Calls方去办（库没动）。 */
    data class Deferred(val action: String, val decl: ActionDecl, val params: JsonObject) : ActionResult
}

/**
 * Change log的一行（[ActionEngine.recent]）：第 [batch] 批里 [action]（Undo是 `undo:<批次>`）对 [table] 做的 [op]，
 * [source] 是写入Source，[summary] 形如 `entries +1`。
 */
data class LogLine(val batch: Long, val atMs: Long, val source: String, val action: String, val op: String, val table: String, val summary: String)

/**
 * 执行一个Mini apps清单里声明的动作（设计稿 §7.1", "§7.3）。写入是唯一入口：参数按列校验，
 * 内部列 _created", "_updated", "_source 由这里填；每次写入是一批，和 _vexia_zovex_log 里的Change log在同一个事务里。
 * Undo按批进行，只Restore「之后没再被Change过」的字段。每次Submit了写入orUndo后调 [onWrite]（DataVersions号加一用）。
 */
class ActionEngine(
    private val db: SqlDb,
    private val manifest: MiniAppManifest,
    private val clock: () -> Long,
    private val zone: ZoneId,
    private val onWrite: () -> Unit = {},
) {
    /** 跑一个动作。写动作自成一批；查询不写日志；ask_vexia_zovex", "ai", "script Back [ActionResult.Deferred]。 */
    fun run(action: String, params: JsonObject, source: String): ActionResult {
        val decl = manifest.actions[action] ?: return noAction(action)
        return try {
            when (decl.kind) {
                ActionKind.insert, ActionKind.update, ActionKind.delete -> write(listOf(action to params), source)
                ActionKind.query -> query(decl, params)
                ActionKind.aggregate -> aggregate(decl, params)
                ActionKind.ask_vexia_zovex, ActionKind.ai, ActionKind.script -> ActionResult.Deferred(action, decl, params)
            }
        } catch (e: Reject) {
            e.result
        }
    }

    /** 几个写动作合成一批（Script", "Data source一次写多行用）；任何一个不行就All不写。 */
    fun runBatch(writes: List<Pair<String, JsonObject>>, source: String): ActionResult {
        if (writes.isEmpty()) return ActionResult.Rejected("bad_params", "no writes")
        writes.forEach { (name, _) ->
            val decl = manifest.actions[name] ?: return noAction(name)
            if (decl.kind !in WRITE_KINDS) return ActionResult.Rejected("not_write", "\"$name\" is not a write action")
        }
        return try {
            write(writes, source)
        } catch (e: Reject) {
            e.result
        }
    }

    /**
     * Undo第 [batch] 批：按 seq 倒序，Insert的删掉", "删掉的放回", "Change的Change回。Change过的字段只在CurrentValue仍是那批写入的Value时才Change回；
     * 之后又被Change过的字段", "后来的Versions删掉的表和列", "已经不在（or已经回来）的行都Skipped，写进 note。Undo本身是New的一批。
     */
    fun undo(batch: Long, source: String): ActionResult {
        val now = clock()
        val result = try {
            db.tx {
                val mark = "undone:$batch"
                if (db.query("SELECT 1 FROM _vexia_zovex_meta WHERE key = ?", listOf(mark)).rows.isNotEmpty()) {
                    reject("already_undone", "batch $batch was already undone")
                }
                val entries = db.query(
                    "SELECT tbl, row, op, old, new FROM _vexia_zovex_log WHERE batch = ? ORDER BY seq DESC", listOf(batch),
                ).rows.map { LogEntry(it[0] as String, it[1] as Long, it[2] as String, parse(it[3]), parse(it[4])) }
                if (entries.isEmpty()) reject("no_batch", "no batch $batch in the change log (it keeps 30 days)")

                val dropped = entries.map { it.table }.distinct().filterTo(mutableSetOf()) {
                    BatchNumbers.lastTableDrop(db, it) >= batch
                }
                // 旧Versions删表时NoneRecords。后来真正Insert过同一编号，就不能再Undo原来那行。
                // UndoDelete时写的 insert 是把同一行放回来，仍可ResumeUndo这行Earlier的Actions。
                val reused = db.query(
                    "SELECT DISTINCT tbl, row FROM _vexia_zovex_log WHERE batch > ? AND op = 'insert' AND action NOT LIKE 'undo:%'",
                    listOf(batch),
                ).rows.mapTo(mutableSetOf()) { it[0] as String to it[1] as Long }
                val log = Log(nextBatch(), now, "undo:$batch", source)
                val skips = Skips(multiRow = entries.distinctBy { it.table to it.row }.size > 1)
                val rows = entries.mapNotNull { entry ->
                    when {
                        entry.table in dropped -> null.also { skips.tables += entry.table }
                        (entry.table to entry.row) in reused -> null.also { skips.goneRows += "${entry.table}#${entry.row}" }
                        else -> undoEntry(entry, log, skips, now)
                    }
                }.distinct()
                if (rows.isEmpty()) reject("nothing_to_undo", "nothing left to undo in batch $batch: ${skips.note()}")
                db.exec("INSERT INTO _vexia_zovex_meta (key, value) VALUES (?, ?)", listOf(mark, log.batch.toString()))
                prune(now, log.batch)
                ActionResult.Wrote(log.batch, "undo", rows, skips.note())
            }
        } catch (e: Reject) {
            return e.result
        }
        onWrite()
        return result
    }

    /** Insert了 [table] 第 [row] 行的最New一批（Undo把删掉的行放回时记的也是Insert）；Change log里None为 null。 */
    fun insertBatch(table: String, row: Long): Long? = db.query(
        "SELECT batch FROM _vexia_zovex_log WHERE tbl = ? AND row = ? AND op = 'insert' ORDER BY batch DESC LIMIT 1", listOf(table, row),
    ).rows.firstOrNull()?.single() as Long?

    /**
     * Change log里Recent的 [limit] 行（管理页「Change log」用），New的在前。一批里同一个动作对同一张表的同一种Actions合成一行，
     * [LogLine.summary] 写成「表 +行数」（Insert）", "「表 ~行数」（Change）", "「表 -行数」（删）。
     */
    fun recent(limit: Int): List<LogLine> = db.query(
        "SELECT batch, max(at), min(source), coalesce(action, ''), op, tbl, count(DISTINCT row) FROM _vexia_zovex_log " +
            "GROUP BY batch, action, tbl, op ORDER BY batch DESC, min(seq) LIMIT ?",
        listOf(limit.coerceAtLeast(0)),
    ).rows.map { r ->
        val op = r[4] as String
        val table = r[5] as String
        LogLine(r[0] as Long, r[1] as Long, r[2] as String, r[3] as String, op, table, "$table ${OP_SIGNS[op] ?: "?"}${r[6]}")
    }

    /** 已经Undo过的批次（Change log里还在的）；管理页据此不再给「Undo」。 */
    fun undone(): Set<Long> = db.query("SELECT substr(key, 8) FROM _vexia_zovex_meta WHERE key LIKE 'undone:%'")
        .rows.mapNotNull { (it.single() as String).toLongOrNull() }.toSet()

    /** 每张表的行数（名片", "Export确认用）。 */
    fun counts(): Map<String, Int> = manifest.tables.keys.associateWith { t ->
        (db.query("SELECT count(*) FROM ${SchemaSql.quote(t)}").rows.single().single() as Long).toInt()
    }

    // ---- 写入 ----

    private fun write(writes: List<Pair<String, JsonObject>>, source: String): ActionResult {
        val now = clock()
        val result = db.tx {
            val log = Log(nextBatch(), now, null, source)
            val rows = writes.mapIndexed { i, (name, params) ->
                try {
                    writeOne(log, name, manifest.actions.getValue(name), params, now)
                } catch (e: Reject) {
                    // 一批多条时Speak清是第几条
                    if (writes.size == 1) throw e
                    throw Reject(e.result.copy(message = "#${i + 1} $name: ${e.result.message}"))
                }
            }
            prune(now, log.batch)
            val ops = writes.map { manifest.actions.getValue(it.first).kind.name }.distinct()
            ActionResult.Wrote(log.batch, ops.singleOrNull() ?: "mixed", rows.distinct())
        }
        onWrite()
        return result
    }

    /** 执行一条写动作，Back受影响行的 _id。 */
    private fun writeOne(log: Log, name: String, decl: ActionDecl, params: JsonObject, now: Long): Long {
        val (table, t) = table(decl)
        val accepted = when (decl.kind) {
            ActionKind.delete -> emptySet()
            else -> (decl.params ?: t.columns.keys.toList()).toSet()
        }
        checkParams(params, accepted, idAllowed = decl.kind != ActionKind.insert)
        val q = SchemaSql.quote(table)
        return when (decl.kind) {
            ActionKind.insert -> {
                val values = t.columns.mapValues { (col, cd) ->
                    val v = if (col in params) convert(col, cd, params.getValue(col), now) else defaultOf(col, cd, now)
                    if (v == null && cd.required) reject("bad_params", "$col is required")
                    v
                }
                val cols = listOf("_created", "_updated", "_source") + values.keys
                db.exec(
                    "INSERT INTO $q (${cols.joinToString(", ", transform = SchemaSql::quote)}) VALUES (${cols.joinToString(", ") { "?" }})",
                    listOf<Any?>(now, now, log.source) + values.values,
                )
                val id = db.query("SELECT last_insert_rowid()").rows.single().single() as Long
                log.add(name, table, id, "insert", null, readRow(table, id))
                id
            }
            ActionKind.update -> {
                val id = rowId(params)
                val fields = params.filterKeys { it != "_id" }
                if (fields.isEmpty()) reject("bad_params", "nothing to update")
                val values = fields.mapValues { (col, v) ->
                    val cd = t.columns[col] ?: reject("bad_manifest", "no column \"$col\" ")
                    convert(col, cd, v, now).also { if (it == null && cd.required) reject("bad_params", "$col is required") }
                }
                val before = readRow(table, id) ?: noRow(table, id)
                db.exec(
                    "UPDATE $q SET ${values.keys.joinToString(" ") { "${SchemaSql.quote(it)} = ?, " }}_updated = ? WHERE _id = ?",
                    values.values.toList() + now + id,
                )
                val after = readRow(table, id)!!
                log.add(name, table, id, "update", before.only(values.keys), after.only(values.keys))
                id
            }
            ActionKind.delete -> {
                val id = rowId(params)
                val before = readRow(table, id) ?: noRow(table, id)
                db.exec("DELETE FROM $q WHERE _id = ?", listOf(id))
                log.add(name, table, id, "delete", before, null)
                id
            }
            else -> error("not a write: ${decl.kind}")
        }
    }

    /** 参数名都要在 [accepted] 里；内部列由引擎填，不收（_id 只在Change", "删时用来指行）。 */
    private fun checkParams(params: JsonObject, accepted: Set<String>, idAllowed: Boolean) {
        params.keys.forEach { k ->
            when {
                k == "_id" && idAllowed -> Unit
                k in INTERNAL_COLUMNS -> reject("bad_params", "parameter \"$k\" is filled in automatically")
                k !in accepted -> reject("bad_params", "unknown parameter \"$k\" ")
            }
        }
    }

    private fun rowId(params: JsonObject): Long {
        val v = params["_id"] ?: reject("bad_params", "_id is required")
        return (v as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull()
            ?: reject("bad_params", "_id: expected an integer row id")
    }

    private fun convert(name: String, cd: ColumnDecl, v: JsonElement, now: Long): Any? =
        Values.toDb(name, cd, v, now, zone).getOrElse { reject("bad_params", it.message ?: "$name: bad value") }

    private fun defaultOf(col: String, cd: ColumnDecl, now: Long): Any? = try {
        Values.defaultOf(cd, now, zone)
    } catch (e: IllegalArgumentException) {
        reject("bad_manifest", "$col: bad default (${e.message})")
    }

    // ---- 查询 ----

    private fun query(decl: ActionDecl, params: JsonObject): ActionResult {
        val (table, t) = table(decl)
        val (where, args) = filters(decl, t, params)
        val cols = listOf("_id") + t.columns.keys + "_source"
        // 排序列相同时按 _id，结果稳定
        val order = decl.orderBy?.let { orderBy(it, t) + ", _id" } ?: "_id"
        val r = db.query(
            "SELECT ${cols.joinToString(", ", transform = SchemaSql::quote)} FROM ${SchemaSql.quote(table)}$where ORDER BY $order",
            args, maxRows = decl.limit ?: DEFAULT_LIMIT,
        )
        val decls = cols.map { columnDecl(t, it)!! }
        return ActionResult.Rows(cols, r.rows.map { row -> row.mapIndexed { i, v -> Values.fromDb(decls[i], v) } }, r.total)
    }

    /** 汇总：Output列名为分组列", "count", "sum_<列>", "avg_<列>", "min_<列>", "max_<列>；money 列按元给出。 */
    private fun aggregate(decl: ActionDecl, params: JsonObject): ActionResult {
        val (table, t) = table(decl)
        val (where, args) = filters(decl, t, params)
        // Output列：Name", "SQL 表达式", "把库里的ValueUse成 JSON 的办法
        val outputs = buildList<Triple<String, String, (Any?) -> JsonElement>> {
            decl.groupBy.forEach { c -> val cd = known(t, c); add(Triple(c, SchemaSql.quote(c)) { v -> Values.fromDb(cd, v) }) }
            if (decl.count) add(Triple("count", "count(*)", ::number))
            decl.sum.forEach { c -> val cd = known(t, c); add(Triple("sum_$c", "sum(${SchemaSql.quote(c)})") { v -> if (cd.type == ColType.money) yuan(v) else number(v) }) }
            decl.avg.forEach { c -> val cd = known(t, c); add(Triple("avg_$c", "avg(${SchemaSql.quote(c)})") { v -> if (cd.type == ColType.money) yuan(v) else number(v) }) }
            decl.min.forEach { c -> val cd = known(t, c); add(Triple("min_$c", "min(${SchemaSql.quote(c)})") { v -> Values.fromDb(cd, v) }) }
            decl.max.forEach { c -> val cd = known(t, c); add(Triple("max_$c", "max(${SchemaSql.quote(c)})") { v -> Values.fromDb(cd, v) }) }
        }
        if (outputs.isEmpty()) reject("bad_manifest", "aggregate has nothing to compute")
        val groups = decl.groupBy.joinToString(", ", transform = SchemaSql::quote)
        // orderBy 只能是表里的列；不是分组列时按分组列排
        val order = decl.orderBy?.takeIf { it.trim().split(WS)[0] in decl.groupBy }?.let { orderBy(it, t) } ?: groups
        val sql = "SELECT ${outputs.joinToString(", ") { "${it.second} AS ${SchemaSql.quote(it.first)}" }} FROM ${SchemaSql.quote(table)}$where" +
            (if (groups.isNotEmpty()) " GROUP BY $groups" else " ") + (if (order.isNotEmpty()) " ORDER BY $order" else " ")
        val r = db.query(sql, args, maxRows = decl.limit ?: DEFAULT_LIMIT)
        return ActionResult.Rows(outputs.map { it.first }, r.rows.map { row -> row.mapIndexed { i, v -> outputs[i].third(v) } }, r.total)
    }

    /**
     * 按给了的参数拼 WHERE：参数名是 filters 的键，Value按对应列的类型Use算；JSON null 当没给。
     * Time列的界只给Date时，比较符的意思不变", "按那一整天算：< 是那天之前，<= 到那天Until，> 是那天之后，>= 从那天 0 点起。
     */
    private fun filters(decl: ActionDecl, t: TableDecl, params: JsonObject): Pair<String, List<Any?>> {
        params.keys.firstOrNull { it !in decl.filters }?.let { reject("bad_params", "unknown parameter \"$it\" ") }
        val now = clock()
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any?>()
        decl.filters.forEach { (param, expr) ->
            val v = params[param]?.takeIf { it !is JsonNull } ?: return@forEach
            val parts = expr.trim().split(WS)
            val op = parts.getOrNull(1)?.takeIf { parts.size == 2 && it in FILTER_OPS } ?: reject("bad_manifest", "filter \"$param\": bad expression \"$expr\" ")
            val cd = known(t, parts[0])
            // Time列的界只给了Date：比较的是那一整天。<= 放到那天Until，不然「到 12-31」漏掉 31 号；> 是那天之后，不含那天
            val day = Values.dayOnly(v, now, zone)?.takeIf { cd.type == ColType.time && op in RANGE_OPS }
            args += if (op == "like") {
                (v as? JsonPrimitive)?.content ?: reject("bad_params", "$param: expected a string")
            } else if (day != null) {
                val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                when (op) { "<" -> start; "<=" -> end - 1; ">" -> end - 1; else -> start }
            } else {
                Values.toDb(param, cd, v, now, zone).getOrElse { reject("bad_params", it.message ?: "$param: bad value") }
            }
            clauses += "${SchemaSql.quote(parts[0])} ${op.uppercase()} ?"
        }
        return (if (clauses.isEmpty()) " " else " WHERE " + clauses.joinToString(" AND ")) to args
    }

    /** "<列>" or "<列> asc|desc" → SQL 的 ORDER BY 片段。 */
    private fun orderBy(expr: String, t: TableDecl): String {
        val parts = expr.trim().split(WS)
        val dir = parts.getOrNull(1)?.lowercase()
        if (parts.size > 2 || (dir != null && dir != "asc" && dir != "desc")) reject("bad_manifest", "bad orderBy \"$expr\" ")
        known(t, parts[0])
        return SchemaSql.quote(parts[0]) + if (dir == "desc") " DESC" else " "
    }

    // ---- Undo ----

    /** Undo一条Records，BackRestore的行 _id；整条Skipped时为 null。 */
    private fun undoEntry(e: LogEntry, log: Log, skips: Skips, now: Long): Long? {
        val physical = physicalColumns(e.table)
        if (physical.isEmpty()) return null.also { skips.tables += e.table }
        val q = SchemaSql.quote(e.table)
        val rowName = "${e.table}#${e.row}"
        val current = readRow(e.table, e.row)
        when (e.op) {
            "insert" -> {
                if (current == null) return null.also { skips.goneRows += rowName }
                // Insert后又被Change过（设计稿 §7.3）：行照样删掉，Change过的字段在结果里Speak明跟着没了；内部列（_updated 等）不算
                e.new.orEmpty().forEach { (field, written) ->
                    if (field !in INTERNAL_COLUMNS && field in physical && current[field] != written) skips.removedEdits += skips.field(rowName, field)
                }
                db.exec("DELETE FROM $q WHERE _id = ?", listOf(e.row))
                log.add(null, e.table, e.row, "delete", current, null)
            }
            "delete" -> {
                if (current != null) return null.also { skips.backRows += rowName }
                val old = e.old ?: return null
                val (kept, removed) = old.keys.partition { it in physical }
                removed.forEach { skips.columns += skips.field(rowName, it) }
                db.exec(
                    "INSERT INTO $q (${kept.joinToString(", ", transform = SchemaSql::quote)}) VALUES (${kept.joinToString(", ") { "?" }})",
                    kept.map { toDbValue(old.getValue(it)) },
                )
                log.add(null, e.table, e.row, "insert", null, readRow(e.table, e.row))
            }
            "update" -> {
                if (current == null) return null.also { skips.goneRows += rowName }
                val old = e.old ?: return null
                val restore = mutableMapOf<String, JsonElement>()
                e.new.orEmpty().forEach { (field, written) ->
                    when {
                        field !in physical -> skips.columns += skips.field(rowName, field)
                        current[field] != written -> skips.laterEdits += skips.field(rowName, field)
                        else -> restore[field] = old[field] ?: JsonNull
                    }
                }
                if (restore.isEmpty()) return null
                db.exec(
                    "UPDATE $q SET ${restore.keys.joinToString(" ") { "${SchemaSql.quote(it)} = ?, " }}_updated = ? WHERE _id = ?",
                    restore.values.map(::toDbValue) + now + e.row,
                )
                log.add(null, e.table, e.row, "update", current.only(restore.keys), readRow(e.table, e.row)!!.only(restore.keys))
            }
            else -> return null
        }
        return e.row
    }

    /** Undo时Skipped的东西，按类分开记，Last拼成一句 note。 */
    private class Skips(private val multiRow: Boolean) {
        val laterEdits = mutableListOf<String>()

        /** UndoInsert时这一行之后又被Change过：行删了，这些Change动也跟着没了。 */
        val removedEdits = mutableListOf<String>()
        val columns = mutableListOf<String>()
        val tables = mutableListOf<String>()
        val goneRows = mutableListOf<String>()
        val backRows = mutableListOf<String>()

        /** 一批只动了一行时只写字段名，多行时带Up是哪一行。 */
        fun field(row: String, field: String) = if (multiRow) "$row.$field" else field

        fun note(): String? = listOf(
            "skipped later edits" to laterEdits,
            UNDO_REMOVED_EDITS to removedEdits,
            "skipped removed columns" to columns,
            "skipped removed tables" to tables,
            "skipped rows no longer there" to goneRows,
            "skipped rows already back" to backRows,
        ).filter { it.second.isNotEmpty() }
            .joinToString("; ") { (what, items) -> "$what: ${items.distinct().joinToString(", ")}" }
            .ifEmpty { null }
    }

    private data class LogEntry(val table: String, val row: Long, val op: String, val old: JsonObject?, val new: JsonObject?)

    // ---- Change log ----

    /** 一批写入的Change log；[undoOf] 不为 null 时这一批是Undo，动作名记成它。 */
    private inner class Log(val batch: Long, val at: Long, private val undoOf: String?, val source: String) {
        private var seq = 0L

        fun add(action: String?, table: String, row: Long, op: String, old: JsonObject?, new: JsonObject?) {
            db.exec(
                "INSERT INTO _vexia_zovex_log (batch, seq, at, action, source, tbl, row, op, old, new) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                listOf(batch, ++seq, at, action ?: undoOf, source, table, row, op, old?.let(::encode), new?.let(::encode)),
            )
        }
    }

    /**
     * New批次号是「日志里最Large的」和 _vexia_zovex_meta 里 batch_high（Send过的最Large号）两者较Large的加一，并在同一事务里记回 batch_high。
     * 日志会被清", "库会被Use回Fast照（设计稿 §11.4），只看日志会把告诉过User的Undo编号再发一次。New批次不可能Undone过，残留的Mark删掉。
     */
    private fun nextBatch(): Long {
        val b = BatchNumbers.high(db) + 1
        BatchNumbers.record(db, b)
        db.exec("DELETE FROM _vexia_zovex_meta WHERE key = ?", listOf("undone:$b"))
        return b
    }

    /**
     * 只留 30 days内", "最多 5,000 条；按整批删，免得留DownUndo不全的半批（Current批不删）。
     * 日志里已经None的批次，UndoMark一起删掉。
     */
    private fun prune(now: Long, current: Long) {
        db.exec("DELETE FROM _vexia_zovex_log WHERE at < ? AND batch < ?", listOf(now - LOG_KEEP_MS, current))
        val cutoff = db.query(
            "SELECT batch FROM _vexia_zovex_log ORDER BY batch DESC, seq DESC LIMIT 1 OFFSET ?", listOf(LOG_KEEP_ENTRIES),
        ).rows.firstOrNull()?.single()
        if (cutoff != null) db.exec("DELETE FROM _vexia_zovex_log WHERE batch <= ? AND batch < ?", listOf(cutoff, current))
        db.exec(
            "DELETE FROM _vexia_zovex_meta WHERE key LIKE 'undone:%' AND CAST(substr(key, 8) AS INTEGER) NOT IN (SELECT DISTINCT batch FROM _vexia_zovex_log)",
        )
    }

    // ---- SmallTools ----

    private fun table(decl: ActionDecl): Pair<String, TableDecl> {
        val name = decl.table ?: reject("bad_manifest", "action has no table")
        return name to (manifest.tables[name] ?: reject("bad_manifest", "no table \"$name\" "))
    }

    private fun columnDecl(t: TableDecl, col: String): ColumnDecl? = t.columns[col] ?: INTERNAL_DECLS[col]
    private fun known(t: TableDecl, col: String): ColumnDecl = columnDecl(t, col) ?: reject("bad_manifest", "no column \"$col\" ")

    /** 库里实际有的列（含迁移后留Down的Hide列）；表不在了为空。 */
    private fun physicalColumns(table: String): Set<String> = db.query("PRAGMA table_info(${SchemaSql.quote(table)})").let { r ->
        val i = r.columns.indexOf("name")
        r.rows.map { it[i] as String }.toSet()
    }

    /** 一行的All列，Value按库里的存法（分", "毫秒）放进 JSON；行不在为 null。 */
    private fun readRow(table: String, id: Long): JsonObject? {
        val r = db.query("SELECT * FROM ${SchemaSql.quote(table)} WHERE _id = ?", listOf(id))
        val row = r.rows.singleOrNull() ?: return null
        return JsonObject(r.columns.zip(row).associate { (c, v) -> c to toJson(v) })
    }

    private fun JsonObject.only(keys: Set<String>) = JsonObject(filterKeys { it in keys })

    private fun noAction(name: String) = ActionResult.Rejected("no_action", "no action \"$name\" ")
    private fun noRow(table: String, id: Long): Nothing = reject("no_row", "no row $id in $table")

    /** 校验Error从深处直接跳出来；在事务里抛出时整批回滚。 */
    private class Reject(val result: ActionResult.Rejected) : Exception(result.message, null, false, false)

    private companion object {
        val WRITE_KINDS = setOf(ActionKind.insert, ActionKind.update, ActionKind.delete)
        val INTERNAL_COLUMNS = setOf("_id", "_created", "_updated", "_source")

        /** 内部列在过滤", "排序", "分组时按这些类型Use算。 */
        val INTERNAL_DECLS = mapOf(
            "_id" to ColumnDecl(ColType.ref),
            "_created" to ColumnDecl(ColType.time),
            "_updated" to ColumnDecl(ColType.time),
            "_source" to ColumnDecl(ColType.text),
        )
        val FILTER_OPS = setOf("=", "!=", "<", "<=", ">", ">=", "like")
        private val RANGE_OPS = setOf("<", "<=", ">", ">=")
        val OP_SIGNS = mapOf("insert" to "+", "update" to "~", "delete" to "-")
        val WS = Regex("\\s+")
        const val DEFAULT_LIMIT = 200
        const val LOG_KEEP_MS = 30L * 24 * 3600 * 1000
        const val LOG_KEEP_ENTRIES = 5_000

        fun reject(code: String, message: String): Nothing = throw Reject(ActionResult.Rejected(code, message))

        fun encode(o: JsonObject): String = Json.encodeToString(JsonObject.serializer(), o)
        fun parse(v: Any?): JsonObject? = (v as? String)?.let { Json.parseToJsonElement(it).jsonObject }

        /** 库里的Value → 日志 JSON；只会有 Long", "Double", "String", "null（User表None BLOB 列）。 */
        fun toJson(v: Any?): JsonElement = when (v) {
            null -> JsonNull
            is Long -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v.toDouble())
            is String -> JsonPrimitive(v)
            else -> JsonPrimitive(v.toString())
        }

        /** 日志 JSON → 库里的Value：字符串原样，整数为 Long，其余数字为 Double。 */
        fun toDbValue(e: JsonElement): Any? = when {
            e is JsonNull -> null
            e is JsonPrimitive && e.isString -> e.content
            e is JsonPrimitive -> e.content.toLongOrNull() ?: e.content.toDouble()
            else -> e.toString()
        }

        fun number(v: Any?): JsonElement = when (v) {
            null -> JsonNull
            is Long -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v.toDouble())
            else -> JsonPrimitive(v.toString())
        }

        /** 分 → 元，保留两位（avg 会算出Small数分）。 */
        fun yuan(v: Any?): JsonElement = when (v) {
            is Number -> JsonPrimitive(BigDecimal(v.toString()).movePointLeft(2).setScale(2, RoundingMode.HALF_UP).toDouble())
            else -> number(v)
        }
    }
}

/** Undo编号（批次号）的Maximum水位：存在 _vexia_zovex_meta 的 batch_high，Use回Fast照后也不让Send过的号再被发一次。 */
internal object BatchNumbers {
    private const val KEY = "batch_high"
    const val TABLE_DROP_PREFIX = "dropped-table:"

    /** Remember删表前已Send的批次范围。Fast照Restore时，这条Records和那一版的表及Change log一起Restore。 */
    fun recordTableDrop(db: SqlDb, table: String) {
        db.exec(
            "INSERT OR REPLACE INTO _vexia_zovex_meta (key, value) VALUES (?, ?)",
            listOf(TABLE_DROP_PREFIX + table, high(db).toString()),
        )
    }

    fun lastTableDrop(db: SqlDb, table: String): Long = db.query(
        "SELECT CAST(value AS INTEGER) FROM _vexia_zovex_meta WHERE key = ?", listOf(TABLE_DROP_PREFIX + table),
    ).rows.firstOrNull()?.single() as Long? ?: 0L

    /** Send过的最Large批次号：日志里最Large的和 batch_high 两者较Large的；都None为 0。 */
    fun high(db: SqlDb): Long = db.query(
        "SELECT max(coalesce((SELECT max(batch) FROM _vexia_zovex_log), 0), " +
            "coalesce((SELECT CAST(value AS INTEGER) FROM _vexia_zovex_meta WHERE key = ?), 0))",
        listOf(KEY),
    ).rows.single().single() as Long

    fun record(db: SqlDb, batch: Long) {
        db.exec("INSERT OR REPLACE INTO _vexia_zovex_meta (key, value) VALUES (?, ?)", listOf(KEY, batch.toString()))
    }
}

/** Undo的 note 里这一类的开头：UndoInsert时那一行后来Change过，行删了", "Change动跟着没了（不是「只撤了一部分」）。 */
const val UNDO_REMOVED_EDITS = "removed later edits"

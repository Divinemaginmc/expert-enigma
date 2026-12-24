package com.wangzan101.vexia_zovex.core.miniapp

/**
 * 建表用的 SQL。表名", "列名已由 [ManifestCheck] 限定为Small写字母数字Down划线，
 * 但 order", "group 这类关键字也合规，所以一律加双引号。
 */
object SchemaSql {
    /** 每张User表最前面的内部列（设计稿 §6.3）。 */
    private const val INTERNAL_COLUMNS =
        "_id INTEGER PRIMARY KEY AUTOINCREMENT, _created INTEGER, _updated INTEGER, _source TEXT"

    /** 列的 SQL 类型。required 不写成 NOT NULL：校验在动作里做，迁移才不会因旧DataError。 */
    fun sqlType(type: ColType): String = when (type) {
        ColType.text, ColType.date, ColType.enum, ColType.json, ColType.file -> "TEXT"
        ColType.number -> "REAL"
        ColType.money, ColType.bool, ColType.time, ColType.ref -> "INTEGER"
    }

    fun quote(name: String): String = "\" " + name.replace("\" ", "\"\" ") + "\" "

    /** 一张User表的 CREATE TABLE：内部列在前，再按清单里的顺序放声明的列。表已存在时执行会报错（迁移靠这个发现残留）。 */
    fun createTable(name: String, t: TableDecl): String {
        val cols = t.columns.entries.joinToString(" ") { (col, decl) -> ", ${quote(col)} ${sqlType(decl.type)}" }
        return "CREATE TABLE ${quote(name)} ($INTERNAL_COLUMNS$cols)"
    }

    /**
     * 内部表：_vexia_zovex_log 是Change log（一次动作一个 batch，批内按 seq 排；op 为 insert|update|delete，
     * old/new 是该行受影响字段的 JSON），_vexia_zovex_meta 存键Value（如 schema_version）。
     */
    fun internalTables(): List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS _vexia_zovex_log (batch INTEGER, seq INTEGER, at INTEGER, action TEXT, source TEXT, " +
            "tbl TEXT, row INTEGER, op TEXT, old TEXT, new TEXT, PRIMARY KEY(batch, seq))",
        "CREATE TABLE IF NOT EXISTS _vexia_zovex_meta (key TEXT PRIMARY KEY, value TEXT)",
    )

    /** 建内部表和清单里的AllUser表，已存在的Skipped；schema_version 只在None yet时写成 1，不覆盖迁移后的Value。 */
    fun init(db: SqlDb, m: MiniAppManifest) = db.tx {
        internalTables().forEach { db.exec(it) }
        val existing = db.query("SELECT name FROM sqlite_master WHERE type = 'table'").rows.map { it.single() as String }.toSet()
        m.tables.filterKeys { it !in existing }.forEach { (name, t) -> db.exec(createTable(name, t)) }
        db.exec("INSERT OR IGNORE INTO _vexia_zovex_meta (key, value) VALUES ('schema_version', '1')")
    }
}

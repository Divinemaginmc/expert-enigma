package com.wangzan101.vexia_zovex.core.miniapp

import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.tool.fail
import com.wangzan101.vexia_zovex.core.tool.okObj
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** 给Model", "给Computer的查询结果：最多 50 行", "约 2,000 token（设计稿 §7.2）。 */
internal const val QUERY_MAX_ROWS = 50
internal const val QUERY_MAX_TOKENS = 2_000

/**
 * 写入", "查询", "Refuse的结果 JSON：ModelTools（miniapp_*）和 MCP（vexia_zovex_miniapp_*）共用一个Look。
 * [table] 决定表格原文怎么给：ModelToolsPackageUp带出处的不可信Mark，MCP 原样给（Computer端自己判断）；
 * [app] 只在写入", "查到行时才取（取Name要列一遍Mini apps）。
 */
internal object MiniAppResults {
    fun outcome(id: String, r: ActionResult, app: () -> String, table: (String) -> String): JsonObject = when (r) {
        is ActionResult.Wrote -> okObj {
            put("app", app())
            put("batch", r.batch)
            put("op", r.op)
            putJsonArray("rows") { r.rows.forEach { add(JsonPrimitive(it)) } }
            r.note?.let { put("note", it) }
        }
        is ActionResult.Rows -> rows(r, app(), table)
        is ActionResult.Rejected -> rejected(id, r)
        is ActionResult.Deferred -> error("deferred action ${r.action} was not carried out")
    }

    /** 紧凑表格（[ReadOnlySql.render]）。 */
    fun rows(r: ActionResult.Rows, app: String?, table: (String) -> String): JsonObject {
        val shown = ReadOnlySql.render(r, maxRows = QUERY_MAX_ROWS, maxTokens = QUERY_MAX_TOKENS)
        return okObj {
            app?.let { put("app", it) }
            put("rows", shown.shown)
            put("total", shown.total)
            put("truncated", shown.truncated)
            put("table", table(shown.text))
        }
    }

    /** Port的Refuse：错误码原样，Speak明按码取 `miniapp.<码>`（[ActionResult.Rejected.message] 是Port的英文原话）。 */
    fun rejected(id: String, r: ActionResult.Rejected): JsonObject =
        fail(r.code, Feedback.format(REJECTIONS[r.code] ?: "miniapp.rejected", "id" to id, "detail" to r.message)).content

    fun noApp(id: String): JsonObject = rejected(id, ActionResult.Rejected("no_app", id))

    /**
     * 一次Save（miniapp_save", "vexia_zovex_miniapp_save", "Import）的结果。存成了给 id", "Versions", "迁移步骤和还关着的Data source；
     * 没存成按 [SaveOutcome] 给错误码和逐条英文原话，ModelChange了再存。
     * [claimed] 是没问过User就带了 confirmDestructive（只有PhoneUp的ModelTools会这样）。
     */
    fun save(r: SaveOutcome, port: MiniAppPort, claimed: Boolean = false): JsonObject = when (r) {
        is SaveOutcome.Saved -> okObj {
            put("id", r.entry.id)
            put("app", r.entry.name)
            put("version", r.entry.version)
            put("created", r.created)
            if (r.steps.isNotEmpty()) putJsonArray("steps") { r.steps.forEach { add(JsonPrimitive(it)) } }
            // 界面按这一项在AnswerDown面画出Mini apps卡片
            put("card", "miniapp:${r.entry.id}")
            // Data source装Up都关着", "只有User能开：Speak清去哪点，免得Model自己去试
            port.file(r.entry.id, "app.json")?.let { parseManifest(it).getOrNull() }
                ?.let { MiniAppCard.feedsOffNote(it, r.entry.feeds) }?.let { put("feedsOff", it) }
        }
        is SaveOutcome.NeedsConfirm -> {
            val items = r.destructive.joinToString("\n") { Feedback.format("miniapp.destructive_item", "what" to it.what, "rows" to it.rowsWithValue) }
            // 没问过User就带了 confirmDestructive：照样拒，并Speak清为什么不算数
            fail("miniapp_needs_confirm", Feedback.format(if (claimed) "miniapp.needs_confirm_unasked" else "miniapp.needs_confirm", "items" to items)).content
        }
        is SaveOutcome.Invalid -> fail("miniapp_invalid", Feedback.format("miniapp.invalid", "issues" to items(r.issues))).content
        is SaveOutcome.Conflict -> fail("miniapp_conflict", Feedback.format("miniapp.conflict", "current" to r.current)).content
        is SaveOutcome.ProbeFailed -> fail("miniapp_probe_failed", Feedback.format("miniapp.probe_failed", "errors" to items(r.errors))).content
    }

    private fun items(lines: List<String>): String = lines.joinToString("\n") { Feedback.format("miniapp.item", "text" to it) }

    /** Port", "引擎", "Read only SQL 检查会给出的Refuse码 → 反馈键。 */
    private val REJECTIONS = mapOf(
        "no_app" to "miniapp.no_app",
        "no_action" to "miniapp.no_action",
        "bad_params" to "miniapp.bad_params",
        "not_write" to "miniapp.not_write",
        "not_query" to "miniapp.not_query",
        "no_row" to "miniapp.no_row",
        "no_batch" to "miniapp.no_batch",
        "already_undone" to "miniapp.already_undone",
        "nothing_to_undo" to "miniapp.nothing_to_undo",
        "bad_manifest" to "miniapp.bad_manifest",
        "sql_error" to "miniapp.sql_error",
        "timeout" to "miniapp.timeout",
        "multiple_statements" to "miniapp.multiple_statements",
        "not_select" to "miniapp.not_select",
        "forbidden_keyword" to "miniapp.forbidden_keyword",
        "internal_table" to "miniapp.internal_table",
        "ask_from_vexia_zovex" to "miniapp.ask_from_vexia_zovex",
        "ask_failed" to "miniapp.ask_failed",
        "ai_failed" to "miniapp.ai_failed",
        "ai_bad_output" to "miniapp.ai_bad_output",
        "no_sandbox" to "miniapp.no_sandbox",
        "script_failed" to "miniapp.script_failed",
        "script_bad_output" to "miniapp.script_bad_output",
        "script_undeclared_write" to "miniapp.script_undeclared_write",
    )
}

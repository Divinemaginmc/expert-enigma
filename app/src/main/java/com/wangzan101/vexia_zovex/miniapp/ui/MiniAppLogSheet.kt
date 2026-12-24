package com.wangzan101.vexia_zovex.miniapp.ui

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.miniapp.ActionResult
import com.wangzan101.vexia_zovex.core.miniapp.UNDO_REMOVED_EDITS
import com.wangzan101.vexia_zovex.core.miniapp.LogLine
import com.wangzan101.vexia_zovex.miniapp.MiniApps
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.EmptyNote
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.RowValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** Undo的结果：撤掉了", "撤掉了但后来Change过的跟着没了", "撤了一部分（Skipped了之后又Change过的）", "之前已经撤过", "没东西可撤", "没能撤。 */
enum class UndoOutcome(@StringRes val message: Int) {
    Done(R.string.miniapp_ui_undone),
    EditsRemoved(R.string.miniapp_log_undo_removed_edits),
    Partial(R.string.miniapp_log_undo_partial),
    AlreadyUndone(R.string.miniapp_log_undo_already),
    NothingLeft(R.string.miniapp_log_undo_nothing),
    Failed(R.string.miniapp_chat_undo_failed),
}

/**
 * 照实SpeakUndo的结果：引擎在 note 里写了Skipped什么时就是只撤了一部分，不Speak成「Undone」；
 * note 里只有「UndoInsert时那一行后来Change过」（[UNDO_REMOVED_EDITS]）时是撤掉了", "但Change动跟着没了。
 */
internal fun undoOutcome(r: ActionResult?): UndoOutcome = when {
    r is ActionResult.Wrote -> when {
        r.note.isNullOrBlank() -> UndoOutcome.Done
        r.note.orEmpty().split("; ").all { it.startsWith("$UNDO_REMOVED_EDITS:") } -> UndoOutcome.EditsRemoved
        else -> UndoOutcome.Partial
    }
    r is ActionResult.Rejected && r.code == "already_undone" -> UndoOutcome.AlreadyUndone
    r is ActionResult.Rejected && r.code == "nothing_to_undo" -> UndoOutcome.NothingLeft
    else -> UndoOutcome.Failed
}

/** 写入Source的种类（`user`", "`vexia_zovex:…`", "`mcp`", "`feed:…`", "`script:…`", "`import`），面板里写成给人看的Name。 */
enum class LogSource(@StringRes val label: Int?) {
    You(R.string.miniapp_log_by_you),
    Vexia Zovex(R.string.miniapp_log_by_vexia_zovex),
    Computer(R.string.miniapp_log_by_computer),
    Feed(R.string.miniapp_log_by_feed),
    Script(R.string.miniapp_log_by_script),
    Import(R.string.miniapp_log_by_import),
    Other(null),
}

internal fun logSource(source: String): LogSource = when {
    source == "user" -> LogSource.You
    source.startsWith("vexia_zovex:") -> LogSource.Vexia Zovex
    source == "mcp" -> LogSource.Computer
    source.startsWith("feed:") -> LogSource.Feed
    source.startsWith("script:") -> LogSource.Script
    source == "import" -> LogSource.Import
    else -> LogSource.Other
}

/** 面板里的一行：一批写入，[actions] 和 [summaries] 是这一批里的各个动作和「表 +行数」；[undoable] 时给「Undo」。 */
internal data class LogBatch(
    val batch: Long,
    val atMs: Long,
    val source: String,
    val actions: List<String>,
    val summaries: List<String>,
    val undoable: Boolean,
)

/** 同一批的几行合成一行，先后不变；不是User自己写的", "也还没Undo过的才能Undo（设计稿 §7.3）。 */
internal fun logBatches(lines: List<LogLine>, undone: Set<Long>): List<LogBatch> =
    lines.groupBy { it.batch }.map { (batch, ls) ->
        val first = ls.first()
        LogBatch(
            batch, ls.maxOf { it.atMs }, first.source, ls.map { it.action }.distinct(), ls.map { it.summary },
            undoable = first.source != "user" && batch !in undone,
        )
    }

/** 面板里最多列这么多条变化。 */
private const val LOG_LINES = 100

/**
 * 「Change log」面板（设计稿 §7.3）：Recent 100 条变化，一批一行：动作和摘要，Time和Source。
 * Vexia Zovex", "Data source", "Script", "Computer", "Import写的那一批给「Undo」：在Background以User的名义撤一次，撤的时候按钮点不了；
 * 结果照实Speak（撤了一部分", "已经撤过", "没东西可撤都不Speak成「Undone」）。Data变了（别处写入", "刚Undo）Automatic重读。
 */
@Composable
fun MiniAppLogSheet(appId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val mini = remember { MiniApps.get(context) }
    val scope = rememberCoroutineScope()
    val version = mini.changes.collectAsState().value[appId]
    val batches by produceState<List<LogBatch>?>(null, version) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val engine = mini.store.engine(appId, ZoneId.systemDefault())
                logBatches(engine.recent(LOG_LINES), engine.undone())
            }.getOrDefault(emptyList())
        }
    }
    var undoing by remember { mutableStateOf<Long?>(null) }

    fun undo(batch: Long) {
        if (undoing != null) return
        undoing = batch
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { mini.port.undo(appId, batch, "user") }.getOrNull() }
            undoing = null
            Toast.makeText(context, undoOutcome(r).message, Toast.LENGTH_SHORT).show()
        }
    }

    MiniAppSheet(stringResource(R.string.miniapp_menu_log), "miniapp-log", onDismiss) {
        val list = batches ?: return@MiniAppSheet
        if (list.isEmpty()) {
            EmptyNote(stringResource(R.string.miniapp_log_empty))
            return@MiniAppSheet
        }
        list.forEachIndexed { i, b ->
            val source = logSource(b.source).label?.let { stringResource(it) } ?: b.source
            ListRow(
                null, b.summaries.joinToString(" · "),
                subtitle = "${shortTime(b.atMs)} · $source · ${b.actions.joinToString(", ")}",
                first = i == 0, titleMaxLines = 2, modifier = Modifier.testTag("miniapp-log-${b.batch}"),
            ) {
                when {
                    b.undoable -> VexiaZovexButton(
                        stringResource(R.string.miniapp_chat_undo), { undo(b.batch) },
                        Modifier.testTag("miniapp-log-undo-${b.batch}"), kind = ButtonKind.Tonal, size = ButtonSize.Small,
                        enabled = undoing == null,
                    )
                    b.source != "user" -> RowValue(stringResource(R.string.miniapp_ui_undone))
                }
            }
        }
        FooterNote(stringResource(R.string.miniapp_log_note))
    }
}

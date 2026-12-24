package com.wangzan101.vexia_zovex.miniapp.ui

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.wangzan101.vexia_zovex.core.miniapp.RollbackResult
import com.wangzan101.vexia_zovex.core.miniapp.VersionInfo
import com.wangzan101.vexia_zovex.i18n.uiLocale
import com.wangzan101.vexia_zovex.miniapp.MiniApps
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** 面板里要的：AllVersions（New的在前）和Current是第几版。 */
private class VersionsView(val versions: List<VersionInfo>, val current: Int)

/** 「Use this version」要先问一句：Restore [atMs] 时的Fast照，之后记的 [newerRows] 条会丢。 */
private class SnapshotAsk(val version: Int, val atMs: Long, val newerRows: Int)

/**
 * 「Versions」面板（设计稿 §11.4）：每一版一行，Time和变更Speak明；Current那一版标「Current」，别的给「Use this version」。
 * 那一版的表结构是Now的子集就直接回；不是子集要RestoreFast照，先弹确认写明会丢多少条，UserApprove了才用Fast照。
 * 回退和SaveQueue，回到别的Versions后Data source按那一版重排（[MiniApps.rollback]）。都在Background办，办的时候按钮点不了。
 */
@Composable
fun MiniAppVersionsSheet(appId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val mini = remember { MiniApps.get(context) }
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val view by produceState<VersionsView?>(null, reload) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val entry = mini.store.entry(appId) ?: return@runCatching null
                VersionsView(mini.store.versions(appId).sortedByDescending { it.version }, entry.version)
            }.getOrNull()
        }
    }
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<SnapshotAsk?>(null) }

    fun use(version: Int, useSnapshot: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            // Data source的重排在 MiniApps.rollback 里", "Error单独记日志：回退成了就报成了
            val result = withContext(Dispatchers.IO) {
                runCatching { mini.rollback(appId, version, useSnapshot) }
                    .onFailure { if (it is CancellationException) throw it; VexiaZovexLog.w(TAG, "rollback $appId to $version", it) }.getOrNull()
            }
            busy = false
            when (result) {
                RollbackResult.Done -> Toast.makeText(context, context.getString(R.string.miniapp_version_done, version), Toast.LENGTH_SHORT).show()
                is RollbackResult.NeedsSnapshot -> ask = SnapshotAsk(version, result.atMs, result.newerRows)
                RollbackResult.NoSnapshot -> Toast.makeText(context, R.string.miniapp_version_no_snapshot, Toast.LENGTH_LONG).show()
                null -> Toast.makeText(context, R.string.miniapp_version_failed, Toast.LENGTH_SHORT).show()
            }
            reload++
        }
    }

    MiniAppSheet(stringResource(R.string.miniapp_menu_versions), "miniapp-versions", onDismiss) {
        val v = view ?: return@MiniAppSheet
        v.versions.forEachIndexed { i, info ->
            ListRow(
                null, stringResource(R.string.miniapp_version_n, info.version),
                subtitle = listOf(shortTime(info.atMs), info.note.trim()).filter { it.isNotEmpty() }.joinToString("\n"),
                first = i == 0, modifier = Modifier.testTag("miniapp-version-${info.version}"),
            ) {
                if (info.version == v.current) RowValue(stringResource(R.string.miniapp_version_current))
                else VexiaZovexButton(
                    stringResource(R.string.miniapp_version_use), { use(info.version, useSnapshot = false) },
                    Modifier.testTag("miniapp-version-use-${info.version}"), kind = ButtonKind.Tonal, size = ButtonSize.Small, enabled = !busy,
                )
            }
        }
    }

    ask?.let { a ->
        VexiaZovexDialog(
            onDismissRequest = { ask = null },
            modifier = Modifier.testTag("miniapp-version-restore"),
            title = { Text(stringResource(R.string.miniapp_version_restore_title)) },
            text = { Text(stringResource(R.string.miniapp_version_restore_body, shortTime(a.atMs), a.newerRows)) },
            confirmButton = {
                TextButton({ ask = null; use(a.version, useSnapshot = true) }, Modifier.testTag("miniapp-version-restore-yes")) {
                    Text(stringResource(R.string.miniapp_version_restore_confirm), color = VexiaZovexTheme.colors.bad)
                }
            },
            dismissButton = { TextButton({ ask = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private const val TAG = "MiniAppVersions"

/** Time按界面Language的短Format（Date和钟点）。 */
internal fun shortTime(ms: Long): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(uiLocale())
    .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

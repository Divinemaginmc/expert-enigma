package com.wangzan101.vexia_zovex.backup.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.backup.StorageEntry
import com.wangzan101.vexia_zovex.backup.StorageItem
import com.wangzan101.vexia_zovex.backup.StorageUsage
import com.wangzan101.vexia_zovex.browser.UserBrowser
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxUsageReader
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceConversation
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceProject
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.settings.ui.SandboxCopy
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.record.DetailedTraces
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Storage:按Directory求和,进页面时在 IO 线程量一遍。已有Clear动作的项(Conversation workspaces", "运行Screenshot", "Web data)
 * 可以直接清,清完重New量;其余只ShowLargeSmall。
 */
@Composable
fun StorageSection() {
    val context = LocalContext.current
    val app = context.applicationContext as VexiaZovexApp
    val scope = rememberCoroutineScope()
    val workspaces = remember {
        SandboxUsageReader(
            SandboxDirs(context),
            { app.conversations.list(includeArchived = true).map { WorkspaceConversation(it.id, it.title, it.projectId) } },
            { app.taskState.activeConversations.value },
            { app.projects.projects.value.map { WorkspaceProject(it.id, it.name) } },
            WorkspaceResolver.resolver(context),
        )
    }
    var entries by remember { mutableStateOf<List<StorageEntry>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<StorageItem?>(null) }
    LaunchedEffect(reload) {
        entries = withContext(Dispatchers.IO) { StorageUsage.measure(StorageUsage.dirs(context), StorageUsage.roots(context)) }
    }

    fun clear(item: StorageItem) {
        scope.launch {
            entries = null
            runCatching {
                when (item) {
                    StorageItem.WORKSPACES -> workspaces.clearAll()
                    StorageItem.RUNS -> withContext(Dispatchers.IO) { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).runRecords.clearScreens() }
                    StorageItem.WEBVIEW -> UserBrowser.of(context).clearBrowsingData(history = false, siteData = true, cache = true)
                    else -> Unit
                }
            }
            reload++
        }
    }

    GroupLabel(stringResource(R.string.storage_label))
    val list = entries
    // 合计是All占用;列出来的只是有Content", "看得懂的几项(见 StorageUsage.shown)
    GroupCard(note = list?.let { stringResource(R.string.storage_total, SandboxCopy.size(it.sumOf { e -> e.bytes })) }) {
        if (list == null) {
            ListRow(null, stringResource(R.string.storage_measuring), first = true) { }
        } else {
            StorageUsage.shown(list, showTraces = DetailedTraces.supportedBuild).forEachIndexed { i, e ->
                val action = clearAction(e.item)
                ListRow(null, stringResource(titleOf(e.item)), first = i == 0) {
                    // LargeSmall写在Right边,和别的Settings页一样;能清的在LargeSmall后面跟一个按钮
                    RowValue(SandboxCopy.size(e.bytes))
                    if (action != null) {
                        TextButton({ confirm = e.item }) { Text(stringResource(action), style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink) }
                    }
                }
            }
        }
    }

    confirm?.let { item ->
        val (title, body) = confirmCopy(item)
        VexiaZovexDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(body)) },
            confirmButton = {
                TextButton({ confirm = null; clear(item) }) { Text(stringResource(R.string.sandbox_usage_clear), color = VexiaZovexTheme.colors.bad) }
            },
            dismissButton = { TextButton({ confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun titleOf(item: StorageItem): Int = when (item) {
    StorageItem.CONVERSATIONS -> R.string.storage_conversations
    StorageItem.RUNS -> R.string.storage_runs
    StorageItem.WORKSPACES -> R.string.storage_workspaces
    StorageItem.SANDBOX -> R.string.storage_sandbox
    StorageItem.VOICE_PACKS -> R.string.storage_voice_packs
    StorageItem.MINI_APPS -> R.string.storage_mini_apps
    StorageItem.WEBVIEW -> R.string.storage_webview
    StorageItem.TRACES -> R.string.storage_traces
    StorageItem.CACHE, StorageItem.OTHER -> R.string.storage_other
}

/** 有现成Clear动作的项给按钮Text;None的Back null,只ShowLargeSmall。 */
private fun clearAction(item: StorageItem): Int? = when (item) {
    StorageItem.WORKSPACES, StorageItem.WEBVIEW -> R.string.sandbox_usage_clear
    StorageItem.RUNS -> R.string.storage_clear_screens
    else -> null
}

private fun confirmCopy(item: StorageItem): Pair<Int, Int> = when (item) {
    StorageItem.WORKSPACES -> R.string.sandbox_usage_clear_all_title to R.string.sandbox_usage_clear_all_body
    StorageItem.RUNS -> R.string.storage_clear_screens_title to R.string.storage_clear_screens_body
    else -> R.string.storage_clear_web_title to R.string.storage_clear_web_body
}

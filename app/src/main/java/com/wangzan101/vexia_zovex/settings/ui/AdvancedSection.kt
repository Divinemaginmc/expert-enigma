package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.cap.sandbox.RootfsInstaller
import com.wangzan101.vexia_zovex.cap.sandbox.RuntimePreparer
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxState
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.focusHighlightTarget
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxUsage
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxUsageReader
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceConversation
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceProject
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceKey
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceUsage
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.ui.terminal.TerminalLauncher
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.memory.ui.Link

/**
 * Settings › Files与计算环境 的文案(纯函数,便于Test)。Runtime对User是看不见的实现细节(产品决定):
 * 字面Up只Speak「Script」「Work with files」「Runtime」,不出现Sandbox", "Linux", "PRoot", "Alpine 等技术名词。
 */
object SandboxCopy {
    val NETWORK_TITLE: String get() = tr(R.string.sandbox_network)
    val NETWORK_SUBTITLE: String get() = tr(R.string.sandbox_network_sub)
    val USAGE_TITLE: String get() = tr(R.string.sandbox_usage)
    val CLEAR: String get() = tr(R.string.sandbox_usage_clear)
    val CLEAR_ALL: String get() = tr(R.string.sandbox_usage_clear_all)
    val CLEAR_ALL_TITLE: String get() = tr(R.string.sandbox_usage_clear_all_title)
    val CLEAR_ALL_BODY: String get() = tr(R.string.sandbox_usage_clear_all_body)

    fun clearBody(w: WorkspaceUsage): String = tr(R.string.sandbox_usage_clear_body, workspaceTitle(w))

    /** Workspace那一行的Name:ProjectWorkspace标明Project共用;普通Conversations用Title,删了的写明。 */
    fun workspaceTitle(w: WorkspaceUsage): String {
        val name = w.title?.let(ChatCopy::plainTitle)?.takeIf(String::isNotBlank) ?: tr(R.string.sandbox_usage_deleted_chat)
        return if (w.projectId != null) "${tr(R.string.chat_project_shared)} · $name" else name
    }

    /** Space used里分开列的几项;合计写在组名Right边,各Chat workspaces另成一组。 */
    fun usageRows(u: SandboxUsage): List<Pair<String, Long>> = listOf(
        tr(R.string.sandbox_usage_runtime) to u.runtime,
        tr(R.string.sandbox_usage_skills) to u.skills,
    )

    fun total(u: SandboxUsage): String = tr(R.string.sandbox_usage_total_value, size(u.total))

    /** 字节数按人看得懂的单位写;四舍五入后会到 1024 的,Change按Up一档写(和AttachmentsLargeSmall的写法一致)。 */
    fun size(bytes: Long): String = when {
        // MB 留一位Small数,1023.95 MiB 起会写成 1024.0
        bytes >= (1L shl 30) - (1L shl 20) / 20 -> "%.1f GB".format(Locale.ROOT, bytes.toDouble() / (1L shl 30))
        // KB 不留Small数,1023.5 KiB 起会写成 1024
        bytes >= (1L shl 20) - 512 -> "%.1f MB".format(Locale.ROOT, bytes.toDouble() / (1L shl 20))
        bytes >= 1L shl 10 -> "%.0f KB".format(Locale.ROOT, bytes.toDouble() / (1L shl 10))
        else -> "$bytes B"
    }
    val ISOLATION_UNAVAILABLE: String get() = tr(R.string.sandbox_isolation_unavailable)
    val RESET_TITLE: String get() = tr(R.string.sandbox_reset_title)
    val RESET_BODY: String get() = tr(R.string.sandbox_reset_body)

    /** 「Reset environment」Down面的一行:平时Speak明会怎样,Preparingor准备Error时如实Speak。 */
    fun resetSubtitle(s: SandboxStatus): String = when (s) {
        is SandboxStatus.Installing -> tr(R.string.runtime_preparing)
        is SandboxStatus.Broken -> tr(R.string.sandbox_broken, s.reason)
        else -> tr(R.string.sandbox_reset_sub)
    }
}

/**
 * 接Up真实Status的「Files与计算环境」页Content:Go online开关读写 [SandboxState];代理统一在Advanced与Other页修Change,这里不重复Show;
 * Space used进页面时在Background读一遍,Clear经 [SandboxUsageReader](有任务在跑的Conversations不清);Reset后马Up在Background重New准备。
 */
@Composable
fun AdvancedSettings() {
    val context = LocalContext.current
    val state = remember { SandboxState.get(context) }
    val status by state.status.collectAsState()
    var network by remember { mutableStateOf(state.networkAllowed) }
    val app = context.applicationContext as VexiaZovexApp
    val usageReader = remember {
        SandboxUsageReader(
            SandboxDirs(context),
            { app.conversations.list(includeArchived = true).map { WorkspaceConversation(it.id, it.title, it.projectId) } },
            { app.taskState.activeConversations.value },
            { app.projects.projects.value.map { WorkspaceProject(it.id, it.name) } },
            WorkspaceResolver.resolver(context),
        )
    }
    var usage by remember { mutableStateOf<SandboxUsage?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        usage = withContext(Dispatchers.IO) { runCatching { usageReader.read() }.getOrNull() }
    }
    val scope = rememberCoroutineScope()
    fun clearing(block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }
            reload++
        }
    }
    AdvancedSection(
        status = status, networkAllowed = network, isolationIssue = state.isolationIssue != null,
        onNetworkChange = {
            state.networkAllowed = it
            network = it
            if (it) RuntimePreparer.ensure(context, retryFailed = true)
        },
        usage = usage,
        onOpenTerminal = { w ->
            val pid = w.projectId
            val cid = w.conversationId
            if (pid != null) TerminalLauncher.openWorkspace(context, WorkspaceKey.Project(pid), w.title)
            else if (cid != null) TerminalLauncher.open(context, cid, w.title)
        },
        onClearWorkspace = { w -> clearing { usageReader.clear(w.dirName) } },
        onClearAll = { clearing { usageReader.clearAll() } },
        onReset = {
            scope.launch {
                RootfsInstaller.create(context).reset()
                RuntimePreparer.ensure(context, retryFailed = true)
                reload++
            }
        },
    )
}

/** Don’t sendStatus的「Files与计算环境」页Content,便于Test。Not supported的Device整组不Show。 */
@Composable
fun AdvancedSection(
    status: SandboxStatus,
    networkAllowed: Boolean,
    isolationIssue: Boolean,
    onNetworkChange: (Boolean) -> Unit,
    onReset: () -> Unit,
    /** Space used;还没读出来为 null(这一组先不Show)。 */
    usage: SandboxUsage? = null,
    onOpenTerminal: (WorkspaceUsage) -> Unit = {},
    onClearWorkspace: (WorkspaceUsage) -> Unit = {},
    onClearAll: () -> Unit = {},
) {
    if (status is SandboxStatus.Unsupported) return
    var confirming by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf<WorkspaceUsage?>(null) }
    var clearingAll by remember { mutableStateOf(false) }

    // 从Up往Down:常用的开关 → 占了多少空间 → 很少用", "会删东西的Reset
    GroupCard {
        ListRow(
            VexiaZovexIcons.Link, SandboxCopy.NETWORK_TITLE, SandboxCopy.NETWORK_SUBTITLE, first = true,
            modifier = Modifier.focusHighlightTarget(SettingsFocusKey.SANDBOX_NETWORK),
        ) {
            VexiaZovexSwitch(networkAllowed, onNetworkChange, Modifier.testTag("sandbox-network"))
        }
        if (isolationIssue) Note(SandboxCopy.ISOLATION_UNAVAILABLE, VexiaZovexTheme.colors.bad)
    }

    usage?.let { u -> UsageGroup(u, onClear = { clearing = it }, onClearAll = { clearingAll = true }) }

    GroupCard(Modifier.padding(top = 12.dp)) {
        ListRow(
            null, tr(R.string.sandbox_reset), SandboxCopy.resetSubtitle(status), first = true,
            titleColor = VexiaZovexTheme.colors.bad,
            onClick = if (status is SandboxStatus.Installing) null else ({ confirming = true }),
            modifier = Modifier.focusHighlightTarget(SettingsFocusKey.SANDBOX_RESET),
        )
    }

    clearing?.let { w ->
        VexiaZovexDialog(
            onDismissRequest = { clearing = null },
            title = { Text(SandboxCopy.workspaceTitle(w)) },
            text = { Text(if (w.busy) tr(R.string.sandbox_usage_busy) else SandboxCopy.clearBody(w)) },
            confirmButton = {
                Row {
                    if (w.conversationId != null || w.projectId != null) {
                        TextButton({ clearing = null; onOpenTerminal(w) }, Modifier.testTag("sandbox-workspace-terminal")) { Text(tr(R.string.terminal_open_action)) }
                    }
                    if (!w.busy) {
                        TextButton({ clearing = null; onClearWorkspace(w) }) { Text(SandboxCopy.CLEAR, color = VexiaZovexTheme.colors.bad) }
                    }
                }
            },
            dismissButton = { TextButton({ clearing = null }) { Text(tr(R.string.cancel)) } },
        )
    }
    if (clearingAll) {
        VexiaZovexDialog(
            onDismissRequest = { clearingAll = false },
            title = { Text(SandboxCopy.CLEAR_ALL_TITLE) },
            text = { Text(SandboxCopy.CLEAR_ALL_BODY) },
            confirmButton = { TextButton({ clearingAll = false; onClearAll() }) { Text(SandboxCopy.CLEAR, color = VexiaZovexTheme.colors.bad) } },
            dismissButton = { TextButton({ clearingAll = false }) { Text(tr(R.string.cancel)) } },
        )
    }

    if (confirming) {
        VexiaZovexDialog(
            onDismissRequest = { confirming = false },
            title = { Text(SandboxCopy.RESET_TITLE) },
            text = { Text(SandboxCopy.RESET_BODY) },
            confirmButton = { TextButton({ confirming = false; onReset() }) { Text(tr(R.string.reset), color = VexiaZovexTheme.colors.bad) } },
            dismissButton = { TextButton({ confirming = false }) { Text(tr(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Note(text: String, color: Color) {
    Text(text, Modifier.fillMaxWidth().padding(start = 60.dp, end = 16.dp, bottom = 10.dp), style = VexiaZovexType.Hint, color = color)
}

/**
 * Space used:组名Right边写合计,Down面是Runtime和Skills;各Chat workspaces另成一组(Large的在前),
 * 点一行弹出它能做的事(Open terminal", "Clear;有任务在跑的Conversations不能清),Last一行Clear all workspaces。
 */
@Composable
private fun UsageGroup(
    u: SandboxUsage,
    onClear: (WorkspaceUsage) -> Unit,
    onClearAll: () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        GroupLabel(SandboxCopy.USAGE_TITLE, Modifier.weight(1f))
        Text(SandboxCopy.total(u), style = VexiaZovexType.Label, color = c.ink3)
    }
    GroupCard {
        Column(Modifier.fillMaxWidth().focusHighlightTarget(SettingsFocusKey.SANDBOX_USAGE)) {
            SandboxCopy.usageRows(u).forEachIndexed { i, (name, bytes) ->
                ListRow(null, name, first = i == 0) { RowValue(SandboxCopy.size(bytes)) }
            }
        }
    }
    if (u.workspaces.isNotEmpty()) {
        GroupLabel(tr(R.string.sandbox_usage_workspaces))
        GroupCard {
            u.workspaces.forEachIndexed { i, w ->
                ListRow(
                    null, SandboxCopy.workspaceTitle(w), if (w.busy) tr(R.string.sandbox_usage_busy) else null, first = i == 0,
                    onClick = { onClear(w) },
                ) {
                    RowValue(SandboxCopy.size(w.bytes)); RowChevron()
                }
            }
            if (u.workspaces.any { !it.busy }) {
                ListRow(null, SandboxCopy.CLEAR_ALL, titleColor = c.bad, onClick = onClearAll)
            }
        }
    }
}

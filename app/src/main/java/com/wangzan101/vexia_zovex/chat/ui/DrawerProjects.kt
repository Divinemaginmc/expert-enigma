package com.wangzan101.vexia_zovex.chat.ui


import com.wangzan101.vexia_zovex.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.ExperimentalFoundationApi
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import com.wangzan101.vexia_zovex.chat.Project
import com.wangzan101.vexia_zovex.chat.ProjectDeleteImpact
import com.wangzan101.vexia_zovex.chat.ProjectEnvStore
import com.wangzan101.vexia_zovex.chat.ProjectStore
import com.wangzan101.vexia_zovex.i18n.trPlural
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon

import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.ui.components.KeyboardDismissArea
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.toSize
import com.wangzan101.vexia_zovex.ui.components.keepsKeyboard
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/** Sidebar「Project」段头(有Project时才出现)和它Right边的「New」。 */
@Composable
internal fun ProjectsHeader(onNewProject: () -> Unit) {
    val c = VexiaZovexTheme.colors
    Row(Modifier.fillMaxWidth().padding(end = SectionActionEnd), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) { SectionLabel(stringResource(R.string.drawer_projects)) }
        Row(
            Modifier.clip(NavShape).clickable(role = Role.Button, onClick = onNewProject)
                .padding(start = 10.dp, end = SectionActionInner, top = 8.dp, bottom = 4.dp).testTag("drawer-projects-new"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(VexiaZovexIcons.Plus, null, Modifier.size(12.dp), tint = c.ink2)
            Text(stringResource(R.string.drawer_project_new_short), style = VexiaZovexType.Hint, color = c.ink2)
        }
    }
}

/** Sidebar里一个Project的可折叠分组头:点按Expand/Collapse，Right侧加号New project内Conversations，Long-pressingOpenProject actionsMenu。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProjectGroupHeader(
    project: Project,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onNewChat: () -> Unit,
    onActions: (Rect) -> Unit,
) {
    val c = VexiaZovexTheme.colors
    val haptic = LocalHapticFeedback.current
    val bounds = remember { mutableStateOf(Rect.Zero) }
    Row(
        Modifier.padding(horizontal = DrawerRowOuter).fillMaxWidth()
            .onGloballyPositioned { bounds.value = Rect(it.positionInWindow(), it.size.toSize()) }
            .clip(NavShape)
            .combinedClickable(
                onLongClickLabel = stringResource(R.string.drawer_project_actions),
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onActions(bounds.value) },
                onClick = onToggle,
            )
            .height(DrawerRowHeight)
            // Right边留 4:加号的点按区 32", "图标 16,图标Right边正OK落在Right线Up
            .padding(start = DrawerRowInner, end = DrawerRowInner - (ProjectAddTarget - 16.dp) / 2)
            .testTag("project-header"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Device folders放进图标列,Project名落在第二条线Up,比Down面的Conversations略重,像组Title
        Box(Modifier.size(DrawerIconColumn), contentAlignment = Alignment.Center) {
            Icon(VexiaZovexIcons.Folder, null, Modifier.size(16.dp), tint = c.ink)
        }
        Spacer(Modifier.width(DrawerIconGap))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(project.name, Modifier.weight(1f, fill = false).testTag("project-name"), style = ConversationTitleCurrent, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(VexiaZovexIcons.Chevron, null, Modifier.size(12.dp).rotate(if (collapsed) 0f else 90f), tint = c.ink3)
            // Expand时Down面一眼能数清,只在Collapse时写有几条
            if (collapsed && count > 0) Text("$count", style = VexiaZovexType.Hint, color = c.ink3, maxLines = 1, softWrap = false)
        }
        Box(
            Modifier.size(ProjectAddTarget).clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.drawer_project_new_chat), onClick = onNewChat)
                .testTag("project-new-chat"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(VexiaZovexIcons.Plus, stringResource(R.string.drawer_project_new_chat), Modifier.size(16.dp), tint = c.ink2)
        }
    }
}

private val ProjectAddTarget = 32.dp

/** New / Rename project的Input弹窗。 */
@Composable
internal fun ProjectNameDialog(
    title: String,
    initial: String,
    confirmTag: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    /** New时在Input框Up面Speak一句Project是干什么的;Rename chat时None。 */
    description: String? = null,
    placeholder: String = stringResource(R.string.drawer_project_name_hint),
) {
    var value by remember(initial) { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val trimmed = value.text.trim()
    // 超长Name存不进去(ProjectStore 会Refuse),这里提前Speak明并禁用Save,别让弹窗关掉后什么都没发生。
    val tooLong = trimmed.length > ProjectStore.MAX_NAME
    val ok = trimmed.isNotEmpty() && !tooLong
    VexiaZovexDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            KeyboardDismissArea {
                Column {
                description?.let { Text(it, Modifier.padding(bottom = 14.dp), style = VexiaZovexType.Body, color = VexiaZovexTheme.colors.ink2) }
                VexiaZovexTextField(
                    value, { value = it },
                    Modifier.fillMaxWidth().focusRequester(focus).keepsKeyboard().testTag("project-name-field"),
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    isError = tooLong,
                    supportingText = if (tooLong) ({ Text(stringResource(R.string.drawer_project_name_too_long, ProjectStore.MAX_NAME)) }) else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (ok) onSave(value.text.trim()) }),
                )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(value.text.trim()) }, Modifier.testTag(confirmTag), enabled = ok) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * ProjectEnvironment variables:每行一个 `Name=Value`,Project里的Conversations和它们派出的任务", "子任务在Sandbox里跑命令时都带Up。
 * 有一行写得不对就不存,指出是第几行。
 */
@Composable
internal fun ProjectEnvDialog(project: Project, store: ProjectEnvStore, onDismiss: () -> Unit) {
    var value by remember(project.id) { mutableStateOf(TextFieldValue(ProjectEnvStore.format(store.get(project.id)))) }
    var error by remember(project.id) { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    VexiaZovexDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.drawer_project_env_title, project.name)) },
        text = {
            KeyboardDismissArea {
                VexiaZovexTextField(
                    value, { value = it; error = null },
                    Modifier.fillMaxWidth().keepsKeyboard().testTag("project-env-field"),
                    placeholder = { Text("API_KEY=...") },
                    minLines = 4,
                    maxLines = 10,
                    isError = error != null,
                    supportingText = {
                        Text(error ?: stringResource(R.string.drawer_project_env_hint))
                    },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val vars = ProjectEnvStore.parse(value.text).getOrElse {
                    error = context.getString(R.string.drawer_project_env_invalid, it.message.orEmpty())
                    return@TextButton
                }
                store.set(project.id, vars)
                    .onSuccess { onDismiss() }
                    .onFailure { error = context.getString(R.string.device_access_save_failed) }
            }, Modifier.testTag("confirm-project-env")) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** DeleteProject的确认弹窗:写明会DeleteProject内AllConversations与共享WorkspaceFiles。 */
@Composable
internal fun DeleteProjectDialog(
    project: Project,
    impact: ProjectDeleteImpact,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val body = listOfNotNull(
        stringResource(R.string.drawer_project_delete_body, project.name),
        if (impact.runningTasks > 0) trPlural(R.plurals.drawer_delete_many_running, impact.runningTasks, impact.runningTasks) else null,
        if (impact.schedules > 0) trPlural(R.plurals.drawer_delete_many_schedules, impact.schedules, impact.schedules) else null,
        if (impact.keptChildren > 0) trPlural(R.plurals.drawer_delete_many_children, impact.keptChildren, impact.keptChildren) else null,
    ).joinToString("\n")
    VexiaZovexDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.drawer_project_delete_title)) },
        text = { Text(body, Modifier.testTag("delete-project-body")) },
        confirmButton = {
            TextButton(onClick = onConfirm, Modifier.testTag("confirm-delete-project")) {
                Text(stringResource(R.string.confirm_delete), color = VexiaZovexTheme.colors.bad)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

package com.wangzan101.vexia_zovex.task.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.settings.RecommendedTask
import com.wangzan101.vexia_zovex.settings.TaskTemplate
import com.wangzan101.vexia_zovex.settings.RecommendedTaskError
import com.wangzan101.vexia_zovex.settings.RecommendedTaskStore
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.ReorderableRow
import com.wangzan101.vexia_zovex.ui.components.rememberReorderableRowsState
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy

/**
 * Saved tasks页。平时点一条就是用它:交给 [onUse] 开New chat", "填进Input框(带空要填的先弹填空框);
 * Change", "删", "调顺序在RightUp「Edit」里,Edit时点一条是Change它。
 */
@Composable
fun RecommendedTasksScreen(store: RecommendedTaskStore, onBack: () -> Unit, onUse: (String) -> Unit = {}) {
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    remember(store) {
        store.apply { ensureLoaded(seed = { ChatCopy.recommendationSeeds() }, retired = { ChatCopy.retiredRecommendationSeeds(appContext) }) }
    }
    val tasks by store.tasks.collectAsState()
    val unreadable by store.unreadable.collectAsState()
    var editing by remember { mutableStateOf<RecommendedTask?>(null) }
    var deleting by remember { mutableStateOf<RecommendedTask?>(null) }
    var deleteError by remember { mutableStateOf<RecommendedTaskError?>(null) }
    var adding by remember { mutableStateOf(false) }
    var filling by remember { mutableStateOf<RecommendedTask?>(null) }
    var resetting by remember { mutableStateOf(false) }
    var resetError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var reorderError by remember { mutableStateOf<RecommendedTaskError?>(null) }
    val reorder = rememberReorderableRowsState(
        ids = tasks.map { it.id }, scroll = scroll,
        onStart = { reorderError = null },
        onSave = { order ->
            val error = withContext(Dispatchers.IO) { store.reorder(order) }
            reorderError = error
            error == null
        },
    )

    val c = VexiaZovexTheme.colors
    // 平时点一条就用它;RightUp「Edit」后点一条是Change它,还有Delete的减号和拖动把手
    var editMode by rememberSaveable { mutableStateOf(false) }
    val canEdit = !unreadable && tasks.isNotEmpty()
    if (!canEdit && editMode) editMode = false
    PageScaffold(stringResource(R.string.recommendations_title), onBack, scrollState = scroll,
        viewportModifier = Modifier.onGloballyPositioned { reorder.viewport = it.boundsInWindow() },
        actions = if (canEdit) ({
            TextButton({ editMode = !editMode }, Modifier.testTag("recommendations-edit-mode")) {
                Text(stringResource(if (editMode) R.string.done else R.string.recommendations_edit_list), style = VexiaZovexType.BodyStrong, color = c.ink)
            }
        }) else null) {
        if (unreadable) {
            FooterNote(stringResource(R.string.recommendations_unreadable), color = c.bad)
            if (resetError) FooterNote(stringResource(R.string.recommendations_save_failed), color = c.bad)
            VexiaZovexButton(
                stringResource(R.string.recommendations_reset),
                { resetting = true },
                modifier = Modifier.padding(top = 4.dp),
                kind = ButtonKind.Secondary,
                size = ButtonSize.Medium,
            )
        } else {
            val listNote = listOfNotNull(
                if (tasks.size >= RecommendedTaskStore.MAX_TASKS) stringResource(R.string.recommendations_too_many, RecommendedTaskStore.MAX_TASKS) else null,
                if (editMode) stringResource(R.string.recommendations_drag_hint) else null,
                if (!editMode) stringResource(R.string.recommendations_footer) else null,
            ).joinToString("\n").ifEmpty { null }
            GroupCard(note = listNote) {
                if (tasks.isEmpty()) {
                    ListRow(VexiaZovexIcons.Message, stringResource(R.string.recommendations_empty), first = true)
                } else {
                    tasks.forEachIndexed { index, task ->
                        key(task.id) {
                            ReorderableRow(reorder, task.id, index, "recommendations-drag-${task.id}") { first, dragHandle ->
                                val preview = promptPreview(task.prompt)
                                val open = {
                                    if (!reorder.busy) when {
                                        editMode -> editing = task
                                        task.fillIn && TaskTemplate.fields(task.prompt).isNotEmpty() -> filling = task
                                        else -> onUse(task.prompt)
                                    }
                                }
                                val delete = { if (!reorder.busy) { deleteError = null; deleting = task } }
                                when {
                                    // EditMedium:Left边减号删,Right边把手拖
                                    editMode -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        MinusButton(delete)
                                        Box(Modifier.weight(1f)) {
                                            ListRow(null, task.title, preview.takeIf { it != task.title }, first = first, onClick = open) { dragHandle() }
                                        }
                                    }
                                    // 平时:点一行开New chat", "填进Input框
                                    else -> ListRow(VexiaZovexIcons.Message, task.title, preview.takeIf { it != task.title }, first = first, onClick = open) {
                                        RowChevron()
                                    }
                                }
                            }
                        }
                    }
                }
                if (tasks.size < RecommendedTaskStore.MAX_TASKS) {
                    ListRow(VexiaZovexIcons.Plus, stringResource(R.string.recommendations_add), first = false, onClick = { if (!reorder.busy) adding = true })
                }
            }
            reorderError?.let { FooterNote(recommendationError(it), color = c.bad) }
        }
    }

    filling?.let { task ->
        TaskFillDialog(task.title, task.prompt, onDismiss = { filling = null }, onFill = { filled -> filling = null; onUse(filled) })
    }
    if (adding || editing != null) {
        RecommendedTaskDialog(
            store = store,
            initial = editing,
            onDismiss = { adding = false; editing = null },
        )
    }
    deleting?.let { task ->
        VexiaZovexDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.recommendations_delete_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.recommendations_delete_body))
                    deleteError?.let { Text(recommendationError(it), Modifier.padding(top = 8.dp), color = c.bad) }
                }
            },
            confirmButton = {
                TextButton({
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { store.delete(task.id) }
                        if (result == null) deleting = null else deleteError = result
                    }
                }, Modifier.testTag("recommendations-delete")) { Text(stringResource(R.string.recommendations_delete)) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (resetting) {
        VexiaZovexDialog(
            onDismissRequest = { resetting = false },
            title = { Text(stringResource(R.string.recommendations_reset)) },
            text = { Text(stringResource(R.string.recommendations_reset_body)) },
            confirmButton = {
                TextButton({
                    resetting = false
                    scope.launch {
                        val error = withContext(Dispatchers.IO) { store.discardUnreadable() }
                        resetError = error != null
                    }
                }, Modifier.testTag("recommendations-reset")) { Text(stringResource(R.string.recommendations_reset)) }
            },
            dismissButton = { TextButton({ resetting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
internal fun RecommendedTaskDialog(store: RecommendedTaskStore, initial: RecommendedTask?, onDismiss: () -> Unit, seedPrompt: String = " ") {
    var title by rememberSaveable { mutableStateOf(initial?.title ?: seedPrompt.lineSequence().firstOrNull().orEmpty().take(60)) }
    var prompt by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val text = initial?.prompt ?: seedPrompt
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    var fillIn by rememberSaveable { mutableStateOf(initial?.fillIn == true) }
    var addingField by rememberSaveable { mutableStateOf(false) }
    var fieldName by rememberSaveable { mutableStateOf(" ") }
    var error by remember { mutableStateOf<RecommendedTaskError?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun save() {
        if (saving) return
        val titleToSave = title
        val promptToSave = prompt.text
        val fillInToSave = fillIn
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                if (initial == null) store.add(titleToSave, promptToSave, fillInToSave) else store.update(initial.id, titleToSave, promptToSave, fillInToSave)
            }
            saving = false
            if (result == null) onDismiss() else error = result
        }
    }

    VexiaZovexDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(if (initial == null) R.string.recommendations_add else R.string.recommendations_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                VexiaZovexTextField(
                    title, { title = it; error = null },
                    label = { Text(stringResource(R.string.recommendations_title_label)) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth().testTag("saved-task-title"),
                )
                VexiaZovexTextField(
                    prompt, { prompt = it; error = null },
                    label = { Text(stringResource(R.string.recommendations_prompt_label)) },
                    minLines = 4,
                    maxLines = 8,
                    enabled = !saving,
                    visualTransformation = FillMarkers.transformation(VexiaZovexTheme.colors.accent),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("saved-task-prompt"),
                )
                TextButton({ addingField = true }, enabled = !saving, modifier = Modifier.testTag("task-field-add")) {
                    Icon(VexiaZovexIcons.Plus, null, Modifier.size(VexiaZovexSize.SmallIcon))
                    Text(stringResource(R.string.task_field_add), Modifier.padding(start = 6.dp))
                }
                Text(stringResource(R.string.task_field_hint), Modifier.padding(horizontal = 12.dp), style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink3)
                error?.let {
                    Text(recommendationError(it), Modifier.padding(top = 8.dp), color = VexiaZovexTheme.colors.bad)
                }
            }
        },
        confirmButton = {
            TextButton({ save() }, Modifier.testTag("recommendations-save"), enabled = !saving) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton({ if (!saving) onDismiss() }) { Text(stringResource(R.string.cancel)) } },
        properties = DialogProperties(dismissOnClickOutside = false),
    )
    if (addingField) VexiaZovexDialog(
        onDismissRequest = { addingField = false },
        title = { Text(stringResource(R.string.task_field_add)) },
        text = {
            VexiaZovexTextField(
                fieldName, { fieldName = it }, singleLine = true, enabled = !saving,
                label = { Text(stringResource(R.string.task_field_name)) },
                isError = fieldName.isNotEmpty() && !TaskTemplate.validName(fieldName.trim()),
                supportingText = if (fieldName.isNotEmpty() && !TaskTemplate.validName(fieldName.trim())) ({
                    Text(stringResource(R.string.task_field_name_invalid))
                }) else null,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("task-field-name"),
            )
        },
        confirmButton = {
            TextButton({
                val token = "{{${fieldName.trim()}}}"
                val start = prompt.selection.min
                val text = prompt.text.replaceRange(start, prompt.selection.max, token)
                prompt = TextFieldValue(text, TextRange(start + token.length))
                fillIn = true
                fieldName = " "
                addingField = false
                error = null
            }, enabled = !saving && TaskTemplate.validName(fieldName.trim()), modifier = Modifier.testTag("task-field-insert")) {
                Text(stringResource(R.string.task_field_insert))
            }
        },
        dismissButton = { TextButton({ addingField = false }) { Text(stringResource(R.string.cancel)) } },
    )

}

/** Edit模式里Line start的Delete:黑底圆里一道白横线。 */
@Composable
private fun MinusButton(onClick: () -> Unit) {
    val c = VexiaZovexTheme.colors
    Box(
        Modifier.padding(start = 12.dp).size(VexiaZovexSize.IconButton).clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.recommendations_delete), onClick = onClick)
            .testTag("recommendations-minus"),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(22.dp).background(c.ink, CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 10.dp, height = 2.dp).background(c.surface, RoundedCornerShape(1.dp)))
        }
    }
}

@Composable
private fun recommendationError(error: RecommendedTaskError): String = when (error) {
    RecommendedTaskError.BlankTitle -> stringResource(R.string.recommendations_title_required)
    RecommendedTaskError.BlankPrompt -> stringResource(R.string.recommendations_prompt_required)
    RecommendedTaskError.TooLong -> stringResource(R.string.recommendations_too_long)
    RecommendedTaskError.TooManyFields -> stringResource(R.string.task_fields_too_many, TaskTemplate.MAX_FIELDS)
    RecommendedTaskError.TooMany -> stringResource(R.string.recommendations_too_many, RecommendedTaskStore.MAX_TASKS)
    RecommendedTaskError.SaveFailed -> stringResource(R.string.recommendations_save_failed)
    RecommendedTaskError.Unreadable -> stringResource(R.string.recommendations_unreadable)
}

/** 列表里只露一行,避免一条长Notes词把整页撑开;Blank to fill each time写成 [Name],不露花括号。 */
internal fun promptPreview(prompt: String): String {
    val flat = FillMarkers.plain(prompt).replace(Regex("\\s+"), " ").trim()
    val max = 60
    if (flat.codePointCount(0, flat.length) <= max) return flat
    var end = 0
    var taken = 0
    while (end < flat.length && taken < max) {
        end += Character.charCount(flat.codePointAt(end))
        taken++
    }
    return flat.substring(0, end) + "…"
}

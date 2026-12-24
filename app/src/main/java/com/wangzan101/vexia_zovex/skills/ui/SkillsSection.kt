package com.wangzan101.vexia_zovex.skills.ui

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import androidx.compose.ui.res.stringResource
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.wangzan101.vexia_zovex.ui.components.keepsKeyboard
import com.wangzan101.vexia_zovex.ui.components.KeyboardDismissArea
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.core.learn.knowledge.FrontMatter
import com.wangzan101.vexia_zovex.core.learn.skills.SkillImport
import com.wangzan101.vexia_zovex.core.learn.skills.SkillMeta
import com.wangzan101.vexia_zovex.chat.AttachFilesProvider
import com.wangzan101.vexia_zovex.skills.SkillImportFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.EmptyNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.memory.ui.MemoryViewModel
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.memory.ui.SkillRow
import com.wangzan101.vexia_zovex.memory.ui.SkillsUi

/**
 * Skills页的Content:My skills(每个Skills一个开关,点开有全文", "Edit", "Share", "Check for updates", "Restore previous version", "Delete),卡片Last一行「Import skills」。
 * Vexia Zovex 自己起草的Skills直接进来试用,不等确认。
 */
@Composable
internal fun SkillsSection(
    vm: MemoryViewModel, ui: SkillsUi, onImport: () -> Unit = {},
    /** Open「教 Vexia Zovex」(和Sidebar同一个教学页);为空时不Show这一行。 */
    onTeach: (() -> Unit)? = null,
) {
    var viewing by remember { mutableStateOf<String?>(null) }
    var acting by remember { mutableStateOf<SkillRow?>(null) }
    var editingSkill by remember { mutableStateOf<SkillRow?>(null) }
    var updating by remember { mutableStateOf<SkillRow?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun toggle(id: String) { viewing = if (viewing == id) null else id }

    GroupLabel(stringResource(R.string.skills_mine))
    GroupCard {
        if (ui.installed.isEmpty()) EmptyNote(stringResource(R.string.skills_empty))
        ui.installed.forEachIndexed { i, s ->
            val state = when { s.suspended -> stringResource(R.string.skills_suspended); s.trial -> stringResource(R.string.skills_trial); else -> null }
            val detail = listOfNotNull(stringResource(R.string.skills_user_created).takeIf { s.userCreated },
                s.origin?.let { stringResource(R.string.skill_import_from, it) } ?: stringResource(R.string.skills_imported).takeIf { s.imported },
                stringResource(R.string.skill_import_edited).takeIf { s.edited }, state, s.recent.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.skills_recent, it.joinToString(" · ")) }).joinToString(" · ")
            Column(Modifier.testTag("skill-row")) {
                ListRow(null, s.display, s.description.ifBlank { null }, first = i == 0, detail = detail, onClick = { acting = s }) {
                    VexiaZovexSwitch(!s.suspended, { on -> if (on) vm.restoreSkill(s.name) else vm.suspendSkill(s.name) })
                }
                SkillBody(s, expanded = viewing == s.id)
            }
        }
        // 得到Skills的两种办法放在一起:自己教一遍,or者Import现成的
        onTeach?.let {
            ListRow(VexiaZovexIcons.Hand, stringResource(R.string.teach_title), stringResource(R.string.skills_teach_sub),
                onClick = it, modifier = Modifier.testTag("skills-teach")) { RowChevron() }
        }
        ListRow(VexiaZovexIcons.Plus, stringResource(R.string.skills_import), titleColor = VexiaZovexTheme.colors.ink, tone = TileTone.Accent, onClick = onImport,
            modifier = Modifier.testTag("skills-import")) { RowChevron() }
    }

    acting?.let { s ->
        ActionSheet(
            s.display,
            listOfNotNull(
                SheetAction(if (viewing == s.id) stringResource(R.string.skills_hide_full) else stringResource(R.string.skills_view_full)) { toggle(s.id) },
                SheetAction(stringResource(R.string.skills_edit_full)) { editingSkill = s },
                // 原样ImportedSkills带着Attachments,Share成 zip;Vexia Zovex 自己的Skills只有Text,Share全文
                SheetAction(stringResource(R.string.share)) {
                    if (!s.standard) {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, s.display).putExtra(Intent.EXTRA_TEXT, SkillImport.shareable(s.markdown))
                        context.startActivity(Intent.createChooser(send, null))
                    } else {
                        val flow = vm.importFlow
                        val skill = vm.skill(s.name)
                        if (flow != null && skill != null) scope.launch {
                            val file = withContext(Dispatchers.IO) {
                                File(context.cacheDir, "skill-share").apply { deleteRecursively(); mkdirs() }
                                    .let { File(it, "${s.name}.zip") }.apply { writeBytes(flow.exportZip(skill)) }
                            }
                            val uri = FileProvider.getUriForFile(context, AttachFilesProvider.authority(context.packageName), file)
                            val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(send, null))
                        }
                    }
                },
                if (s.canUpdate) SheetAction(stringResource(R.string.skill_check_update)) { updating = s } else null,
                if (s.canRestore) SheetAction(stringResource(R.string.skills_restore_prev)) { vm.restorePreviousSkill(s.name) } else null,
                SheetAction(stringResource(R.string.confirm_delete), destructive = true) { vm.deleteSkill(s.name) },
            ),
            onDismiss = { acting = null },
        )
    }

    updating?.let { s -> UpdateDialog(vm, s) { updating = null } }

    editingSkill?.let { sk ->
        var text by remember(sk.name) { mutableStateOf(sk.markdown) }
        var problem by remember(sk.name) { mutableStateOf<String?>(null) }
        VexiaZovexDialog(
            onDismissRequest = { editingSkill = null },
            title = { Text(stringResource(R.string.skills_edit_full)) },
            text = {
                KeyboardDismissArea {
                    Column {
                        VexiaZovexTextField(text, { text = it; problem = null }, Modifier.fillMaxWidth().heightIn(min = 240.dp).keepsKeyboard().testTag("skill-edit-full"))
                        problem?.let { Text(it, Modifier.padding(top = 6.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.bad) }
                    }
                }
            },
            confirmButton = {
                TextButton({ problem = vm.editSkill(sk.name, text); if (problem == null) editingSkill = null }, enabled = text.isNotBlank()) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = { TextButton({ editingSkill = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Skills行Down面:Update草稿Change了哪几行,Expand时再加全文(Imported另列Source", "Attachments和Import时的修正)。 */
@Composable
private fun SkillBody(r: SkillRow, expanded: Boolean) = ChangesAndText(r.changedLines, expanded) {
    val body = remember(r.markdown) { if (r.standard) SkillMeta.of(r.markdown).body.ifBlank { r.markdown } else skillPreviewBody(r.markdown) }
    val notes = listOfNotNull(
        r.origin?.let { stringResource(R.string.skill_import_from, it) },
        r.files.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.skill_import_files) + ": " + it.take(20).joinToString(", ") + if (it.size > 20) " …" else " " },
        r.fixes.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.skill_import_fixes) + ": " + it.joinToString(", ", transform = ::fixLabel) },
    )
    notes.forEach { Text(it, Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3) }
    SkillReadingView(body)
}

/** 查Up游Update:没变Speak一声;变了列出Change了的行和Files,User点「Update」才整份Use掉(旧版Archive,可Restore)。 */
@Composable
private fun UpdateDialog(vm: MemoryViewModel, row: SkillRow, onDone: () -> Unit) {
    val flow = vm.importFlow ?: return onDone()
    val scope = rememberCoroutineScope()
    var state by remember(row.name) { mutableStateOf<Any?>(null) }
    androidx.compose.runtime.LaunchedEffect(row.name) {
        state = try {
            withContext(Dispatchers.IO) { vm.skill(row.name)?.let { flow.checkUpdate(it) } ?: false }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            tr(R.string.skill_import_unsupported)
        } catch (e: IOException) {
            tr(R.string.skill_import_failed, e.message ?: e.javaClass.simpleName)
        }
    }
    val update = state as? SkillImportFlow.Update
    VexiaZovexDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.skill_check_update)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when (val st = state) {
                    null -> Text(stringResource(R.string.loading), style = VexiaZovexType.Body)
                    false -> Text(stringResource(R.string.skill_update_none), style = VexiaZovexType.Body)
                    is String -> Text(st, style = VexiaZovexType.Body, color = VexiaZovexTheme.colors.bad)
                    is SkillImportFlow.Update -> {
                        Text(stringResource(R.string.skill_update_available), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3)
                        st.changed.take(200).forEach { Text(it, style = VexiaZovexType.Hint, color = if (it.startsWith("+")) VexiaZovexTheme.colors.ok else VexiaZovexTheme.colors.bad) }
                        if (st.files.isNotEmpty()) Text(stringResource(R.string.skill_update_files, st.files.take(30).joinToString(", ")),
                            Modifier.padding(top = 6.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink2)
                        if (row.edited) Text(stringResource(R.string.skill_update_overwrites), Modifier.padding(top = 6.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.warn)
                    }
                }
            }
        },
        confirmButton = {
            if (update != null) TextButton({
                scope.launch {
                    withContext(Dispatchers.IO) { vm.skill(row.name)?.let { flow.applyUpdate(it, update) } }
                    vm.importedSkills(0)
                    vm.say(tr(R.string.skill_update_done))
                    onDone()
                }
            }) { Text(stringResource(R.string.skill_update_apply)) }
            else TextButton(onDone) { Text(stringResource(R.string.ok_yes)) }
        },
        dismissButton = { if (update != null) TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Strip only a recognized skill header; horizontal rules in ordinary Markdown are content. */
internal fun skillPreviewBody(markdown: String): String {
    val (metadata, body) = FrontMatter.parse(markdown)
    return if (metadata["name"] is String && body.isNotBlank()) body else markdown
}

/** 一行Down面:这份草稿Change了哪几行([changed]),Expand时再加全文。 */
@Composable
private fun ChangesAndText(changed: List<String>, expanded: Boolean, content: @Composable () -> Unit) {
    val c = VexiaZovexTheme.colors
    if (changed.isEmpty() && !expanded) return
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
        if (changed.isNotEmpty()) {
            Text(stringResource(R.string.skills_changed_lines), style = VexiaZovexType.Hint, color = c.ink3)
            changed.forEach { Text(it, style = VexiaZovexType.Hint, color = if (it.startsWith("+")) c.ok else c.bad) }
        }
        if (expanded) content()
    }
}

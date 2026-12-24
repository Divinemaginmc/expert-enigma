package com.wangzan101.vexia_zovex.memory.ui

import androidx.compose.ui.platform.LocalContext
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.ui.components.keepsKeyboard
import com.wangzan101.vexia_zovex.ui.components.KeyboardDismissArea
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexNoticeDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryKind
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.memory.MemoryRuntime
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.BarIconButton
import com.wangzan101.vexia_zovex.ui.components.EmptyNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.SearchField
import com.wangzan101.vexia_zovex.ui.components.SegmentedControl
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.components.SubPage
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.skills.ui.SkillImportRequest
import com.wangzan101.vexia_zovex.skills.ui.SkillImportScreen
import com.wangzan101.vexia_zovex.skills.ui.SkillsSection


/** Memory页按类别分组的顺序和SmallTitle:About you", "Preferences。How-tos是「怎么做一件事」,在Skills页。 */
// How-tos(User要求「以后都这样做」)也是Memory,放在PreferencesDown面
private val MEMORY_KINDS get() = listOf(MemoryKind.fact to tr(R.string.memory_about_you), MemoryKind.preference to tr(R.string.memory_preferences),
    MemoryKind.procedure to tr(R.string.memory_procedures))


/** Memory页", "Skills页的 VM 只在这里构造(两页共用)。Memory和个人Skills的首次加载会读盘解密。 */
@Composable
internal fun rememberMemoryViewModel(runtime: MemoryRuntime): State<MemoryViewModel?> {
    val scope = rememberCoroutineScope()
    val app = LocalContext.current.applicationContext as VexiaZovexApp
    return produceState<MemoryViewModel?>(null, runtime) {
        value = withContext(Dispatchers.IO) {
            val bundled = GuideCatalog.loadBundled()
            MemoryViewModel(
                runtime.store(), runtime.skills(), scope, runtime.file().brokenNotice,
                onForgotten = { id -> runtime.scope.launch(Dispatchers.IO) { runtime.stripMemory(setOf(id)) } },
                runnableScripts = bundled.runnableScripts(),
                builtinSkillNames = bundled.items.map { it.name }.toSet(),
                onSkillRetired = { app.teach.forget(it) },
            )
        }
    }
}

/** Settings里的两页:Memory(Vexia Zovex 知道You什么)", "Skills(Vexia Zovex 会做什么)。同一个 VM,各看各的部分。 */
enum class MemoryPart { Memory, Skills }

/** Memory页orSkills页。 */
@Composable
fun MemoryDataScreen(
    vm: MemoryViewModel,
    onBack: () -> Unit,
    part: MemoryPart = MemoryPart.Memory,
    importRequest: SkillImportRequest? = null,
    onTeach: (() -> Unit)? = null,
) {
    when (part) {
        MemoryPart.Memory -> MemoryScreen(vm, onBack)
        MemoryPart.Skills -> SkillsScreen(vm, onBack, importRequest = importRequest, onTeach = onTeach)
    }
}

/**
 * Settings › Data与隐私 › Memory:Vexia Zovex 记住的You。About you", "Preferences", "How-tos,Last一行Write one yourself;点一条Edit", "Pin", "Delete。
 * None开关", "NoneAllClear;办过的任务是 Vexia Zovex 自己查的,不在这里列。
 */
@Composable
fun MemoryScreen(vm: MemoryViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ui by vm.ui.collectAsState()
    var searching by rememberSaveable { mutableStateOf(false) }
    SubPage(
        stringResource(R.string.memory_memory), onBack,
        right = { BarIconButton(VexiaZovexIcons.Search, stringResource(R.string.search), { searching = !searching; if (!searching) vm.search(" ") }) },
    ) {
        ui.brokenNotice?.let {
            GroupCard { Text(stringResource(R.string.memory_unreadable), Modifier.padding(16.dp), style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.warn) }
        }
        if (searching || ui.query.isNotEmpty()) {
            SearchField(ui.query, vm::search, stringResource(R.string.search), Modifier.testTag("memory-search"))
        }
        MemoryEntries(vm, ui, MEMORY_KINDS)
    }
    MemoryMessage(vm, ui.message)
}

/**
 * Settings › Skills:Vexia Zovex 会做什么。只有My skills(Last一行Import skills);Vexia Zovex 自己起草的Skills直接进来试用。
 * How-tos在Memory页;App 知识和Actions路线是 Vexia Zovex 自己的经验,自己记", "自己用,不在这里出现。
 */
@Composable
fun SkillsScreen(
    vm: MemoryViewModel,
    onBack: () -> Unit,
    /** 系统Share来的SkillsFiles:进来就OpenImport页Preview它。 */
    importRequest: SkillImportRequest? = null,
    onTeach: (() -> Unit)? = null,
) {
    var importing by rememberSaveable(importRequest) { mutableStateOf(importRequest != null) }
    // Import页开着时Back键先回到Skills页(Import页里还有自己的Preview层,它自己接Back键)
    BackHandler { if (importing) importing = false else onBack() }
    if (importing) {
        SkillImportScreen(vm, onBack = { importing = false }, request = importRequest)
        return
    }
    val ui by vm.ui.collectAsState()
    SubPage(stringResource(R.string.memory_skills), onBack) {
        SkillsSection(vm, ui.skills, onImport = { importing = true }, onTeach = onTeach)
    }
    MemoryMessage(vm, ui.message)
}

@Composable
internal fun MemoryEntries(
    vm: MemoryViewModel, ui: MemoryUi, kinds: List<Pair<MemoryKind, String>>, allowAdd: Boolean = true, showEmpty: Boolean = true,
) {
    var editing by remember { mutableStateOf<Row?>(null) }
    var acting by remember { mutableStateOf<Row?>(null) }
    var adding by remember { mutableStateOf(false) }

    val shown = ui.rows.filter { r -> kinds.any { it.first == r.kind } }
    if (allowAdd) {
        // 空组名会留一Large段空白,这里只隔一张卡片的距离
        GroupCard(Modifier.padding(top = 8.dp)) {
            ListRow(VexiaZovexIcons.Plus, stringResource(R.string.memory_add), first = true, titleColor = VexiaZovexTheme.colors.ink, tone = TileTone.Accent, onClick = { adding = true })
        }
    }
    if (showEmpty && shown.isEmpty()) {
        GroupLabel(" ")
        EmptyNote(if (ui.query.isBlank()) stringResource(R.string.memory_empty) else stringResource(R.string.not_found))
    }
    kinds.forEach { (kind, label) ->
        val rows = shown.filter { it.kind == kind }
        if (rows.isNotEmpty()) {
            GroupLabel(label)
            GroupCard {
                rows.forEachIndexed { i, r ->
                    MemoryRow(r, first = i == 0, onClick = { acting = r })
                }
            }
        }
    }

    acting?.let { r ->
        ActionSheet(
            r.content,
            listOf(
                SheetAction(stringResource(R.string.edit_it)) { editing = r },
                SheetAction(if (r.pinned) stringResource(R.string.unpin) else stringResource(R.string.pin)) { vm.setPinned(r.id, !r.pinned) },
                SheetAction(stringResource(R.string.confirm_delete), destructive = true) { vm.delete(r.id) },
            ),
            onDismiss = { acting = null },
        )
    }
    editing?.let { r ->
        // 检索词不给User填:Edit时原有的照旧留着
        EditDialog(stringResource(R.string.edit_it), r.content, onDismiss = { editing = null }) { content, kind -> vm.save(r.id, kind, content, r.keywords) }
    }
    if (adding) {
        EditDialog(stringResource(R.string.memory_add), " ", onDismiss = { adding = false }, kinds = kinds) { content, kind -> vm.save(null, kind, content, emptyList()) }
    }
}

@Composable
internal fun MemoryMessage(vm: MemoryViewModel, message: String?) {
    message?.let { m ->
        VexiaZovexNoticeDialog(m, onDismiss = vm::dismissMessage)
    }
}

@Composable
private fun MemoryRow(r: Row, first: Boolean, onClick: (() -> Unit)?) {
    val subtitle = listOfNotNull(
        (if (r.pinned) stringResource(R.string.memory_pinned_prefix) else " ") + r.source,
        r.replaces?.let { stringResource(R.string.memory_was, it) },
    ).joinToString("\n")
    androidx.compose.foundation.layout.Box(Modifier.testTag("memory-row")) {
        ListRow(null, r.content, subtitle, first = first, onClick = onClick)
    }
}

@Composable
internal fun Link(text: String, onClick: () -> Unit) {
    Text(text, Modifier.clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 2.dp), style = VexiaZovexType.Hint, fontWeight = FontWeight.Medium, color = VexiaZovexTheme.colors.ink)
}

/**
 * New增/Change一条Memory。[onSave] 存得进去Back null(框关掉),存不进去Back原因:原因Show在框里,打的字和检索词都留着,Change完再存。
 * Content一超长就在Input框Down面报字数,None等到点Save才知道要删多少。
 */
@Composable
private fun EditDialog(
    title: String, content: String, onDismiss: () -> Unit,
    /** 手写New增时可选的类别;只有一种or没给时不ShowChoose。 */
    kinds: List<Pair<MemoryKind, String>> = emptyList(), onSave: (String, MemoryKind) -> String?,
) {
    var kind by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf(content) }
    var problem by remember { mutableStateOf<String?>(null) }
    val length = MemoryStore.storedLength(text)
    val overLength = length > MemoryStore.MAX_CONTENT
    VexiaZovexDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            KeyboardDismissArea { Column {
                if (kinds.size > 1) SegmentedControl(kinds.map { it.second }, kind, { kind = it }, Modifier.padding(bottom = 8.dp), tags = kinds.map { "memory-kind-${it.first.name}" })
                VexiaZovexTextField(
                    text, { text = it; problem = null }, Modifier.fillMaxWidth().keepsKeyboard().testTag("memory-content"),
                    label = { Text(stringResource(R.string.memory_content)) },
                    isError = overLength,
                    supportingText = {
                        Text(stringResource(R.string.memory_length, length, MemoryStore.MAX_CONTENT), Modifier.testTag("memory-length"))
                    },
                )
                problem?.let { Text(it, Modifier.padding(top = 6.dp).testTag("memory-problem"), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.bad) }
            } }
        },
        confirmButton = {
            TextButton({
                val reason = onSave(text, kinds.getOrNull(kind)?.first ?: MemoryKind.fact)
                problem = reason
                // 存进去了才关框;存不进去框留着,原因写在框里,打的字不动
                if (reason == null) onDismiss()
            }, Modifier.testTag("memory-save")) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

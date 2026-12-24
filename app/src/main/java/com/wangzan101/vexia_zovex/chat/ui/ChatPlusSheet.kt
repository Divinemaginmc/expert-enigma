package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexMotion
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSheet
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.Icon
import androidx.compose.ui.platform.testTag
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.learn.knowledge.FrontMatter
import com.wangzan101.vexia_zovex.core.learn.skills.SkillStatus
import com.wangzan101.vexia_zovex.settings.RecommendedTask
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.DirectionalIcon
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexCard
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.PlainListTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Skills列表里的一项:界面用 SKILL.md 头部写的Show名和Speak明。 */
internal data class PlusSkill(val name: String, val display: String, val description: String)

/** 「＋」面板里正在看的那一页。 */
private enum class PlusView { Main, Photos, Skills, Tasks }

/** 弹窗顶部把手占的High度;整屏的 82% 里要把它扣掉。 */
private val PlusHandleHeight = 22.dp
private val PlusInset = 12.dp

/** Clipboard里的Text;None", "or者只有非TextContent时为 null。 */
internal fun readClipboardText(context: Context): String? {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}

/**
 * 「＋」Open的功能面板:从底部升起,先占半屏;往Up拖(or滚)到 82%,往Down拖", "点遮罩orBack关掉。
 * 分三层:最Up面一排四个按钮和RecentPhoto,往这条Messages里放东西;Medium间两张Large卡片(教 Vexia Zovex", "Skills)决定这一轮怎么做;
 * 最Down面「常用」一行,进去是常用Speak法", "已存清单和流程。Photos", "Skills", "常用在面板里翻到二级页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatPlusSheet(
    selected: List<PendingAttachment>,
    /** DeviceSupportedRuntime", "能附Images和Files;Not supported时第一块只留Clipboard,Down面一句Speak明,也None「Device files」。 */
    canAttach: Boolean = true,
    /** 第二块第一行「Change model」:Right边写Current用的Model;没配Model时这一行不出现。 */
    mainModel: MainModelUi = MainModelUi(),
    onMainModel: () -> Unit = {},
    /** 「Change model」Down面一行「Thinking effort」:CurrentMain model有思考档位时才出现。 */
    onThinking: () -> Unit = {},
    onDismiss: () -> Unit,
    onPicked: (List<String>) -> Unit,
    onToggle: (PendingAttachment) -> Boolean,
    onFull: () -> Unit,
    onDeviceFiles: (() -> Unit)?,
    onPaste: () -> Unit,
    /** 只有空着的时候才能Start demonstration;任务在跑时为 null,这一行不出现。 */
    onTeach: (() -> Unit)?,
    tasks: List<RecommendedTask>,
    onPickTask: (RecommendedTask) -> Unit,
    onPickSkill: (PlusSkill) -> Unit,
) {
    val context = LocalContext.current
    val attach = rememberAttachLaunchers(onPicked, onToggle, onFull, onDeviceFiles)
    var view by remember { mutableStateOf(PlusView.Main) }
    // Skills要读盘;真到「Skills」那一页才读,面板开合不额外读
    val skills by produceState<List<PlusSkill>?>(null, view) {
        if (view == PlusView.Skills && value == null) {
            value = withContext(Dispatchers.IO) { loadSkills(context) }
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // 和Settings页一样的简约列表配色:浅灰底Up放白块,不描边
    PlainListTheme {
    val c = VexiaZovexTheme.colors
    VexiaZovexSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.bg,
        dragHandle = { PlusHandle() },
        scrimColor = Color.Black.copy(alpha = 0.28f),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 首页多High面板就多High,拉不出空白;Photo", "Skills", "常用这些子页Content多,长到整屏的 82%(把手加Content正OK这么High)
            val body = (maxHeight * 0.82f - PlusHandleHeight).coerceAtLeast(0.dp)
            val main = view == PlusView.Main
            Column(
                Modifier.fillMaxWidth()
                    .then(if (main) Modifier.heightIn(max = body) else Modifier.height(body))
                    .animateContentSize(if (VexiaZovexTheme.reduceMotion) snap() else tween(VexiaZovexMotion.PAGE_MS, easing = VexiaZovexMotion.Decelerate)),
            ) {
                when (view) {
                    PlusView.Main -> Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = PlusInset, vertical = 4.dp),
                    ) {
                        // 第一块:往这条Messages里放东西。四个按钮和RecentPhoto放在同一张白卡片里
                        VexiaZovexCard {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp)) {
                                if (canAttach) {
                                    QuickButton(VexiaZovexIcons.PhotoCamera, AttachCopy.CAMERA, "plus-camera", attach.camera)
                                    QuickButton(VexiaZovexIcons.Photo, AttachCopy.ALBUM, "plus-album") { view = PlusView.Photos }
                                    QuickButton(VexiaZovexIcons.Paperclip, AttachCopy.FILES, "plus-files", attach.files)
                                }
                                QuickButton(VexiaZovexIcons.Copy, stringResource(R.string.plus_clipboard), "plus-clipboard", onPaste)
                            }
                            val recent = attach.recent.orEmpty()
                            if (canAttach && attach.access != PhotoAccess.None && recent.isNotEmpty()) {
                                PlusRecentRow(recent, selected, attach.toggle, onMore = { view = PlusView.Photos })
                            }
                        }
                        if (!canAttach) {
                            Text(
                                stringResource(R.string.plus_no_attach), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("plus-no-attach"),
                                style = VexiaZovexType.Caption, color = c.ink3,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        // 第二块:这一轮怎么做", "存Down来的拿来再用。和Settings页一样的列表
                        VexiaZovexCard {
                            var first = true
                            if (mainModel.available) {
                                PlusRow(
                                    VexiaZovexIcons.Spark, stringResource(R.string.chat_model_switch), null, first = true,
                                    onClick = onMainModel, tag = "plus-model",
                                    trailing = {
                                        val current = when {
                                            mainModel.override == null && !mainModel.fallback ->
                                                stringResource(R.string.chat_model_chip_follow) + (mainModel.label?.let { " · $it" } ?: " ")
                                            else -> mainModel.label.orEmpty()
                                        }
                                        Text(current, Modifier.widthIn(max = 160.dp), style = VexiaZovexType.Caption,
                                            color = if (mainModel.fallback) c.warn else c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        RowChevron()
                                    },
                                )
                                first = false
                                if (mainModel.efforts.isNotEmpty() || mainModel.effort != null) {
                                    PlusRow(
                                        VexiaZovexIcons.Leaf, stringResource(R.string.chat_thinking_switch), null,
                                        onClick = onThinking, tag = "plus-thinking",
                                        trailing = {
                                            Text(thinkingLevelText(mainModel), Modifier.widthIn(max = 160.dp), style = VexiaZovexType.Caption,
                                                color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            RowChevron()
                                        },
                                    )
                                }
                            }
                            onTeach?.let { teach ->
                                PlusRow(VexiaZovexIcons.Hand, stringResource(R.string.teach_menu), stringResource(R.string.plus_sub_teach), first = first, onClick = teach, tag = "plus-teach")
                                first = false
                            }
                            PlusRow(VexiaZovexIcons.Book, stringResource(R.string.memory_skills), null, first = first, onClick = { view = PlusView.Skills }, tag = "plus-skills", trailing = { RowChevron() })
                            PlusRow(
                                VexiaZovexIcons.Star, stringResource(R.string.recommendations_title), null,
                                onClick = { view = PlusView.Tasks }, tag = "plus-reuse",
                                trailing = { RowChevron() },
                            )
                            attach.deviceFiles?.takeIf { canAttach }?.let { open ->
                                PlusRow(VexiaZovexIcons.Folder, stringResource(R.string.device_browser_title), null, onClick = open, trailing = { RowChevron() })
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    PlusView.Photos -> PlusPhotosPage(
                        access = attach.access,
                        recent = attach.recent,
                        selected = selected,
                        onToggle = attach.toggle,
                        onGrant = attach.grant,
                        onAlbum = attach.album,
                        onBack = { view = PlusView.Main },
                    )
                    PlusView.Skills -> PlusSkillsPage(
                        skills = skills,
                        onPick = onPickSkill,
                        onBack = { view = PlusView.Main },
                    )
                    PlusView.Tasks -> PlusReusePage(
                        tasks = tasks,
                        onPick = onPickTask,
                        onBack = { view = PlusView.Main },
                    )
                }
            }
        }
    }
}
}

/** 顶部把手:一条 36×5 的短横线;拖动和点按的语义由 Material 的弹窗壳子给。 */
@Composable
private fun PlusHandle() {
    Box(Modifier.fillMaxWidth().height(PlusHandleHeight), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 36.dp, height = 5.dp).background(VexiaZovexTheme.colors.ink3.copy(alpha = 0.35f), CircleShape))
    }
}

/**
 * 面板里的一行:图标块", "Title", "一句Speak明,Right边可以带Arrowor别的。
 * [first] 为卡片首行时不画Up分隔线;分隔线从Text处From。
 */
@Composable
private fun PlusRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    first: Boolean = false,
    onClick: () -> Unit,
    tag: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = VexiaZovexTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .then(if (first) Modifier else Modifier.drawBehind {
                val x = 50.dp.toPx()
                drawLine(c.hair, Offset(x, 0f), Offset(size.width, 0f), strokeWidth = 0.5.dp.toPx())
            })
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = c.ink2)
        Column(Modifier.weight(1f)) {
            Text(title, style = VexiaZovexType.Body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrEmpty()) {
                Text(subtitle, style = VexiaZovexType.Caption, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke(this)
    }
}

/** 二级页顶Up的一行:Back", "Title,Right边放链接。 */
@Composable
private fun SheetHead(title: String, onBack: () -> Unit, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val c = VexiaZovexTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            DirectionalIcon(VexiaZovexIcons.Back, stringResource(R.string.back), Modifier.size(16.dp), tint = c.ink)
        }
        Text(title, Modifier.weight(1f), style = VexiaZovexType.Label, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke(this)
    }
}

/** 二级页里的Small链接(「All photos」「Change access」)。 */
@Composable
private fun SheetLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(VexiaZovexShapes.Tile).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.accent,
    )
}

/**
 * 第一张卡片里的RecentPhoto:最New的四张缩略图,末尾一块「More」进「Recent photos」页。
 * Tapping选UporCancel,Long-pressing看Large图(选MediumStatus不变);[onPreview] 为空时用 App 自带的View页。
 */
@Composable
internal fun PlusRecentRow(
    recent: List<PendingAttachment>,
    selected: List<PendingAttachment>,
    onToggle: (PendingAttachment) -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    onPreview: ((PendingAttachment) -> Unit)? = null,
) {
    val preview = onPreview ?: rememberPhotoPreview()
    Row(
        modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        recent.take(4).forEach { p ->
            Box(Modifier.weight(1f)) {
                RecentCell(p, AttachTray.order(selected, p.uri), onClick = { onToggle(p) }, onPreview = { preview(p) })
            }
        }
        MorePhotosTile(onMore)
    }
}

/** RecentPhoto末尾的「More」:和缩略图一样Large的灰砖,图标加一行字。字放不Down时省略,不折行。 */
@Composable
private fun RowScope.MorePhotosTile(onClick: () -> Unit) {
    val c = VexiaZovexTheme.colors
    Box(
        Modifier.weight(1f).aspectRatio(1f).clip(VexiaZovexShapes.Tile).background(c.fill)
            .clickable(role = Role.Button, onClick = onClick).testTag("plus-more-photos"),
        contentAlignment = Alignment.Center,
    ) {
        // 图标带权重但不撑满:Column 先量Text,格子矮时缩的是图标,字不被裁
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Icon(VexiaZovexIcons.Photos, null, Modifier.weight(1f, fill = false).size(22.dp), tint = c.ink2)
            Text(
                AttachCopy.MORE, Modifier.testTag("plus-more-photos-label"),
                style = VexiaZovexType.Caption, color = c.ink2, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Photos的二级页:四列Recent photos(Tapping选Up,RightUp角是序号;再点Cancel;Long-pressing看Large图,选MediumStatus不变)。[onGrant] 是没给PhotoPermissions时。 */
@Composable
internal fun PlusPhotosPage(
    access: PhotoAccess,
    recent: List<PendingAttachment>?,
    selected: List<PendingAttachment>,
    onToggle: (PendingAttachment) -> Unit,
    onGrant: () -> Unit,
    onAlbum: () -> Unit,
    onBack: () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    val preview = rememberPhotoPreview()
    Column(Modifier.fillMaxSize().padding(horizontal = PlusInset)) {
        SheetHead(
            title = if (access == PhotoAccess.Partial) AttachCopy.RECENT_PARTIAL else AttachCopy.RECENT,
            onBack = onBack,
            trailing = {
                if (access == PhotoAccess.Partial) SheetLink(AttachCopy.CHANGE, onGrant)
                SheetLink(AttachCopy.ALL, onAlbum)
            },
        )
        when {
            access == PhotoAccess.None -> Column(
                Modifier.fillMaxSize().padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) {
                Text(AttachCopy.NEED_ACCESS, style = VexiaZovexType.Caption, color = c.ink2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                VexiaZovexButton(AttachCopy.GRANT, onGrant, kind = ButtonKind.Primary, size = ButtonSize.Medium)
                Text(AttachCopy.GRANT_HINT, style = VexiaZovexType.Hint, color = c.ink3, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            recent == null -> Box(Modifier.fillMaxSize())
            recent.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(AttachCopy.NO_PHOTOS, style = VexiaZovexType.Caption, color = c.ink3)
            }
            else -> LazyVerticalGrid(
                GridCells.Fixed(4),
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(top = 2.dp, bottom = 12.dp),
            ) {
                items(recent, key = { it.uri }) { p ->
                    RecentCell(p, AttachTray.order(selected, p.uri), onClick = { onToggle(p) }, onPreview = { preview(p) })
                }
            }
        }
    }
}

/** Skills的二级页:点一个把「用这个Skills」写进Input框,Back to chat页。 */
@Composable
private fun PlusSkillsPage(skills: List<PlusSkill>?, onPick: (PlusSkill) -> Unit, onBack: () -> Unit) {
    val c = VexiaZovexTheme.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PlusInset)) {
        SheetHead(title = stringResource(R.string.memory_skills), onBack = onBack)
        when {
            skills == null -> Box(Modifier.fillMaxWidth())
            skills.isEmpty() -> Text(
                stringResource(R.string.plus_skills_empty),
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                style = VexiaZovexType.Caption, color = c.ink3,
            )
            else -> VexiaZovexCard {
                skills.forEachIndexed { i, skill ->
                    PlusRow(VexiaZovexIcons.Book, skill.display, skill.description, first = i == 0, onClick = { onPick(skill) })
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** 「Saved tasks」的二级页:Saved tasks列表,点一条填进Input框,不Automatic发。 */
@Composable
private fun PlusReusePage(
    tasks: List<RecommendedTask>,
    onPick: (RecommendedTask) -> Unit,
    onBack: () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PlusInset)) {
        SheetHead(title = stringResource(R.string.recommendations_title), onBack = onBack)
        if (tasks.isEmpty()) {
            Text(
                stringResource(R.string.recommendations_empty),
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                style = VexiaZovexType.Caption, color = c.ink3,
            )
        } else {
            VexiaZovexCard {
                tasks.forEachIndexed { i, task ->
                    PlusRow(VexiaZovexIcons.Star, task.title, com.wangzan101.vexia_zovex.task.ui.promptPreview(task.prompt), first = i == 0, onClick = { onPick(task) })
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** 第一排的按钮:图标和Down面一行字,整块可点。 */
@Composable
private fun RowScope.QuickButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    val c = VexiaZovexTheme.colors
    Column(
        Modifier.weight(1f).clip(VexiaZovexShapes.Tile).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(26.dp), tint = c.ink)
        Text(label, style = VexiaZovexType.Caption, color = c.ink2, maxLines = 1)
    }
}

/** 已收Down的个人Skills;停用的不列(它已经None了),Show名和Speak明取 SKILL.md 头部。 */
private fun loadSkills(context: Context): List<PlusSkill> {
    val files = (context.applicationContext as? VexiaZovexApp)?.memory?.skills() ?: return emptyList()
    return files.list()
        .filter { it.status != SkillStatus.suspended }
        .map { s ->
            val meta = FrontMatter.parse(s.markdown).first
            PlusSkill(
                name = s.name,
                display = (meta["display"] as? String)?.takeIf { it.isNotBlank() } ?: s.name,
                description = (meta["description"] as? String).orEmpty(),
            )
        }
}

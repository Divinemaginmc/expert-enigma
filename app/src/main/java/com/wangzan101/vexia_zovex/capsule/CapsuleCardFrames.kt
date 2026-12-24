package com.wangzan101.vexia_zovex.capsule

import kotlinx.coroutines.delay

import androidx.compose.runtime.produceState

import com.wangzan101.vexia_zovex.chat.ui.KeptPageCopy

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.task.ConfirmationCopy
import com.wangzan101.vexia_zovex.task.jumpTarget
import com.wangzan101.vexia_zovex.chat.ui.ScreenCopy
import com.wangzan101.vexia_zovex.settings.RecommendedTask
import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.settings.TaskTemplate
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexLogo
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme

/** 卡片的底:[fixed] 时就是 [height] High(Conversations卡片),否则按ContentHigh", "最多 [height](任务卡片)。 */
@Composable
internal fun CardFrame(height: Dp, fixed: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val c = VexiaZovexTheme.colors
    Column(
        Modifier.testTag("capsule-card").width(cardWidth()).then(if (fixed) Modifier.height(height) else Modifier.heightIn(max = height))
            .glass(c, CardShape, need = false).padding(12.dp),
        content = content,
    )
}

/** Title栏(按着它能拖卡片,见 [CapsuleCard] 的 onHandle):Left边 Vexia Zovex 图标,Medium间Title和Status,Right边Collapse。 */
@Composable
internal fun Header(title: String, sub: String, actions: CardActions, handle: Modifier) {
    val c = VexiaZovexTheme.colors
    Row(handle.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        VexiaZovexLogo(28.dp, corner = 14.dp)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(title, style = Title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = Sub, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(VexiaZovexIcons.Close, CardCopy.COLLAPSE, actions::collapse)
    }
}

/** Title栏里当Title用的那几个字:Remove quote", "WebSpeak明这些,超长时截到 [TITLE_MAX] 个单元,不把一个字符切成两半。 */
internal fun cardTitle(raw: String?): String = ScreenCopy.plain(raw.orEmpty()).let { if (it.length > TITLE_MAX) it.takeWhole(TITLE_MAX) + "…" else it }

/** 空闲卡片的Title栏:「接着「…」聊 · New chat」or「New chat · Continue last chat」;None任何Conversations时只有「New chat」。 */
@Composable
internal fun IdleHeader(card: CardView.Chat, actions: CardActions, handle: Modifier) {
    val c = VexiaZovexTheme.colors
    val continuing = !card.fresh && card.conversationId != null
    Row(handle.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        VexiaZovexLogo(28.dp, corner = 14.dp)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (continuing) tr(R.string.card_continuing, cardTitle(card.title)) else CardCopy.NEW_CHAT,
                Modifier.weight(1f, fill = false), style = Title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (card.conversationId != null) {
                Text(" · ", style = Sub, color = c.ink3)
                TextLink(if (continuing) CardCopy.NEW_CHAT else CardCopy.CONTINUE_LAST) { actions.freshChat(continuing) }
            }
        }
        IconButton(VexiaZovexIcons.Close, CardCopy.COLLAPSE, actions::collapse)
    }
}

@Composable
private fun IconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(VexiaZovexShapes.Pill).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = VexiaZovexTheme.colors.ink3)
    }
}

/**
 * Saved tasks的Small列表(扇形里点了「Saved tasks」):替掉卡片Content,按ContentHigh", "Maximum [height],放不Down时列表自己滚。
 * 每行是任务Title,Right边写点了会怎样(「Send now」or「Fill in first」,见 [CapsuleLauncher.savedAction]),点一行交给 [onPick];
 * 一条都None时Speak一句,给一个去 Vexia Zovex 里Add的入口([onManage])。Reading the screenDown每行是一个按钮,读Title和Right边那句。
 */
@Composable
internal fun SavedCard(
    tasks: List<RecommendedTask>, onPick: (RecommendedTask) -> Unit, onManage: () -> Unit, onClose: () -> Unit, height: Dp = Dp.Unspecified,
) {
    val c = VexiaZovexTheme.colors
    CardFrame(height, fixed = false) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VexiaZovexLogo(28.dp, corner = 14.dp)
            Text(tr(R.string.recommendations_title), Modifier.weight(1f), style = Title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(VexiaZovexIcons.Close, CardCopy.COLLAPSE, onClose)
        }
        if (tasks.isEmpty()) {
            Text(tr(R.string.capsule_arc_saved_empty), Modifier.padding(top = 10.dp), style = Body, color = c.ink2)
            Box(Modifier.padding(top = 12.dp).testTag("capsule-saved-add")) { Action(tr(R.string.capsule_arc_saved_add), ButtonKind.Tonal, onManage) }
        } else Column(Modifier.testTag("capsule-saved").padding(top = 6.dp).weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            tasks.forEachIndexed { i, task ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
                val fill = CapsuleLauncher.savedAction(task) == SavedAction.Fill
                Row(
                    // clickable 把一行的字合成一个按钮
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(VexiaZovexShapes.Chip).clickable(role = Role.Button) { onPick(task) }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(task.title, Modifier.weight(1f), style = Body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        tr(if (fill) R.string.capsule_arc_saved_fill else R.string.capsule_arc_saved_send),
                        style = Sub, color = if (fill) c.accent else c.ink3, maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 填一条Saved tasks的空(列表里点了「Fill in first」那行,orUse进固定四格的那条):和 [SavedCard] 一样替掉卡片Content。
 * 每个待填项一个带Name的Input框,规则和Conversations页的填写框一样([SavedFill]):每项都填了Send键才能点,Send的是填OKNotes词。
 * [focusable] 是卡片窗口此刻能拿焦点(见 [CapsuleController.openInput]):能拿时第一个框拿到焦点", "键盘弹出;
 * 某个框拿到焦点时 [onFocus] 让窗口能拿焦点。
 */
@Composable
internal fun FillCard(
    fill: SavedFill, focusable: Boolean, onValue: (Int, String) -> Unit, onFocus: () -> Unit, onSend: () -> Unit, onClose: () -> Unit,
    height: Dp = Dp.Unspecified,
) {
    val c = VexiaZovexTheme.colors
    val first = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    CardFrame(height, fixed = false) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VexiaZovexLogo(28.dp, corner = 14.dp)
            Text(fill.task.title, Modifier.weight(1f), style = Title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(VexiaZovexIcons.Close, CardCopy.COLLAPSE, onClose)
        }
        Column(Modifier.testTag("capsule-fill").padding(top = 8.dp).weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            val last = fill.fields.lastIndex
            fill.fields.forEachIndexed { i, field ->
                VexiaZovexTextField(
                    fill.values[i], { onValue(i, it) },
                    Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else 8.dp).testTag("capsule-fill-$i")
                        .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { if (it.isFocused) onFocus() },
                    label = { Text(field) }, maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = if (i == last) ImeAction.Send else ImeAction.Next),
                    keyboardActions = KeyboardActions(onSend = { if (fill.text != null) onSend() }),
                )
            }
            if (fill.tooMany) Text(
                tr(R.string.task_fields_too_many, TaskTemplate.MAX_FIELDS), Modifier.padding(top = 8.dp), style = Sub, color = c.bad,
            )
        }
        VexiaZovexButton(
            CardCopy.SEND, onSend, Modifier.padding(top = 12.dp).fillMaxWidth().testTag("capsule-fill-send"),
            kind = ButtonKind.Primary, size = ButtonSize.Medium, enabled = fill.text != null,
        )
    }
    LaunchedEffect(focusable) {
        if (focusable && fill.fields.isNotEmpty()) {
            first.requestFocus()
            keyboard?.show()
        }
    }
}

/** 任务卡片:此刻在Use apps orWeb的那件事;按ContentHigh,Medium间那段取Left边Small画面和Right边Text里High的那个(步骤最多和Small画面一样High)。 */
@Composable
internal fun Detail(
    card: CardView.Detail, preview: Bitmap?, actions: CardActions, elapsed: @Composable (Long?) -> String?,
    height: Dp, handle: Modifier, input: @Composable () -> Unit, queuedCount: Int = 0, onQueued: (() -> Unit)? = null,
) {
    val c = VexiaZovexTheme.colors
    val r = card.run
    val sub = listOfNotNull(CapsuleCards.status(r.kind), elapsed(r.startedAt)).joinToString(" · ")
    CardFrame(height, fixed = false) {
        Header(ScreenCopy.plain(r.run.goal).ifBlank { "Vexia Zovex" }, sub, actions, handle)
        val screen = preview?.takeIf { CapsuleCards.showsScreen(card.content) }
        // 步骤那段的High度Up限 = Small画面的High;None yet画面时按主屏的宽High比算同样的High,画面来了不跳
        val config = LocalConfiguration.current
        val stepsMax = ScreenWidth / (screen?.let(::ratio) ?: ratio(config.screenWidthDp, config.screenHeightDp))
        Row(Modifier.padding(top = 10.dp).weight(1f, fill = false).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (screen != null) MiniScreen(screen) { actions.zoom(true) }
            Column(Modifier.weight(1f)) {
                val content = card.content
                // 干活Medium的步骤单独排(自己滚", "最多和Small画面一样High),None要You点的按钮
                if (content is CardContent.Working) Steps(content.steps, stepsMax) else {
                    // Text放不Down就在这一段里滚;要You点的按钮放在Down面,不跟着滚走
                    Column(
                        Modifier.testTag("capsule-scroll").weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when (content) {
                            // 干活Medium在Up面单独排
                            is CardContent.Working -> Unit
                            is CardContent.Takeover -> {
                                Text(content.need, style = Strong, color = c.warn)
                                if (content.body.isNotEmpty()) Text(content.body, style = Body, color = c.ink2)
                                content.queueLine?.let { Text(it, style = Sub, color = c.ink3) }
                            }
                            is CardContent.Confirm -> {
                                Text(content.title, style = Strong, color = c.warn)
                                Text(content.body, style = Body, color = c.ink2)
                                Text(ConfirmationCopy.NOTE, style = Sub, color = c.ink3)
                            }
                            is CardContent.Question -> Text(content.prompt, style = Body, color = c.ink)
                            is CardContent.Held -> Text(content.why, style = Body, color = c.ink2)
                            // Until了的是Conversations卡片,不在这里
                            is CardContent.Result -> Unit
                        }
                    }
                    Pinned(content, r.run.key, actions)
                }
            }
        }
        QueuedLine(queuedCount, onQueued)
        input()
        FooterLinks(actions, CardCopy.SEE_PROCESS to { actions.openVexiaZovex(r.run.state.jumpTarget(r.run.conversationId)) })
    }
}

/**
 * 留在Background运行的那一页的卡片:Title「Background page · 还剩 1 Small时 52 分」,Live view(它那块Show的最New一帧,Tapping放Large),
 * 站点和From哪个Conversations,Down面「Open chat」「Close page」。按ContentHigh。剩Down的Time每分钟走一次。
 */
@Composable
internal fun KeptCard(card: CardView.Kept, preview: Bitmap?, actions: CardActions, height: Dp, handle: Modifier) {
    val c = VexiaZovexTheme.colors
    val p = card.page
    val now by produceState(System.currentTimeMillis(), p.id) {
        while (true) {
            delay(KEPT_TICK_MS)
            value = System.currentTimeMillis()
        }
    }
    CardFrame(height, fixed = false) {
        Header(tr(R.string.kept_card_title), tr(R.string.kept_card_left, KeptPageCopy.duration(p.closesAt - now)), actions, handle)
        Column(Modifier.padding(top = 10.dp).weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (preview != null) {
                val image = remember(preview) { preview.asImageBitmap() }
                Box(
                    Modifier.testTag("kept-live").fillMaxWidth().aspectRatio(ratio(preview)).clip(ScreenShape)
                        .border(1.dp, c.glassEdge, ScreenShape).background(Color.Black)
                        .clickable(role = Role.Image, onClickLabel = CardCopy.SCREEN) { actions.zoom(true) }
                        .semantics { contentDescription = tr(R.string.kept_card_live) },
                ) {
                    Image(image, null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                }
            }
            Text(p.host, style = Strong, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(tr(R.string.kept_card_from, cardTitle(p.goal)), tr(R.string.kept_card_live))
                    .joinToString(" · "),
                style = Sub, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).testTag("kept-open")) { Action(tr(R.string.kept_open_chat), ButtonKind.Tonal) { actions.openVexiaZovex(p.conversationId) } }
            // Turn off是红字的淡红按钮,和别的按钮分开
            Box(
                Modifier.weight(1f).height(40.dp).testTag("kept-close").clip(VexiaZovexShapes.Pill).background(c.badSoft)
                    .clickable(role = Role.Button, onClick = actions::closeKeptPage),
                contentAlignment = Alignment.Center,
            ) { Text(tr(R.string.kept_close), style = Strong, color = c.bad) }
        }
    }
}

private const val KEPT_TICK_MS = 30_000L

/** 要You点的按钮(接管", "Approve", "选项", "Resume),固定在卡片Medium间那段的Down面,不跟着滚。 */
@Composable
internal fun Pinned(content: CardContent?, key: String, actions: CardActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (content) {
            is CardContent.Takeover -> {
                Spacer(Modifier.height(0.dp))
                if (content.canTakeOver) Action(CardCopy.TAKE_OVER, ButtonKind.Primary) { actions.takeOver(key) }
                Action(CardCopy.STOP, ButtonKind.Tonal) { actions.stop(key) }
            }
            is CardContent.Confirm -> {
                Spacer(Modifier.height(0.dp))
                Action(CardCopy.APPROVE_ONCE_ONLY, ButtonKind.Primary) { actions.approve(key, content.key) }
                if (content.taskWide) Action(CardCopy.APPROVE_FOR_TASK, ButtonKind.Tonal) { actions.approveForTask(key, content.key) }
                Action(CardCopy.DECLINE, ButtonKind.Tonal) { actions.decline(key, content.key) }
            }
            is CardContent.Question -> if (content.options.isNotEmpty()) {
                Spacer(Modifier.height(0.dp))
                content.options.forEach { o -> Action(o, ButtonKind.Tonal) { actions.answer(key, o) } }
            }
            is CardContent.Held -> if (content.resumable) {
                Spacer(Modifier.height(0.dp))
                Action(CardCopy.RESUME, ButtonKind.Primary) { actions.resume(key) }
            }
            else -> Unit
        }
    }
}

@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.wangzan101.vexia_zovex.chat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalSelectionRegistrar
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionRegistrar
import androidx.compose.foundation.text.selection.SelectionRegistrarImpl
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.wangzan101.vexia_zovex.ui.components.GlassBlurSupported
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import com.wangzan101.vexia_zovex.ui.components.cardSurface
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexRadius
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.settings.ui.models.edit
import com.wangzan101.vexia_zovex.ui.Route

/**
 * Conversations页里Long-pressing的一条Messages:[key] 认是哪一条(「Select text」记的就是它),[from] 是谁Speak的,[text] 是Copy", "Quoted用的纯Text
 * (Answer去掉了 Markdown 符号,User的话去掉了Attachments", "屏幕", "Quoted那几行),[bounds] 是它在窗口里的Location和LargeSmall,[lifted] 画抬起的那一张。
 */
internal class MessageTarget(
    val key: String,
    val from: QuoteMessage.From,
    val text: String,
    val bounds: Rect,
    val lifted: @Composable () -> Unit,
)

/** Conversations页给Messages的Long-pressingMenu:[selecting] 是此刻处在「Select text」里的那一条,[open] 弹出Menu,[quoteSelection] 把选Chinese字加进待发Quoted。 */
internal class MessageMenuHost(
    val selecting: String?,
    val quote: (QuoteMessage.From, String) -> Unit,
    val open: (MessageTarget) -> Unit,
    val quoteSelection: (QuoteMessage.From, String) -> Unit = { _, _ -> },
)

/** None时(单独测某个部件)Messages照旧Long-pressing就选Chinese字。 */
internal val LocalMessageMenu = compositionLocalOf<MessageMenuHost?> { null }

/** Callback when the user taps the Resend action under an edited user message bubble. */
internal val LocalResendEditedTurn = compositionLocalOf<((Int) -> Unit)?> { null }

/** 从选区范围切出Text:None范围", "范围重合", "or切出来全是空白 → null(等于没选Medium)。 */
internal fun sliceSelection(text: String, range: TextRange?): String? =
    range?.let { text.substring(it.min, it.max) }?.trim()?.takeIf { it.isNotEmpty() }

/** 把跨多个文本块选Medium的片段按阅读顺序(Up到Down", "同行Left到Right)拼成一段;空列表or拼出来是空 → null。 */
internal fun readingOrderText(parts: List<Pair<Offset, String>>): String? =
    parts.sortedWith(compareBy({ it.first.y }, { it.first.x }))
        .joinToString("\n") { it.second }
        .takeIf { it.isNotEmpty() }

/** Current registrar 里非空选区的Text(跨块时按阅读顺序拼);None选区or registrar 不是Standard实现 → null。Compose 1.7 里 Selection / SelectionRegistrarImpl 都是 internal,这里和 Compose 自己一样抑制可见性去读。 */
@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
private fun SelectionRegistrar?.currentSelectedText(): String? {
    val impl = this as? SelectionRegistrarImpl ?: return null
    val parts = mutableListOf<Pair<Offset, String>>()
    impl.subselections.forEach { id, sel ->
        val selectable = impl.selectableMap[id] ?: return@forEach
        val text = selectable.getText().text
        val lo = minOf(sel.start.offset, sel.end.offset).coerceAtLeast(0)
        val hi = maxOf(sel.start.offset, sel.end.offset).coerceAtMost(text.length)
        if (lo >= hi) return@forEach
        val frag = sliceSelection(text, TextRange(lo, hi)) ?: return@forEach
        parts += (selectable.getLayoutCoordinates()?.positionInRoot() ?: Offset.Zero) to frag
    }
    return readingOrderText(parts)
}

/** 选Chinese字时浮在MessagesUp的「Quote & annotate」按钮:Tapping把选Chinese字加进待发列表并退出Choose态。 */
@Composable
private fun SelectQuoteButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    val label = stringResource(R.string.chat_quote_select)
    Row(
        modifier
            .cardSurface(c, QuoteShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .testTag("quote-select-button")
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(VexiaZovexIcons.Quote, null, Modifier.size(14.dp), tint = c.accent)
        Text(label, Modifier.padding(start = 6.dp), style = VexiaZovexType.Caption, color = c.accent, maxLines = 1)
    }
}

/** Current这条 SelectionContainer 里Selected text;没选Mediumor选Medium全是空白 → null。LocalSelectionRegistrar 在 Compose 1.7 是 internal,这里和 Compose 自己一样抑制可见性去读。 */
@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
@Composable
private fun rememberSelectedQuote(): String? {
    val registrar = LocalSelectionRegistrar.current
    val state = remember(registrar) { derivedStateOf { registrar.currentSelectedText() } }
    return state.value
}

/**
 * 一条Messages的Text部分:Long-pressing(振一Down)弹出Copy / Quoted / Select text的Menu;选了「Select text」的那条Use回系统的Long-pressing选Medium([selectTag] 标在选区Up)。
 * Text里的链接照旧点开(Tap由里面的Text先处理)。Files卡片", "「See how it went」不Package在里面。[text] 为空时不弹Menu。
 * [modifier] 是这条Messages自己的底(背景", "宽度", "内边距),抬起的那张按它的Location和LargeSmall摆;外边距放在外面。
 */
@Composable
internal fun MessageArea(
    key: String,
    from: QuoteMessage.From,
    text: String,
    selectTag: String,
    modifier: Modifier = Modifier,
    lifted: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val host = LocalMessageMenu.current
    if (host == null || text.isBlank()) {
        SelectionContainer(modifier.testTag(selectTag)) { content() }
        return
    }
    if (host.selecting == key) {
        SelectionContainer(Modifier.testTag(selectTag).then(modifier)) {
            val selected = rememberSelectedQuote()
            Box {
                content()
                if (selected != null) {
                    SelectQuoteButton(
                        onClick = { host.quoteSelection(from, selected) },
                        modifier = Modifier
                            .align(if (from == QuoteMessage.From.You) Alignment.BottomEnd else Alignment.BottomStart)
                            .padding(8.dp),
                    )
                }
            }
        }
        return
    }
    val haptic = LocalHapticFeedback.current
    val label = stringResource(R.string.chat_message_actions)
    // 在窗口里的Location和LargeSmall(不裁掉滚出列表的部分);只在回调里读,不引起重组
    val bounds = remember { mutableStateOf(Rect.Zero) }
    // 手势一直用最New的这一份(流式Answer时会不停重组),不因重组重启", "丢掉按到一半的Long-pressing
    val open by rememberUpdatedState({ host.open(MessageTarget(key, from, text, bounds.value, lifted)) })
    Box(
        Modifier
            .onGloballyPositioned { bounds.value = Rect(it.positionInWindow(), it.size.toSize()) }
            .swipeToQuote(host, key, bounds) { host.quote(from, text) }
            .then(modifier)
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = {
                    // 和系统里Long-pressing一样振一Down
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    open()
                })
            }
            .semantics { onLongClick(label) { open(); true } }
            .testTag("message-$key"),
    ) { content() }
}

/**
 * Long-pressing一条Messages后的Menu(和Sidebar里Long-pressingConversations同一个Look,见 [LongPressMenu]):那条Messages抬起,Down面是Copy", "Quoted", "Select text;
 * 一条已答完的Answer还能「Branch from here」,User自己的话能「Ask again from here」(见 [onBranch]", "[onBranchRetry])。User自己的话靠Right,Menu也靠Right。
 */
@Composable
internal fun MessageMenu(
    target: MessageTarget,
    progress: () -> Float,
    onCopy: () -> Unit,
    onQuote: () -> Unit,
    onSelect: () -> Unit,
    onDismiss: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onWithdraw: (() -> Unit)? = null,
    onBranch: (() -> Unit)? = null,
    onBranchRetry: (() -> Unit)? = null,
    onSaveTask: (() -> Unit)? = null,
    onRead: (() -> Unit)? = null,
) {
    LongPressMenu(
        target.bounds, progress, pane = stringResource(R.string.chat_message_actions), tag = "message-menu",
        entries = buildList {
            add(MenuEntry(stringResource(R.string.chat_copy), VexiaZovexIcons.Copy, "message-menu-copy", onClick = onCopy))
            onRead?.let { add(MenuEntry(stringResource(R.string.voice_cap_tts), VexiaZovexIcons.Sound, "message-menu-read", onClick = it)) }
            add(MenuEntry(stringResource(R.string.chat_quote), VexiaZovexIcons.Quote, "message-menu-quote", onClick = onQuote))
            add(MenuEntry(stringResource(R.string.chat_select_text), VexiaZovexIcons.SelectText, "message-menu-select", onClick = onSelect))
            onSaveTask?.let { add(MenuEntry(stringResource(R.string.saved_task_save), VexiaZovexIcons.Star, "message-menu-save-task", onClick = it)) }
            onBranch?.let { add(MenuEntry(stringResource(R.string.chat_branch), VexiaZovexIcons.Route, "message-menu-branch", onClick = it)) }
            onBranchRetry?.let { add(MenuEntry(stringResource(R.string.chat_branch_retry), VexiaZovexIcons.Route, "message-menu-branch-retry", onClick = it)) }
            onEdit?.let { add(MenuEntry(stringResource(R.string.chat_edit_message), VexiaZovexIcons.Edit, "message-menu-edit", onClick = it)) }
            onWithdraw?.let { add(MenuEntry(stringResource(R.string.chat_withdraw_message), VexiaZovexIcons.Close, "message-menu-withdraw", onClick = it)) }
        },
        onDismiss = onDismiss,
        alignEnd = target.from == QuoteMessage.From.You,
        lifted = target.lifted,
    )
}

/** Menu开着时后面那层:安卓 12 起按出现的进度Blur([MenuBlur]),None障碍也Read onlyMenu。Menu没开时什么也不加。 */
internal fun Modifier.behindMenu(open: Boolean, progress: () -> Float): Modifier =
    if (!open) this else this
        .then(
            if (GlassBlurSupported) Modifier.graphicsLayer {
                val r = MenuBlur.toPx() * progress()
                renderEffect = if (r >= 0.5f) BlurEffect(r, r, TileMode.Clamp) else null
            } else Modifier,
        )
        .clearAndSetSemantics {}

/** 把Messages的纯Text放进Clipboard,Notes一句「Copied」。 */
internal fun copyMessage(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Vexia Zovex", text))
    Toast.makeText(context, context.getString(R.string.chat_copied), Toast.LENGTH_SHORT).show()
}

/** Quoted怎么念给Reading the screen:「Quoted Vexia Zovex:……」「QuotedYou的话:……」。 */
@Composable
private fun quoteDescription(q: QuoteMessage.Quote): String =
    stringResource(if (q.from == QuoteMessage.From.Vexia Zovex) R.string.chat_quoting_vexia_zovex else R.string.chat_quoting_you, q.text)

/** Input框Up方待发的Quoted列表:每条一道竖线", "引文摘要(最多两行)", "单行批注Input框", "Right侧 × 删掉。 */
@Composable
internal fun QuoteList(
    quotes: QuoteMessage.Quotes,
    onRemove: (Int) -> Unit,
    onNote: (Int, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().testTag("quote-list"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        quotes.items.forEachIndexed { index, item ->
            QuoteRow(quotes.from, item, index, onRemove, onNote)
        }
    }
}

@Composable
private fun QuoteRow(
    from: QuoteMessage.From,
    item: QuoteMessage.AnnotatedQuote,
    index: Int,
    onRemove: (Int) -> Unit,
    onNote: (Int, String) -> Unit,
) {
    val c = VexiaZovexTheme.colors
    val remove = stringResource(R.string.chat_quote_remove)
    val said = quoteDescription(QuoteMessage.Quote(from, item.text))
    Column(
        Modifier.fillMaxWidth().testTag("quote-item-$index").cardSurface(c, QuoteShape).padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(30.dp).background(c.accent, CircleShape))
            Text(
                item.text, Modifier.weight(1f).padding(start = 10.dp).semantics { contentDescription = said },
                style = VexiaZovexType.Caption, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = remove, onClick = { onRemove(index) })
                    .semantics { contentDescription = remove }
                    .testTag("quote-remove-$index"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(VexiaZovexIcons.Close, null, Modifier.size(14.dp), tint = c.ink3)
            }
        }
        VexiaZovexTextField(
            value = item.note,
            onValueChange = { onNote(index, it) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("quote-note-$index"),
            textStyle = VexiaZovexType.Caption,
            placeholder = { Text(stringResource(R.string.chat_quote_note_hint), style = VexiaZovexType.Caption, color = c.ink3, maxLines = 1) },
            singleLine = true,
        )
    }
}

/** User的话里引的那条:气泡Up方一Small块淡色;多段时逐条列出,有批注时Down面一行Small字。 */
@Composable
internal fun SentQuote(quotes: QuoteMessage.Quotes, maxWidth: Dp) {
    val c = VexiaZovexTheme.colors
    val said = quoteDescription(QuoteMessage.Quote(quotes.from, quotes.items.joinToString("；") { it.text }))
    Column(
        Modifier.padding(bottom = 4.dp).widthIn(max = maxWidth).background(c.ink.copy(alpha = 0.05f), QuoteShape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = said }
            .testTag("sent-quote"),
    ) {
        quotes.items.forEachIndexed { index, item ->
            if (index > 0) Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(2.dp).height(16.dp).background(c.ink3, CircleShape))
                Text(item.text, Modifier.padding(start = 8.dp), style = VexiaZovexType.Caption, color = c.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (item.note.isNotBlank()) {
                Text(item.note, Modifier.padding(start = 10.dp, top = 2.dp), style = VexiaZovexType.Hint, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun EditMessageBanner(editing: EditingMessage, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    val cancelLabel = stringResource(R.string.chat_edit_cancel)
    val title = stringResource(R.string.chat_editing_message)
    Row(
        modifier.fillMaxWidth().testTag("composer-edit-banner").cardSurface(c, QuoteShape).padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(30.dp).background(c.accent, CircleShape))
        Icon(VexiaZovexIcons.Edit, null, Modifier.padding(start = 10.dp).size(15.dp), tint = c.accent)
        androidx.compose.foundation.layout.Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(title, style = VexiaZovexType.Caption, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (editing.previewText.isNotEmpty()) {
                Text(editing.previewText, style = VexiaZovexType.Hint, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = cancelLabel, onClick = onCancel)
                .semantics { contentDescription = cancelLabel }
                .testTag("composer-edit-cancel"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(VexiaZovexIcons.Close, null, Modifier.size(14.dp), tint = c.ink3)
        }
    }
}

private val QuoteShape = VexiaZovexShapes.Chip

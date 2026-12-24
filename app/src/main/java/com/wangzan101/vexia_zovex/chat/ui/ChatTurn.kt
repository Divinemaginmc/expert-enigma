package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.core.agent.GoalChecklist
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.ui.components.DirectionalIcon
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.takeover.Takeover
import com.wangzan101.vexia_zovex.task.SteerNote
import com.wangzan101.vexia_zovex.task.SteerState
import com.wangzan101.vexia_zovex.task.unconsumed
import com.wangzan101.vexia_zovex.ui.components.floatShadow
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.browser.ui.SentPage
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import com.wangzan101.vexia_zovex.ui.MarkdownModel
import com.wangzan101.vexia_zovex.ui.MarkdownText

/** 跳转目标行的短暂High亮:一条全宽淡色底,约 1.8 秒后渐隐。 */
@Composable
internal fun JumpHighlight(active: Boolean, reduceMotion: Boolean, content: @Composable () -> Unit) {
    val c = VexiaZovexTheme.colors
    val alpha by animateFloatAsState(if (active) 1f else 0f, if (reduceMotion) snap() else tween(260), label = "jump-highlight")
    Box(
        Modifier.fillMaxWidth()
            .background(c.accent.copy(alpha = 0.12f * alpha), VexiaZovexShapes.Card),
    ) { content() }
}

internal fun LazyListScope.exchange(
    index: Int, ex: Exchange, conversationId: String?, stage: Takeover.Stage, vm: ChatViewModel, reduceMotion: Boolean,
    openRun: (String) -> Unit,
    kept: KeptPage? = null,
    /** 从SearchorFiles库Skipped来时要High亮的行 key。 */
    highlightKey: String? = null,
    /** 这一轮前台回的话Up面多留的距离(见 [turnGapAbove])。 */
    gapAbove: androidx.compose.ui.unit.Dp = 0.dp,
    /** 前台这一轮派出", "要画卡片的几件事,和卡片Up「See how it went」。 */
    deskCards: List<com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView> = emptyList(),
    onTaskDetail: (String) -> Unit = {},
    /** 没经前台直接开跑的这一轮,任务卡片Up的Name(见 [directTitle])。 */
    taskTitle: String = " ",
    /** User的话要在气泡里写「经 …」时那个 AI 的Name(见 [viaShown]);不写为 null。 */
    via: String? = null,
) {
    // 前台的一轮:User的话", "前台回的话", "派出的每件事一张卡片
    if (ex.deskReply != null) {
        deskExchange(index, ex, conversationId, reduceMotion, highlightKey, gapAbove, vm, deskCards, onTaskDetail, via)
        return
    }
    // 没经前台直接开跑的一轮:和前台的事同一种Look(气泡", "任务卡片", "回话)
    directTurnHead(index, ex, conversationId, taskTitle.ifBlank { ChatCopy.plainTitle(ex.goal) }, vm, stage, reduceMotion, highlightKey, openRun)
    ex.draft?.takeIf(String::isNotBlank)?.let { draft -> item("d$index") { DraftText(draft, ex.waitingForModel) } }
    item("r$index") {
        JumpHighlight(highlightKey == "r$index", reduceMotion) {
            TurnReply(ex.status, "r$index", conversationId = conversationId)
        }
    }
    // 这一轮Until后留在Background运行的那一页:还开着是绿色一行(能关),关了是一句原因
    keptPageRow(index, ex, kept, vm::closeKeptPage)
    if (ex.audios.isNotEmpty()) item("au$index") { GeneratedAudioCards(ex.audios, vm) }
    if (ex.photos.isNotEmpty()) item("p$index") {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { GeneratedPhotos(ex.photos, conversationId, 292.dp) }
    }
    if (ex.videos.isNotEmpty()) item("vi$index") { GeneratedVideoCards(ex.videos, vm) }
    if (ex.miniapps.isNotEmpty()) item("ma$index") { com.wangzan101.vexia_zovex.miniapp.ui.MiniAppCards(ex.miniapps) }
    if (ex.files.isNotEmpty()) item("f$index") {
        JumpHighlight(highlightKey == "f$index", reduceMotion) { FileCards(ex.files) }
    }
    learningNotes(index, ex, vm)
}

/**
 * 插话分成两段:第一句还没交给Model的([SteerState.unconsumed])之前的,和它连同之后的。
 * 正在长出来的Answer排在两段Medium间。
 */
internal fun steersAroundDraft(steers: List<SteerNote>): Pair<List<SteerNote>, List<SteerNote>> {
    val visible = steers.filterNot { it.state == SteerState.Withdrawn }
    val first = visible.indexOfFirst { it.state.unconsumed }.let { if (it < 0) visible.size else it }
    return visible.take(first) to visible.drop(first)
}

/**
 * Long-pressing的 [key] 是Running那一问一答里", "Model还没取走的Phone插话时给出它,Menu据此提供撤回和Edit(Edit另看 [editableSteer])。
 * Computer追加的([SteerNote.remote])不给:Edit会把只归Current任务的话变成Phone插话", "可能转成Down一件事;撤不撤由Computer定。
 */
internal fun withdrawableSteer(exchanges: List<Exchange>, key: String): SteerNote? = exchanges.mapIndexedNotNull { i, ex ->
    if (ex.status.isActive()) ex.steers.firstOrNull { key == "m$i-${it.id}" && it.state.unconsumed && !it.remote } else null
}.firstOrNull()

internal fun ExchangeStatus.isActive() =
    this !is ExchangeStatus.Done && this !is ExchangeStatus.Failed && this !is ExchangeStatus.Cancelled

/**
 * User的话:淡蓝底气泡(深字),四角圆角一样([VexiaZovexShapes.UserBubble]),最宽八成。[note] 是插话的去向。
 * 带着User此刻的屏幕时Up面是Screenshot缩略图和「Your screen right now · App · 时刻」,附言在Down面的气泡里(见 [UserMessage])。
 * 带着Attachments时Up面是Photo格子和Files卡片(见 [SentAttachments]),点开在 App 里的View页看;写的话在Down面另起一个气泡,路径那几行不Show。
 * Quoted了前面的Messages时最Up面是引的那条(见 [SentQuote])。Long-pressing气泡弹出Copy / Quoted / Select text([key] 认是哪一条,见 [MessageArea])。
 * 在Browser页Up对着一页问的,最Up面是「Web · 网站」和选Medium的字(见 [SentPage]),页面Speak明那几行不Show。
 */
@Composable
internal fun UserBubble(
    text: String,
    conversationId: String?,
    note: String? = null,
    key: String = " ",
    edited: Boolean = false,
    editHistory: List<String> = emptyList(),
    turnIndex: Int = -1,
    /** 气泡里Text末尾那行SourceSmall字(「经 Claude」「From a computer」…);在这页打的为 null。 */
    source: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val paged = remember(text) { AttachedPage.parse(text) }
    val quoted = remember(text) { QuoteMessage.parseQuotes(paged.words) }
    val attached = remember(text) { AttachmentMessage.parse(quoted.words) }
    var showEdits by remember(key, editHistory.size) { mutableStateOf(false) }
    val maxHistoryHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.28f
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp), contentAlignment = Alignment.CenterEnd) {
        val max = maxWidth * 0.8f
        Column(horizontalAlignment = Alignment.End) {
            // Change过(还没Resend,orResend后留着Change前Versions)就标「Edited」,有Change前Versions时点开看
            val hasHistory = editHistory.isNotEmpty()
            if (edited || hasHistory) {
                Text(
                    stringResource(if (showEdits && hasHistory) R.string.chat_hide_edits else R.string.chat_edited_badge),
                    Modifier
                        .padding(bottom = 3.dp, end = 4.dp)
                        .then(
                            if (hasHistory) {
                                Modifier.clickable { showEdits = !showEdits }.testTag("user-edited-history-$turnIndex")
                            } else Modifier,
                        ),
                    style = VexiaZovexType.Hint,
                    color = if (hasHistory) VexiaZovexTheme.colors.accent else VexiaZovexTheme.colors.ink3,
                )
                if (showEdits && hasHistory) {
                    val colors = VexiaZovexTheme.colors
                    Column(
                        Modifier
                            .padding(bottom = 4.dp)
                            .widthIn(max = max)
                            .heightIn(max = maxHistoryHeight)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        editHistory.forEachIndexed { idx, rawPrev ->
                            val age = editHistory.size - idx
                            val alpha = (0.72f - (age - 1) * 0.08f).coerceAtLeast(0.42f)
                            val words = EditableMessageParts.parse(rawPrev).words.ifBlank { rawPrev }
                            Box(
                                Modifier
                                    .widthIn(max = max)
                                    .background(colors.userBubble.copy(alpha = alpha), VexiaZovexShapes.UserBubble)
                                    .clip(VexiaZovexShapes.UserBubble)
                                    .clickable { copyMessage(context, words) },
                            ) {
                                Text(
                                    words,
                                    Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                    style = BubbleText,
                                    color = colors.ink.copy(alpha = alpha),
                                )
                            }
                        }
                    }
                }
            }
            paged.page?.let { SentPage(it, max) }
            quoted.quotes?.let { SentQuote(it, max) }
            if (attached.hasAttachments) {
                SentAttachments(attached, conversationId, max) { item ->
                    val id = conversationId ?: return@SentAttachments
                    scope.launch { if (!AttachFiles.openSent(context, id, item.path)) Toast.makeText(context, AttachCopy.GONE, Toast.LENGTH_SHORT).show() }
                }
            }
            if (attached.hasAttachments && attached.words.isNotEmpty()) Spacer(Modifier.size(6.dp))
            if ((!attached.hasAttachments || attached.words.isNotEmpty()) && (paged.page == null || quoted.words.isNotEmpty())) UserMessage(conversationId, attached.words.takeIf { attached.hasAttachments } ?: quoted.words, ChatThumbWidth) { words ->
                // User气泡是实色淡Accent color + 深字:选Medium的底色用稍浓一点的Accent color,把手仍是Accent color(画在气泡外面)
                val colors = VexiaZovexTheme.colors
                val bubble = colors.userBubble
                CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(colors.accent, colors.accent.copy(alpha = 0.3f))) {
                    MessageArea(
                        key, QuoteMessage.From.You, words, "selectable-user",
                        Modifier.widthIn(max = max).background(bubble, VexiaZovexShapes.UserBubble),
                        lifted = { LiftedMessage(VexiaZovexShapes.UserBubble, bubble) { UserBubbleText(words, source) } },
                    ) { UserBubbleText(words, source) }
                }
            }
            note?.let { Text(it, Modifier.padding(top = 3.dp, end = 4.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3) }
            if (edited) {
                val c = VexiaZovexTheme.colors
                val onResend = LocalResendEditedTurn.current
                if (onResend != null && turnIndex >= 0) {
                    Row(
                        Modifier
                            .padding(top = 4.dp, end = 4.dp)
                            .clickable { onResend(turnIndex) }
                            .testTag("user-edited-resend-$turnIndex"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(VexiaZovexIcons.Refresh, null, Modifier.size(12.dp), tint = c.accent)
                        Text(stringResource(R.string.chat_edited_resend), style = VexiaZovexType.Hint, color = c.accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun UserBubbleText(words: String, source: String? = null) {
    val padding = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
    if (source == null) {
        Text(words, padding, style = BubbleText, color = VexiaZovexTheme.colors.ink)
        return
    }
    // Source贴在TextLast一行的RightDown角(像Chat软件里的Time):放得Down就和Last一行同一行", "底线对齐,放不Down另起一行靠Right
    val lastLine = remember { IntArray(1) }
    androidx.compose.ui.layout.Layout(
        content = {
            Text(words, style = BubbleText, color = VexiaZovexTheme.colors.ink, onTextLayout = { r ->
                lastLine[0] = if (r.lineCount == 0) 0 else kotlin.math.ceil(r.getLineRight(r.lineCount - 1)).toInt()
            })
            Text(source, style = VexiaZovexType.Micro, color = VexiaZovexTheme.colors.ink3, maxLines = 1)
        },
        modifier = padding,
    ) { measurables, constraints ->
        val text = measurables[0].measure(constraints.copy(minWidth = 0))
        val tag = measurables[1].measure(androidx.compose.ui.unit.Constraints())
        val gap = 8.dp.roundToPx()
        val tail = lastLine[0] + gap + tag.width
        val inline = !constraints.hasBoundedWidth || tail <= constraints.maxWidth
        val width = maxOf(text.width, if (inline) tail else tag.width).coerceAtMost(if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE)
        val textBase = text[androidx.compose.ui.layout.LastBaseline]
        val tagBase = tag[androidx.compose.ui.layout.FirstBaseline]
        val tagY = if (inline && textBase != androidx.compose.ui.layout.AlignmentLine.Unspecified && tagBase != androidx.compose.ui.layout.AlignmentLine.Unspecified) {
            textBase - tagBase
        } else if (inline) text.height - tag.height else text.height + 2.dp.roundToPx()
        val height = maxOf(text.height, tagY + tag.height)
        layout(width, height) {
            text.placeRelative(0, 0)
            tag.placeRelative(width - tag.width, tagY)
        }
    }
}

/** Long-pressing抬起的那条Messages:[color] 底", "带阴影;太长时(Maximum半屏)只露开头,Down面裁掉。 */
@Composable
private fun LiftedMessage(shape: Shape, color: Color, content: @Composable () -> Unit) {
    Box(
        Modifier.floatShadow(VexiaZovexTheme.colors, shape).background(color, shape).clip(shape)
            .wrapContentHeight(Alignment.Top, unbounded = true),
    ) { content() }
}

/** Conversations页里Screenshot缩略图的宽。 */
private val ChatThumbWidth = 110.dp

/** 正在Generate的Answer:和Done后的Answer一样放在淡灰底Up。 */
@Composable
private fun DraftText(text: String, generating: Boolean) {
    MarkdownText(
        text, AnswerText.copy(color = VexiaZovexTheme.colors.ink),
        Modifier.padding(bottom = ReplyGap).answerSurface(), streaming = generating,
    )
}

/** Until后插话收成的弱化Small字:Right对齐", "比正文淡一点点,紧跟UserMessagesDown面,和主Answer区分主从。 */
@Composable
internal fun SteerSupplement(text: String) {
    Box(
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(text, Modifier.padding(horizontal = 4.dp), style = SupplementText, color = VexiaZovexTheme.colors.inkSoft)
    }
}

/**
 * Vexia Zovex 的一段Answer:Long-pressing弹出Copy / Quoted / Select text(见 [MessageArea]),Copy", "Quoted的是去掉 Markdown 符号的纯Text;
 * [modifier] 是Answer的底,抬起的那张是同样的字放在白卡Up。Select text时选区的把手在单独的弹出窗口里,拖把手不会带出Sidebar。
 */
@Composable
internal fun AnswerArea(key: String, answer: String, modifier: Modifier, content: @Composable () -> Unit) {
    val plain = remember(answer) { MarkdownModel.toPlainText(answer) }
    MessageArea(
        key, QuoteMessage.From.Vexia Zovex, plain, "selectable-answer", modifier,
        lifted = {
            LiftedMessage(VexiaZovexShapes.AnswerBubble, VexiaZovexTheme.colors.surface) {
                MarkdownText(answer, AnswerText.copy(color = VexiaZovexTheme.colors.ink), Modifier.padding(horizontal = 14.dp, vertical = 12.dp), streaming = false)
            }
        },
    ) { content() }
}

/** 同一句话Down面几条Reply之间的距离。 */
internal val ReplyGap = 8.dp

/**
 * Vexia Zovex Answer的底:浅色Down是浅灰实色,深色Down是亮一级的实色;不叠透明", "不加阴影。四角圆角一样。
 * 短的贴着字宽,长的铺满;前台回话", "汇报", "旧式Answer都用这一种。
 */
@Composable
internal fun Modifier.answerSurface(): Modifier =
    background(VexiaZovexTheme.colors.answer, VexiaZovexShapes.AnswerBubble)
        .padding(horizontal = 13.dp, vertical = 10.dp)

/** Vexia Zovex 两次Talk(不同两轮)之间的距离;同一轮里几块之间是 [ReplyGap]。 */
internal val TurnGap = 12.dp

/**
 * 第 [i] 轮前台回的话Up面要多留的距离:这一轮NoneUser的话(汇报", "Vexia Zovex 接着Speak)", "Up面又是别的轮时,
 * 补到 [TurnGap],让人看出是 Vexia Zovex 另一次Talk;有User的话隔开or是第一轮时不多留。
 */
internal fun turnGapAbove(exchanges: List<Exchange>, i: Int): androidx.compose.ui.unit.Dp {
    val ex = exchanges.getOrNull(i) ?: return 0.dp
    return if (i > 0 && ex.deskReply != null && ex.goal.isEmpty()) TurnGap - ReplyGap else 0.dp
}

/**
 * 第 [i] 轮User的话要在气泡里写「经 …」时那个 AI 的Name:每一句带Source的话都写,
 * 让人一眼看出这一句是谁交来的(Computer", "别的 AI 连着发几句也句句都标)。NoneSource(在 Vexia Zovex 里打的)为 null。
 */
internal fun viaShown(exchanges: List<Exchange>, i: Int): String? {
    val ex = exchanges.getOrNull(i) ?: return null
    return ex.via?.takeIf { it.isNotBlank() && ex.goal.isNotEmpty() }
}

/** 转圈:淡色圆环,顶Up一段实色。[spinning] 为假(关了动画", "Stop来等You)时停在原处。 */
@Composable
internal fun Spinner(modifier: Modifier, spinning: Boolean, track: Color, head: Color) {
    val turn = if (!spinning) 0f else rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "spin",
    ).value
    Box(
        modifier.graphicsLayer { rotationZ = turn }
            .border(2.dp, track, CircleShape)
            .border(
                2.dp,
                Brush.sweepGradient(0f to Color.Transparent, 0.62f to Color.Transparent, 0.63f to head, 0.88f to head, 0.89f to Color.Transparent),
                CircleShape,
            ),
    )
}

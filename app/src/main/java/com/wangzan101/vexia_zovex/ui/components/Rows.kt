package com.wangzan101.vexia_zovex.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexColors
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexMotion
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 分组SmallTitle:13 / 500,辅助Text色。往里缩 16,和卡片里的图标", "Text起点对齐(不停在卡片外沿)。 */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 16.dp, top = 6.dp, bottom = 8.dp), style = VexiaZovexType.Label, color = VexiaZovexTheme.colors.ink3)
}

/** 分组Down面的Speak明,和卡片里的Text对齐。 */
@Composable
fun FooterNote(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Text(
        text, modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        style = VexiaZovexType.Hint, color = color.takeOrElse { VexiaZovexTheme.colors.ink3 },
    )
}

/** 一行摘要 + 可Expand的「Details」:Default只Show [summary](可以为空,只留「Details」),点「Details」Expand [detail] 全文。间距由Calls方用 [modifier] 给。 */
@Composable
fun DetailNote(summary: String, detail: String, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val reduce = VexiaZovexTheme.reduceMotion
    val chevronAngle by animateFloatAsState(if (open) 90f else 0f, VexiaZovexMotion.switch(reduce), label = "detail-chevron")
    Column(modifier) {
        if (summary.isNotBlank()) Text(summary, style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3)
        if (detail.isNotBlank()) {
            Row(
                Modifier.clickable { open = !open }.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DirectionalIcon(
                    VexiaZovexIcons.Chevron, null,
                    Modifier.size(VexiaZovexSize.SmallIcon).rotate(chevronAngle),
                    tint = VexiaZovexTheme.colors.ink2,
                )
                Text(
                    tr(R.string.details), Modifier.padding(start = 2.dp),
                    style = VexiaZovexType.Hint.copy(fontWeight = FontWeight.SemiBold), color = VexiaZovexTheme.colors.ink2,
                )
            }
            AnimatedVisibility(
                visible = open,
                enter = if (reduce) EnterTransition.None else expandVertically(tween(VexiaZovexMotion.PAGE_MS, easing = VexiaZovexMotion.Decelerate)) + fadeIn(tween(VexiaZovexMotion.SWITCH_MS, easing = VexiaZovexMotion.Decelerate)),
                exit = if (reduce) ExitTransition.None else shrinkVertically(tween(VexiaZovexMotion.PAGE_MS, easing = VexiaZovexMotion.Decelerate)) + fadeOut(tween(VexiaZovexMotion.SWITCH_MS, easing = VexiaZovexMotion.Decelerate)),
            ) {
                Text(detail, Modifier.padding(top = 6.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink2)
            }
        }
    }
}

/**
 * Shared helper to bring an expanded element into view with bottom breathing space.
 * Called only upon explicit user tap, preventing auto-scroll jumps on screen restoration.
 */
@OptIn(ExperimentalFoundationApi::class)
internal suspend fun BringIntoViewRequester.bringExpandedIntoView(
    sizeProvider: () -> IntSize,
    density: Density,
    reduceMotion: Boolean,
    extraBottom: Dp = 28.dp,
) {
    val extraBottomPx = with(density) { extraBottom.toPx() }
    fun currentRect(): Rect? {
        val size = sizeProvider()
        return if (size.width > 0 && size.height > 0) {
            Rect(0f, 0f, size.width.toFloat(), size.height.toFloat() + extraBottomPx)
        } else null
    }
    withFrameNanos { }
    withFrameNanos { }
    bringIntoView(currentRect())
    if (!reduceMotion) {
        delay(VexiaZovexMotion.PAGE_MS.toLong() + 32L)
        bringIntoView(currentRect())
    }
}

/**
 * Shared expandable row with smooth expand/collapse, rotating chevron pill, right-aligned trailing text
 * (never fighting the title for weight), and bring-into-view triggered only on user interaction.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FoldRow(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: TileTone = TileTone.Neutral,
    subtitle: String? = null,
    trailingText: String? = null,
    trailingTone: ValueTone = ValueTone.Plain,
    first: Boolean = false,
    enabled: Boolean = true,
    bottomBreathingSpace: Dp = 28.dp,
    headerModifier: Modifier = Modifier,
    stateLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = VexiaZovexTheme.colors
    val reduce = VexiaZovexTheme.reduceMotion
    val requester = remember { BringIntoViewRequester() }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    Column(
        modifier
            .fillMaxWidth()
            .onSizeChanged { boxSize = it }
            .bringIntoViewRequester(requester),
    ) {
        Row(
            headerModifier
                .fillMaxWidth()
                .topHairline(first, if (icon != null) TextStartWithIcon else TextStartPlain, c.hair)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = {
                        val willOpen = !expanded
                        onToggle()
                        if (willOpen) {
                            scope.launch {
                                requester.bringExpandedIntoView({ boxSize }, density, reduce, bottomBreathingSpace)
                            }
                        }
                    },
                )
                .then(if (stateLabel != null) Modifier.semantics { stateDescription = stateLabel } else Modifier)
                .heightIn(min = VexiaZovexSize.RowMin)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                IconTile(icon, tone)
                Spacer(Modifier.width(RowGap))
            }
            Column(Modifier.weight(1f).padding(vertical = 11.dp)) {
                Text(title, style = VexiaZovexType.Body, color = if (enabled) c.ink else c.ink3)
                if (!subtitle.isNullOrEmpty()) {
                    Text(subtitle, Modifier.padding(top = 2.dp), style = VexiaZovexType.Caption, color = c.ink3)
                }
            }
            Row(
                Modifier.padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!trailingText.isNullOrEmpty()) {
                    val valColor = when (trailingTone) {
                        ValueTone.Plain -> c.ink3
                        ValueTone.Ok -> if (LocalPlainList.current) c.ink3 else c.ok
                        ValueTone.Warn -> c.warn
                        ValueTone.Bad -> c.bad
                        ValueTone.Link -> c.ink
                    }
                    Text(
                        trailingText,
                        Modifier.widthIn(max = 160.dp),
                        style = VexiaZovexType.Value,
                        fontWeight = if (trailingTone == ValueTone.Link) FontWeight.Medium else FontWeight.Normal,
                        color = valColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FoldExpandPill(expanded, reduce)
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (reduce) EnterTransition.None else expandVertically(tween(VexiaZovexMotion.PAGE_MS, easing = VexiaZovexMotion.Decelerate)) + fadeIn(tween(VexiaZovexMotion.SWITCH_MS, easing = VexiaZovexMotion.Decelerate)),
            exit = if (reduce) ExitTransition.None else shrinkVertically(tween(VexiaZovexMotion.PAGE_MS, easing = VexiaZovexMotion.Decelerate)) + fadeOut(tween(VexiaZovexMotion.SWITCH_MS, easing = VexiaZovexMotion.Decelerate)),
        ) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
private fun FoldExpandPill(expanded: Boolean, reduceMotion: Boolean) {
    val c = VexiaZovexTheme.colors
    val angle by animateFloatAsState(if (expanded) -90f else 90f, VexiaZovexMotion.switch(reduceMotion), label = "fold-chevron")
    val bg by animateColorAsState(if (expanded) c.accentSoft else c.fill, VexiaZovexMotion.switch(reduceMotion), label = "fold-pill-bg")
    val tint by animateColorAsState(if (expanded) c.accent else c.ink3, VexiaZovexMotion.switch(reduceMotion), label = "fold-pill-fg")
    Box(
        Modifier.size(26.dp)
            .background(bg, CircleShape)
            .border(0.5.dp, c.edge, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(VexiaZovexIcons.Chevron, null, Modifier.size(13.dp).rotate(angle), tint = tint)
    }
}

/** 图标块的底色和图形色。DefaultMedium性;只有Status才Up色。[Accent] 是「Add」这类动作行,也用黑白,NoneAccent color。 */
enum class TileTone {
    Neutral, Accent, Ok, Warn, Bad;

    fun colors(c: VexiaZovexColors): Pair<Color, Color> = when (this) {
        Neutral -> c.neutralSoft to c.ink
        Accent -> c.neutralSoft to c.ink
        Ok -> c.okSoft to c.ok
        Warn -> c.warnSoft to c.warn
        Bad -> c.badSoft to c.bad
    }
}

/**
 * 行Left边的图标块:30dp", "圆角 9,里面图形 18dp。
 * [brandTile] 非空时是自着色的品牌标:底色用它(两种模式一致),图形保留自身颜色。
 */
@Composable
fun IconTile(icon: ImageVector, tone: TileTone = TileTone.Neutral, brandTile: Color? = null) {
    val (bg, fg) = if (brandTile != null) (brandTile to Color.Unspecified) else tone.colors(VexiaZovexTheme.colors)
    // 简约列表:图标直接画,不垫底块;占位宽度不变,分隔线和Text仍对齐
    if (brandTile == null && LocalPlainList.current) {
        Box(Modifier.size(VexiaZovexSize.Tile), contentAlignment = Alignment.Center) {
            // 图标比Title浅一档:先看到字,图标只是帮着认
            Icon(icon, null, Modifier.size(22.dp), tint = if (tone == TileTone.Neutral || tone == TileTone.Ok) VexiaZovexTheme.colors.ink2 else fg)
        }
        return
    }
    Box(Modifier.size(VexiaZovexSize.Tile).background(bg, VexiaZovexShapes.Tile), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(VexiaZovexSize.TileIcon), tint = fg)
    }
}

/** 行与行之间的分隔线,从 [start] 画到Right边;分组首行([first])不画。 */
private fun Modifier.topHairline(first: Boolean, start: Dp, color: Color): Modifier = topHairline(first, color) { start }

/** 起点在绘制时才定的分隔线(起点跟着所在组在测量后才定的图标去留走)。 */
private fun Modifier.topHairline(first: Boolean, color: Color, start: () -> Dp): Modifier =
    if (first) this
    else drawBehind {
        val y = 0.25.dp.toPx()
        drawLine(color, Offset(start().toPx(), y), Offset(size.width, y), strokeWidth = 0.5.dp.toPx())
    }

/** [shown] 为假时这块不占地方", "不画。在测量时读,所在组按各行定的结果第一帧就Worked。 */
private fun Modifier.collapsedUnless(shown: () -> Boolean): Modifier = layout { measurable, constraints ->
    if (!shown()) layout(0, 0) {}
    else {
        val p = measurable.measure(constraints)
        layout(p.width, p.height) { p.placeRelative(0, 0) }
    }
}

/** 有图标块时Text从这里From:Left边距 16 + 图标块 30 + 间距 14。 */
private val TextStartWithIcon = 60.dp
private val TextStartPlain = 16.dp

/**
 * 列表行:Left边图标块可选,Medium间Title和Speak明,Right边是 [trailing](Value", "胶囊", "开关", "Arrow)。
 * [detail] 是Speak明Down面再一行的Small字(如「Up次结果」),颜色由 [detailColor] 定。
 * [first] 为分组首行时不画Up分隔线;[onClick] 为空时整行不可点。
 */
@Composable
fun ListRow(
    icon: ImageVector?,
    title: String,
    subtitle: String? = null,
    first: Boolean = false,
    titleColor: Color = Color.Unspecified,
    tone: TileTone = TileTone.Neutral,
    brandTile: Color? = null,
    detail: String? = null,
    detailColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Title最多几行,超出省略(列表里的长Title用 1)。 */
    titleMaxLines: Int = Int.MAX_VALUE,
    /** 解释这一行是什么的Speak明:简约列表里收到卡片Down面当脚注,别处照旧Show在TitleDown。 */
    note: String? = null,
    /** Title后面的Small标签(如Connected「Remote」「USB」);Title长了省略Title,标签留着。 */
    titleTag: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = VexiaZovexTheme.colors
    val noteInCard = rememberCardNote(title, note)
    // 所在组让不让画图标在测量时才定(见 rememberCardIcon),这里只管有None图标
    val iconShown = if (brandTile != null) AlwaysShowIcon else rememberCardIcon(icon)
    val sub = listOfNotNull(subtitle?.takeIf { it.isNotEmpty() }, note?.takeIf { !noteInCard && it.isNotEmpty() }).joinToString("\n").ifEmpty { null }
    RowSlots(
        modifier.fillMaxWidth()
            .topHairline(first, c.hair) { if (icon != null && iconShown()) TextStartWithIcon else TextStartPlain }
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = VexiaZovexSize.RowMin)
            .padding(horizontal = 16.dp),
        icon = {
            if (icon != null) {
                Row(Modifier.collapsedUnless(iconShown), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(icon, tone, brandTile)
                    Spacer(Modifier.width(RowGap))
                }
            }
        },
        title = {
            Column(Modifier.padding(vertical = 11.dp)) {
                if (titleTag == null) Text(title, style = VexiaZovexType.Body, color = titleColor.takeOrElse { c.ink },
                    maxLines = titleMaxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f, fill = false), style = VexiaZovexType.Body, color = titleColor.takeOrElse { c.ink },
                        maxLines = titleMaxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(titleTag, Modifier.padding(start = 8.dp).background(c.fill, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                        style = VexiaZovexType.Caption, color = c.ink2, maxLines = 1)
                }
                if (!sub.isNullOrEmpty()) Text(sub, Modifier.padding(top = 2.dp), style = VexiaZovexType.Caption, color = c.ink3)
                if (!detail.isNullOrEmpty()) Text(detail, Modifier.padding(top = 2.dp), style = VexiaZovexType.Hint, color = detailColor.takeOrElse { c.ink3 })
            }
        },
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RowGap),
                content = trailing,
            )
        },
    )
}

/** 行里图标块", "Title", "Line end之间的间距。 */
private val RowGap = 14.dp

/** 两边都放不Down时,Line end([ListRow] 的 trailing)最多占图标块以外宽度的比例。 */
private const val TrailingMaxFraction = 0.52f

/**
 * 一行里图标", "Title", "Line end怎么分宽度:Title和Line end各按自己要的宽度占,放得Down就都不省略
 * (短Title旁边的长Value,如「0.1.62 可Update」,不再被一刀切的比例截断);
 * 两边加起来放不Down时,Line end最多占 [TrailingMaxFraction],Title拿剩Down的 —— 省略的是Line end的Value,Title不被挤没。
 * Line end没Content时整块不占地方,Title一直排到Line end。各块纵向居Medium,一次测量,None子组合。
 */
@Composable
private fun RowSlots(
    modifier: Modifier,
    icon: @Composable () -> Unit,
    title: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
) {
    Layout(contents = listOf(icon, title, trailing), modifier = modifier) { (iconM, titleM, trailM), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gapPx = RowGap.roundToPx()
        val iconP = iconM.firstOrNull()?.measure(loose)
        val iconW = iconP?.width ?: 0
        val titleItem = titleM.first()
        val trailItem = trailM.firstOrNull()
        val trailP: Placeable?
        val titleP: Placeable
        if (constraints.hasBoundedWidth) {
            val avail = (constraints.maxWidth - iconW).coerceAtLeast(0)
            val trailNeed = trailItem?.maxIntrinsicWidth(Constraints.Infinity) ?: 0
            val gapW = if (trailNeed > 0) gapPx else 0
            val titleNeed = titleItem.maxIntrinsicWidth(Constraints.Infinity)
            // 放得Down就按需要给;放不Down时,Title要的少就把剩Down的都给Line end,否则Line end退到比例Up限
            val cap = ((avail * TrailingMaxFraction).roundToInt() - gapW).coerceAtLeast(0)
            val spare = (avail - gapW - titleNeed).coerceAtLeast(0)
            trailP = trailItem?.measure(loose.copy(maxWidth = trailNeed.coerceAtMost(maxOf(cap, spare))))
            val used = (trailP?.width ?: 0).let { if (it > 0) it + gapPx else 0 }
            val titleW = (avail - used).coerceAtLeast(0)
            titleP = titleItem.measure(loose.copy(minWidth = titleW, maxWidth = titleW))
        } else {
            trailP = trailItem?.measure(loose)
            titleP = titleItem.measure(loose)
        }
        val trailW = trailP?.width ?: 0
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth
        else iconW + titleP.width + if (trailW > 0) trailW + gapPx else 0
        val h = maxOf(iconP?.height ?: 0, titleP.height, trailP?.height ?: 0)
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(w, h) {
            fun place(p: Placeable?, x: Int) = p?.placeRelative(x, (h - p.height) / 2)
            place(iconP, 0)
            place(titleP, iconW)
            place(trailP, w - trailW)
        }
    }
}

enum class ValueTone { Plain, Ok, Warn, Bad, Link }

/** Line end的Value。放不Down时省略,把Location先让给同一Line end的开关", "Arrow。 */
@Composable
fun RowScope.RowValue(text: String, tone: ValueTone = ValueTone.Plain, modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    Text(
        text, modifier.weight(1f, fill = false), style = VexiaZovexType.Value,
        fontWeight = if (tone == ValueTone.Link) FontWeight.Medium else FontWeight.Normal,
        color = when (tone) {
            ValueTone.Plain -> c.ink3
            // 简约列表里「Works」不Up色,只有Needs you的才有颜色
            ValueTone.Ok -> if (LocalPlainList.current) c.ink3 else c.ok
            ValueTone.Warn -> c.warn
            ValueTone.Bad -> c.bad
            ValueTone.Link -> c.ink
        },
        maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

/**
 * Line end的SmallArrow:点进去还有一页。比Line end的Value再淡一档,一页几十个Arrow不抢眼。
 * 图形只占 16dp 图标Medium间一Small条,Left边本来就空着:往Left让出 [ChevronTuck] 的Location,Value和Arrow之间不再空一Large截,
 * Arrow自己的Location不动。
 */
@Composable
fun RowChevron() {
    DirectionalIcon(
        VexiaZovexIcons.Chevron, null,
        Modifier.layout { m, c ->
            val p = m.measure(c)
            val tuck = ChevronTuck.roundToPx().coerceAtMost(p.width)
            layout(p.width - tuck, p.height) { p.placeRelative(-tuck, 0) }
        }.size(VexiaZovexSize.SmallIcon),
        tint = VexiaZovexTheme.colors.ink3.copy(alpha = 0.6f),
    )
}

private val ChevronTuck = 8.dp

/** 单选行:Left边Circle,选Medium时实心Accent color。分隔线从Text处From。 */
@Composable
fun RadioRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
    first: Boolean = false,
    enabled: Boolean = true,
    titleStyle: TextStyle = VexiaZovexType.Body,
    /** TitleDown面的附加Content(例如CapabilitiesSmall标签)。 */
    below: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** 这一项的Speak明:简约列表里只在选Medium时Show在卡片Down面,别处Show在TitleDown。 */
    note: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = VexiaZovexTheme.colors
    val noteInCard = rememberCardNote(title, note, selected)
    val sub = listOfNotNull(subtitle?.takeIf { it.isNotEmpty() }, note?.takeIf { !noteInCard && it.isNotEmpty() }).joinToString("\n").ifEmpty { null }
    Row(
        modifier.fillMaxWidth()
            .topHairline(first, 50.dp, c.hair)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioMark(selected, enabled)
        Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
            Text(title, style = titleStyle, color = if (enabled) c.ink else c.ink3)
            if (!sub.isNullOrEmpty()) Text(sub, Modifier.padding(top = 2.dp), style = VexiaZovexType.Caption, color = c.ink3)
            if (below != null) Box(Modifier.padding(top = 4.dp)) { below() }
        }
        trailing()
    }
}

@Composable
private fun RadioMark(selected: Boolean, enabled: Boolean = true) {
    val c = VexiaZovexTheme.colors
    val reduce = VexiaZovexTheme.reduceMotion
    val active = selected && enabled
    val fillTarget = if (active) (if (LocalPlainList.current) c.ink else c.accent) else Color.Transparent
    val borderTarget = if (active) fillTarget else c.hair
    val fill by animateColorAsState(fillTarget, VexiaZovexMotion.switch(reduce), label = "radio-fill")
    val borderColor by animateColorAsState(borderTarget, VexiaZovexMotion.switch(reduce), label = "radio-border")
    val dotScale by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (reduce) snap() else spring(dampingRatio = 0.72f, stiffness = 580f),
        label = "radio-dot",
    )
    Box(
        Modifier.size(22.dp)
            .background(fill, CircleShape)
            .border(1.6.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (dotScale > 0.01f) {
            Box(
                Modifier.size(10.dp)
                    .graphicsLayer { scaleX = dotScale; scaleY = dotScale }
                    .background(if (LocalPlainList.current) c.surface else c.onAccent, CircleShape),
            )
        }
    }
}

/**
 * 卡片里的Input行:Left边固定宽的Title,Right边单行Input框(空时Show [placeholder])。
 * [secret] 为真时按PasswordShow;[trailing] 放在Input框Right边(例如「Show」)。
 * [onClear] 非空且Input框里有字时,在TextRight边放一个Clear按钮(和Search框的叉同一套)。
 */
@Composable
fun InputRow(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    first: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    labelWidth: Dp = 84.dp,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
    clearDescription: String = " ",
    clearModifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = VexiaZovexTheme.colors
    Row(
        Modifier.fillMaxWidth().topHairline(first, TextStartPlain, c.hair).keepsKeyboard()
            .heightIn(min = VexiaZovexSize.RowMin).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.width(labelWidth), style = VexiaZovexType.Body, color = c.ink)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = VexiaZovexType.Body, color = c.ink3, maxLines = 1)
            BasicTextField(
                value, onChange, modifier.fillMaxWidth(), singleLine = true,
                textStyle = VexiaZovexType.Body.copy(color = c.ink, textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            )
        }
        if (onClear != null && value.isNotEmpty()) {
            FieldClearButton(clearDescription, onClear, clearModifier.padding(start = 4.dp))
        }
        if (trailing != null) Box(Modifier.padding(start = 8.dp)) { trailing() }
    }
}

/** Input框末尾的叉:TappingClear。和Search框的Clear按钮同一套LargeSmall和颜色,只在有Content时由Calls方放出来。 */
@Composable
fun FieldClearButton(description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(30.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = description) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(VexiaZovexIcons.Close, description, Modifier.size(14.dp), tint = VexiaZovexTheme.colors.ink3)
    }
}

/** 卡片里自己排版的块之间的分隔线,从 [start] 画到Right边。 */
@Composable
fun Hairline(start: Dp = TextStartWithIcon) {
    Box(Modifier.fillMaxWidth().padding(start = start).height(0.5.dp).background(VexiaZovexTheme.colors.hair))
}

package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.frontdesk.DeskStep
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPhase
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView
import com.wangzan101.vexia_zovex.core.frontdesk.deskLine
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.ui.components.cardSurface
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/** 卡片Expand时最多列出Recent这么多步,Earlier的收成一行「前面还有 N 步」,全程看「See how it went」。 */
private const val CARD_STEPS_SHOWN = 6

/**
 * 前台派出的每件事在发起它那一轮Down面一张卡片(行 key 见 [deskCardKey]),画法见 [TaskCard]", "[TaskDoneRow]。
 * 卡片按 [DeskTaskView] 画:步骤是任务实际做过的事(见 [deskActionSteps]),Needs you时问题和按钮在卡里([DeskNeedCard] 内嵌)。
 */
internal fun LazyListScope.deskTaskCards(
    cards: List<DeskTaskView>, highlightKey: String?, reduceMotion: Boolean, vm: ChatViewModel, onDetail: (String) -> Unit,
) {
    cards.forEach { view ->
        val key = deskCardKey(view.taskId)
        item(key) {
            JumpHighlight(highlightKey == key, reduceMotion) {
                if (view.inProgress) DeskTaskCard(view, key, reduceMotion, vm, onDetail)
                else TaskDoneRow(view.title, view.state, key) { onDetail(view.taskId) }
            }
        }
    }
}

@Composable
private fun DeskTaskCard(view: DeskTaskView, key: String, reduceMotion: Boolean, vm: ChatViewModel, onDetail: (String) -> Unit) {
    val style = deskPhaseStyle(view)
    val needsYou = view.state == DeskTaskPhase.NeedsYou && view.need != null
    // 第二行只写此刻:Needs you写在等You做什么,Queue写排第几,在做写Recent做的那件事,还没做事写「Preparing」。
    // 不退回原话(Up面的气泡就是它)。等Phone座位时点这一句跳到占着Phone的那个Conversations
    val line = when (view.state) {
        DeskTaskPhase.NeedsYou -> view.line ?: style.label
        DeskTaskPhase.Queued -> style.label
        else -> view.line
    }
    TaskCard(
        key, view.taskId, view.title, view.state, line, view.jumpTo?.let { to -> { vm.openConversation(to) } }, view.startedAt, view.actions,
        reduceMotion, onStop = { vm.cancelDeskTask(view.taskId) }, onDetail = { onDetail(view.taskId) },
        need = if (needsYou) ({ DeskNeedCard(view, needCardKey(view.taskId), { vm.answerDeskTask(view.taskId, it) }, { vm.cancelDeskTask(view.taskId) }, vm) }) else null,
    )
}

/**
 * 一件On it的任务的卡片(前台派出的", "没经前台直接开跑的都是它):在做", "Queue时是Status点", "Name", "此刻这一句和Time taken,
 * 有步骤时点卡头ExpandRecent几步。[line] 为 null 时写Recent做的那一步,还没做事写「Preparing」;[onLine] 给了时这一句点得动。
 * 只有Needs you时带颜色:橙点", "橙描边", "橙字,[need] 是卡里内嵌的问题和按钮。底Down「Stop」「See how it went」;[onDetail] 为 null 时不给「See how it went」。
 */
@Composable
internal fun TaskCard(
    key: String, stateKey: String, title: String, phase: DeskTaskPhase, line: String?, onLine: (() -> Unit)?,
    startedAt: Long?, steps: List<DeskStep>, reduceMotion: Boolean,
    onStop: () -> Unit, onDetail: (() -> Unit)?, need: (@Composable () -> Unit)?,
) {
    val c = VexiaZovexTheme.colors
    val waiting = phase == DeskTaskPhase.NeedsYou
    var expanded by rememberSaveable(stateKey) { mutableStateOf(true) }
    val now = rememberNow(startedAt != null)
    val shape = VexiaZovexShapes.Card
    Column(
        Modifier.fillMaxWidth().padding(bottom = ReplyGap).testTag(key)
            .cardSurface(c, shape)
            .then(if (need != null) Modifier.border(1.dp, c.warnSolid, shape) else Modifier)
            .clip(shape),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(
                    enabled = steps.isNotEmpty(),
                    role = Role.Button,
                    onClickLabel = stringResource(if (expanded) R.string.desk_tray_collapse else R.string.desk_tray_expand),
                ) { expanded = !expanded }
                .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatusDot(phase, reduceMotion)
            Column(Modifier.weight(1f)) {
                Text(
                    title, style = VexiaZovexType.BodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp),
                    color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    line ?: steps.lastOrNull()?.text ?: stringResource(R.string.desk_card_preparing),
                    Modifier.padding(top = 1.dp).then(onLine?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier),
                    // 此刻这一步是任务写的原话(App 名", "Title都在),最多折两行
                    style = TrayText, color = if (waiting) c.warn else c.ink2,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            startedAt?.let { Text(ChatCopy.clock((now - it).coerceAtLeast(0L)), style = ClockText, color = c.ink3, maxLines = 1) }
            // 有步骤才有东西可Expand
            if (steps.isNotEmpty()) Icon(VexiaZovexIcons.Chevron, null, Modifier.size(16.dp).rotate(if (expanded) 90f else -90f), tint = c.ink3)
        }
        if (need != null) {
            Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                CompositionLocalProvider(LocalNeedInline provides true) { need() }
            }
        }
        if (expanded && steps.isNotEmpty()) {
            val earlier = (steps.size - CARD_STEPS_SHOWN).coerceAtLeast(0)
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) {
                if (earlier > 0) {
                    Text(
                        stringResource(R.string.desk_card_earlier, earlier), Modifier.padding(start = 18.dp, bottom = 2.dp),
                        style = VexiaZovexType.Hint, color = c.ink3,
                    )
                }
                val shown = steps.takeLast(CARD_STEPS_SHOWN)
                shown.forEachIndexed { i, step ->
                    DeskStepRow(step, startedAt, first = i == 0, last = i == shown.lastIndex, waiting = waiting)
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = c.hair)
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.desk_tray_stop),
                Modifier.clip(VexiaZovexShapes.Pill).clickable(role = Role.Button, onClick = onStop).padding(vertical = 9.dp),
                style = TrayText, fontWeight = FontWeight.Medium, color = c.ink2,
            )
            if (onDetail != null) Text(
                stringResource(R.string.desk_card_detail),
                Modifier.clip(VexiaZovexShapes.Pill).clickable(role = Role.Button, onClick = onDetail).padding(vertical = 9.dp),
                style = TrayText, fontWeight = FontWeight.Medium, color = c.ink2,
            )
        }
    }
}

/** 办完的一件收成灰色一行:✓/✕ Name · 结局,Right边「See how it went」;Steps", "Time taken在过程页里看,长Name也不会把结局挤掉。 */
@Composable
internal fun TaskDoneRow(title: String, phase: DeskTaskPhase, key: String, onDetail: (() -> Unit)?) {
    val c = VexiaZovexTheme.colors
    val style = deskPhaseStyle(phase)
    val ok = phase == DeskTaskPhase.Done
    Row(
        Modifier.fillMaxWidth().padding(start = 2.dp, bottom = ReplyGap - 4.dp).testTag(key)
            .clip(VexiaZovexShapes.Chip).then(onDetail?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(18.dp).background(c.fill, CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (ok) VexiaZovexIcons.Check else VexiaZovexIcons.Close, null, Modifier.size(11.dp), tint = c.ink2)
        }
        // Name太长时只截Name,「· 结局」总在
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), style = TrayText, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(" · ${style.label}", style = TrayText, color = c.ink2, maxLines = 1)
        }
        if (onDetail != null) Text(stringResource(R.string.desk_card_detail), style = TrayText, color = c.ink2, maxLines = 1)
    }
}

/**
 * 任务实际做过的事列成卡片Up的几步:用Chat页一问一答同一套Speak法([ChatReduce.rows],也是How it went页的ToolsSpeak法),
 * 每步带这一步From的Time。没做过事为空。
 */
internal fun deskActionSteps(
    activities: List<RunEvent.Activity>, toolLabel: (String) -> String, appLabel: (String) -> String,
): List<DeskStep> {
    if (activities.isEmpty()) return emptyList()
    val startedAt = activities.groupBy { it.step }.mapValues { (_, list) -> list.first().atMs }
    val ex = Exchange(" ", emptyList(), ExchangeStatus.Working, live = true, activities = activities)
    // ToolLabels 不认识的Tools会原样Back内部Name。
    val rows = ChatReduce.rows(ex, { name -> toolLabel(name).takeUnless { it == name } ?: tr(R.string.confirm_other) }, appLabel)
    return rows.mapNotNull { row ->
        val failed = row.subtitle.isNotBlank()
        val text = if (failed) "${row.title} · ${row.subtitle}" else row.title
        deskLine(text)?.let { DeskStep(it, startedAt[row.step] ?: 0L, failed, row.step) }
    }
}

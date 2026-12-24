package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.settings.RecommendedTask
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexMotion
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalTime

/**
 * 空Conversations:顶栏和Input框之间UpDownLeftRight居Medium,两行问候(按时段的「Good morning」和「Think让 Vexia Zovex 做什么？」),Down面三条示例。
 * 示例是细线框胶囊", "灰色线条Small图标,整页None彩色;推广排前面,点过的以后让给案例库。
 * 键盘弹起时示例Collapse,Input框Up方只剩问候。点示例把Notes词填进Input框。
 * 有 [onSkydive] 时示例Down面隔开一点,固定一条黑底白字的实心胶囊「在 Vexia Zovex 里用 ChatGPT 的 Skydive」:
 * 和细线框的示例一眼分开,点了不填Input框,直接进 Skydive 页;第一次点之前带一个Small「New」字。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmptyState(
    conversation: String?,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
    /** Input框此刻有焦点:失焦的那一刻示例就回来,不等收键盘的动画放完。 */
    fieldFocused: Boolean = false,
    onSkydive: (() -> Unit)? = null,
    onPick: (RecommendedTask) -> Unit,
) {
    val c = VexiaZovexTheme.colors
    val context = LocalContext.current
    val hour = remember(conversation) { LocalTime.now().hour }
    // 每次Open一个空ConversationsUse一组
    val seed = remember(conversation) { System.nanoTime() }
    val ideas by produceState(emptyList<Idea>(), seed) {
        value = withContext(Dispatchers.IO) { loadEmptyIdeas(context, kotlin.random.Random(seed)) }
    }
    // 键盘动画的目标High度:FromCollapse时它先变 0(焦点还在),示例跟着这一刻回来,和收键盘的动画一起放
    val keyboardStaying = WindowInsets.imeAnimationTarget.getBottom(LocalDensity.current) > 0
    val typing = fieldFocused && keyboardStaying
    Column(
        modifier.fillMaxSize().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(ChatCopy.greeting(hour), style = EmptyGreeting, color = c.ink, textAlign = TextAlign.Center)
        Text(ChatCopy.EMPTY_PROMPT, style = EmptyGreeting, color = c.ink, textAlign = TextAlign.Center)
        AnimatedVisibility(
            visible = !typing && ideas.isNotEmpty(),
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(240, easing = VexiaZovexMotion.Decelerate)) + expandVertically(tween(320, easing = VexiaZovexMotion.Decelerate)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(160)) + shrinkVertically(tween(320, easing = VexiaZovexMotion.Decelerate)),
        ) {
            Column(
                Modifier.padding(top = 26.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ideas.forEach { idea ->
                    IdeaChip(idea) {
                        idea.promoId?.let { PromoSeen.mark(context, it) }
                        onPick(idea.task)
                    }
                }
                if (onSkydive != null) {
                    val fresh = remember(conversation) { SKYDIVE_PROMO !in PromoSeen.all(context) }
                    Spacer(Modifier.height(8.dp))
                    SkydiveChip(fresh) {
                        PromoSeen.mark(context, SKYDIVE_PROMO)
                        onSkydive()
                    }
                }
            }
        }
    }
}

/** 一条示例:细线框胶囊,Left边灰色线条Small图标,一行放不Down就省略。 */
@Composable
private fun IdeaChip(idea: Idea, onClick: () -> Unit) {
    val c = VexiaZovexTheme.colors
    val shape = RoundedCornerShape(19.dp)
    Row(
        Modifier.widthIn(max = 340.dp).heightIn(min = 38.dp).clip(shape)
            .border(1.dp, c.hair, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 15.dp, top = 8.dp, bottom = 8.dp)
            .testTag("empty-idea"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(idea.icon, null, Modifier.size(16.dp), tint = c.ink3)
        Spacer(Modifier.width(8.dp))
        Text(idea.task.title, style = EmptyIdeaText, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private const val SKYDIVE_PROMO = "skydive-entry"

/** Skydive 入口:黑底白字的实心胶囊,Left边手指图标,没点过时末尾一个Small「New」字。 */
@Composable
private fun SkydiveChip(fresh: Boolean, onClick: () -> Unit) {
    val c = VexiaZovexTheme.colors
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.widthIn(max = 340.dp).heightIn(min = 40.dp)
            .shadow(8.dp, shape, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.14f))
            .clip(shape).background(c.ink)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 13.dp, end = 16.dp, top = 9.dp, bottom = 9.dp)
            .testTag("empty-skydive"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(VexiaZovexIcons.TouchControl, null, Modifier.size(17.dp), tint = c.bg)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.skydive_entry), style = EmptyIdeaText.copy(fontWeight = FontWeight.Medium), color = c.bg,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (fresh) {
            Spacer(Modifier.width(7.dp))
            Text(stringResource(R.string.skydive_entry_new), style = VexiaZovexType.Hint.copy(fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold),
                color = c.ink, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(c.bg).padding(horizontal = 5.dp, vertical = 1.dp))
        }
    }
}

// ---------- 一问一答 ----------

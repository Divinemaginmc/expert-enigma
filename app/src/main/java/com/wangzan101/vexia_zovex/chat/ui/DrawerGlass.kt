package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

private val PillShape = RoundedCornerShape(percent = 50)

/**
 * Sidebar最底Down的一条:Search框和New chat两块玻璃,悬在Conversations列表Up面,Conversations从Down面滚过时透过玻璃Blur可见。
 * 正在Search([searching])时键盘在Down面,Right边从「Settings」Use成「Cancel」,Search框还是同一块玻璃,不Use灰底。
 * NoneSearch索引([canSearch] 为假)时只留New chat,靠Right。
 */
@Composable
internal fun DrawerBottomBar(
    haze: HazeState,
    searching: Boolean,
    canSearch: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onCancel: () -> Unit,
    settingsDot: Boolean,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth()
            // Search框和Settings的外沿和CurrentConversations的浅灰底一样宽
            .padding(start = DrawerRowOuter, end = DrawerRowOuter, top = 8.dp, bottom = 12.dp)
            .testTag("drawer-bottom"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
        if (canSearch) {
            val source = remember { MutableInteractionSource() }
            DrawerSearchField(
                query, onQueryChange,
                Modifier.weight(1f).glass(haze, PillShape, source),
                onFocusChange = onFocusChange,
                interactionSource = source,
            )
        }
        if (searching) {
            DrawerSearchCancel(haze, onCancel)
        } else {
            // Settings在RightDown角:用得最少,但习惯在底部找它
            SettingsButton(haze, dot = settingsDot, onClick = onSettings)
        }
    }
}

/** SearchStatusRight侧的「Cancel」:和Search框同材质的玻璃胶囊,里面是字,Tapping退出Search。 */
@Composable
private fun DrawerSearchCancel(haze: HazeState, onClick: () -> Unit) {
    val c = VexiaZovexTheme.colors
    val label = stringResource(R.string.cancel)
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.height(DrawerBottomHeight).glass(haze, PillShape, source)
            .clickable(source, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 18.dp)
            .testTag("drawer-search-cancel"),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = VexiaZovexType.Body.copy(fontWeight = FontWeight.Medium), color = c.ink, maxLines = 1)
    }
}

/**
 * 一块玻璃:后面的ContentBlur", "提亮(安卓 12 起;Earlier的系统None这种Blur,退回成几乎不透明的底)。
 * 浅色时玻璃带一点灰,不然白玻璃放在白底Up分不出边;Up边一道白High光", "Down边一圈极细的暗边,Down面一层阴影让它浮起来。
 * 按Down缩一点,松手带回弹。
 */
@Composable
internal fun Modifier.glass(haze: HazeState, shape: Shape, interaction: InteractionSource): Modifier {
    val c = VexiaZovexTheme.colors
    val dark = c.bg.luminance() < 0.5f
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.955f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "glass-press")
    val style = remember(c.bg, c.surface, dark) {
        HazeStyle(
            backgroundColor = c.bg,
            // 浅色是白玻璃:不染灰,和白底分开靠一圈细线和两层轻影;BlurLarge一点,滚到后面的字只剩一片柔和的颜色
            tints = listOf(HazeTint(if (dark) c.surface.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.78f))),
            blurRadius = 22.dp,
            noiseFactor = 0f,
            fallbackTint = HazeTint(if (dark) c.surface.copy(alpha = 0.94f) else Color.White.copy(alpha = 0.96f)),
        )
    }
    val glow = Color.White.copy(alpha = if (dark) 0.10f else 0.35f)
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (dark) {
                Modifier.shadow(14.dp, shape, ambientColor = Color.Black.copy(alpha = 0.5f), spotColor = Color.Black.copy(alpha = 0.6f))
            } else {
                // 一层Large而淡的影给空气感,一层贴身的Small影让它浮起来;都很轻,底部不被压灰
                Modifier
                    .shadow(14.dp, shape, ambientColor = Color.Black.copy(alpha = 0.03f), spotColor = Color.Black.copy(alpha = 0.10f))
                    .shadow(2.dp, shape, ambientColor = Color.Black.copy(alpha = 0.05f), spotColor = Color.Black.copy(alpha = 0.10f))
            },
        )
        .clip(shape)
        .hazeEffect(haze, style)
        .drawBehind {
            drawRect(
                Brush.radialGradient(
                    listOf(glow, Color.Transparent),
                    center = Offset(size.width * 0.28f, -size.height * 0.1f),
                    radius = maxOf(size.width * 0.6f, size.height),
                ),
            )
        }
        .then(
            if (dark) {
                Modifier.border(
                    1.dp,
                    Brush.linearGradient(0f to Color.White.copy(alpha = 0.32f), 0.4f to Color.White.copy(alpha = 0.06f), 0.65f to Color.White.copy(alpha = 0.02f), 1f to Color.White.copy(alpha = 0.22f)),
                    shape,
                )
            } else {
                // 一圈均匀的浅灰细线,在白底Up分界;和 Glass.kt 的浅色玻璃描边一致
                Modifier.border(0.5.dp, Color.Black.copy(alpha = 0.12f), shape)
            },
        )
}

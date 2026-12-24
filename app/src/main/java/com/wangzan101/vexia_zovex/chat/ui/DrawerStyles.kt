package com.wangzan101.vexia_zovex.chat.ui


import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.foundation.layout.size

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes

internal const val MENU_IN_MS = 200
internal const val MENU_OUT_MS = 140
internal val DrawerWidth = 360.dp

/** 卡片先纵向缩短,轮廓在屏幕Up仍保持圆弧,不把UpDown角压成椭圆。 */
internal class DrawerCardShape(private val progress: Float) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = with(density) { 32.dp.toPx() } * progress
        return Outline.Rounded(RoundRect(
            rect = Rect(Offset.Zero, size),
            cornerRadius = CornerRadius(radius, radius / (1f - 0.04f * progress)),
        ))
    }
}
internal val NavShape = VexiaZovexShapes.Chip

// Sidebar的尺寸都从这里取。Left边两条线:24 放图标列", "段Title", "普通Conversations;60 放导航Text", "Project名", "Project里的Conversations", "SearchNotes。
// Right边一条线:离Right边 24,齿轮", "›", "New", "+", "Time都收在这里。
internal val DrawerEdge = 24.dp
internal val DrawerTextLine = 60.dp
/** 图标列宽度;图标放在 [DrawerEdge] 起的这一列里,Text从 [DrawerTextLine] 起。 */
internal val DrawerIconColumn = 20.dp
internal val DrawerIconGap = DrawerTextLine - DrawerEdge - DrawerIconColumn
// 一行的浅灰底离Sidebar边 12,里面再留 12,Content正OK落在 24
internal val DrawerRowOuter = 12.dp
internal val DrawerRowInner = DrawerEdge - DrawerRowOuter
// 行内空白要明显Small于段与段之间,一段才读成一块
internal val DrawerRowHeight = 36.dp
// 功能区比Conversations行更紧凑:Up紧Down松,一眼分得开
internal val DrawerNavRowHeight = 32.dp
internal val DrawerSectionTop = 24.dp
internal val DrawerBottomHeight = 48.dp
/** Project里的Conversations整行往Right缩这么多,Title正OK对齐Project名;「No chats yet」也对齐到这条线。 */
internal val ProjectRowIndent = DrawerTextLine - DrawerEdge
internal val ProjectContentStart = DrawerTextLine
internal val SectionText = VexiaZovexType.Hint.copy(fontWeight = FontWeight.Medium)
// Title用常规字重,一列看Down来不发黑;只有CurrentConversations加粗
internal val ConversationTitle = VexiaZovexType.Body.copy(fontSize = 15.sp, letterSpacing = 0.1.sp)
internal val ConversationTitleCurrent = ConversationTitle.copy(fontWeight = FontWeight.Medium)
internal val ConversationTime = VexiaZovexType.Hint
internal val ConversationTag = VexiaZovexType.Micro.copy(fontWeight = FontWeight.Medium)

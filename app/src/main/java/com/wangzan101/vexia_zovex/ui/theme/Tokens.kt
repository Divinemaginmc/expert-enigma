package com.wangzan101.vexia_zovex.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 词标「Vexia Zovex」统一用这个字重:比Title轻一档,顶栏", "Sidebar", "Answer头看起来是同一个Name。 */
val WordmarkWeight = FontWeight.Medium

/** 字号与字重。只定LargeSmall", "字重", "行High,颜色由用的地方给。 */
object VexiaZovexType {
    /** LargeTitle:空Status", "欢迎页。 */
    val LargeTitle = TextStyle(fontSize = 28.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
    /** 页面Title:顶栏。 */
    val Title = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    /** 正文", "行Title。 */
    val Body = TextStyle(fontSize = 15.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal)
    /** 卡片Title等需要强调的正文。 */
    val BodyStrong = TextStyle(fontSize = 15.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    /** Speak明Text。 */
    val Caption = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    /** 分组SmallTitle。 */
    val Label = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    /** Notes", "页脚。 */
    val Hint = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal)
    /** Line end的Value。 */
    val Value = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)
    /** 徽标", "标签", "极Small的计数。 */
    val Micro = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Normal)
    /** 超Large数字:总量", "CAPTCHA等展示用Large数字。 */
    val Display = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
}

/** 间距。页面LeftRight留 [Page]。 */
object VexiaZovexSpace {
    val S4 = 4.dp
    val S8 = 8.dp
    val S12 = 12.dp
    val S16 = 16.dp
    val S20 = 20.dp
    val S24 = 24.dp
    val Page = 16.dp
}

/** 各类元素的尺寸。 */
object VexiaZovexSize {
    val TopBar = 56.dp
    val IconButton = 40.dp
    val RowMin = 52.dp
    val Button = 52.dp
    val Composer = 52.dp
    val Icon = 22.dp
    /** 列表行Left边的图标块,里面的图形是 [TileIcon]。 */
    val Tile = 30.dp
    val TileIcon = 18.dp
    /** Line endArrow等Small图标。 */
    val SmallIcon = 16.dp
    const val IconStroke = 1.7f
}

/** 圆角。 */
object VexiaZovexRadius {
    /** 极Small:徽标", "圆点。 */
    val Micro = 4.dp
    val BubbleTail = 6.dp
    val Tile = 9.dp
    /** Small卡片", "Images", "芯片。 */
    val Chip = 12.dp
    val Button = 14.dp
    val Card = 16.dp
    val Bubble = 20.dp
    /** Chat里User", "Answer气泡的圆角。 */
    val ChatBubble = 16.dp
    /** Large卡片", "Conversations框", "底部弹窗。 */
    val Sheet = 24.dp
}

/** 常用形状;顶层常量,重组时不New。 */
object VexiaZovexShapes {
    val Micro = RoundedCornerShape(VexiaZovexRadius.Micro)
    val Card = RoundedCornerShape(VexiaZovexRadius.Card)
    val Chip = RoundedCornerShape(VexiaZovexRadius.Chip)
    val Sheet = RoundedCornerShape(VexiaZovexRadius.Sheet)
    /** 底部弹窗:Up面两个角圆", "Down面直角。 */
    val SheetTop = RoundedCornerShape(topStart = VexiaZovexRadius.Bubble, topEnd = VexiaZovexRadius.Bubble)
    /** UserMessages气泡:四角一样,和卡片同一种圆角;谁Speak的靠颜色和LeftRight分。 */
    val UserBubble = RoundedCornerShape(VexiaZovexRadius.ChatBubble)
    /** Vexia Zovex 的Answer:四角一样,和User气泡", "Down面的任务卡片", "Files卡片一致。 */
    val AnswerBubble = RoundedCornerShape(VexiaZovexRadius.ChatBubble)
    val Button = RoundedCornerShape(VexiaZovexRadius.Button)
    val Tile = RoundedCornerShape(VexiaZovexRadius.Tile)
    /** Input栏外壳:固定圆角,多行时圆角不变(不像 [Pill] 那样随High度变圆)。 */
    val Composer = RoundedCornerShape(VexiaZovexRadius.Sheet)
    val Pill = CircleShape
}

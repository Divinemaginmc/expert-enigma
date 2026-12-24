package com.wangzan101.vexia_zovex.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** SidebarLong-pressingMenu的摆放:Down面放得Down放Down面,放不Down放Up面,都放不Down把那一行往Up挪。Ready范围 100..1000,行High 50,Menu 150,Interval 8。 */
class ConversationMenuPlacementTest {
    private fun place(rowTop: Float) = placeMenu(rowTop, rowHeight = 50f, menuHeight = 150f, gap = 8f, top = 100f, bottom = 1000f)

    @Test fun roomBelowPutsTheMenuBelow() {
        assertEquals(MenuPlacement(rowTop = 300f, menuTop = 358f, above = false), place(300f))
        // 刚OK放得Down:792 + 50 + 8 + 150 = 1000
        assertEquals(MenuPlacement(792f, 850f, above = false), place(792f))
    }

    @Test fun nearTheBottomPutsTheMenuAbove() {
        assertEquals(MenuPlacement(rowTop = 800f, menuTop = 642f, above = true), place(800f))
        assertEquals(MenuPlacement(940f, 782f, above = true), place(940f))
    }

    @Test fun aRowPartlyOffTheUsableAreaIsMovedIn() {
        // 滚到Status栏底Down的一行先挪到Ready范围顶Up,Menu接在Down面
        assertEquals(MenuPlacement(100f, 158f, above = false), place(60f))
        // 被键盘挡住的一行挪到Ready范围底边以Up,Menu放Up面
        assertEquals(MenuPlacement(950f, 792f, above = true), place(990f))
    }

    @Test fun noRoomEitherSideMovesTheRowUp() {
        // Ready范围只剩 100..400(键盘占了Large半屏):UpDown都放不Down,行挪到 400-150-8-50 = 192,Menu在Down面
        assertEquals(MenuPlacement(192f, 250f, above = false), placeMenu(200f, 50f, 150f, 8f, top = 100f, bottom = 400f))
        // 再Small也不越过顶边
        assertEquals(MenuPlacement(100f, 158f, above = false), placeMenu(150f, 50f, 150f, 8f, top = 100f, bottom = 250f))
    }
}

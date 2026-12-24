package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CapsuleDockTest {
    // 1000×2000 的屏幕,Status栏 80,底部手势条 40;看得见的胶囊离边 30,离UpDown 20,阴影边 10
    private val area = DockArea.of(OverlayArea(1000, 2000, insetTop = 80, insetBottom = 40), margin = 30, gap = 20, room = 10)

    @Test fun areaAvoidsBarsAndKeepsMargins() {
        assertEquals(DockArea(1000, left = 20, top = 90, right = 980, bottom = 1950, edgeLeft = -10, edgeRight = 1010), area)
    }

    @Test fun fractionAndYRoundTrip() {
        assertEquals(90, CapsuleDocking.y(0f, area, 100))
        assertEquals(1850, CapsuleDocking.y(1f, area, 100))
        assertEquals(970, CapsuleDocking.y(0.5f, area, 100))
        assertEquals(0.5f, CapsuleDocking.fraction(970, area, 100), 0.001f)
        // 超出范围的夹住
        assertEquals(0f, CapsuleDocking.fraction(-500, area, 100))
        assertEquals(1f, CapsuleDocking.fraction(5000, area, 100))
        assertEquals(90, CapsuleDocking.y(-3f, area, 100))
    }

    @Test fun sameFractionAfterRotation() {
        val landscape = DockArea.of(OverlayArea(2000, 1000, insetLeft = 80, insetTop = 40), margin = 30, gap = 20, room = 10)
        val f = CapsuleDocking.fraction(CapsuleDocking.y(0.25f, area, 100), area, 100)
        val y = CapsuleDocking.y(f, landscape, 100)
        // 横屏:Up 50", "Down 990,范围 840 的四分之一
        assertEquals(50 + 210, y)
        // 刘海在Left边:Left边停靠时让开它
        assertEquals(100, CapsuleDocking.dockedX(DockSide.Left, landscape, 200))
        assertEquals(1780, CapsuleDocking.dockedX(DockSide.Right, landscape, 200))
    }

    @Test fun tallerWindowMovesUpToFit() {
        // 卡片 600 High,从胶囊的High度往Down放不Down
        assertEquals(1950 - 600, CapsuleDocking.fitY(CapsuleDocking.y(1f, area, 100), area, 600))
        assertEquals(500, CapsuleDocking.fitY(500, area, 600))
        // 比整个范围还High:贴着顶
        assertEquals(90, CapsuleDocking.fitY(500, area, 5000))
    }

    @Test fun dragStopsAtTheScreenEdge() {
        assertEquals(-10, CapsuleDocking.dragX(-300, area, 200))
        assertEquals(1010 - 200, CapsuleDocking.dragX(5000, area, 200))
        assertEquals(400, CapsuleDocking.dragX(400, area, 200))
    }

    @Test fun tuckedBallStartsAtThePhysicalEdge() {
        // 从半圆拖出来的一颗贴着实边(看得见的从 0 起", "到 1000 为止),之后从这儿跟手
        assertEquals(-10, CapsuleDocking.tuckedX(DockSide.Left, area, 56))
        assertEquals(1010 - 56, CapsuleDocking.tuckedX(DockSide.Right, area, 56))
        assertEquals(-10, CapsuleDocking.dragX(CapsuleDocking.tuckedX(DockSide.Left, area, 56) - 400, area, 56))
        assertEquals(1010 - 56, CapsuleDocking.dragX(CapsuleDocking.tuckedX(DockSide.Right, area, 56) + 400, area, 56))
    }

    @Test fun releaseSnapsToTheNearestSide() {
        assertEquals(CapsuleDock(DockSide.Left, 0f), CapsuleDocking.release(250, 90, 200, 100, area))
        assertEquals(DockSide.Right, CapsuleDocking.release(450, 500, 200, 100, area).side)
        assertEquals(DockSide.Left, CapsuleDocking.release(380, 500, 200, 100, area).side)
        assertEquals(20, CapsuleDocking.dockedX(DockSide.Left, area, 200))
        assertEquals(780, CapsuleDocking.dockedX(DockSide.Right, area, 200))
        // 刘海在Left边时两侧让开的宽度不同:Left边 100,Right边 20
        val lopsided = DockArea.of(OverlayArea(2000, 1000, insetLeft = 80, insetTop = 40), margin = 30, gap = 20, room = 10)
        assertEquals(100, CapsuleDocking.edgeOffset(DockSide.Left, lopsided))
        assertEquals(20, CapsuleDocking.edgeOffset(DockSide.Right, lopsided))
    }

    @Test fun keyboardPushesTheRangeUp() {
        // Input法Up边在 1200:看得见的部分离它 20
        val up = area.above(1200, gap = 20, room = 10)
        assertEquals(1190, up.bottom)
        assertEquals(1190 - 600, CapsuleDocking.fitY(CapsuleDocking.y(1f, area, 100), up, 600))
        assertEquals(area, area.above(null, 20, 10))
        // Input法比可摆范围还High:不越过顶
        assertEquals(area.top, area.above(10, 20, 10).bottom)
    }

    @Test fun keyboardDragSavesTheReleaseHeightInTheFullArea() {
        val up = area.above(1200, gap = 20, room = 10)
        val releaseY = 900
        val dock = CapsuleDocking.release(450, releaseY, 200, 100, up, fractionArea = area)

        // 松手比例按完整区域记;贴边动画Until后的 place 仍还原到松手High度,None动画直接 place 也一样
        assertEquals((releaseY - area.top) / (area.bottom - area.top - 100).toFloat(), dock.fraction, 0.0001f)
        assertEquals(releaseY, CapsuleDocking.y(dock.fraction, area, 100))
        assertEquals(releaseY, CapsuleDocking.fitY(CapsuleDocking.y(dock.fraction, area, 100), up, 100))
        // Input法Collapse后仍回这个High度
        assertEquals(releaseY, CapsuleDocking.fitY(CapsuleDocking.y(dock.fraction, area, 100), area, 100))

        // 转屏仍Use同一个完整区域比例,再按New方向的Input法范围夹住
        val landscape = DockArea.of(OverlayArea(2000, 1000, insetLeft = 80, insetTop = 40), margin = 30, gap = 20, room = 10)
        val landscapeUp = landscape.above(600, gap = 20, room = 10)
        val rotatedY = CapsuleDocking.y(dock.fraction, landscape, 100)
        assertEquals(rotatedY, CapsuleDocking.fitY(rotatedY, landscapeUp, 100))
    }

    @Test fun cardKeepsTheTallestImeOfThisRound() {
        val jump = 300
        // Input法弹出:Up边 1200,Remember来
        assertEquals(1200, CapsuleDocking.tallestImeTop(null, 1200, jump))
        // 打拼音多出一行候选(键盘变High,Up边到了 1120):马Up跟,卡片不留在Input法后面
        assertEquals(1120, CapsuleDocking.tallestImeTop(1200, 1120, jump))
        // 候选行收回去(Up边回到 1200):只矮了一行,不跟
        assertEquals(1120, CapsuleDocking.tallestImeTop(1120, 1200, jump))
        // Use成旁边High一点的Input法(矮不到一个门槛):也不跟
        assertEquals(1120, CapsuleDocking.tallestImeTop(1120, 1400, jump))
        // Use成表情面板再Use回来这种一Down矮很多:跟,卡片还原
        assertEquals(1500, CapsuleDocking.tallestImeTop(1120, 1500, jump))
        // Collapse:清掉,Down次弹出重New记
        assertNull(CapsuleDocking.tallestImeTop(1500, null, jump))
    }

    // ---------- 卡片 ----------

    /** Maximum的卡片(看得见 1160 High)连同UpDown阴影边的窗口High。 */
    private val full = 1160 + 20

    @Test fun cardCapIsAShareOfTheScreen() {
        // 2000 High的屏幕:Maximum 58%,放得Down就是它(Conversations卡片就这么High,任务卡片最多这么High)
        assertEquals(1160, CardDocking.maxHeight(2000, area, room = 10))
        // Input法弹出(Up边 1200):收到它Up面,Medium间那段变矮
        val up = area.above(1200, gap = 20, room = 10)
        assertEquals(1190 - 90 - 20, CardDocking.maxHeight(2000, up, room = 10))
        // 横屏:按横屏的High度算
        val landscape = DockArea.of(OverlayArea(2000, 1000, insetLeft = 80, insetTop = 40), margin = 30, gap = 20, room = 10)
        assertEquals(580, CardDocking.maxHeight(1000, landscape, room = 10))
    }

    @Test fun cardTopFollowsItsFraction() {
        // Up边在 90..(1950 - Maximum的卡片) 之间按比例摆:Maximum的卡片正Medium", "顶", "底
        assertEquals(90 + 340, CardDocking.y(0.5f, area, area, full, full))
        assertEquals(90, CardDocking.y(0f, area, area, full, full))
        assertEquals(1950 - full, CardDocking.y(1f, area, area, full, full))
        // 转屏后同一个比例
        val landscape = DockArea.of(OverlayArea(2000, 1000, insetLeft = 80, insetTop = 40), margin = 30, gap = 20, room = 10)
        assertEquals(50 + 170, CardDocking.y(0.5f, landscape, landscape, 600, 600))
    }

    @Test fun shorterTaskCardSharesTheTopWithTheChatCard() {
        // 任务卡片按Content只有 500 High:Up边和同一比例的Conversations卡片一样,往Down短一截
        for (f in listOf(0f, 0.3f, 0.5f, 1f)) {
            assertEquals(CardDocking.y(f, area, area, full, full), CardDocking.y(f, area, area, full, 500))
        }
        // 以前按固定High卡片记的比例当作Up边的比例读:Conversations卡片摆回原处
        assertEquals(CapsuleDocking.y(0.7f, area, full), CardDocking.y(0.7f, area, area, full, full))
    }

    @Test fun switchingCardsKeepsTheTopAndShiftsUpOnlyWhenItOverflows() {
        val top = CardDocking.y(1f, area, area, full, 500)
        // 任务卡片Use成Conversations卡片:放得Down,Up边不动,往Down长
        assertEquals(top, CardDocking.y(1f, area, area, full, full))
        // Input法弹出(Up边 1200):短的卡片放得Down就不动,Conversations卡片(收矮到 1100 + 阴影边)往Up挪到刚OK放Down
        val up = area.above(1200, gap = 20, room = 10)
        val shortTop = CardDocking.y(0f, area, up, full, 500)
        assertEquals(90, shortTop)
        assertEquals(90 + 204, CardDocking.y(0.3f, area, up, full, 500))
        assertEquals(1190 - 700, CardDocking.y(1f, area, up, full, 700))
        assertEquals(90, CardDocking.y(0.5f, area, up, full, 1100))
    }

    @Test fun cardDragStaysOnScreenAndRemembersTheTopFraction() {
        assertEquals(90, CardDocking.dragY(430, -1000f, area, area, full, full))
        assertEquals(1950 - full, CardDocking.dragY(430, 2000f, area, area, full, full))
        assertEquals(530, CardDocking.dragY(430, 100f, area, area, full, full))
        // 短的任务卡片往Down拖到底:Up边停在Conversations卡片也放得Down的地方,Remember的比例不出范围
        assertEquals(1950 - full, CardDocking.dragY(430, 2000f, area, area, full, 500))
        assertEquals(1f, CardDocking.release(1950 - full, area, full))
        assertEquals(0.5f, CardDocking.release(430, area, full), 0.001f)
        // 按没让Input法的范围记:Input法Collapse后还在原处,Use成别的High度Up边也一样
        assertEquals(430, CardDocking.y(CardDocking.release(430, area, full), area, area, full, full))
        assertEquals(430, CardDocking.y(CardDocking.release(430, area, full), area, area, full, 500))
        // Input法弹出时拖:整张不出它Up面
        val up = area.above(1200, gap = 20, room = 10)
        assertEquals(1190 - 500, CardDocking.dragY(430, 2000f, area, up, full, 500))
    }
}

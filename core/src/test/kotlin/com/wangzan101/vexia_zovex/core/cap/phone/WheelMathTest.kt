package com.wangzan101.vexia_zovex.core.cap.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelMathTest {
    @Test fun numbersOnWheelItems() {
        assertEquals(9, WheelMath.number("09"))
        assertEquals(9, WheelMath.number("9时"))
        assertEquals(9, WheelMath.number(" 9 点 "))
        assertEquals(2026, WheelMath.number("2026年"))
        assertEquals(40, WheelMath.number("４０"))
        assertEquals(3, WheelMath.number("第3周"))
        assertNull(WheelMath.number("Up午"))
        assertNull(WheelMath.number(" "))
        assertNull(WheelMath.number(null))
    }

    @Test fun matchingNumbersIgnoresPaddingAndUnits() {
        assertTrue(WheelMath.matches("09", "9"))
        assertTrue(WheelMath.matches("9", "09"))
        assertTrue(WheelMath.matches("40分", "40"))
        assertTrue(WheelMath.matches("2026年", "2026"))
        assertFalse(WheelMath.matches("19", "9"))
        assertFalse(WheelMath.matches("4", "40"))
        assertFalse(WheelMath.matches(null, "9"))
    }

    /** 选Medium那一项的None障碍Name常带Status词or单位:「已选Medium，21」「Selected, 21」「21 (selected)」「21点」。 */
    @Test fun valueIsFoundInsideLabelsWithStateWords() {
        assertEquals(21, WheelMath.number("已选Medium，21"))
        assertEquals(21, WheelMath.number("Selected, 21"))
        assertEquals(21, WheelMath.number("21 (selected)"))
        assertEquals(21, WheelMath.number("21点"))
        assertEquals(9, WheelMath.number("已选Medium，09"))
        assertTrue(WheelMath.matches("已选Medium，21", "21"))
        assertTrue(WheelMath.matches("Selected, 21", "21"))
        assertTrue(WheelMath.matches("已选Medium，07", "7"))
        assertFalse(WheelMath.matches("已选Medium，21", "1"))
        assertTrue(WheelMath.matches("已选Medium，Down午", "Down午"))
        assertTrue(WheelMath.matches("Down午 (selected)", "Down午"))
        assertFalse(WheelMath.matches("已选Medium，Up午", "Down午"))
        // 报给Model的Value只留Value那一段
        assertEquals("21", WheelMath.clean("已选Medium，21"))
        assertEquals("21", WheelMath.clean("Selected, 21"))
        assertEquals("21", WheelMath.clean("21 (selected)"))
        assertEquals("21点", WheelMath.clean("21点"))
        assertEquals("已选Medium，Down午", WheelMath.clean("已选Medium，Down午"))
        assertEquals(null, WheelMath.clean(null))
    }

    /** 真机Up的时钟:24 hours的时", "分两个滚轮都循环,选Medium项叫「已选Medium，21」,UpDown是 20", "22。 */
    @Test fun stepsFromASelectedLabelWithStatePrefix() {
        val near = listOf("20", "已选Medium，21", "22")
        // 看不出循环时按数差走(往回 14 格,循环的滚轮也到得了)
        assertEquals(-14, WheelMath.stepsTo(near, 1, "7"))
        // 之前看出过 0–23 循环,or眼前就看得到 23 → 0:走近的一边,往前 10 格
        assertEquals(10, WheelMath.stepsTo(near, 1, "7", knownModulus = 24))
        assertEquals(10, WheelMath.stepsTo(listOf("18", "19", "20", "已选Medium，21", "22", "23", "0"), 3, "7"))
        // 分:21 → 25 往前 4 格
        assertEquals(4, WheelMath.stepsTo(near, 1, "25"))
        assertEquals(1, WheelMath.stepsTo(listOf("Selected, 21", "22"), 0, "22"))
        assertEquals(-1, WheelMath.stepsTo(listOf("20点", "21点", "22点"), 1, "20"))
    }

    @Test fun selectedItemPrefersTheSelectedFlag() {
        val items = listOf(WheelMath.Item("20", 100, 100), WheelMath.Item("已选Medium，21", 100, 180, selected = true), WheelMath.Item("22", 100, 260))
        assertEquals(1, WheelMath.selectedIndex(items, 260, 80))
        // None标着选Medium的:Medium线Up的
        assertEquals(2, WheelMath.selectedIndex(items.map { it.copy(selected = false) }, 260, 80))
    }

    /**
     * 原版数字滚轮有时只报UpDown两格(39", "41),Medium间那一格没报出来:不能拿离Medium线Recent的邻居(39)当选Medium的,
     * 那样停在 40 也读成 39。各项带着High度时只认盖住Medium线的;None就按UpDown两项推出Medium间的。
     */
    @Test fun missingCenterItemIsNotReplacedByANeighbour() {
        val pair = listOf(WheelMath.Item("39", 100, 100, height = 120), WheelMath.Item("41", 100, 340, height = 120))
        assertEquals(-1, WheelMath.selectedIndex(pair, 220, 240))
        val three = listOf(pair[0], WheelMath.Item("40", 100, 220, height = 80), pair[1])
        assertEquals(1, WheelMath.selectedIndex(three, 220, 120))
        assertEquals("40", WheelMath.between("39", "41"))
        assertEquals("00", WheelMath.between("59", "01"))
        assertEquals("23", WheelMath.between("22", "0"))
        assertEquals("0", WheelMath.between("23", "1"))
        assertEquals("1", WheelMath.between("12", "2"))
        assertEquals("12", WheelMath.between("11", "1"))
        assertEquals("12", WheelMath.between("1", "11"))
        assertEquals("12点", WheelMath.between("11点", "1点"))
        assertEquals("0", WheelMath.between("1", "59"))
        assertEquals("09点", WheelMath.between("08点", "10点"))
        assertEquals(null, WheelMath.between("39", "40"))
        assertEquals(null, WheelMath.between("5", "30"))
        assertEquals(null, WheelMath.between("Up午", "Down午"))
    }

    @Test fun columnDropsTitlesAndButtonsAroundTheWheel() {
        val items = listOf(
            WheelMath.Item("Small时", 100, 20),
            WheelMath.Item("20", 100, 300), WheelMath.Item("21", 100, 380), WheelMath.Item("22", 100, 460),
            WheelMath.Item("Confirm", 100, 900),
        )
        assertEquals(listOf("20", "21", "22"), WheelMath.column(items, 2).map { it.text })
        assertEquals(items.take(2), WheelMath.column(items.take(2), 1))
    }

    @Test fun matchingTextIsWholeOrAffix() {
        assertTrue(WheelMath.matches("Beijing市", "Beijing"))
        assertTrue(WheelMath.matches("PM", "pm"))
        assertTrue(WheelMath.matches("Down午", "Down午"))
        assertFalse(WheelMath.matches("Up午", "Down午"))
        assertFalse(WheelMath.matches("南京", "Beijing市"))
    }

    @Test fun wrapLengthFromVisibleItems() {
        assertEquals(60, WheelMath.modulus(listOf("58", "59", "00", "01", "02")))
        assertEquals(24, WheelMath.modulus(listOf("22", "23", "0", "1")))
        assertEquals(12, WheelMath.modulus(listOf("11", "12", "1", "2")))
        assertNull(WheelMath.modulus(listOf("07", "08", "09")))
        assertNull(WheelMath.modulus(listOf("Up午", "Down午")))
        assertNull(WheelMath.modulus(listOf("5")))
    }

    @Test fun distanceTakesTheShortWayRoundWhenItWraps() {
        assertEquals(40, WheelMath.distance(0, 40, null))
        assertEquals(-20, WheelMath.distance(0, 40, 60))
        assertEquals(2, WheelMath.distance(59, 1, 60))
        assertEquals(-3, WheelMath.distance(2, 23, 24))
        assertEquals(10, WheelMath.distance(2026, 2036, null))
        assertEquals(0, WheelMath.distance(7, 7, 60))
    }

    @Test fun movedAcrossTheWrapIsOneStep() {
        assertEquals(1, WheelMath.moved("59", "00", 60))
        assertEquals(-59, WheelMath.moved("59", "00", null))
        assertNull(WheelMath.moved("Up午", "Down午", null))
    }

    @Test fun itemHeightIsTheMedianGap() {
        assertEquals(100, WheelMath.itemHeight(listOf(300, 100, 200, 400)))
        assertEquals(100, WheelMath.itemHeight(listOf(100, 200, 300, 600)))
        assertNull(WheelMath.itemHeight(listOf(100)))
        assertNull(WheelMath.itemHeight(emptyList()))
    }

    @Test fun selectedIsTheItemOnTheCenterLine() {
        assertEquals(2, WheelMath.selected(listOf(100, 200, 300, 400, 500), 310, 100))
        // None正对Medium线的(整个滚轮在别处)
        assertEquals(-1, WheelMath.selected(listOf(100, 200), 900, 100))
        assertEquals(-1, WheelMath.selected(emptyList(), 0, null))
    }

    @Test fun stepsToVisibleTargetFollowsPosition() {
        val visible = listOf("Up午", "Down午")
        assertEquals(1, WheelMath.stepsTo(visible, 0, "Down午"))
        assertEquals(-1, WheelMath.stepsTo(visible, 1, "Up午"))
        // 数字:目标在眼前按Location,不在按数差(循环看得出来就走近的一边)
        assertEquals(2, WheelMath.stepsTo(listOf("07", "08", "09", "10", "11"), 2, "11"))
        assertEquals(31, WheelMath.stepsTo(listOf("07", "08", "09", "10", "11"), 2, "40"))
        assertEquals(-19, WheelMath.stepsTo(listOf("58", "59", "00", "01", "02"), 2, "41"))
        assertEquals(-31, WheelMath.stepsTo(listOf("07", "08", "09", "10", "11"), 2, "40", increasingForward = false))
        // Text列表", "目标不在眼前:不知道
        assertNull(WheelMath.stepsTo(listOf("Beijing", "天津", "Up海"), 1, "广州"))
        assertNull(WheelMath.stepsTo(listOf("07"), 5, "9"))
    }

    @Test fun dragsSplitIntoWheelSizedPieces() {
        assertEquals(listOf(300), WheelMath.drags(3, 100, 400))
        assertEquals(listOf(400, 400, 200), WheelMath.drags(10, 100, 450))
        assertEquals(listOf(-200), WheelMath.drags(-2, 100, 400))
        assertEquals(emptyList<Int>(), WheelMath.drags(0, 100, 400))
        // 一次至少拖一格
        assertEquals(listOf(100, 100), WheelMath.drags(2, 100, 50))
    }

    @Test fun calibrationFromWhatADragActuallyMoved() {
        assertEquals(120, WheelMath.calibrated(600, 5))
        assertEquals(120, WheelMath.calibrated(-600, -5))
        assertNull(WheelMath.calibrated(600, 0))
    }

    @Test fun wheelShapeIsShortCenteredEvenlySpacedValues() {
        fun items(vararg t: String, x: Int = 500, gap: Int = 100) = t.mapIndexed { i, s -> WheelMath.Item(s, x, 200 + i * gap) }
        assertTrue(WheelMath.looksLikeWheel(items("08", "09", "10", "11", "12"), 400, 600))
        assertTrue(WheelMath.looksLikeWheel(items("Up午", "Down午", "晚Up"), 400, 600))
        // 靠Left排的Settings项", "太长的Text", "重复的", "太少的", "间距乱的都不算
        assertFalse(WheelMath.looksLikeWheel(items("Wi-Fi", "蓝牙", "Show", x = 120), 0, 1000))
        assertFalse(WheelMath.looksLikeWheel(items("TodayDown午三点开会别忘了", "OK", "收到"), 400, 600))
        assertFalse(WheelMath.looksLikeWheel(items("1", "1", "1"), 400, 600))
        assertFalse(WheelMath.looksLikeWheel(items("1", "2"), 400, 600))
        assertFalse(WheelMath.looksLikeWheel(listOf(WheelMath.Item("1", 500, 100), WheelMath.Item("2", 500, 200), WheelMath.Item("3", 500, 500)), 400, 600))
    }

    /** 真机Up抓到的:锁住的滚轮Input框写成了 40,UpDown还是 59 和 01,滚轮其实没动。 */
    @Test fun typedTextCountsOnlyWhenTheNeighboursFollow() {
        val before = listOf("59", "00", "01")
        assertEquals(false, WheelMath.adopted(before, 1, listOf("59", "40", "01"), 1))
        assertEquals(true, WheelMath.adopted(before, 1, listOf("39", "40", "41"), 1))
        // 没写进去", "or看不到邻居:不在这里DownConclusion
        assertEquals(true, WheelMath.adopted(before, 1, before, 1))
        assertEquals(true, WheelMath.adopted(listOf("00"), 0, listOf("40"), 0))
        assertEquals(false, WheelMath.adopted(listOf("Up海", "Beijing", "广州"), 1, listOf("Up海", "深圳", "广州"), 1))
    }
}

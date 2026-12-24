package com.wangzan101.vexia_zovex.cap.phone.skydive

import kotlin.math.hypot

/**
 * Skydive 点歪一点时往Recent的可点控件Up靠(和 Vexia Zovex 任务里点不Medium时补点同一个思路,All apps 通用)。
 * [targets] 是屏Up能点的控件的范围(Left", "Up", "Right", "Down,像素)。
 * - 落点在某个控件里:照原样点(null);
 * - 落在空白,[radius] 以内有控件:Change点Recent那个控件的Medium心;
 * - 附近也None:照原样点(null),不瞎猜。
 */
internal object TapSnap {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun contains(x: Int, y: Int) = x in left until right && y in top until bottom
        fun center() = (left + right) / 2 to (top + bottom) / 2
        /** 点到这个框的最短距离(在框里为 0)。 */
        fun distance(x: Int, y: Int): Double {
            val dx = maxOf(left - x, 0, x - (right - 1)).toDouble()
            val dy = maxOf(top - y, 0, y - (bottom - 1)).toDouble()
            return hypot(dx, dy)
        }
    }

    fun snap(x: Int, y: Int, targets: List<Box>, radius: Int): Pair<Int, Int>? {
        if (targets.any { it.contains(x, y) }) return null
        val nearest = targets.minByOrNull { it.distance(x, y) } ?: return null
        return if (nearest.distance(x, y) <= radius) nearest.center() else null
    }
}

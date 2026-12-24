package com.wangzan101.vexia_zovex.capsule

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 扇形里一个按钮的Medium心(像素,屏幕坐标)。 */
data class ArcSpot(val x: Int, val y: Int)

/**
 * 点开胶囊后扇形按钮摆在哪(纯函数):以胶囊Medium心为圆心,沿胶囊停的那条边朝屏幕里Expand一段圆弧,
 * 从Up到Down排;停Left边和停Right边互为镜像。
 */
object ArcLayout {
    /** 按钮直径(dp)。 */
    const val BUTTON_DP = 46

    /** 圆弧半径(dp):6 个按钮时放Large,相邻两个才不挤。 */
    fun radiusDp(n: Int): Int = if (n >= 6) 165 else 124

    /** 圆弧跨的角度(度)。 */
    fun spanDeg(n: Int): Int = if (n >= 6) 160 else 150

    /**
     * [n] 个按钮的Medium心,从Up到Down。胶囊Medium心在 ([cx], [cy]),停在 [side];第 i 个按钮角度
     * θ = -span/2 + i·span/(n-1),Medium心 x = cx ∓ cos θ·R(停Right边减", "停Left边加),y = cy + sin θ·R。
     * R 平时是 [radiusDp];整段弧(最Up面按钮Up沿到最Down面按钮Down沿)比 [bottom] - [top] High时(横屏", "Input法弹出),
     * 跨度不变", "把 R 缩到刚OK放Down,但不缩到相邻两个按钮叠在一起;缩到底还放不Down才让它出界。
     * 然后整体UpDown平移:最Down面按钮的Down沿不超过 [bottom],最Up面按钮的Up沿不Small于 [top](还放不Down时以 [top] 为准)。
     * [top]/[bottom] 是 [DockArea] 让开系统栏后的UpDown边。
     */
    fun spots(n: Int, side: DockSide, cx: Int, cy: Int, top: Int, bottom: Int, density: Float): List<ArcSpot> {
        if (n <= 0) return emptyList()
        val span = spanDeg(n).toDouble()
        val half = ceil(BUTTON_DP * density / 2).toInt()
        val r = fitRadius(n, span, radiusDp(n) * density.toDouble(), BUTTON_DP * density.toDouble(), bottom - top - 2 * half)
        val dir = if (side == DockSide.Right) -1 else 1
        // 先把偏移量取整再加减,LeftRight两边才严格镜像
        val raw = List(n) { i ->
            val theta = Math.toRadians(if (n == 1) 0.0 else -span / 2 + i * span / (n - 1))
            ArcSpot(cx + dir * (cos(theta) * r).roundToInt(), cy + (sin(theta) * r).roundToInt())
        }
        val upper = raw.first().y - half
        val lower = raw.last().y + half
        // 先往Up挪到Down沿不出 bottom,再往Down挪到Up沿不出 top,后一步赢
        var shift = minOf(0, bottom - lower)
        if (upper + shift < top) shift = top - upper
        return raw.map { it.copy(y = it.y + shift) }
    }

    /**
     * 实际用的半径(像素):按钮Medium心UpDown能占 [room] High,放得Down就用原半径 [nominal];放不Down就缩到刚OK放Down,
     * 但不Small于相邻两个按钮Medium心正OK隔一个按钮直径 [button] 的那个半径。取整会差 1px LeftRight,两头各留 1px。
     */
    private fun fitRadius(n: Int, span: Double, nominal: Double, button: Double, room: Int): Double {
        if (n < 2) return nominal
        val reach = sin(Math.toRadians(span / 2))
        if (2 * reach * nominal <= room) return nominal
        val floor = button / (2 * sin(Math.toRadians(span / (n - 1) / 2))) + 1
        return maxOf((room - 1) / (2 * reach), floor).coerceAtMost(nominal)
    }
}

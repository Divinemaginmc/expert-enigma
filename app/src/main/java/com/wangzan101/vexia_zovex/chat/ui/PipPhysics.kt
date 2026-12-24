package com.wangzan101.vexia_zovex.chat.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * 画Medium画Small窗的手势物理,单位是像素和秒,与界面None关以便Test。
 * 松手时按速度投射落点(像列表惯性Scroll减速到停),再找Recent的角;
 * 归位用临界阻尼弹簧(阻尼比 1", "响应 0.4 秒):不回弹,并能从Current速度接着走,随时可打断。
 */
object PipPhysics {
    enum class Corner { TopStart, TopEnd, BottomStart, BottomEnd }

    /**
     * Small窗可停的区域:[width]×[height] 是整块画面,[pipWidth]×[pipHeight] 是Small窗CurrentLargeSmall;
     * [top]/[bottom] 是要让开的顶栏和Input框High度,[margin] 是离边的距离。
     */
    data class Bounds(
        val width: Float,
        val height: Float,
        val pipWidth: Float,
        val pipHeight: Float,
        val margin: Float,
        val top: Float,
        val bottom: Float,
    ) {
        /** 地方不够(窗口太窄or太矮,比如键盘弹出)时宁可靠LeftUp,也不钻到顶栏Down面。 */
        fun position(c: Corner): Pair<Float, Float> {
            val left = margin
            val right = maxOf(left, width - pipWidth - margin)
            val upper = top + margin
            val lower = maxOf(upper, height - pipHeight - bottom - margin)
            return when (c) {
                Corner.TopStart -> left to upper
                Corner.TopEnd -> right to upper
                Corner.BottomStart -> left to lower
                Corner.BottomEnd -> right to lower
            }
        }
    }

    private const val DECELERATION = 0.998f

    /**
     * Small窗要离屏幕UpDown边多远。[collapsedShare] 为 1 是Collapse的Small窗:让开顶栏和Input栏([collapsedTop]/[collapsedBottom]);
     * 为 0 是Expand的Large窗:只让开系统栏([safeTop]/[safeBottom])——这时整块背景已经压暗,顶栏和Input栏本来也点不到,
     * Small窗可以放到整屏,不再只能在Medium间一Small块里挪。之间按比例插Value,ExpandCollapse时跟着慢慢挪。
     */
    fun restingInsets(
        collapsedTop: Float, collapsedBottom: Float,
        safeTop: Float, safeBottom: Float, collapsedShare: Float,
    ): Pair<Float, Float> {
        val s = collapsedShare.coerceIn(0f, 1f)
        fun at(safe: Float, collapsed: Float) = safe + (collapsed - safe) * s
        return at(safeTop, collapsedTop) to at(safeBottom, collapsedBottom)
    }

    /** 以 [velocity](像素/秒)甩出后,按每毫秒衰减到 0.998 倍的减速,最终还能滑多远。 */
    fun project(velocity: Float): Float = (velocity / 1000f) * DECELERATION / (1f - DECELERATION)

    /** 从 ([x],[y]) 以速度 ([vx],[vy]) 松手后应吸附的角。 */
    fun snapCorner(x: Float, y: Float, vx: Float, vy: Float, bounds: Bounds): Corner {
        val px = x + project(vx)
        val py = y + project(vy)
        return Corner.entries.minBy { c ->
            val (cx, cy) = bounds.position(c)
            hypot(cx - px, cy - py)
        }
    }

    /** 一维弹簧的Status:Location与速度。 */
    data class Motion(val position: Float, val velocity: Float)

    class Spring(response: Float = 0.4f, dampingRatio: Float = 1f) {
        private val stiffness = (2 * PI / response).pow(2).toFloat()
        private val damping = (4 * PI * dampingRatio / response).toFloat()

        /** Forward [dt] 秒(半隐式欧拉;单帧最Long-pressing 32 毫秒算,掉帧时不至于发散)。 */
        fun step(m: Motion, target: Float, dt: Float): Motion {
            val t = dt.coerceIn(0f, MAX_DT)
            val v = m.velocity + (-stiffness * (m.position - target) - damping * m.velocity) * t
            return Motion(m.position + v * t, v)
        }

        fun settled(m: Motion, target: Float) = abs(m.position - target) < REST_DISTANCE && abs(m.velocity) < REST_VELOCITY
    }

    private const val MAX_DT = 0.032f
    private const val REST_DISTANCE = 0.5f
    private const val REST_VELOCITY = 5f
}

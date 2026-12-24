package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayArea
import kotlin.math.roundToInt

enum class DockSide { Left, Right }

/** 胶囊停在哪:[side] 贴哪一边,[fraction] 是High度在可摆范围里的比例(0 最Up,1 最Down),按比例记,转屏后照样摆回原处。 */
data class CapsuleDock(val side: DockSide = DockSide.Right, val fraction: Float = 0f)

/**
 * 胶囊窗口能摆的范围,都是窗口坐标(像素,窗口含四周留给阴影的边):停靠时窗口Left边在 [left],orRight边在 [right];
 * UpDown在 [top]..[bottom] 之间(避开Status栏", "刘海和底部手势条)。拖动时LeftRight可以一直拖到 [edgeLeft]..[edgeRight]
 * (看得见的胶囊贴到屏幕边)。
 */
data class DockArea(
    val width: Int, val left: Int, val top: Int, val right: Int, val bottom: Int,
    val edgeLeft: Int, val edgeRight: Int,
) {
    /**
     * Input法弹出时(Up边在 [imeTop],屏幕坐标)可摆的范围收到它Up面,看得见的部分离它 [gap];[room] 是阴影边。
     * 没弹出([imeTop] 为 null)时不变。
     */
    fun above(imeTop: Int?, gap: Int, room: Int): DockArea =
        if (imeTop == null) this else copy(bottom = minOf(bottom, imeTop - gap + room).coerceAtLeast(top))

    companion object {
        /**
         * 从屏幕和系统栏算出来:停靠时看得见的胶囊离屏幕LeftRight边 [margin]", "离Status栏和底部手势条 [gap];
         * [room] 是窗口里留给阴影的那圈边。
         */
        fun of(area: OverlayArea, margin: Int, gap: Int, room: Int) = DockArea(
            width = area.width,
            left = area.insetLeft + margin - room,
            top = area.insetTop + gap - room,
            right = area.width - area.insetRight - margin + room,
            bottom = area.height - area.insetBottom - gap + room,
            edgeLeft = area.insetLeft - room,
            edgeRight = area.width - area.insetRight + room,
        )
    }
}

/** 拖动", "贴边", "按比例摆High度的算法(纯函数,像素)。 */
object CapsuleDocking {
    /** High为 [h] 的窗口按 [fraction] 摆时的Up边。 */
    fun y(fraction: Float, area: DockArea, h: Int): Int = area.top + (fraction.coerceIn(0f, 1f) * range(area, h)).roundToInt()

    /**
     * 这一轮Input法弹出期间摆卡片用的Up边:Up边越Small,键盘越High(拼音候选行", "Tools栏多出来一行)。
     * 变High时马Up跟,卡片Down沿不会被Input法盖住;变矮时只有一Down矮过 [jump](Use了表情面板这类)才跟,
     * 候选行多一行少一行不跟,卡片就不跟着反复变High矮。Input法Collapse([top] 为 null)时清掉,Down次重New记。
     */
    fun tallestImeTop(seen: Int?, top: Int?, jump: Int): Int? = when {
        top == null -> null
        seen == null -> top
        top <= seen -> top
        top - seen > jump -> top
        else -> seen
    }

    /** Up边在 [y] 时的High度比例。 */
    fun fraction(y: Int, area: DockArea, h: Int): Float {
        val r = range(area, h)
        return if (r == 0) 0f else ((y - area.top).toFloat() / r).coerceIn(0f, 1f)
    }

    /** High为 [h] 的窗口(卡片比胶囊High)从 [y] 往Down放不Down时往Up挪,不越过Status栏和底部。 */
    fun fitY(y: Int, area: DockArea, h: Int): Int = y.coerceIn(area.top, maxOf(area.top, area.bottom - h))

    /** 拖动Medium窗口的Left边:最多让看得见的胶囊贴到屏幕边。 */
    fun dragX(x: Int, area: DockArea, w: Int): Int = x.coerceIn(area.edgeLeft, maxOf(area.edgeLeft, area.edgeRight - w))

    /** 停靠在 [side] 时窗口的Left边。 */
    fun dockedX(side: DockSide, area: DockArea, w: Int): Int = if (side == DockSide.Left) area.left else area.right - w

    /**
     * 从贴边半圆拖出来的一颗从哪儿From:看得见的一颗贴着半圆所在的那条实边,宽出来的部分全朝屏幕里长,
     * 拖起来不先跳一Down。[w] 是一颗的窗口宽(含四周阴影边)。
     */
    fun tuckedX(side: DockSide, area: DockArea, w: Int): Int = if (side == DockSide.Left) area.edgeLeft else area.edgeRight - w

    /** 停靠在 [side] 时离那条边的距离(窗口按Left边orRight边对齐时的 x)。 */
    fun edgeOffset(side: DockSide, area: DockArea): Int = if (side == DockSide.Left) area.left else area.width - area.right

    /**
     * 松手:[x] 是窗口Left边,[y] 是窗口Up边。Medium线在屏幕Left半边贴Left边,否则贴Right边。
     * High度比例始终按没让Input法的 [fractionArea] Remember;[area] 是此刻实际可拖的范围(可能已收到Input法Up面)。
     * 这样Later place 也按完整区域还原时,先得到的正是这次松手High度,再按CurrentInput法范围夹住,不会二次偏移。
     */
    fun release(x: Int, y: Int, w: Int, h: Int, area: DockArea, fractionArea: DockArea = area): CapsuleDock {
        val side = if (x + w / 2 < area.width / 2) DockSide.Left else DockSide.Right
        return CapsuleDock(side, fraction(fitY(y, area, h), fractionArea, h))
    }

    private fun range(area: DockArea, h: Int) = maxOf(0, area.bottom - area.top - h)
}

/**
 * Expand的卡片摆在哪", "多High(纯函数,像素):卡片很宽,LeftRight居Medium", "只UpDown拖。Conversations卡片固定 [maxHeight] High;任务卡片按ContentHigh,
 * 最多也是 [maxHeight],超过的在里面滚。Location按卡片的Up边记:Up边在可摆范围里的比例([release]),和胶囊分开记;
 * Up边能摆的范围按Maximum的卡片(窗口High [full],即 [maxHeight] 加UpDown阴影边)算,所以High矮不同的卡片按同一个比例Up边对齐,
 * Use卡片时Up边不动", "往Down长or缩;往Down放不Down(底部手势条", "Input法)时往Up挪到刚OK放Down。转屏后按比例摆回。
 */
object CardDocking {
    /** 卡片Maximum占屏幕High度的比例。 */
    const val SHARE = 0.58f
    /** 没记过时卡片Up边的比例:Maximum的卡片摆在可摆范围的正Medium。 */
    const val DEFAULT_FRACTION = 0.5f

    /**
     * 看得见的卡片Maximum多High(Conversations卡片就是这么High):屏幕High [screenHeight] 的 [SHARE],但不超过 [area] 里放得Down的
     * (UpDown各让出阴影边 [room]);Input法弹出时 [area] 已收到它Up面,卡片跟着变矮,Medium间那段缩,Input框仍看得见。
     */
    fun maxHeight(screenHeight: Int, area: DockArea, room: Int): Int =
        minOf((screenHeight * SHARE).roundToInt(), area.bottom - area.top - 2 * room).coerceAtLeast(0)

    /**
     * 按比例 [fraction] 摆", "High为 [h] 的卡片窗口的Up边:先在没让Input法的范围 [base] 里按Maximum的卡片(窗口High [full])定Up边,
     * 再挪进此刻的范围 [area](往Down放不Down就往Up挪)。
     */
    fun y(fraction: Float, base: DockArea, area: DockArea, full: Int, h: Int): Int =
        CapsuleDocking.fitY(base.top + (fraction.coerceIn(0f, 1f) * topRange(base, full)).roundToInt(), area, h)

    /** 拖着Title栏时窗口的Up边:手指移了 [dy],Up边不出 [base] 里能摆的范围,整张不出 [area]。 */
    fun dragY(startY: Int, dy: Float, base: DockArea, area: DockArea, full: Int, h: Int): Int =
        CapsuleDocking.fitY(minOf(startY + dy.roundToInt(), base.top + topRange(base, full)), area, h)

    /** 松手时Remember的Up边比例(按没让Input法的范围 [base] 算,Input法Collapse后还在原处)。 */
    fun release(y: Int, base: DockArea, full: Int): Float {
        val r = topRange(base, full)
        return if (r == 0) 0f else ((y - base.top).toFloat() / r).coerceIn(0f, 1f)
    }

    /** Up边能挪多远:Maximum的卡片从顶到底。 */
    private fun topRange(base: DockArea, full: Int) = maxOf(0, base.bottom - base.top - full)
}

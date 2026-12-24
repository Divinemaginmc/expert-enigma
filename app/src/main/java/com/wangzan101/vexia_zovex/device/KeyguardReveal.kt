package com.wangzan101.vexia_zovex.device

/** 生物Speech input优先的锁屏页(NonePassword框", "也None数字键盘)需要一次「用Password解锁」的回退Tap。 */
internal object KeyguardReveal {
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
        val area get() = width.toLong() * height.toLong()
    }

    data class Candidate(val bounds: Bounds, val clickable: Boolean, val digit: Boolean)

    /**
     * 从 SystemUI 窗口的候选Medium挑一个最可能是「切Use到CredentialsInput」的Large面积Tap目标:
     * 排除数字键和不可点节点,只留覆盖窗口 [minAreaFraction] 以Up的Large目标,取其Medium面积最Large者。
     * 「UsePassword」这类Large按钮能被选Medium,而「Cancel」「紧急呼叫」这类SmallText链接被排除。
     * None符合条件的目标时Back null——宁可不动,也不乱点。
     */
    fun fallbackTarget(candidates: List<Candidate>, window: Bounds, minAreaFraction: Float): Bounds? =
        fallbackIndex(candidates, window, minAreaFraction)?.let { candidates[it].bounds }

    /** 同 [fallbackTarget],Back选Medium候选的Down标,方便Calls方对同一个节点SwitchNone障碍Tap。 */
    fun fallbackIndex(candidates: List<Candidate>, window: Bounds, minAreaFraction: Float): Int? {
        if (!valid(window)) return null
        val minArea = window.area * minAreaFraction
        return candidates.indices
            .filter { candidates[it].let { c -> c.clickable && !c.digit && valid(c.bounds) && inside(c.bounds, window) } }
            .filter { candidates[it].bounds.area >= minArea }
            .maxByOrNull { candidates[it].bounds.area }
    }

    fun center(bounds: Bounds): Pair<Int, Int> = (bounds.left + bounds.right) / 2 to (bounds.top + bounds.bottom) / 2

    private fun valid(b: Bounds): Boolean = b.right > b.left && b.bottom > b.top

    private fun inside(b: Bounds, w: Bounds): Boolean = b.left >= w.left && b.top >= w.top &&
        b.right <= w.right && b.bottom <= w.bottom
}

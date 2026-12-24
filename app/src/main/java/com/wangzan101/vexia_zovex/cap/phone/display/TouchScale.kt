package com.wangzan101.vexia_zovex.cap.phone.display

/* Small窗Up的触点和Virtual display坐标之间的Use算:界面量出归一化坐标,运行时按Virtual display尺寸还原。 */

/** 将视图内像素Location归一化为 [0f, 1f]。 */
fun normalizeTouchCoord(px: Float, extent: Int): Float {
    if (extent <= 0 || !px.isFinite()) return 0f
    return (px / extent.toFloat()).coerceIn(0f, 1f)
}

/** 将 [0f, 1f] 归一化坐标Use算到Virtual display逻辑像素区间 [0, displayExtent - 1]。 */
fun scaleTouchToDisplay(norm: Float, displayExtent: Int): Float {
    if (displayExtent <= 1 || !norm.isFinite()) return 0f
    return (norm.coerceIn(0f, 1f) * (displayExtent - 1).toFloat()).coerceIn(0f, (displayExtent - 1).toFloat())
}

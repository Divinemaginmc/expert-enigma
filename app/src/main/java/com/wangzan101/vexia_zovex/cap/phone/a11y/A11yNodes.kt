package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.view.accessibility.AccessibilityNodeInfo

// None障碍节点树的遍历:每处的Up限各自传入。序列是惰性的,找到就停,不会多取父节点or子节点。

/** 往Up的祖先(不含自己),由近到远,最多 [max] 个;到根就停。 */
internal fun AccessibilityNodeInfo.ancestors(max: Int): Sequence<AccessibilityNodeInfo> =
    generateSequence(parent) { it.parent }.take(max)

/** 自己,再往Up最多 [maxUp] 层祖先。 */
internal fun AccessibilityNodeInfo.selfAndAncestors(maxUp: Int): Sequence<AccessibilityNodeInfo> =
    generateSequence(this) { it.parent }.take(maxUp + 1)

/** 自己和Down面的节点,按层次(广度优先),最多走 [max] 个。 */
internal fun AccessibilityNodeInfo.breadthFirst(max: Int): Sequence<AccessibilityNodeInfo> = sequence {
    val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(this@breadthFirst) }
    var visited = 0
    while (queue.isNotEmpty() && visited++ < max) {
        val n = queue.removeFirst()
        yield(n)
        for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
    }
}

package com.wangzan101.vexia_zovex.core.screen.uistate

/** 一块屏Previous matchNone障碍窗口。根节点读不到时仍保留窗口,让Model知道有遮挡or加载Medium的界面。 */
data class UiWindowTree(
    val id: Int,
    val type: String,
    val layer: Int,
    val title: String?,
    val packageName: String?,
    val active: Boolean,
    val focused: Boolean,
    val nodes: List<UiTreeNode>,
)

/** 可见None障碍节点;只有能从this screen的元素表解析的节点才带 [ref]。 */
data class UiTreeNode(
    val role: String,
    val bounds: List<Int>,
    val ref: String? = null,
    val text: String? = null,
    val description: String? = null,
    val hintText: String? = null,
    val resourceId: String? = null,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val focused: Boolean = false,
    val secret: Boolean = false,
    /** 看Up去是滚轮Choose器(一格一格转的Time", "Date", "地区……):用转滚轮的Tools一次转到Value。 */
    val wheel: Boolean = false,
    /** 只能Long-pressing的节点(按住才出Menu的列表行)。 */
    val longClickable: Boolean = false,
    val children: List<UiTreeNode> = emptyList(),
) {
    /** 稳定编号只替Change modelAddress;节点本身与 Android 端的Quoted表不动。 */
    fun withRefs(refs: Map<String, String>): UiTreeNode = copy(
        ref = ref?.let { refs[it] ?: it },
        children = children.map { it.withRefs(refs) },
    )
}

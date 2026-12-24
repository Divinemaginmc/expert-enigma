package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.view.accessibility.AccessibilityNodeInfo
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.EDITOR_NOT_VISIBLE
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.FOCUS_WAIT_MS
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.NO_FOCUS
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.QUIET_MS
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.SAME_FIELD_SIZE
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.SEARCH_WORDS
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Field
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.FieldShape
import com.wangzan101.vexia_zovex.core.screen.uistate.RELOCATE_MAX_SHIFT
import com.wangzan101.vexia_zovex.core.screen.uistate.Relocation
import com.wangzan101.vexia_zovex.core.screen.uistate.nudged
import com.wangzan101.vexia_zovex.core.screen.uistate.relocate
import kotlin.math.min

// 编号解析与找Input框:把Fast照里的编号解析回节点,找要Input的框", "拿着Input焦点的框。都是 [AndroidScreen] Up的Extensions,和它同Package。

/**
 * 把编号解析成可Actions的节点;经过重定位时第二个Value是找回的元素Now的Name,否则为 null。
 * 最NewFast照里的节点还在且没变就直接用;Fast照过期or节点变了,按原元素特征在Current界面里找唯一对应者。
 */
internal fun AndroidScreen.resolve(ref: String, snapshotId: String): Pair<AccessibilityNodeInfo, String?>? {
    val (entry, snapshot) = when (val l = ids.lookup(ref, snapshotId)) {
        is NodeIds.Lookup.Unknown -> return null
        is NodeIds.Lookup.Current -> {
            if (unchanged(l.entry)) return l.entry.node to null
            if (moved(l.entry)) return l.entry.node to null
            l.entry to l.snapshot
        }
        is NodeIds.Lookup.Old -> l.entry to l.snapshot
    }
    val now = read()
    return when (val r = relocate(entry.locator, snapshot.locators, now.entries.map { it.locator }, min(screenWidth, screenHeight))) {
        is Relocation.Found -> now.entries[r.index].let { it.node to it.element.name }
        else -> null
    }
}

/** 节点还在,且类型", "Name", "资源 ID", "Location都和Fast照时一样(列表复用后同一个节点可能Use了Content)。 */
internal fun AndroidScreen.unchanged(entry: NodeEntry): Boolean {
    val n = entry.node
    if (!n.refresh()) return false
    val now = ScreenReader.locatorOf(n, screenWidth, screenHeight) ?: return false
    return now == entry.locator.copy(context = null)
}

/** NoneName的控件还是原来那个节点,只是挪了一Small段(见 [nudged])。 */
private fun AndroidScreen.moved(entry: NodeEntry): Boolean {
    val n = entry.node
    if (!n.refresh()) return false
    val now = ScreenReader.locatorOf(n, screenWidth, screenHeight) ?: return false
    return nudged(entry.locator, now, min(screenWidth, screenHeight))
}


/**
 * 找要Input的框。给了编号:元素本身or它里面的Input框;都不是", "而它看Up去是Input入口(首页那条「假Search框」:
 * 可点", "不是按钮", "带Notes语orName像Search)时先点它,点OK且出现了一个点之前None的", "拿着焦点的Input框,才用那个框。
 * 没给编号:Current拿着Input焦点的框。
 */
internal suspend fun AndroidScreen.findField(ref: String?, snapshotId: String?, tapToFocus: Boolean = true): Field {
    if (ref != null && snapshotId != null) {
        val (node, relocatedTo) = resolve(ref, snapshotId) ?: return Field.Missing("ref_expired")
        val editable = if (ScreenReader.canSetText(node)) node
            else descendant(node) { ScreenReader.canSetText(it) && visibleInputTarget(it) }
        if (editable != null) {
            if (!editable.refresh() || !visibleInputTarget(editable)) return Field.Missing(EDITOR_NOT_VISIBLE)
            return Field.Found(editable, relocatedTo = relocatedTo)
        }
        if (!tapToFocus || !looksLikeInputEntry(node)) return Field.Missing("not_editable")
        val focusedBefore = focusedEditable()
        val clock = eventClock()
        clock.mark()
        val clicked = click(node).also { if (it) clock.awaitQuiet(QUIET_MS, FOCUS_WAIT_MS) }
        val now = focusedField()
        return when {
            clicked && now is Field.Found && now.node != focusedBefore ->
                Field.Found(now.node, tapped = true, relocatedTo = relocatedTo)
            clicked && now is Field.Missing && now.reason == EDITOR_NOT_VISIBLE -> now
            else -> Field.Missing("not_editable")
        }
    }
    return focusedField()
}


internal fun AndroidScreen.sameField(a: FieldShape, n: AccessibilityNodeInfo): Boolean {
    val b = FieldShape.of(n)
    if (a.pkg != b.pkg || a.windowId != b.windowId || a.cls != b.cls || a.rid != b.rid) return false
    // LargeSmall要几乎一样;LocationAllow整页挪动一点(Input时页面常会Move up),和编号找回用同一个Up限
    val short = min(screenWidth, screenHeight)
    val sizeTol = short * SAME_FIELD_SIZE
    val moveTol = short * RELOCATE_MAX_SHIFT
    return kotlin.math.abs(a.rect.width() - b.rect.width()) <= sizeTol && kotlin.math.abs(a.rect.height() - b.rect.height()) <= sizeTol &&
        kotlin.math.hypot((a.rect.centerX() - b.rect.centerX()).toDouble(), (a.rect.centerY() - b.rect.centerY()).toDouble()) <= moveTol
}

/** 像Input入口:可点,不是按钮类,且带Notes语orName像Search。 */
internal fun AndroidScreen.looksLikeInputEntry(n: AccessibilityNodeInfo): Boolean {
    val target = ancestorOrSelf(n) { it.isClickable } ?: return false
    val cls = target.className?.toString().orEmpty()
    if (cls.endsWith("Button")) return false
    if (ScreenReader.placeholderOf(n) != null || !n.hintText.isNullOrBlank()) return true
    val name = ScreenReader.ownLabel(n) ?: ScreenReader.ownLabel(target) ?: return false
    return SEARCH_WORDS.any { name.contains(it, ignoreCase = true) }
}

/**
 * 这块屏Up有东西拿着Input焦点(哪怕不是树里的Input框,比如 App 自己画的界面整块拿着焦点),or弹着Input法。
 * 都None时Press keyNone框可去:树里看不到的Input框也只有拿着焦点才收得到Paste。
 */
internal fun AndroidScreen.somethingHoldsInputFocus(): Boolean =
    textInput.imeBounds() != null || focusedInput() != null

internal fun AndroidScreen.focusedInput(): AccessibilityNodeInfo? {
    val content = ScreenReader.contentWindows(windows())
    val focusedWindow = content.firstOrNull { it.isFocused }
    if (focusedWindow != null) return focusedWindow.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
    return content.firstNotNullOfOrNull { it.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
}

internal fun AndroidScreen.visibleInputTarget(node: AccessibilityNodeInfo): Boolean =
    node.isEnabled && ScreenReader.locatorOf(node, screenWidth, screenHeight) != null

/** Keep a known hidden native editor distinct from a custom editor absent from the tree. */
internal fun AndroidScreen.focusedField(): Field {
    val focus = focusedInput() ?: return Field.Missing(NO_FOCUS)
    val editor = if (ScreenReader.canSetText(focus)) focus
        else descendant(focus) { it.isFocused && ScreenReader.canSetText(it) } ?: return Field.Missing(NO_FOCUS)
    return if (editor.refresh() && visibleInputTarget(editor)) Field.Found(editor) else Field.Missing(EDITOR_NOT_VISIBLE)
}

internal fun AndroidScreen.focusedEditable(): AccessibilityNodeInfo? = (focusedField() as? Field.Found)?.node

internal fun AndroidScreen.blockedFocusedEditor(): Boolean = (focusedField() as? Field.Missing)?.reason == EDITOR_NOT_VISIBLE

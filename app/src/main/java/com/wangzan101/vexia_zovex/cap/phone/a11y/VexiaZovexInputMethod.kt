package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.accessibilityservice.InputMethod
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private const val MAX_FOCUS_ANCESTORS = 80

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class VexiaZovexInputMethod(private val service: ScreenAccessibility) : InputMethod(service) {
    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        if (service.inputMethod !== this || ScreenAccessibility.instance.value !== service) return
        service.editorState.finish()
        val pkg = attribute.packageName?.takeIf { it.isNotBlank() } ?: return
        if (attribute.inputType == InputType.TYPE_NULL) return
        if (service.inputBlocked(pkg)) return
        val connection = currentInputConnection ?: return
        // IMMS onStartInput 可能早于 AMS Refresh windowsOnAllDisplays;
        // 先在主线程 O(1) 保留待绑定会话,避免误丢有效Connectionor主线程跨Package遍历,Input前在 IO 线程Realtime核实唯一归属后再绑定。
        service.editorState.startPending(pkg, attribute.inputType, object : EditorConnection {
            override fun surrounding(): EditorText? {
                val value = connection.getSurroundingText(SURROUNDING_LIMIT, SURROUNDING_LIMIT, 0) ?: return null
                return EditorText(value.text.toString(), value.offset, value.selectionStart, value.selectionEnd)
            }

            override fun select(length: Int) = connection.setSelection(0, length)
            override fun selectAll() = connection.performContextMenuAction(android.R.id.selectAll)
            override fun commit(text: String) = connection.commitText(text, 1, null)
        }, attribute.fieldId)
    }

    override fun onFinishInput() {
        if (service.inputMethod === this) service.editorState.finish()
    }
}

internal fun ScreenAccessibility.inputBlocked(pkg: String?): Boolean {
    val app = application as? com.wangzan101.vexia_zovex.VexiaZovexApp
    return shouldBlockInputPackage(
        pkg = pkg,
        ownPackage = app?.packageName,
        sensitiveUi = app?.appAccess?.sensitiveUi == true,
        denied = app?.appAccess?.current()?.denial(pkg) != null,
    )
}

internal fun ScreenAccessibility.matchesFieldId(fieldId: Int, owner: A11yInputEditorKey): Boolean {
    // 有资源 ID 的原生框还要和 EditorInfo 对Up。WebView 的虚拟子节点常常None自己的资源 ID or fieldId=-1。
    if (fieldId <= 0 || owner.resourceId == null) return true
    val name = runCatching {
        packageManager.getResourcesForApplication(owner.packageName).getResourceName(fieldId)
    }.getOrNull()
    return name == owner.resourceId
}

/**
 * WebView / Chromium 场景Down容器节点可能触发 TYPE_VIEW_FOCUSED,但其虚拟子Edit框仍保持焦点。
 * 仅当事件源是非可Edit祖先容器且Current绑定的子Edit框经 refresh 仍保持聚焦时,才保留现有会话。
 */
internal fun isContainerKeepingFocusedOwner(source: AccessibilityNodeInfo?, ownerNode: Any): Boolean {
    if (source == null || source == ownerNode) return false
    val owner = ownerNode as? AccessibilityNodeInfo ?: return false
    if (ScreenReader.canSetText(source)) return false
    return runCatching {
        owner.refresh() && owner.isFocused && owner.ancestors(MAX_FOCUS_ANCESTORS).any { it == source }
    }.getOrDefault(false)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun AccessibilityNodeInfo.editorKey(displayId: Int): A11yInputEditorKey? {
    val pkg = packageName?.toString() ?: return null
    if (!isVisibleToUser || !isEnabled || !isFocused) return null
    return A11yInputEditorKey(
        displayId, windowId, pkg, this, uniqueId, viewIdResourceName, className?.toString(),
        secret = isPassword || passwordInput(inputType),
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun resolveWindowEditor(
    root: AccessibilityNodeInfo,
    displayId: Int,
    windowId: Int,
    targetPackage: String,
): A11yInputEditorKey? {
    val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
    if (!focus.refresh() || focus.windowId != windowId || focus.packageName?.toString() != targetPackage) return null
    val resolved = resolveFocusedEditorNode(
        root = focus,
        isFocused = { it.isFocused },
        isEditable = { ScreenReader.canSetText(it) },
        isVisible = { it.isVisibleToUser },
        isEnabled = { it.isEnabled },
        isInWindow = { it.windowId == windowId && it.packageName?.toString() == targetPackage },
        childrenOf = { node ->
            buildList(node.childCount.coerceAtLeast(0)) {
                for (i in 0 until node.childCount) node.getChild(i)?.let(::add)
            }
        },
    ) ?: return null
    if (resolved !== focus) {
        if (!resolved.refresh() || resolved.windowId != windowId ||
            resolved.packageName?.toString() != targetPackage || !ScreenReader.canSetText(resolved)
        ) return null
    }
    return resolved.editorKey(displayId)
}

/**
 * EditorInfo None窗口和屏号。Android 14+ Virtual display带 OWN_FOCUS | STEAL_TOP_FOCUS_DISABLED 时,
 * 主屏和Virtual display会同时存在 isFocused 窗口且全局 findFocus 留在主屏。
 * 这里逐屏检查All焦点窗口并按 [targetPackage] 解析唯一归属,同Package在多屏同时获焦or存在不可读焦点Apply窗口时 fail-closed。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun ScreenAccessibility.inputFocus(targetPackage: String): A11yInputEditorKey? {
    if (targetPackage.isBlank()) return null
    val windows = windowsOnAllDisplays
    val focused = mutableListOf<FocusedWindowSnapshot>()
    for (i in 0 until windows.size()) {
        val displayId = windows.keyAt(i)
        for (window in windows.valueAt(i)) {
            if (!window.isFocused) continue
            val isApp = window.type == AccessibilityWindowInfo.TYPE_APPLICATION
            val root = window.root
            val rootPkg = root?.packageName?.toString()
            val editor = if (isApp && root != null && rootPkg == targetPackage && window.displayId == displayId) {
                resolveWindowEditor(root, displayId, window.id, targetPackage)
            } else null
            focused += FocusedWindowSnapshot(
                displayId = displayId,
                windowDisplayId = window.displayId,
                windowId = window.id,
                isApplication = isApp,
                rootPackageName = rootPkg,
                editor = editor,
            )
        }
    }
    return resolveUniqueFocusedEditor(targetPackage, focused)
}

/** 任务侧独立指定目标。Server重连", "Hand backUser", "目标屏销毁or任一焦点变化时旧Connection失效。 */
internal fun AndroidScreen.inputEditor(node: AccessibilityNodeInfo): A11yInputMethodState.Editor? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    val service = ScreenAccessibility.instance.value ?: return null
    val displayAtStart = display.current ?: return null
    val target = runCatching { node.editorKey(displayAtStart.displayId) }.getOrNull() ?: return null
    return service.editorState.editor(
        target = target,
        observe = {
            if (ScreenAccessibility.instance.value !== service || service.inputMethod == null || display.current !== displayAtStart ||
                handedOver() || service.inputBlocked(target.packageName) || appAccess.current().denial(target.packageName) != null ||
                !node.refresh() || node.editorKey(displayId) != target ||
                !Rect().also(node::getBoundsInScreen).intersect(0, 0, screenWidth, screenHeight)
            ) null else service.inputFocus(target.packageName)
        },
        verifyFieldId = { fieldId, owner -> service.matchesFieldId(fieldId, owner) },
    )
}

/**
 * 在存在待绑定会话(IMMS 已回调但 AMS 尚未Refresh windowsOnAllDisplays)or刚触发聚焦时短等 AMS 追平,
 * 仍需Pass完整唯一焦点与 fieldId 核实后才会绑定;冲突or失焦时保持 fail-closed。
 */
internal suspend fun AndroidScreen.awaitInputEditor(
    node: AccessibilityNodeInfo,
    waitForStart: Boolean = false,
): A11yInputMethodState.Editor? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    inputEditor(node)?.let { return it }
    val service = ScreenAccessibility.instance.value ?: return null
    val pkg = node.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return null
    if (!waitForStart && !service.editorState.hasPendingFor(pkg)) return null
    val deadline = SystemClock.uptimeMillis() + AndroidScreen.INPUT_BIND_WAIT_MS
    while (SystemClock.uptimeMillis() < deadline) {
        currentCoroutineContext().ensureActive()
        if (!waitForStart && !service.editorState.hasPendingFor(pkg)) break
        delay(AndroidScreen.INPUT_BIND_POLL_MS)
        if (!node.refresh() || !node.isFocused) return null
        inputEditor(node)?.let { return it }
    }
    return null
}

internal val AccessibilityNodeInfo.secretEditor: Boolean
    get() = isPassword || passwordInput(inputType) ||
        (isFocused && ScreenAccessibility.instance.value?.editorState?.protects(this, packageName?.toString()) == true)

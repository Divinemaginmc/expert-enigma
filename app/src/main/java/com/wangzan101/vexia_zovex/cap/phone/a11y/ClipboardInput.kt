package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.PASTE_WAIT_MS
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.POLL_MS
import com.wangzan101.vexia_zovex.cap.phone.a11y.AndroidScreen.Companion.WEB_VIEW
import com.wangzan101.vexia_zovex.cap.phone.shell.AsciiTextKeys
import com.wangzan101.vexia_zovex.cap.phone.shell.ShellService

// 写字进Input框:直接 SET_TEXT,or选Medium原Content后经ClipboardPaste。都是 [AndroidScreen] Up的Extensions,和它同Package。

/**
 * Web里的Edit区(contenteditable)只认真实Input:SET_TEXT 只Change了WebUp的字,Edit器收不到 input 事件,
 * App 会当作没Input(「Done」不亮", "退出不Save)。这类Input框Switch选Medium原Content再Pasteor按Delete键。
 */
internal fun AndroidScreen.inWebView(node: AccessibilityNodeInfo) = ancestorOrSelf(node) { it.className == WEB_VIEW } != null

/**
 * 选Medium原Content后Paste(or按Delete键Clear)。Back null 表示Clipboard不能安全Use,NoneChange动任何Text;
 * 其余结果用 [AsciiTextKeys] 三态表示。ChooseError时不发DeleteorPaste,避免只删一个字符or在光标处Insert。
 */
internal fun AndroidScreen.inputText(node: AccessibilityNodeInfo, text: String): Int? {
    if (!node.refresh() || !visibleInputTarget(node)) return AsciiTextKeys.NOT_SENT
    val secret = node.secretEditor
    if (secret && text.isNotEmpty()) return AsciiTextKeys.NOT_SENT
    // ClearPassword框只需要选区长度,不取出Password字符串。
    val before = if (secret) null else node.text?.toString().orEmpty()
    val length = before?.length ?: (node.text?.length ?: 0)
    fun selectAll(): Boolean {
        if (!node.refresh() || !visibleInputTarget(node) || node.secretEditor != secret) return false
        if (secret && (node.text?.length ?: 0) != length) return false
        if (!secret && node.text?.toString().orEmpty() != before) return false
        if (length == 0) return true
        val range = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, length)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, range)
    }
    if (text.isEmpty()) {
        if (length == 0) return AsciiTextKeys.DISPATCHED
        if (!selectAll()) return AsciiTextKeys.NOT_SENT
        if (!node.refresh() || !visibleInputTarget(node)) return AsciiTextKeys.NOT_SENT
        return if (injectKey(KeyEvent.KEYCODE_DEL)) AsciiTextKeys.DISPATCHED else AsciiTextKeys.UNCONFIRMED
    }
    return withClipboardText(text) {
        if (!selectAll()) return@withClipboardText AsciiTextKeys.NOT_SENT
        if (!node.refresh() || !visibleInputTarget(node)) return@withClipboardText AsciiTextKeys.NOT_SENT
        // Standard动作Back false 时也可能已经产Worked果;按不Confirm处理,不补发Fast捷键。
        if (!node.performAction(AccessibilityNodeInfo.ACTION_PASTE)) return@withClipboardText AsciiTextKeys.UNCONFIRMED
        // App 是异步去读Clipboard的:等字变了再还原,最多等一会儿
        val deadline = SystemClock.uptimeMillis() + PASTE_WAIT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            if (node.refresh() && node.text?.toString().orEmpty() != before) break
            Thread.sleep(POLL_MS)
        }
        AsciiTextKeys.DISPATCHED
    }
}

/** 持有全局Clipboard锁同步执行;Settings后不论结果都尽量留底,只有确认RestoreDone才Clear持有Mark和加密留底。 */
internal fun AndroidScreen.withClipboardText(text: String, action: () -> Int): Int? {
    clipLock.lock()
    try {
        clipHeld(true)
        val set = runCatching { shell.setClipText(text) }.getOrDefault(ShellService.CLIP_FAILED)
        runCatching { shell.savedClipText() }.getOrNull()?.let { clipSaved(it, text) }
        if (set != ShellService.CLIP_SET) return null
        return action()
    } finally {
        val restored = runCatching { shell.restoreClip() }.getOrDefault(false)
        try {
            if (restored) clipHeld(false)
        } finally {
            clipLock.unlock()
        }
    }
}

internal fun AndroidScreen.setText(node: AccessibilityNodeInfo, text: String): Boolean {
    if (!node.refresh() || !visibleInputTarget(node)) return false
    val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
    return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
}

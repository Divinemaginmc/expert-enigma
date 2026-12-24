package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.text.InputType
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement

/** node 用 AccessibilityNodeInfo 的节点身份比较。同一窗口的两个虚拟节点可能同类", "同Location", "都None资源 ID。 */
internal data class A11yInputEditorKey(
    val displayId: Int,
    val windowId: Int,
    val packageName: String,
    val node: Any,
    val uniqueId: String? = null,
    val resourceId: String? = null,
    val className: String? = null,
    val secret: Boolean = false,
)

/** 各屏Current拿到焦点的窗口Fast照,用于多屏独立焦点Down的None歧义归属解析。 */
internal data class FocusedWindowSnapshot(
    val displayId: Int,
    val windowDisplayId: Int,
    val windowId: Int,
    val isApplication: Boolean,
    val rootPackageName: String?,
    val editor: A11yInputEditorKey?,
)

/**
 * Android 14+ Virtual display带 OWN_FOCUS | STEAL_TOP_FOCUS_DISABLED 时,主屏与Virtual display会同时存在焦点窗口。
 * 这里按屏独立解析 [targetPackage] 的唯一焦点Apply窗口:
 * - 任一屏元Data不一致(屏号不符),or存在不可读焦点Apply窗口(Package名Unknown,可能属于同一Apply),一律 fail-closed;
 * - 同一Package在多个屏Up同时存在焦点窗口(哪怕其Medium一屏读不到焦点节点),or同屏存在多个相关焦点窗口,一律 fail-closed;
 * - 仅当全Device恰OK有一个屏Up的唯一焦点Apply窗口属于 [targetPackage] 且其焦点Edit器身份一致时Back该键。
 */
internal fun resolveUniqueFocusedEditor(
    targetPackage: String,
    focusedWindows: List<FocusedWindowSnapshot>,
): A11yInputEditorKey? {
    if (targetPackage.isBlank()) return null
    if (focusedWindows.any { it.displayId < 0 || it.windowDisplayId != it.displayId }) return null
    var matched: FocusedWindowSnapshot? = null
    for ((_, onDisplay) in focusedWindows.groupBy { it.displayId }) {
        if (onDisplay.size > 1) {
            if (onDisplay.any { it.rootPackageName == targetPackage || (it.isApplication && it.rootPackageName.isNullOrBlank()) }) {
                return null
            }
            continue
        }
        val window = onDisplay.single()
        if (!window.isApplication) {
            if (window.rootPackageName == targetPackage) return null
            continue
        }
        val pkg = window.rootPackageName
        if (pkg.isNullOrBlank()) return null
        if (pkg != targetPackage) continue
        if (matched != null) return null
        matched = window
    }
    val window = matched ?: return null
    val owner = window.editor ?: return null
    if (owner.displayId != window.displayId || owner.windowId != window.windowId || owner.packageName != targetPackage) {
        return null
    }
    return owner
}

/** 窗口内从 FOCUS_INPUT 容器扫描唯一聚焦可Edit后代的节点Up限。 */
internal const val MAX_FOCUS_SCAN_NODES = 4_096

/**
 * 从窗口的 FOCUS_INPUT 起点解析唯一的焦点Edit节点:
 * - 若起点自身已聚焦且可Edit,直接校核可见/Ready/窗口归属后Back(不扫描子树);
 * - 否则(如 WebView / Chromium 外层容器 FrameLayout / WebView or自绘Edit器容器)广度优先扫描子树,
 *   寻找聚焦且可Edit的后代节点:
 *   - 出现多个匹配or遍历超过 [maxNodes] None法证明唯一性时,一律 fail-closed Back null;
 *   - 恰有唯一匹配时,仅当其可见", "Ready且属于目标窗口时Back该后代(不回落容器);
 *   - None匹配后代时,仅当起点自身聚焦", "可见", "Ready且属于目标窗口(自绘CustomEdit器)才Back起点。
 */
internal fun <T : Any> resolveFocusedEditorNode(
    root: T,
    isFocused: (T) -> Boolean,
    isEditable: (T) -> Boolean,
    isVisible: (T) -> Boolean,
    isEnabled: (T) -> Boolean,
    isInWindow: (T) -> Boolean,
    childrenOf: (T) -> List<T>,
    maxNodes: Int = MAX_FOCUS_SCAN_NODES,
): T? {
    if (isFocused(root) && isEditable(root)) {
        return root.takeIf { isVisible(it) && isEnabled(it) && isInWindow(it) }
    }
    val visited = HashSet<T>().apply { add(root) }
    val queue = ArrayDeque<T>().apply { addAll(childrenOf(root)) }
    var candidate: T? = null
    while (queue.isNotEmpty()) {
        val node = queue.removeFirst()
        if (!visited.add(node)) continue
        if (visited.size > maxNodes) return null
        if (isFocused(node) && isEditable(node)) {
            if (candidate != null) return null
            candidate = node
        }
        for (child in childrenOf(node)) {
            if (child !in visited) queue.add(child)
        }
    }
    if (candidate != null) {
        return candidate.takeIf { isVisible(it) && isEnabled(it) && isInWindow(it) }
    }
    return root.takeIf { isFocused(it) && isVisible(it) && isEnabled(it) && isInWindow(it) }
}

/** onStartInput 入口尽早拦截空Package", "禁用名单Apply与自身敏感页,避免主线程跨Package查询。 */
internal fun shouldBlockInputPackage(
    pkg: String?,
    ownPackage: String?,
    sensitiveUi: Boolean,
    denied: Boolean,
): Boolean {
    if (pkg.isNullOrBlank()) return true
    if (sensitiveUi && pkg == ownPackage) return true
    return denied
}

/**
 * 将Submit后读回的Live transcript合并进Fast照元素:
 * - 非空正文覆盖可能冻结的旧Text并Clear hint Mark;
 * - Clear后(空串)若节点已ShowNotes语则保留Notes语语义,若节点冻结在旧Text但带 placeholder 则RestoreNotes语语义。
 */
internal fun applyCommitReadback(field: UiElement, actual: String): UiElement {
    if (actual.isNotEmpty()) return field.copy(name = actual, hint = false)
    if (field.hint) return field
    val placeholder = field.placeholder?.takeIf { it.isNotEmpty() }
    return if (placeholder != null) field.copy(name = placeholder, hint = true) else field.copy(name = " ", hint = false)
}

/** 明文Show的 VISIBLE_PASSWORD 不算:很多普通Input框只是借它关掉联Think,字本来就Show在屏Up。 */
internal fun passwordInput(type: Int): Boolean {
    val variation = type and InputType.TYPE_MASK_VARIATION
    return when (type and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else -> false
    }
}

/** Up限比 phone_type_text 的最长正文多一个字符。截断", "非零正偏移", "选区越界都不能拿来整框替Useor核对。 */
internal const val SURROUNDING_LIMIT = 10_001

/** BaseInputConnection 未覆写 getSurroundingText 时框架Default回退Back的Unknown偏移Value。 */
internal const val UNKNOWN_OFFSET = -1

internal class EditorText(val text: String, val offset: Int, val start: Int, val end: Int) {
    val unknownOffset get() = offset == UNKNOWN_OFFSET

    fun complete() = (offset == 0 || unknownOffset) &&
        text.length < SURROUNDING_LIMIT && start in 0..text.length && end in 0..text.length

    fun allSelected() = minOf(start, end) == 0 && maxOf(start, end) == text.length
}

internal interface EditorConnection {
    fun surrounding(): EditorText?
    fun select(length: Int)
    fun selectAll()
    fun commit(text: String)
}

/** 每次 start(Package括同框重启)都创建New会话。慢查询不持有Status锁,Allow finish / 断连立即作废旧会话。 */
internal class A11yInputMethodState {
    internal class Session(
        val packageName: String,
        val fieldId: Int,
        val connection: EditorConnection,
        initialOwner: A11yInputEditorKey?,
        initialSecret: Boolean,
    ) {
        @Volatile var owner: A11yInputEditorKey? = initialOwner
            internal set
        @Volatile var secret: Boolean = initialSecret
            internal set
        @Volatile var pendingReadback = false
    }

    @Volatile private var current: Session? = null

    @Synchronized
    fun start(
        pkg: String?,
        inputType: Int,
        observed: A11yInputEditorKey?,
        connection: EditorConnection?,
        fieldId: Int = 0,
    ) {
        current = if (observed == null || observed.displayId < 0 || observed.windowId < 0 ||
            pkg.isNullOrBlank() || observed.packageName != pkg || inputType == InputType.TYPE_NULL || connection == null
        ) null else Session(pkg, fieldId, connection, observed, observed.secret || passwordInput(inputType))
    }

    /**
     * IMMS onStartInput 可能早于 AMS Refresh windowsOnAllDisplays(尤其跨屏首次点选)。
     * 先保留有效Connection与属性,真正Use前再Realtime核实唯一焦点归属与 fieldId 后单次绑定;
     * Password框属性从 onStartInput 刻起即Worked,未Done延迟绑定期间同样受 protects() 保护。
     */
    @Synchronized
    fun startPending(
        pkg: String?,
        inputType: Int,
        connection: EditorConnection?,
        fieldId: Int = 0,
    ) {
        current = if (pkg.isNullOrBlank() || inputType == InputType.TYPE_NULL || connection == null) {
            null
        } else {
            Session(pkg, fieldId, connection, initialOwner = null, initialSecret = passwordInput(inputType))
        }
    }

    @Synchronized
    fun finish() {
        current = null
    }

    fun protects(node: Any, packageName: String? = null): Boolean {
        val session = current ?: return false
        if (!session.secret) return false
        val owner = session.owner
        if (owner != null) return owner.node == node
        return packageName.isNullOrBlank() || packageName == session.packageName
    }

    internal fun activeOwner(): A11yInputEditorKey? = current?.owner

    internal fun hasPendingFor(pkg: String): Boolean {
        val session = current ?: return false
        return session.owner == null && session.packageName == pkg
    }

    internal val hasPendingReadback: Boolean get() = current?.pendingReadback == true

    @Synchronized
    fun focusChanged(
        displayId: Int,
        windowId: Int,
        node: Any?,
        packageName: String? = null,
        containerKeepingOwner: Boolean = false,
    ) {
        val session = current ?: return
        if (displayId < 0) {
            current = null
            return
        }
        val owner = session.owner
        if (owner == null) {
            // 延迟绑定期间不因Wait AMS Refresh的焦点事件or他屏None关Package事件丢弃有效Connection;UnknownPackage按 fail-closed 失效。
            if (packageName.isNullOrBlank()) current = null
            return
        }
        if (displayId != owner.displayId) {
            // 另一块屏Up同PackageorUnknownPackage获焦会引入跨屏歧义,立即失效;None关Package的焦点事件不影响本屏独立焦点会话。
            if (packageName.isNullOrBlank() || packageName == owner.packageName) current = null
            return
        }
        if (windowId != owner.windowId) {
            current = null
            return
        }
        if (node != owner.node && !containerKeepingOwner) current = null
    }

    val active get() = current != null

    fun editor(
        target: A11yInputEditorKey,
        verifyFieldId: (fieldId: Int, owner: A11yInputEditorKey) -> Boolean = { _, _ -> true },
        observe: () -> A11yInputEditorKey?,
    ): Editor? {
        val session = current ?: return null
        val boundOwner = session.owner
        if (boundOwner != null) {
            if (boundOwner != target) return null
            return Editor(session, boundOwner, observe)
        }
        if (target.displayId < 0 || target.windowId < 0 || target.packageName != session.packageName) return null
        val focused = runCatching { observe() }.getOrNull() ?: return null
        if (focused != target) return null
        if (!runCatching { verifyFieldId(session.fieldId, focused) }.getOrDefault(false)) return null
        val owner = synchronized(this) {
            if (current !== session) return@synchronized null
            val existing = session.owner
            if (existing != null) {
                existing.takeIf { it == target }
            } else {
                session.secret = session.secret || focused.secret
                session.owner = focused
                focused
            }
        } ?: return null
        return Editor(session, owner, observe)
    }

    enum class Delivery {
        /** 已Calls commit 且WorksBack。 */
        Sent,
        /** 已进入 commit Calls(or重复Calls同一已尝试过的 Editor),结果不Confirm,不可Retryor回落。 */
        Uncertain,
        /** 未Calls commit,因焦点漂移", "跨屏or会话失效Medium止;Up层必须直接报错未Send。 */
        NotSent,
        /** 未Calls commit,焦点与会话仍有效,因原文UnavailableorSelect all未OK而DiscardNew通道;可安全回落旧通道。 */
        Fallback,
    }

    private sealed interface Surrounding {
        class Ok(val text: EditorText) : Surrounding
        data object Invalid : Surrounding
        data object Unavailable : Surrounding
    }

    /** 一次动作拿到的Connection固定在 start 时,即使同Package同框重New start 也绝不SwitchNewConnection。 */
    inner class Editor(
        private val session: Session,
        private val owner: A11yInputEditorKey,
        private val observe: () -> A11yInputEditorKey?,
    ) {
        val secret get() = session.secret
        private var attempted = false

        private fun valid(): Boolean {
            if (current !== session || session.owner != owner) return false
            val focused = runCatching { observe() }.getOrNull()
            return synchronized(this@A11yInputMethodState) {
                if (current !== session || session.owner != owner) return@synchronized false
                if (focused != owner) current = null
                current === session
            }
        }

        private fun readSurrounding(): Surrounding {
            if (secret) return Surrounding.Unavailable
            if (!valid()) return Surrounding.Invalid
            val result = runCatching { session.connection.surrounding() }.getOrNull()
            if (!valid()) return Surrounding.Invalid
            return if (result != null && result.complete()) Surrounding.Ok(result) else Surrounding.Unavailable
        }

        fun read(): String? = synchronized(session) { (readSurrounding() as? Surrounding.Ok)?.text?.text }

        /** 只给Submit后那次Reading the screen补一次,不在此后的每次Reading the screen里查询User正在Input的Content。 */
        fun readAfterCommit(): String? = synchronized(session) {
            if (!session.pendingReadback) return null
            session.pendingReadback = false
            (readSurrounding() as? Surrounding.Ok)?.text?.text
        }

        /**
         * 严格区分「未Send即Medium止」与「已尝试Submit但结果Unknown」:
         * 只有真正进入 commit Calls后才可能Back Sent / Uncertain;此前任何焦点漂移", "会话失效orSelect allError都绝不Back Uncertain。
         */
        fun replace(text: String): Delivery = synchronized(session) {
            if (attempted) return Delivery.Uncertain
            val connection = session.connection
            if (secret) {
                if (!valid()) return Delivery.NotSent
                // 不查询Password长度orContent。Select all和Submit都发给这次 start 捕获的Connection。
                if (runCatching { connection.selectAll() }.isFailure) {
                    return if (valid()) Delivery.Fallback else Delivery.NotSent
                }
            } else {
                val before = when (val s = readSurrounding()) {
                    is Surrounding.Ok -> s.text
                    Surrounding.Invalid -> return Delivery.NotSent
                    Surrounding.Unavailable -> return Delivery.Fallback
                }
                // offset == -1 时None法假设绝对起点为 0,哪怕看似已Select allor为空框也要走 selectAll 后再复核正文与Select all。
                if (before.unknownOffset || !before.allSelected()) {
                    val selectResult = if (before.unknownOffset) {
                        runCatching { connection.selectAll() }
                    } else {
                        runCatching { connection.select(before.text.length) }
                    }
                    if (selectResult.isFailure) {
                        return if (valid()) Delivery.Fallback else Delivery.NotSent
                    }
                    val selected = when (val s = readSurrounding()) {
                        is Surrounding.Ok -> s.text
                        Surrounding.Invalid -> return Delivery.NotSent
                        Surrounding.Unavailable -> return Delivery.Fallback
                    }
                    if (!selected.allSelected() || before.text != selected.text) {
                        return if (valid()) Delivery.Fallback else Delivery.NotSent
                    }
                }
            }
            if (!valid()) return Delivery.NotSent
            synchronized(this@A11yInputMethodState) {
                if (current !== session || session.owner != owner) return Delivery.NotSent
                attempted = true
                try {
                    connection.commit(text)
                    session.pendingReadback = !secret
                    Delivery.Sent
                } catch (_: Exception) {
                    Delivery.Uncertain
                }
            }
        }
    }
}

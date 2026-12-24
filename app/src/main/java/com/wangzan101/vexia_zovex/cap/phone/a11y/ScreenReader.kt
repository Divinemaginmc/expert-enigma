package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.wangzan101.vexia_zovex.core.cap.phone.WheelMath
import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.screen.uistate.ElementLocator
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import com.wangzan101.vexia_zovex.core.screen.uistate.UiStates
import com.wangzan101.vexia_zovex.core.screen.uistate.UiTreeNode
import com.wangzan101.vexia_zovex.core.screen.uistate.UiWindowTree
import com.wangzan101.vexia_zovex.core.screen.uistate.ambiguousFieldReadback
import com.wangzan101.vexia_zovex.core.screen.uistate.normalize

/**
 * 读一次屏的结果。[hash] 覆盖所有可见节点(含标成「对None障碍不重要」的)的Text", "类型", "Location", "勾选", "
 * Input焦点和光标/选区,用来判断界面变没变:点Input框只Use了焦点也算变了。
 */
internal class ScreenRead(
    val entries: List<NodeEntry>,
    val hash: Long,
    val texts: List<String>,
    val passwordField: Boolean,
    val hasAppWindow: Boolean,
    val topPackage: String?,
    val windows: List<UiWindowTree> = emptyList(),
    /** 有Apply窗口(不管根节点读不读得到)。 */
    val anyAppWindow: Boolean = hasAppWindow,
)

/** 从某块屏的窗口里读出元素列表", "界面指纹和诊断用的Text。 */
internal object ScreenReader {
    private const val MIN_SIZE = 5
    private const val MAX_DEPTH = 80
    private const val AGGREGATE_MAX = 60
    private val defaultFallback: (AccessibilityNodeInfo) -> String? = { ScreenAccessibility.fallbackTextFor(it) }

    // Input法与None障碍浮层不属于被Actions的 App
    private val SKIPPED_TYPES = setOf(
        AccessibilityWindowInfo.TYPE_INPUT_METHOD,
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
        AccessibilityWindowInfo.TYPE_MAGNIFICATION_OVERLAY,
        AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER,
    )

    /** 从Up到Down排OK", "属于界面Content的窗口。 */
    fun contentWindows(windows: List<AccessibilityWindowInfo>): List<AccessibilityWindowInfo> =
        windows.filter { it.type !in SKIPPED_TYPES }.sortedByDescending { it.layer }

    // 最Up面的Apply窗口可能是读不到Content的浮层(弹出Menu", "Input框的选字浮窗等),Skipped它们
    fun topPackage(windows: List<AccessibilityWindowInfo>): String? =
        contentWindows(windows).filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .firstNotNullOfOrNull { it.root?.packageName?.toString() }

    fun read(
        windows: List<AccessibilityWindowInfo>,
        width: Int,
        height: Int,
        fallback: (AccessibilityNodeInfo) -> String? = defaultFallback,
    ): ScreenRead {
        val content = contentWindows(windows)
        val entries = mutableListOf<NodeEntry>()
        val texts = mutableListOf<String>()
        val seen = HashSet<String>()
        var hash = FNV_OFFSET
        var password = false
        var lastLabel: String? = null
        val rect = Rect()

        fun visit(n: AccessibilityNodeInfo, depth: Int, inList: Boolean): List<UiTreeNode> {
            if (depth > MAX_DEPTH) return emptyList()
            val visible = n.isVisibleToUser
            val editable = visible && canSetText(n)
            val secret = visible && n.secretEditor
            var ref: String? = null
            var fallbackText: String? = null
            var clippedBounds = listOf(0, 0, 0, 0)
            if (visible) {
                fallbackText = fallbackTextOf(n, fallback, secret)
                n.getBoundsInScreen(rect)
                hash = mixNode(hash, n, rect, fallbackText, secret)
                if (secret) password = true
                val own = ownLabelWith(n, fallbackText, secret)
                own?.let(texts::add)
                clip(rect, width, height)
                clippedBounds = listOf(normalize(rect.left, width), normalize(rect.top, height),
                    normalize(rect.right, width), normalize(rect.bottom, height))
                val usable = rect.width() >= MIN_SIZE && rect.height() >= MIN_SIZE
                // 只能Long-pressing的(列表里按住才出Menu的一行)也给编号,不然自己没字的行拿不到编号", "Long-pressingNone处Down手;
                // 它没Name也不可点,元素表靠 longClickable 留Down它(ScreenJson),窗口树的节点Up也标出来
                val interactive = n.isClickable || n.isLongClickable || editable || n.isScrollable
                if (usable && (own != null || interactive)) {
                    val label = if (secret) own.orEmpty() else labelOfWith(n, own, fallback)
                    val role = roleOf(n)
                    if (seen.add("$role|$label|${rect.flattenToString()}")) {
                        val id = "@e${entries.size + 1}"
                        ref = id
                        val rid = n.viewIdResourceName
                        val element = UiElement(
                            ref = id, role = role, name = label,
                            centerX = rect.centerX(), centerY = rect.centerY(),
                            bounds = listOf(
                                normalize(rect.left, width), normalize(rect.top, height),
                                normalize(rect.right, width), normalize(rect.bottom, height),
                            ),
                            // Input框总带Up资源 ID:Enter前要靠它认出Search框(Name常常只是Recommended词)
                            resourceId = if (label.isEmpty() || editable) readableResourceId(rid) else null,
                            clickable = n.isClickable, editable = editable, scrollable = n.isScrollable,
                            longClickable = n.isLongClickable,
                            hint = own != null && (secret || showingHint(n, fallbackText)),
                            focused = n.isFocused,
                            secret = secret,
                            placeholder = if (editable) n.hintText?.toString()?.trim()?.ifEmpty { null } else null,
                            // 安卓的Search框控件(SearchView 里的Input框)按类名认
                            searchField = editable && n.className?.toString()?.contains("Search", ignoreCase = true) == true,
                            states = uiStates(n),
                        )
                        val locator = ElementLocator(role, label, rid, rect.centerX(), rect.centerY(), lastLabel, element.hint, inList)
                        entries += NodeEntry(element, locator, n)
                        if (label.isNotEmpty()) lastLabel = label
                    }
                }
            }
            val childrenInList = inList || isList(n)
            val children = buildList {
                for (i in 0 until n.childCount) n.getChild(i)?.let { addAll(visit(it, depth + 1, childrenInList)) }
            }
            if (!visible) return children
            return listOf(UiTreeNode(
                role = roleOf(n), bounds = clippedBounds, ref = ref,
                text = if (secret) null else (n.text?.toString()?.takeUnless { it.isBlank() } ?: fallbackText),
                description = if (secret) null else n.contentDescription?.toString()?.takeUnless { it.isBlank() },
                hintText = n.hintText?.toString()?.takeUnless { it.isBlank() },
                resourceId = n.viewIdResourceName,
                clickable = n.isClickable, editable = editable, scrollable = n.isScrollable,
                longClickable = n.isLongClickable,
                checkable = n.isCheckable, checked = n.isChecked, selected = n.isSelected,
                enabled = n.isEnabled, focused = n.isFocused, secret = secret,
                wheel = isWheel(n),
                children = children,
            ))
        }

        val trees = content.map { w ->
            val root = w.root
            UiWindowTree(
                id = w.id,
                type = when (w.type) {
                    AccessibilityWindowInfo.TYPE_APPLICATION -> "application"
                    AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
                    else -> "other"
                },
                layer = w.layer, title = w.title?.toString(), packageName = root?.packageName?.toString(),
                active = w.isActive, focused = w.isFocused,
                nodes = root?.let { visit(it, 0, false) }.orEmpty(),
            )
        }
        return ScreenRead(
            entries = entries,
            hash = hash,
            texts = texts,
            passwordField = password,
            hasAppWindow = content.any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root != null },
            anyAppWindow = content.any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION },
            topPackage = topPackage(windows),
            windows = trees,
        )
    }

    /** 单个节点Current的特征(不含Context);节点不可见or太Small时为 null。 */
    fun locatorOf(n: AccessibilityNodeInfo, width: Int, height: Int): ElementLocator? {
        if (!n.isVisibleToUser) return null
        val rect = Rect().also { n.getBoundsInScreen(it) }
        clip(rect, width, height)
        if (rect.width() < MIN_SIZE || rect.height() < MIN_SIZE) return null
        val secret = n.secretEditor
        val fallbackText = fallbackTextOf(n, defaultFallback, secret)
        val own = ownLabelWith(n, fallbackText, secret)
        return ElementLocator(
            roleOf(n), if (secret) own.orEmpty() else labelOf(n, own), n.viewIdResourceName, rect.centerX(), rect.centerY(), null,
            hint = own != null && (secret || showingHint(n, fallbackText)), inList = inList(n),
        )
    }

    /**
     * 看Up去是滚轮Choose器:原版的数字滚轮控件,or能滚", "里面是几项在正Medium竖着等距排开的短Value(规则见 [WheelMath.looksLikeWheel],
     * 宁可漏认)。有一项读不出字就不算。
     */
    fun isWheel(n: AccessibilityNodeInfo): Boolean {
        if (n.className?.toString()?.endsWith("NumberPicker") == true) return true
        if (!n.isScrollable || n.childCount !in 3..12) return false
        val box = Rect().also(n::getBoundsInScreen)
        val r = Rect()
        val items = mutableListOf<WheelMath.Item>()
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            if (!c.isVisibleToUser) continue
            val label = ownLabel(c) ?: c.takeIf { it.childCount == 1 }?.getChild(0)?.let(::ownLabel) ?: return false
            c.getBoundsInScreen(r)
            items += WheelMath.Item(label, r.centerX(), r.centerY())
        }
        return WheelMath.looksLikeWheel(items.sortedBy { it.centerY }, box.left, box.right)
    }

    /** 列表类容器:子项会复用,同一Location可能Use成别的条目。 */
    private fun isList(n: AccessibilityNodeInfo): Boolean {
        if (n.collectionInfo != null) return true
        val cls = n.className?.toString() ?: return false
        return cls.endsWith("RecyclerView") || cls.endsWith("ListView") || cls.endsWith("GridView")
    }

    private fun inList(n: AccessibilityNodeInfo): Boolean = n.ancestors(MAX_DEPTH).any(::isList)

    private fun clip(rect: Rect, width: Int, height: Int) {
        if (!rect.intersect(0, 0, width, height)) rect.setEmpty()
    }

    private fun roleOf(n: AccessibilityNodeInfo) = n.className?.toString()?.substringAfterLast('.')?.ifEmpty { null } ?: "View"

    fun labelOf(n: AccessibilityNodeInfo, own: String? = ownLabel(n)) = labelOfWith(n, own, defaultFallback)

    private fun labelOfWith(
        n: AccessibilityNodeInfo,
        own: String?,
        fallback: (AccessibilityNodeInfo) -> String?,
    ) = own ?: if (n.isClickable) descendantLabel(n, fallback) else " "

    /** 只算界面指纹,不建元素表(动作前后比对用)。 */
    fun hash(
        windows: List<AccessibilityWindowInfo>,
        fallback: (AccessibilityNodeInfo) -> String? = defaultFallback,
    ): Long {
        var hash = FNV_OFFSET
        val rect = Rect()
        fun visit(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH) return
            if (n.isVisibleToUser) {
                val secret = n.secretEditor
                val fallbackText = fallbackTextOf(n, fallback, secret)
                n.getBoundsInScreen(rect)
                hash = mixNode(hash, n, rect, fallbackText, secret)
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { visit(it, depth + 1) }
        }
        for (w in contentWindows(windows)) w.root?.let { visit(it, 0) }
        return hash
    }

    /** 判动作效果用的控件Status(和 [hash] 看的同一批)。 */
    @Suppress("DEPRECATION")
    private fun uiStates(n: AccessibilityNodeInfo): Set<String> = buildSet {
        if (n.isChecked) add(UiStates.CHECKED)
        if (n.isSelected) add(UiStates.SELECTED)
        if (!n.isEnabled) add(UiStates.DISABLED)
    }

    /**
     * 把一个可见节点并进界面指纹:类名", "Text", "描述", "屏UpLocation([rect],Calls方刚读OK)和控件Status。
     * Location和Status直接按数Value混进去,不拼字符串;指纹只在同一进程里前后比对,算法变了不影响别处。
     */
    // isChecked 在 API 36 起被三态的 checked 取代;minSdk 29 仍需用它
    @Suppress("DEPRECATION")
    private fun mixNode(
        h0: Long,
        n: AccessibilityNodeInfo,
        rect: Rect,
        fallbackText: String? = null,
        secret: Boolean = n.secretEditor,
    ): Long {
        var h = mix(h0, n.className)
        if (!secret) {
            h = mix(h, fallbackText ?: n.text)
            h = mix(h, n.contentDescription)
        }
        h = mixInt(h, rect.left)
        h = mixInt(h, rect.top)
        h = mixInt(h, rect.right)
        h = mixInt(h, rect.bottom)
        h = mixBool(h, n.isChecked)
        h = mixBool(h, n.isSelected)
        h = mixBool(h, n.isEnabled)
        h = mixBool(h, n.isFocused)
        h = mixInt(h, n.textSelectionStart)
        return mixInt(h, n.textSelectionEnd)
    }

    /** 仅当节点非Password", "未显式处于Notes语态且自身 `text` 与 `contentDescription` 均为空时，才查询事件补盲文本。 */
    internal fun resolveFallbackText(
        text: CharSequence?,
        description: CharSequence?,
        isPassword: Boolean,
        isShowingHintText: Boolean = false,
        fallback: () -> String?,
    ): String? {
        if (isPassword || isShowingHintText) return null
        if (!text.isNullOrBlank() || !description.isNullOrBlank()) return null
        return fallback()?.trim()?.ifEmpty { null }
    }

    internal fun ownLabelFrom(
        text: CharSequence?,
        description: CharSequence?,
        hintText: CharSequence?,
        fallbackText: String?,
    ): String? {
        val own = text?.toString()?.trim()
        if (!own.isNullOrEmpty()) return own
        val desc = description?.toString()?.trim()
        if (!desc.isNullOrEmpty()) return desc
        val fallback = fallbackText?.trim()
        if (!fallback.isNullOrEmpty()) return fallback
        return hintText?.toString()?.trim()?.ifEmpty { null }
    }

    internal fun isShowingHint(
        showingHintFlag: Boolean,
        text: CharSequence?,
        description: CharSequence?,
        hintText: CharSequence?,
        fallbackText: String? = null,
    ): Boolean {
        if (showingHintFlag) return true
        val hint = hintText?.toString()?.trim()
        if (hint.isNullOrEmpty()) return false
        val effective = text?.toString()?.trim()?.ifEmpty { null } ?: fallbackText?.trim()?.ifEmpty { null }
        return if (effective == null) description.isNullOrBlank() else effective == hint
    }

    private fun fallbackTextOf(
        n: AccessibilityNodeInfo,
        fallback: (AccessibilityNodeInfo) -> String?,
        secret: Boolean = n.secretEditor,
    ): String? = resolveFallbackText(n.text, n.contentDescription, secret, n.isShowingHintText) { fallback(n) }

    /** 节点自己的Name:Text(Notes语也算,Input框靠它Speak明Roles),None就用Content描述;两者皆空时再查事件文本补盲。 */
    fun ownLabel(n: AccessibilityNodeInfo): String? {
        val secret = n.secretEditor
        return ownLabelWith(n, fallbackTextOf(n, defaultFallback, secret), secret)
    }

    private fun ownLabelWith(
        n: AccessibilityNodeInfo,
        fallbackText: String?,
        secret: Boolean = n.secretEditor,
    ): String? =
        if (secret) n.hintText?.toString()?.trim()?.ifEmpty { null }
        else ownLabelFrom(n.text, n.contentDescription, n.hintText, fallbackText)

    /**
     * 节点UpShow的是Notes语:系统标了 showingHintText,orNone实际Text", "NameFromNotes语,
     * or报出的Text就是Notes语本身(有的Input框不设那个Mark)。
     */
    private fun showingHint(n: AccessibilityNodeInfo, fallbackText: String? = null): Boolean =
        isShowingHint(n.isShowingHintText, n.text, n.contentDescription, n.hintText, fallbackText)

    /** Input框正在Show的Notes语;没在ShowNotes语时为 null。 */
    fun placeholderOf(n: AccessibilityNodeInfo): String? {
        val fallbackText = fallbackTextOf(n, defaultFallback)
        return if (showingHint(n, fallbackText)) n.text?.toString()?.trim()?.ifEmpty { null } ?: n.hintText?.toString()?.trim() else null
    }

    /** Some accessibility providers expose the action without setting the editable flag. */
    fun canSetText(n: AccessibilityNodeInfo): Boolean =
        n.isEditable || n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }

    /**
     * Input框里User可见的实际Text;Show的是Notes语时为空串,Password框读不出时为 null。
     * [placeholder] 是Input前看到的Notes语:有的Input框Type后不再标「ShowNotes语」,却仍把它当Text报出来,这时也算空。
     * 但要Input的 [typing] 本身就等于Notes语时,没标「ShowNotes语」的同样Text就当作已Input。
     * 读回呈「Notes语 + 空白 + 目标Text」时None法分清标签和User正文,Back null,不删前缀也不触发重写。
     */
    fun fieldText(n: AccessibilityNodeInfo, placeholder: String? = null, typing: String? = null): String? {
        if (n.secretEditor) return null
        if (n.isShowingHintText) return " "
        val raw = n.text?.toString()
        val fallbackText = if (raw.isNullOrBlank()) fallbackTextOf(n, defaultFallback, secret = false) else null
        val text = fallbackText ?: raw ?: return " "
        val shown = text.trim()
        if (typing != null && shown == typing.trim()) return text
        if (showingHint(n, fallbackText) || (placeholder != null && shown == placeholder)) return " "
        if (ambiguousFieldReadback(shown, placeholder, typing)) return null
        return text
    }

    /** 没Name的可点容器用子节点的Text当Name。 */
    private fun descendantLabel(
        n: AccessibilityNodeInfo,
        fallback: (AccessibilityNodeInfo) -> String? = defaultFallback,
    ): String {
        val parts = mutableListOf<String>()
        fun walk(c: AccessibilityNodeInfo, depth: Int) {
            if (depth > 6 || parts.joinToString(" ").length > AGGREGATE_MAX) return
            for (i in 0 until c.childCount) {
                val child = c.getChild(i) ?: continue
                if (!child.isVisibleToUser) continue
                val childSecret = child.secretEditor
                ownLabelWith(child, fallbackTextOf(child, fallback, childSecret), childSecret)?.let { if (it !in parts) parts += it }
                // 可交互的子孙会自己成为一个元素(带自己的Name),不往Down递归:否则外层可点容器会把它整段Text再抢一遍,
                // 同一行变成 FrameLayout/ViewGroup/TextView 三个同名元素
                if (!child.isClickable && !child.isLongClickable && !child.isEditable && !child.isScrollable) {
                    walk(child, depth + 1)
                }
            }
        }
        walk(n, 0)
        val joined = parts.joinToString(" ")
        return if (joined.length > AGGREGATE_MAX) joined.takeWhole(AGGREGATE_MAX) + "…" else joined
    }

    // 每个节点都要判一次,正则只编译一回
    private val ID_WORD = Regex("^[A-Za-z0-9_]{4,}$")
    private val ID_LETTERS = Regex("[A-Za-z]{3}")

    /** `com.x:id/cart_icon` → `cart_icon`;混淆过的短名认不出Roles,不给。 */
    private fun readableResourceId(id: String?): String? {
        val short = id?.substringAfterLast('/') ?: return null
        return short.takeIf { ID_WORD.matches(it) && ID_LETTERS.containsMatchIn(it) }
    }

    private const val FNV_OFFSET = -0x340d631b7bdddcdbL
    private const val FNV_PRIME = 0x100000001b3L

    // 每段之后混一个分隔Value,免得相邻两段的Content挪个Location算出同样的结果
    private fun end(h: Long) = (h xor 0x1f) * FNV_PRIME

    /** Text逐字符混入;null 和空串区分开。 */
    private fun mix(h0: Long, s: CharSequence?): Long {
        if (s == null) return end(h0 * FNV_PRIME) // 等于混入一个 0 字符
        var h = h0
        for (i in 0 until s.length) h = (h xor s[i].code.toLong()) * FNV_PRIME
        return end(h)
    }

    /** 整数按 4 个字节混入。 */
    private fun mixInt(h0: Long, v: Int): Long {
        var h = h0
        for (shift in 0 until 32 step 8) h = (h xor ((v ushr shift) and 0xff).toLong()) * FNV_PRIME
        return end(h)
    }

    private fun mixBool(h: Long, b: Boolean) = end((h xor if (b) 1L else 2L) * FNV_PRIME)
}

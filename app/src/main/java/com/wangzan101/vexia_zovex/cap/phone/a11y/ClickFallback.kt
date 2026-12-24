package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.core.safety.gate.IrreversibleDetector
import com.wangzan101.vexia_zovex.core.screen.uistate.Hant
import kotlin.math.hypot

/**
 * Tap通道兜底的纯逻辑判据:
 * - [mayBeOutward]:按钮Textor资源 ID 像Send", "Submit", "Pay", "Delete", "确认等对外or不可逆动作时不补点第二条通道,宁可只试一次;
 * - [pickTarget]:坐标TapNone反应时,在Package含 (x, y) 的可点目标里挑面积最Small且不超过整屏比例Up限的一个Change走节点Tap。
 */
internal object ClickFallback {
    /** 坐标反查可点节点时,目标面积不超过整屏的这么多,High度不超过屏High的这么多(排除整屏or半屏背景容器)。 */
    const val MAX_AREA_SHARE = 0.35
    const val MAX_HEIGHT_SHARE = 0.50
    private const val MAX_BUTTON_LABEL_LEN = 24

    private val CONFIRM_WORDS = setOf(
        "确认", "Confirm", "Done", "OK", "OK", "Allow", "Approve",
        "ok", "okay", "confirm", "done", "yes", "allow", "agree",
    )
    private val OUTWARD_ID_WORDS = setOf(
        "send", "submit", "pay", "payment", "checkout", "order",
        "delete", "remove", "confirm", "post", "publish", "reply",
    )

    /**
     * 开关类按钮:第二条通道再点一次会把刚Open的Status关回去(收藏", "关注", "点赞", "Mute),
     * or重复发起(Answer", "Dial)。自绘图标只Use颜色时画面差不到 3 格,树也不变,只能靠Name拦。
     */
    private val STATEFUL_CJK = setOf("关注", "订阅", "收藏", "点赞", "喜欢", "Mute", "Answer", "Dial", "Hang up")
    private val STATEFUL_EN = setOf(
        "follow", "following", "unfollow", "like", "liked", "favorite", "favourite",
        "subscribe", "subscribed", "mute", "muted",
    )
    private val ID_SPLIT = Regex("(?=[A-Z])|[/_\\-.:]+")

    /** 点落在Input法窗口 [ime]([l, t, r, b] 像素,NoneInput法为 null)里:触摸会打到键盘的键Up。 */
    fun underKeyboard(ime: List<Int>?, x: Int, y: Int): Boolean =
        ime != null && x >= ime[0] && x < ime[2] && y >= ime[1] && y < ime[3]

    /** 控件的框 [box] 去掉Input法 [ime] 盖住的部分,留最Large的一块;整个被盖住时为 null。都是 [l, t, r, b] 像素。 */
    fun clearOfKeyboard(ime: List<Int>?, box: List<Int>): List<Int>? {
        val (l, t, r, b) = box
        if (ime == null || l >= ime[2] || ime[0] >= r || t >= ime[3] || ime[1] >= b) return box
        return listOf(listOf(l, t, r, ime[1]), listOf(l, ime[3], r, b), listOf(l, t, ime[0], b), listOf(ime[2], t, r, b))
            .filter { it[2] > it[0] && it[3] > it[1] }
            .maxByOrNull { (it[2] - it[0]).toLong() * (it[3] - it[1]) }
    }

    /** Package含一点的可点候选:[item] Calls方对象,[left]/[top]/[right]/[bottom] 为裁剪到屏幕内的像素边界。 */
    data class Candidate<T>(
        val item: T,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val label: String? = null,
        val resourceId: String? = null,
        val scrollable: Boolean = false,
        val webView: Boolean = false,
    ) {
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)
        val area: Long get() = width.toLong() * height
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        fun contains(x: Int, y: Int): Boolean = x in left until right && y in top until bottom
    }

    /**
     * Nameor资源 ID 像Send", "Submit", "支付", "Delete", "确认按钮,or是开关类按钮时Back true,
     * 不Automatic补点第二条通道:宁可这次点不动,也不能把刚Open的Status点回去or重复发起。
     * [clickable] 为 true(Default)时,[label] 和点之前的不可逆判定(IrreversibleDetector 的 elementHit)查的是同一类Name:
     * 点的节点", "它的可点祖先", "候选,没Name的可点容器是子节点的字连起来的。这时不可逆词和那边一样不看总长:
     * 英文按钮常带对象(「Send message to …」),容器的Name常带金额(「立即支付 ¥1,299.00 (含运费…)」)。
     * 传 false 的是点Down那片里不可点的正文,只查 [MAX_BUTTON_LABEL_LEN] 字以内的。
     */
    fun mayBeOutward(label: String?, resourceId: String?, clickable: Boolean = true): Boolean {
        val trimmed = label?.trim().orEmpty()
        val short = trimmed.isNotEmpty() && trimmed.length <= MAX_BUTTON_LABEL_LEN
        if ((short || (clickable && trimmed.isNotEmpty())) && IrreversibleDetector.matchName(trimmed) != null) return true
        // 确认词", "英文开关词整串比,Chinese开关词按Package含比(「点赞(12)」),长段正文里容易出现,都只查短的
        if (short) {
            val norm = Hant.fold(trimmed).filterNot(Char::isWhitespace).lowercase().trimEnd { !it.isLetterOrDigit() }
            if (norm in CONFIRM_WORDS) return true
            if (STATEFUL_CJK.any { it in norm } || norm in STATEFUL_EN) return true
        }
        if (!resourceId.isNullOrBlank()) {
            val tail = resourceId.substringAfterLast('/')
            val words = tail.split(ID_SPLIT).map { it.lowercase() }.filter { it.isNotEmpty() }
            if (words.any { it in OUTWARD_ID_WORDS || it in STATEFUL_EN }) return true
        }
        return false
    }

    /**
     * 从候选里挑出Package含 ([x], [y])", "非Scroll容器", "非 WebView", "非对外动作且尺寸不过Large的最Small可点目标;
     * 面积相同时选Medium心离 ([x], [y]) Recent的。
     */
    fun <T> pickTarget(
        x: Int,
        y: Int,
        screenWidth: Int,
        screenHeight: Int,
        candidates: Iterable<Candidate<T>>,
    ): T? {
        if (screenWidth <= 0 || screenHeight <= 0) return null
        val maxArea = (screenWidth.toLong() * screenHeight * MAX_AREA_SHARE).toLong()
        val maxHeight = (screenHeight * MAX_HEIGHT_SHARE).toInt()
        return candidates
            .filter { c ->
                !c.scrollable && !c.webView &&
                    c.width > 0 && c.height in 1..maxHeight &&
                    c.area in 1..maxArea &&
                    c.contains(x, y) &&
                    !mayBeOutward(c.label, c.resourceId)
            }
            .minWithOrNull(
                compareBy<Candidate<T>> { it.area }
                    .thenBy { hypot((it.centerX - x).toDouble(), (it.centerY - y).toDouble()) }
            )?.item
    }
}

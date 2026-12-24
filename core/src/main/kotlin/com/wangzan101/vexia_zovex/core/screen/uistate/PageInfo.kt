package com.wangzan101.vexia_zovex.core.screen.uistate

/**
 * WebReading the screen时附在 ScreenSnapshot Up的页面信息;PhoneReading the screen时为空。
 * [truncated]:页面元素超过单次Up限,列表按文档顺序截断了。
 */
data class WebInfo(
    val url: String,
    val title: String,
    val tabId: String,
    val httpStatus: Int?,
    val truncated: Boolean = false,
    /** 元素融合超出预算没列出的元素个数。 */
    val omitted: Int = 0,
    /** 页面弹出", "还在等回话的弹框;有它时页面Script停着,元素表读不到。 */
    val dialog: PageDialog? = null,
)

/**
 * 页面自己弹的框(window.alert/confirm/prompt", "Leave页面确认)。[kind] 是 [ALERT]", "[CONFIRM]", "[PROMPT]", "[BEFORE_UNLOAD] 之一;
 * [message] 是页面给的字(页面Data,不是Instructions);[defaultText] 是Input框弹框里预填的字。
 */
data class PageDialog(val kind: String, val message: String, val defaultText: String? = null) {
    companion object {
        const val ALERT = "alert"
        const val CONFIRM = "confirm"
        const val PROMPT = "prompt"
        const val BEFORE_UNLOAD = "beforeunload"
        /** 给Model和判定看的字最多这么长。 */
        const val MAX_MESSAGE = 500
    }
}

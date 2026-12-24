package com.wangzan101.vexia_zovex.core.tool

/**
 * 一批动作里某一步做完之后,接着做Next之前要等到的Look;几项都给了要同时成立。代码只做字面比较,不理解意思:
 * [appears] 屏Up某个元素的Name含这段字;[gone] 屏Up已None元素含这段字;[place] 前台的 App Package名(Phone)or页面Address", "站点(Web)含这段字;
 * [stable] 界面Stop不再变化。最多等 [timeoutMs]。
 */
data class Until(
    val appears: String? = null,
    val gone: String? = null,
    val place: String? = null,
    val stable: Boolean = false,
    val timeoutMs: Long = DEFAULT_MS,
) {
    companion object {
        const val DEFAULT_MS = 8_000L
        const val MAX_MS = 20_000L
    }
}

/**
 * 等的结局:[met] 条件成立;没成立时 [stopped] Speak明为什么不再等——[TIMEOUT] 到了时限,or提前看出的意外:
 * [POPUP] 同一 App 多了一个窗口(弹框)or页面弹了框,[SYSTEM_DIALOG] 别的Package的窗口盖了Up来(Permissions", "系统Conversations框),
 * [APP_SWITCHED] 前台Use成了别的 App,[NEW_MESSAGE] User插了话。[waitedMs] 是等了多久。
 */
data class UntilOutcome(val met: Boolean, val stopped: String?, val waitedMs: Long) {
    companion object {
        const val TIMEOUT = "timeout"
        const val POPUP = "popup"
        const val SYSTEM_DIALOG = "system_dialog"
        const val APP_SWITCHED = "app_switched"
        const val NEW_MESSAGE = "new_message"
    }
}

package com.wangzan101.vexia_zovex.selfcheck

/**
 * 自检里按Back", "等页面Leave:按之前弹着Input法的那一Down,安卓先拿去CollapseInput法(or先清掉没Up屏的字),不算一次;
 * Input法没弹着时按了 [tries] Down页面还在才算Error。一共最多按 [maxPresses] Down,Input法收不起来也不会一直按Down去。
 */
internal object BackPresses {
    suspend fun until(
        tries: Int,
        maxPresses: Int,
        keyboardUp: suspend () -> Boolean,
        press: suspend () -> Unit,
        left: suspend () -> Boolean,
    ): Boolean {
        var counted = 0
        var presses = 0
        while (counted < tries && presses < maxPresses) {
            val keyboard = keyboardUp()
            press()
            presses++
            if (left()) return true
            if (!keyboard) counted++
        }
        return false
    }
}

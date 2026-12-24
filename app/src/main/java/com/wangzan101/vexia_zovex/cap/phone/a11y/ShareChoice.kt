package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.settings.AppAccessStore

/**
 * User主动Share被禁用Apply的屏幕时,浮层Up的三个Choose对应什么:
 * 1 = Allow screen sharing only(以后可以主动Share,AutomaticRead和Actions仍禁止),2 = Remove from blocked(RestoreWorksCalls),0/Other = Cancel sharing。
 * Back是否Resume这次Share;Cancel时不动Permissions。选「Allow仅Share」不会解除禁用,选「Remove from blocked」会清掉独立ShareLicense。
 */
internal fun applyShareChoice(choice: Int, pkg: String, store: AppAccessStore): Boolean = when (choice) {
    1 -> { store.setShareAllowed(pkg, true); true }
    2 -> { store.setBlocked(pkg, false); true }
    else -> false
}

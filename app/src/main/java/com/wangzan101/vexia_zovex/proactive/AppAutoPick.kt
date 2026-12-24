package com.wangzan101.vexia_zovex.proactive

import android.app.Notification
import com.wangzan101.vexia_zovex.core.proactive.NoticeFilter

/**
 * 「Read这些 App」的AutomaticChoose:User还没Change过名单时,Open主动Capabilities先选UpDefault短信 App,之后收到Messages类Notifications的 App 也Automatic加Up,
 * 直到User自己Rename chat单。按安卓的Notifications类别和会话样式认,所有安卓Phone通用,不写品牌", "Package名。
 */
internal object AppAutoPick {
    /** Open主动Capabilities时:User从没Change过", "名单是空的才进入Automatic选,Back先选Up的 App(Default短信 App;None就空);不进入为 null。 */
    fun onEnable(edited: Boolean, current: Set<String>, defaultSms: String?): Set<String>? =
        if (edited || current.isNotEmpty()) null else setOfNotNull(defaultSms?.takeUnless(NoticeFilter::isSelf))

    /** 这条Notifications是不是Messages:安卓的Messages类别(CATEGORY_MESSAGE),or用了会话样式(MessagingStyle)。 */
    fun isMessage(category: String?, template: String?): Boolean =
        category == Notification.CATEGORY_MESSAGE || template == MESSAGING_TEMPLATE

    /** Automatic选着时,这条Notifications的 App 要不要加进名单。 */
    fun adds(auto: Boolean, pkg: String, allowed: Set<String>, message: Boolean): Boolean =
        auto && message && pkg !in allowed && !NoticeFilter.isSelf(pkg)

    /** Notification.EXTRA_TEMPLATE 里会话样式的类名。 */
    private const val MESSAGING_TEMPLATE = "android.app.Notification\$MessagingStyle"
}

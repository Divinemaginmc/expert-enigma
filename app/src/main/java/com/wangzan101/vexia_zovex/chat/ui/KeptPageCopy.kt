package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.cap.web.KeptPageClose
import com.wangzan101.vexia_zovex.i18n.tr

/** 留在Background运行的那一页在界面Up的Speak法:剩多久", "为什么关了。 */
object KeptPageCopy {
    /** 「1 Small时 52 分」「2 Small时」「8 分钟」;不到一分钟按一分钟Speak。 */
    fun duration(ms: Long): String {
        val minutes = ((ms.coerceAtLeast(0) + 59_999) / 60_000).coerceAtLeast(1)
        val h = (minutes / 60).toInt()
        val m = (minutes % 60).toInt()
        return when {
            h == 0 -> tr(R.string.kept_m, m)
            m == 0 -> tr(R.string.kept_h, h)
            else -> tr(R.string.kept_hm, h, m)
        }
    }

    /** 还剩 [ms] Automatic关时的Speak法(拼在「…后Automatic关」里)。 */
    fun closesIn(ms: Long): String = duration(ms)

    /** 关掉的原因;认不出(旧Records", "没Remember)时按「Vexia Zovex 退出了」Speak。 */
    fun reason(wire: String?): String = when (KeptPageClose.of(wire)) {
        KeptPageClose.Expired -> tr(R.string.kept_reason_expired)
        KeptPageClose.Memory -> tr(R.string.kept_reason_memory)
        KeptPageClose.Crashed -> tr(R.string.kept_reason_crashed)
        KeptPageClose.User -> tr(R.string.kept_reason_user)
        KeptPageClose.Replaced -> tr(R.string.kept_reason_replaced)
        KeptPageClose.AppExit, null -> tr(R.string.kept_reason_app_exit)
    }

    /** 那一轮Down面那句:「Background page closed(原因)」;原因还没Remember(刚关", "or Vexia Zovex Medium途退出过)时不Speak原因。 */
    fun closedNote(wire: String?): String = if (KeptPageClose.of(wire) == null) tr(R.string.kept_closed_plain) else tr(R.string.kept_closed_note, reason(wire))
}

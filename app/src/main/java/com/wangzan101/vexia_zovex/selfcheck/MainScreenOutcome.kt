package com.wangzan101.vexia_zovex.selfcheck

import com.wangzan101.vexia_zovex.core.selfcheck.Advice
import com.wangzan101.vexia_zovex.core.selfcheck.CheckOutcome

/**
 * 「主屏不受打扰」的Conclusion。Virtual displayNone自己的焦点(安卓 14 以Down,or系统没给这个标志)时,
 * Press key和Input可能落到主屏,主屏最Up面的任务跟着变是已知的系统限制:照实写出变化的节点,
 * 但按部分Supported报,建议与Virtual display那一项相同;有独立焦点还被动到才算Error。
 */
internal object MainScreenOutcome {
    fun of(changed: List<String>, focusShared: Boolean, who: String): CheckOutcome {
        if (changed.isEmpty()) return CheckOutcome.pass("top task unchanged ($who stayed on top)")
        val detail = "top task changed during: ${changed.joinToString()}"
        return if (focusShared) CheckOutcome.partial("$detail (virtual display has no own focus)", Advice.FocusShared)
        else CheckOutcome.fail(detail, Advice.MainScreenChanged)
    }
}

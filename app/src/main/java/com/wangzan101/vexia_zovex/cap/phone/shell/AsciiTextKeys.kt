package com.wangzan101.vexia_zovex.cap.phone.shell

/** 同步键盘注入的结果和 ASCII 范围;控制字符可能触发Edit器的Other动作,不作为TextInput。 */
internal object AsciiTextKeys {
    const val NOT_SENT = 0
    const val DISPATCHED = 1
    const val UNCONFIRMED = 2

    fun supports(text: String): Boolean = text.length in 1..256 && text.all { it in ' '..'~' }
}

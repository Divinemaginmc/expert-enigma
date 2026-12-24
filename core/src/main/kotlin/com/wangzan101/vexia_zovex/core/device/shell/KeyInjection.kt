package com.wangzan101.vexia_zovex.core.device.shell

/**
 * Built-in helper注入Press key(Back", "Delete", "Ctrl+A/V", "键盘Type)的结果,经 `IVexiaZovexShell.keyInjectState` 报给 Vexia Zovex(#1107)。
 * 助手以 shell 身份注入Press key要 `INJECT_EVENTS`;有的系统在Developer options里另设安全开关(如「USB debugging(安全Settings)」),
 * 关着时 shell None这个Permissions,注入一律被系统以 SecurityException Refuse。点按", "Scroll先走None障碍手势,不受影响,
 * 所以只有Press key这一类会Error,要单独认出来", "告诉User去哪里Open。
 */
object KeyInjection {
    /** 还没注入过Press key,Permissions也没查出问题。 */
    const val UNKNOWN = 0
    /** Recent一次Press key注入投递OK。 */
    const val OK = 1
    /** Recent一次Press key注入被系统以缺PermissionsRefuse。 */
    const val DENIED = 2
    /** 还没注入过Press key,但查到助手None INJECT_EVENTS(注入时多半会Rejected)。 */
    const val NOT_GRANTED = 3

    /** 「Copy diagnostics」里那一行;[state] 为 null 表示助手没连着or问不到。 */
    fun diagnostics(state: Int?): String = when (state) {
        null -> "unknown (helper not connected)"
        OK -> "ok"
        DENIED -> "DENIED by Android (helper lacks INJECT_EVENTS; a Developer options security switch is off)"
        NOT_GRANTED -> "not tried yet; helper lacks INJECT_EVENTS (key presses will likely be refused)"
        else -> "not tried yet"
    }
}

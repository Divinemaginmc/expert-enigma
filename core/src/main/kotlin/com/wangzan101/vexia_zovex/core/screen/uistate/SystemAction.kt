package com.wangzan101.vexia_zovex.core.screen.uistate

/**
 * 经安卓StandardAPI type(intent)做的系统动作:Set alarm", "计时器,Open闹钟列表,Open预填OKNew日程。
 * 由PhoneUp装着的时钟", "日历 App 接手;None App 接时Port报 [SystemActionResult.NOT_SUPPORTED],Model退回去Actions界面。
 */
sealed interface SystemAction {
    /** [days] Weekly重复的日子,按 java.util.Calendar 的写法(1 = 周日 … 7 = 周六),空 = 只响一次。 */
    data class SetAlarm(val hour: Int, val minute: Int, val label: String? = null, val days: List<Int> = emptyList(), val vibrate: Boolean? = null) : SystemAction
    data class SetTimer(val seconds: Int, val label: String? = null) : SystemAction
    data object ShowAlarms : SystemAction
    /** 起止为毫秒Time戳;[allDay] 时只看Date。 */
    data class AddCalendarEvent(
        val title: String, val beginMs: Long, val endMs: Long? = null, val allDay: Boolean = false,
        val location: String? = null, val description: String? = null,
    ) : SystemAction

    /** 交给 App 后不留界面(闹钟", "计时器);其余在 Vexia Zovex 的屏UpOpen那个 App 的页面。 */
    val silent: Boolean get() = this is SetAlarm || this is SetTimer
}

/**
 * 系统动作的结果。[result] Error时原因为 [NOT_SUPPORTED](None App 接这个动作)", "app_in_use_by_user", "launch_failed 等;
 * [handledBy] 接手的 App 的Package名;[nextAlarmBefore] / [nextAlarmAfter] 是动作前后系统报的Next match闹钟(毫秒Time戳,None为 null),
 * [alarmReadable] 为 false 时读不到;[showing]:动作之后 Vexia Zovex 的屏Up开着 [handledBy] 的页面(本该悄悄设OK,App 却开了界面)。
 */
data class SystemActionResult(
    val result: ActionResult,
    val handledBy: String? = null,
    val nextAlarmBefore: Long? = null,
    val nextAlarmAfter: Long? = null,
    val alarmReadable: Boolean = false,
    val showing: Boolean = false,
    /** 批量直写日程OK后，日历提供方逐条Back的事件Address。 */
    val eventUris: List<String> = emptyList(),
) {
    companion object {
        const val NOT_SUPPORTED = "not_supported"
    }
}

package com.wangzan101.vexia_zovex.core.screen.uistate

/**
 * 把滚轮转到一个Value的结果。[reached] 到了;[value] 此刻Show的Value(读不出为 null),[from] From时Show的;[attempts] 做了几次动作
 * (Input", "滚一Down", "拖一Down各算一次);[method] Last用的How-tos:text(直接Input)", "actions(None障碍Scroll)", "drag(拖动);
 * [error] 没到时的原因(ref_expired", "not_a_wheel", "unknown_value", "at_end", "not_moving", "not_reached……),[hint] Port的补充Speak明。
 */
data class WheelOutcome(
    val reached: Boolean,
    val value: String?,
    val from: String?,
    val attempts: Int,
    val method: String,
    val error: String? = null,
    val hint: String? = null,
)

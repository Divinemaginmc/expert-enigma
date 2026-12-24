package com.wangzan101.vexia_zovex.core.cap.phone

/**
 * 一个 App 在任务里实际按哪套节奏Actions:Settings里「Operating pace」的全局档位和按Apply覆盖解析出来的结果
 * (见 [OperatingPace] 与 app Settings里的按Apply列表)。和 App 知识里两态的 [com.wangzan101.vexia_zovex.core.screen.uistate.PlacePace]
 * 分开:知识只Speak「这个 App 限制浏览Fast慢」([AppTempo.CAREFUL]),None「Fast」——FastFromUser的Settings。
 */
enum class AppTempo {
    /** Fast:这个 App 里动作之间不停留", "Type一次写入", "不设屏数Up限。 */
    FAST,
    /** Standard:同一屏停一Small会儿", "Use屏稍长,Type一段一段。 */
    NORMAL,
    /** Human-like/限制浏览Fast慢:停得更久", "按字数读", "Type更慢。 */
    CAREFUL;

    companion object {
        /** App 知识头部的 pace Value(`careful`;不写or认不出为 [NORMAL])。 */
        fun of(value: String?): AppTempo = if (value == "careful") CAREFUL else NORMAL
    }
}

package com.wangzan101.vexia_zovex.settings

/**
 * Accent color(主按钮", "选Medium", "开关", "UserMessages", "链接):DefaultBlue,和深浅色([ThemeMode])任意搭配。
 * 不提供绿", "橙", "红:它们已经表示OK", "需要You", "Error。各色的取Value见 `ui/theme/Colors.kt` 的 `palette`。
 */
enum class ThemeAccent {
    Blue, Indigo, Purple, Pink, Teal, Graphite;

    companion object {
        fun parse(s: String?): ThemeAccent = entries.firstOrNull { it.name == s } ?: Blue
    }
}

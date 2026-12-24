package com.wangzan101.vexia_zovex.settings

/** 界面配色:Follow the system(Default)", "Always light", "Always dark。 */
enum class ThemeMode {
    System, Light, Dark;

    companion object {
        fun parse(s: String?): ThemeMode = entries.firstOrNull { it.name == s } ?: System
    }
}

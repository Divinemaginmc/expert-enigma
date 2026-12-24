package com.wangzan101.vexia_zovex.core.screen.uistate

/**
 * press_key 能按的键:导航和Edit键(投给任务Actions的屏幕),加Up音量", "媒体键([DEVICE],作用于整台Phone:
 * 调音量", "Pause/切Use正在放的音乐;安卓Up由系统AudioServer处理,不需要Open哪个 App)。
 * 电源/休眠/唤醒", "Home", "Recent任务", "Search/助手", "Camera不在表里:它们各有专门的Toolsor会把屏幕交出去。
 * 外壳进程注入Press key时再查一遍同一张表。
 */
object PressKeys {
    /** 音量", "媒体键:整机Worked,不投给某一块屏。 */
    val DEVICE: Map<String, Int> = linkedMapOf(
        "KEYCODE_VOLUME_UP" to 24, "KEYCODE_VOLUME_DOWN" to 25, "KEYCODE_VOLUME_MUTE" to 164,
        "KEYCODE_MEDIA_PLAY_PAUSE" to 85, "KEYCODE_MEDIA_PLAY" to 126, "KEYCODE_MEDIA_PAUSE" to 127,
        "KEYCODE_MEDIA_NEXT" to 87, "KEYCODE_MEDIA_PREVIOUS" to 88, "KEYCODE_MEDIA_STOP" to 86,
    )

    val BY_NAME: Map<String, Int> = linkedMapOf(
        "KEYCODE_DPAD_UP" to 19, "KEYCODE_DPAD_DOWN" to 20, "KEYCODE_DPAD_LEFT" to 21, "KEYCODE_DPAD_RIGHT" to 22,
        "KEYCODE_DPAD_CENTER" to 23, "KEYCODE_ENTER" to 66, "KEYCODE_NUMPAD_ENTER" to 160, "KEYCODE_DEL" to 67,
        "KEYCODE_FORWARD_DEL" to 112, "KEYCODE_TAB" to 61, "KEYCODE_SPACE" to 62, "KEYCODE_ESCAPE" to 111,
        "KEYCODE_PAGE_UP" to 92, "KEYCODE_PAGE_DOWN" to 93, "KEYCODE_MOVE_HOME" to 122, "KEYCODE_MOVE_END" to 123,
        "KEYCODE_BACK" to 4, "KEYCODE_MENU" to 82,
    ) + DEVICE
    private val CODES: Set<Int> = BY_NAME.values.toSet()
    private val DEVICE_CODES: Set<Int> = DEVICE.values.toSet()

    fun isAllowed(keyCode: Int): Boolean = keyCode in CODES

    /** 音量", "媒体键(整机Worked)。 */
    fun isDeviceKey(keyCode: Int): Boolean = keyCode in DEVICE_CODES

    /** Nameor数字;不在表里Back null。 */
    fun resolve(key: String): Int? {
        val k = key.trim()
        val code = k.toIntOrNull() ?: BY_NAME[k] ?: return null
        return code.takeIf(::isAllowed)
    }
}

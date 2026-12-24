package com.wangzan101.vexia_zovex.cap.phone.shell

/**
 * launch_app cold=true 时能不能Until进程。Until进程会连带清掉这个 App 在任何屏Up的Status,
 * 所以只要它在 Vexia Zovex 的屏以外还有任务(哪怕在Background),就不Until,Change为普通启动。
 */
enum class ColdStart {
    RESTART, WARM, IN_USE;

    companion object {
        fun decide(taskDisplays: List<Int>, agentDisplay: Int, visibleOnMain: Boolean): ColdStart = when {
            visibleOnMain -> IN_USE
            taskDisplays.any { it != agentDisplay } -> WARM
            else -> RESTART
        }
    }
}

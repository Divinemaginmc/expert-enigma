package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr

/** 此刻最多能同时ActionsPhone的任务数(Phone座位);[reason] Speak明为什么只能一个(Settings页Show),None限制时为空。 */
data class ParallelLimit(val max: Int, val reason: String?)

/**
 * 任务总数Up限:宽的常量,只防一Down子开太多;同时ActionsPhone的任务数另由Phone座位([ParallelCapability])限制。
 * Low内存Device放得更紧。
 */
object TaskCapacity {
    const val TOTAL = 4
    const val LOW_RAM = 2

    fun max(lowRam: Boolean): Int = if (lowRam) LOW_RAM else TOTAL
}

/**
 * 按DeviceCapabilities决定Phone座位数(同时ActionsPhone的任务数):每块Virtual display要有独立焦点(安卓 14+);Low内存Device只一个;
 * 其余按User设定的Up限,限定在 1–3。
 */
object ParallelCapability {
    const val MIN_SDK = 34
    const val DEFAULT_MAX = 2
    private const val MAX = 3

    fun detect(sdk: Int, lowRam: Boolean, userMax: Int): ParallelLimit = when {
        sdk < MIN_SDK -> ParallelLimit(1, tr(R.string.parallel_needs_14))
        lowRam -> ParallelLimit(1, tr(R.string.parallel_low_ram))
        else -> ParallelLimit(userMax.coerceIn(1, MAX), null)
    }
}

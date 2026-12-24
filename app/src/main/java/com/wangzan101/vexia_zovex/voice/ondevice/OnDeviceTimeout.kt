package com.wangzan101.vexia_zovex.voice.ondevice

import com.wangzan101.vexia_zovex.voice.Wav

/** 本机Speech input的Time预算:一段录音给它Audio时长的 [FACTOR] 倍,至少 [MIN_MS];加载Model另算 [LOAD_TIMEOUT_MS]。 */
object OnDeviceTimeout {
    const val MIN_MS = 30_000L
    const val FACTOR = 3
    const val LOAD_TIMEOUT_MS = 60_000L

    fun budgetMs(samples: Int, rate: Int = Wav.RATE): Long =
        maxOf(MIN_MS, samples.toLong() * 1000L * FACTOR / rate)
}

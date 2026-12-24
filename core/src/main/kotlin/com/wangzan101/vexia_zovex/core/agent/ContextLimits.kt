package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.OutputLimit

/**
 * 一个ModelContext窗口Up的几条线。All按**整份请求**计(系统Notes词 + Tools定义 + Messages,和Providers报的Input token 同一口径),
 * 固定开销不在这里扣,由量的那一边([UsageMeter])算进去,只算一次。触发点只在 [of] 一处算。
 *
 * - [usable]:窗口扣掉给Output的预留。预留就是请求里的ReplyUp限([OutputLimit.of]:Model资料写明的Up限orDefaultValue,
 *   封顶 [OutputLimit.CAP],Small窗口按窗口的四分之一),Input压到 [usable] 以内,加UpReplyUp限也不超过窗口。
 * - [margin]:触发点离 [usable] 的余量(最多 [MARGIN_TOKENS],Small窗口按 [usable] 的四分之一);也是压缩后的回差,
 *   压完至少再长这么多才会再压,不会每步都压。
 * - [trigger]:Current请求超过它就压缩一次。不Low于窗口的 [MIN_TRIGGER_SHARE],不High于 [usable]。
 * - [target]:一次压缩要把整份请求压到它以Down([usable] 的 [AFTER_COMPACTION],且至少比触发点Low一个 [margin])。
 */
class ContextLimits private constructor(
    val window: Int, val usable: Int, val trigger: Int, val margin: Int, val target: Int,
    val minTrigger: Int,
) {
    companion object {
        /** 触发点离Ready窗口留的余量Up限。 */
        const val MARGIN_TOKENS = 13_000
        /** 一次压缩要压到Ready窗口的这个比例以Down。 */
        const val AFTER_COMPACTION = 0.5
        /** 触发点的Down限(占窗口的比例):给了别的触发点也不会Low到一开局就压。 */
        const val MIN_TRIGGER_SHARE = 0.5

        /**
         * [window]:ModelContext长度。[triggerOverride]:By model单独给的触发点(整份请求的 token);限在Down限和 [usable] 之间。
         * [maxOutput]:Model资料写明的ReplyUp限([com.wangzan101.vexia_zovex.core.model.Capabilities.maxOutputTokens]),不知道为 null。
         */
        fun of(window: Int, triggerOverride: Int? = null, maxOutput: Int? = null): ContextLimits {
            val w = window.coerceAtLeast(0)
            val usable = if (w == 0) 0 else w - OutputLimit.of(w, maxOutput)
            val margin = minOf(MARGIN_TOKENS, usable / 4)
            val floor = minOf((w * MIN_TRIGGER_SHARE).toInt(), usable)
            val trigger = (triggerOverride ?: (usable - margin)).coerceIn(floor, usable)
            val target = minOf((usable * AFTER_COMPACTION).toInt(), trigger - margin).coerceAtLeast(0)
            return ContextLimits(w, usable, trigger, margin, target, floor)
        }
    }
}

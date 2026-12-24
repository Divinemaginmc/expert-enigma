package com.wangzan101.vexia_zovex.core.run.record

/**
 * 一个Conversations里各轮合起来用了多少 token,按每轮的运行Small结([RunMetrics])算,口径和「See how it went」顶Up那一行同一个
 * ([RunMetrics.tokens]:主循环每次Reply报的Input加Output)。
 *
 * [missing] 是没算全的轮次:Small结还没写OK", "旧到被清掉了(只留Recent [RunMetricsStore.DEFAULT_KEEP] 份),
 * or有的ReplyProvidersNo usage reported;这时界面写「至少」,不估算。
 */
data class ConversationTokens(val tokens: Long, val turns: Int, val missing: Int) {
    val partial: Boolean get() = missing > 0

    companion object {
        /** 一轮的 token;NoneSmall结", "or一个也没报(全是 0)时为 null,界面不写「0 Token」。 */
        fun turn(m: RunMetrics?, includeSideCalls: Boolean = false): Long? {
            m ?: return null
            val input = m.allInputTokens
            val output = m.allOutputTokens
            val tokens = if (includeSideCalls && input != null && output != null) input + output else m.tokens
            return tokens.takeIf { it > 0 }
        }

        /** [runIds] 是这个Conversations里已经Until的各轮(同一个只算一次);一个数也None时为 null,界面不Show。 */
        fun of(runIds: List<String>, metrics: Map<String, RunMetrics>): ConversationTokens? {
            val ids = runIds.distinct()
            var sum = 0L
            var missing = 0
            for (id in ids) {
                val m = metrics[id]
                if (m == null) { missing++; continue }
                sum += m.tokens
                if (m.callsWithoutUsage > 0) missing++
            }
            if (sum <= 0) return null
            return ConversationTokens(sum, ids.size, missing)
        }
    }
}

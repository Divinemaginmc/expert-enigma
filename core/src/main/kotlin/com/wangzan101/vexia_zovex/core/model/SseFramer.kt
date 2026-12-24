package com.wangzan101.vexia_zovex.core.model

/**
 * SSE 分帧:一行行喂进来,攒Down `data:` 行,遇到空行拼成一件事件交出去;Other字段(event:", "id:", "注释)不看。
 * 流式读和「整份Reply其实是 SSE」两处共用。
 * Data为空白的事件(有的网关用空的 `data:` 行保活)不交出:它Don’t sendContent,各家协议都None空负载的事件,
 * 交给Down游只会被当成坏 JSON 打断整条Reply。
 */
internal class SseFramer {
    private val data = mutableListOf<String>()

    /** 喂一行;这一行Until了一件事件时Back它,否则Back null。 */
    fun feed(line: String): String? = when {
        line.isEmpty() -> flush()
        isData(line) -> { data += payload(line); null }
        else -> null
    }

    /** 交出还没遇到空行的那件事件(流Until时Calls);NoneorData为空白就Back null。 */
    fun flush(): String? {
        if (data.isEmpty()) return null
        val event = data.joinToString("\n")
        data.clear()
        return event.takeIf { it.isNotBlank() }
    }

    companion object {
        /** 这一行在交付Data(`data:` 字段);注释", "event / id / retry 和空行都只是流的框架,Don’t sendContent。 */
        fun isData(line: String): Boolean = line.startsWith("data:")

        /**
         * 这一行带Content:`data:` 且去掉前缀和一个空格后不空。Data为空白的事件只是保活(见类注释),
         * 流式读的停顿看门狗和注释行一样不算它。
         */
        fun carriesData(line: String): Boolean = isData(line) && payload(line).isNotBlank()

        private fun payload(line: String) = line.removePrefix("data:").removePrefix(" ")
    }
}

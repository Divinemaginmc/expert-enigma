package com.wangzan101.vexia_zovex.core.model

import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Calls方每轮只执行第一个Tool calling时(任务主循环里这次请求带着屏幕Tools,其余Calls回 `parallel_tool_call_skipped`):放进协程Context,
 * 适配器在Supported的协议Up请求关掉并行Tool calling,免得Model白写几个不会执行的Calls。
 * Chat Completions", "Responses 发 `parallel_tool_calls: false`,Anthropic 发 `tool_choice.disable_parallel_tool_use`;
 * Gemini None这个开关。只在带Tools的请求Up发。
 * 前台", "个人助理这类把一轮里的Calls都执行的Calls方不放,照旧Allow并行。
 */
internal class SingleToolCall : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<SingleToolCall> {
        suspend fun active(): Boolean = currentCoroutineContext()[Key] != null
    }
}

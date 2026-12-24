package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val PROGRESS_CALL = "task_progress"

internal fun List<Part>.actionCalls(): List<Part.ToolCall> =
    filterIsInstance<Part.ToolCall>().filter { it.name != PROGRESS_CALL }

/** 保留提供方原有的Calls顺序和 ID。误写成Calls的进度走Text块的校验。 */
internal class ReplyCalls(parts: List<Part>, accept: (CompletionPlanBlock.Extracted) -> Boolean) {
    private val calls = parts.filterIsInstance<Part.ToolCall>()
    val actions = parts.actionCalls()
    val action = actions.firstOrNull()
    val isEmpty = calls.isEmpty()

    private val reports = calls.filter { it.name == PROGRESS_CALL }.associate { call ->
        val ok = accept(CompletionPlanBlock.fromCall(call.argsJson))
        call.id to Part.ToolResult(call.id, buildJsonObject {
            put("ok", ok)
            if (!ok) put("error", "invalid_task_progress")
            put("message", Feedback["progress_call_format"])
        }.toString(), isError = !ok)
    }

    fun results(vararg executed: Part.ToolResult): Message {
        // 执行的动作是Allor仅第一个。按Location回填,兼容提供方重复UseCalls编号。
        var actionIndex = 0
        val results = calls.map { call ->
            if (call.name == PROGRESS_CALL) reports.getValue(call.id)
            else executed.getOrNull(actionIndex++) ?: Part.ToolResult(call.id, buildJsonObject {
                put("ok", false)
                put("error", "parallel_tool_call_skipped")
                put("message", Feedback["parallel_call_skipped"])
            }.toString(), isError = true)
        }
        return Message(Role.Tool, results, Author.Vexia Zovex)
    }

    /** Reply被OutputUp限截断:参数可能只写了一半,一个Calls也不执行,每个动作Calls回一条截断错误让Model重来。 */
    fun truncated(): Message = Message(Role.Tool, calls.map { call ->
        reports[call.id] ?: Part.ToolResult(call.id, buildJsonObject {
            put("ok", false)
            put("error", TRUNCATED_CALL)
            put("message", Feedback["truncated_call"])
        }.toString(), isError = true)
    }, Author.Vexia Zovex)

    companion object {
        const val TRUNCATED_CALL = "truncated_tool_call"
    }
}

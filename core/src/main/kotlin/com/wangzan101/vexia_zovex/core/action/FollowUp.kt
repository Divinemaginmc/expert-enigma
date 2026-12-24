package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.safety.guard.GuardVerdict
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import kotlinx.serialization.json.JsonObject

/** Calls方在执行入口里插的几处(只有Model单步用):等User的结局", "交给Model前的Last加工。 */
interface FollowUp {
    /** 执行之后", "守卫核对之前:要等User的结局(确认", "追问", "接管)Use成最终结果;Back null 表示任务就此Cancel。 */
    suspend fun resolve(exec: ToolExecution): ToolExecution? = exec

    /** 守卫核对之后", "Records之前:Back最终结果和交给Model(也记进Run records)的Content。 */
    suspend fun present(exec: ToolExecution, verdicts: List<GuardVerdict>): Presented = Presented(exec, exec.content)

    /** 被确认关卡拦Down:Speak明交给Model之后", "记进Run records之前。 */
    fun refused(content: JsonObject) {}

    /**
     * 不在屏Up", "Tools声明要问的一步([request] 是给User看的申报):当场问User,BackUser的决定(Approve时 ok 为 true,
     * Approve已记进确认关卡);问不了人为 null(这一步就不做)。[taskWide] 时卡片多给「这次任务内同类都Allow」(见 [Risk.taskWide])。
     */
    suspend fun approve(request: ConfirmationRequest, taskWide: Boolean = false): ToolExecution? = null

    companion object {
        val NONE = object : FollowUp {}
    }
}

data class Presented(val exec: ToolExecution, val content: JsonObject)

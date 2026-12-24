package com.wangzan101.vexia_zovex.core.safety.guard

import com.wangzan101.vexia_zovex.core.model.Part
import kotlinx.serialization.json.JsonObject

/** 不动屏幕的Tools(Sandbox一类)的守卫,每个任务一份;屏幕守卫不看这些Tools。 */
interface OffScreenGuard {
    /** 叫停的Conclusion;没叫停为 null。 */
    val stop: GuardVerdict?

    /** 这类Tools的额度用完时代替执行的结果;没用完为 null。 */
    fun exhausted(tool: String): JsonObject?

    /** 执行前按剩Down的额度调整Calls;None调整原样Back。 */
    fun capTimeout(call: Part.ToolCall, args: JsonObject): Part.ToolCall

    /** 执行后的Conclusion。 */
    fun result(tool: String, args: JsonObject, content: JsonObject): List<GuardVerdict>
}

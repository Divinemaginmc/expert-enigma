package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.model.Part

/**
 * 自己不动界面的Tools(页面Script)里的一个动作交回循环执行:守卫", "锁屏关卡", "不可逆判定", "Run records都和Model单独Calls这个Tools时一样。
 * 被拦Down没执行时,结果里 error 为 confirmation_required / guard_stopped / target_unresolved,executed 为 false。
 */
fun interface SubActions {
    suspend fun run(call: Part.ToolCall): ToolExecution
}

package com.wangzan101.vexia_zovex

import com.wangzan101.vexia_zovex.core.action.ActionExecutor
import com.wangzan101.vexia_zovex.core.action.ActionRecorder
import com.wangzan101.vexia_zovex.core.action.Origin
import com.wangzan101.vexia_zovex.core.action.execution
import com.wangzan101.vexia_zovex.core.safety.guard.OperationGuards
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.ToolExecution

/** DeviceTest里直接做一个Tool calling:和产品一样经执行入口(不配确认关卡,不等锁屏)。 */
suspend fun ToolDispatcher.runAction(call: Part.ToolCall): ToolExecution =
    ActionExecutor(this, OperationGuards(), null, gate = {}, recorder = ActionRecorder(RunSink.NONE)).run(call, Origin.Model(0)).execution()

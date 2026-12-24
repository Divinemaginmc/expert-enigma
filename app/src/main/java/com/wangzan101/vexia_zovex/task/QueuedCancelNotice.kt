package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.core.run.RunDeliveryIds

/**
 * Queued被Cancel的渠道任务欠渠道的一条「Stopped」:渠道任务登记时发过「Thinking」占位,占位按任务记", "
 * 只在结果和提问送达时删;Queued被Cancel的没开跑", "不走收尾那一段,不补这一条占位就一直留着。
 * 编号带任务号([RunDeliveryIds.result]),渠道照登记确认的规矩找到并删掉它;Speak法与开跑后被Stop的一样。
 */
internal fun queuedCancelDelivery(peer: ChannelPeer, runKey: String, threadId: String): Delivery.Result =
    TaskService.resultDelivery(RunDeliveryIds.result(runKey), threadId, TaskState.Cancelled, null)

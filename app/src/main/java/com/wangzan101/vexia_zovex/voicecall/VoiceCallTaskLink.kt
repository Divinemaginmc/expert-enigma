package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.core.agent.Turn as ChatTurn
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskPhase

/** 点通话页的任务卡时Open哪一次运行的「How it went」;给不出就退回Open那件任务的会话。 */
object VoiceCallTaskLink {
    /**
     * [liveRun] 是这件任务此刻在跑的那次运行,[savedTurns] 是它的会话里存Down的轮次。
     * Queued的还没开跑,会话里存的是Up一次的运行,不拿来冒充;On it的只认在跑的那次;
     * 收尾了的认在跑的那次(刚Until还没撤Down),否则是会话里Recent一次Remember的运行。
     */
    fun runFor(phase: DeskTaskPhase, liveRun: String?, savedTurns: () -> List<ChatTurn>): String? = when (phase) {
        DeskTaskPhase.Queued -> null
        DeskTaskPhase.Running, DeskTaskPhase.NeedsYou -> liveRun
        DeskTaskPhase.Done, DeskTaskPhase.Failed, DeskTaskPhase.Cancelled ->
            liveRun ?: savedTurns().lastOrNull { it.runId != null }?.runId
    }
}

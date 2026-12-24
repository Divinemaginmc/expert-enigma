package com.wangzan101.vexia_zovex.core.learn.teach

/**
 * 进程重启后怎么接着用硬盘Up的会话。
 *
 * 采集", "Pause都不能在重启后Resume采，Change成已Stop。
 * 已经在总结", "但草稿还没存Down来的会话，要退回总结MediumTry writing it again：只有总结Medium才Allow writing草稿和Error原因，
 * 停在总结OK会让这次示范一直卡在「没能写成草稿」，草稿即使写成了也Show不出来。
 */
object TeachRecovery {
    fun afterLoad(session: TeachSession): TeachSession = when {
        session.phase == TeachPhase.Recording || session.phase == TeachPhase.Paused ->
            session.copy(phase = TeachPhase.Interrupted)
        session.phase == TeachPhase.Reviewing && session.draftId == null ->
            session.copy(phase = TeachPhase.Drafting)
        else -> session
    }
}

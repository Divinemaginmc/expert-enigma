package com.wangzan101.vexia_zovex.core.learn.teach

import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill

/**
 * EditDone", "草稿已存,但会话还没来得及写盘时进程被杀:
 * Restore时按 `learned_from` 找回同一份轨迹的Unknown草稿,不重复Generate。
 */
object TeachPending {
    fun find(drafts: Map<String, PersonalSkill>, traceId: String): Pair<String, PersonalSkill>? {
        val marker = TeachSkill.PREFIX + traceId
        return drafts.entries.firstOrNull { it.value.learnedFrom == marker }?.toPair()
    }
}

package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.agent.FailKind
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.settings.Provider

/**
 * 任务因ModelError,而Main model在它那家还没TestPass时([untested],见 [com.wangzan101.vexia_zovex.settings.ProviderStore.untestedMainProvider]):
 * 在原因后面另起一行,指向那家的「Test again」([hint] 拿ProvidersName给出这一句)。别的结局原样Back。
 */
internal object RetestHint {
    fun apply(end: TaskState, untested: Provider?, hint: (String) -> String): TaskState =
        if (end is TaskState.Failed && end.kind == FailKind.Model && untested != null) {
            end.copy(reason = end.reason + "\n" + hint(untested.name))
        } else end
}

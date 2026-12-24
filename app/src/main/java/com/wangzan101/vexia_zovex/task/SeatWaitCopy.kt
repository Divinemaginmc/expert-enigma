package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.i18n.tr

/** 等Phone座位时写的那句:Speak出In usePhone的那个Conversations;取不到Title就Speak「另一个任务」。 */
internal fun seatWaitCopy(title: String?): String =
    if (title.isNullOrBlank()) tr(R.string.task_waiting_seat_other) else tr(R.string.task_waiting_seat, title)

/** 点这件任务的Notes时Open哪个Conversations:等Phone座位时是占着Phone的那个Conversations,其余是它自己的Conversations [own]。 */
internal fun TaskState.jumpTarget(own: String): String = (this as? TaskState.Held)?.reason?.ref ?: own

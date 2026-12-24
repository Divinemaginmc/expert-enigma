package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.task.TaskGate
import com.wangzan101.vexia_zovex.task.TaskService.Companion.isActive

/** Browser页底部此刻是什么:平时的Input条", "半屏Conversations面板", "Collapse来的Small卡片。 */
enum class PageAskMode { Bar, Panel, Card }

/**
 * 在Browser页Up问 Vexia Zovex 那一块怎么Show(纯逻辑)。[state] 是这一页的Conversations里此刻那件事的Status(None为 null),
 * [open] 是面板开着(User问了", "点开了Small卡片", "Vexia Zovex 要You回话时Open;UserCollapse", "You在页面Up动手时Collapse)。
 * - 面板开着就是面板;
 * - 收着", "那件事还没Until:底部一张Small卡片(Speak它此刻在做什么);You在页面Up动手而Pause时卡片写「Paused」,顶Up一条「You在Actions，Vexia Zovex Paused · Resume」;
 * - 其余(None任务", "已经Until又Collapse来了):平时的Input条。
 */
object PageAskModel {
    fun mode(state: TaskState?, open: Boolean): PageAskMode = when {
        open -> PageAskMode.Panel
        state != null && state.isActive() -> PageAskMode.Card
        else -> PageAskMode.Bar
    }

    /** You在页面Up亲手Actions,Vexia Zovex 停着等You点「Resume」。 */
    fun pausedForUser(state: TaskState?): Boolean =
        state is TaskState.Held && state.reason.code == "paused" && state.reason.why == TaskGate.USER_ON_PAGE

    /** 页面四周亮一圈光边:Vexia Zovex 正Working(不是在等You", "不是Pause)。 */
    fun glow(state: TaskState?): Boolean = state is TaskState.Running

    /** Vexia Zovex 要You回话(Answer", "Approve", "接手", "动一Down手):从别的Status进到这里时面板自己Open。 */
    fun needsYou(state: TaskState?): Boolean = when (state) {
        is TaskState.WaitingInput, is TaskState.WaitingConfirmation, is TaskState.WaitingTakeover -> true
        is TaskState.Held -> state.reason.needsYou
        else -> false
    }

    /**
     * Status从 [before] 变成 [after] 时面板该怎么变:true Open", "false Collapse", "null 不动。
     * You在页面Up动手而Pause时Collapse成Small卡片(让开页面);Vexia Zovex New要You回话时Open。
     */
    fun follow(before: TaskState?, after: TaskState?): Boolean? = when {
        pausedForUser(after) && !pausedForUser(before) -> false
        needsYou(after) && !needsYou(before) -> true
        else -> null
    }
}

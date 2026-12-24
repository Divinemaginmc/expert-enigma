package com.wangzan101.vexia_zovex.cap.phone.display

import com.wangzan101.vexia_zovex.core.run.ManualControl
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.StateFlow

/**
 * Conversations里Virtual displaySmall窗的Input口:User在Preview画面Up点 / 滑 / 流式触摸,Use算成Virtual display逻辑坐标注入。
 * [fx] / [fy] 是相对Preview画面的 0..1 坐标(LeftUp角 0,0", "RightDown角 1,1),由实现按Virtual displayCurrent逻辑宽HighUse算。
 * Pass [ManualControl] 与任务AutomaticActions互斥,只在接管进入 [ManualControl.State.Manual] 后注入。
 */
interface PipInput {
    /** Current运行的人工控制Status;进入 [ManualControl.State.Manual] 后才放行画面Input。 */
    val controlState: StateFlow<ManualControl.State>
    /** 手势From时Records，Hand backor修Change尺寸后Refuse仍在Queue的旧触点。 */
    val controlVersion: Long

    /** 申请接管Virtual display控制权(排空Current原子屏幕动作后进入 [ManualControl.State.Manual])。 */
    suspend fun beginControl(session: ManualControl.Session): Boolean

    /** UserTap「Resume Vexia Zovex」，交回控制权并Resume任务。 */
    fun endControl(): Deferred<Unit>

    /** CancelSmall窗的接管申请orHand back这次取得的控制权，保留任务的Unknown步骤。 */
    fun releaseControl(session: ManualControl.Session)

    /** 在Preview画面的 (fx, fy) Tapping。 */
    suspend fun tap(version: Long, fx: Float, fy: Float)

    /** 一根手指沿 [points](0..1 坐标)滑一笔,从按Down到抬起约 [durationMs] 毫秒;至少两个点。 */
    suspend fun swipe(version: Long, points: List<Pair<Float, Float>>, durationMs: Long)

    /** 在Virtual displayUp按一次Back键。 */
    suspend fun back(version: Long)

    /**
     * Realtime流式注入一次单指or多指触摸事件([action] 为 [android.view.MotionEvent] 动作掩码与指针索引组合,
     * [normXs]/[normYs] 为相对画面的 0..1 归一化坐标)。
     * Back false 表示底层Not supportedRealtime流式注入(例如旧版助手进程)orCurrentNone控制权,Calls方Automatic回退orIgnore。
     */
    suspend fun injectTouch(
        version: Long,
        action: Int,
        downTime: Long,
        eventTime: Long,
        pointerIds: IntArray,
        normXs: FloatArray,
        normYs: FloatArray,
    ): Boolean

    /** 手势Interrupt时只Clear同一次按Down留Down的触点。 */
    suspend fun cancelTouch(version: Long, downTime: Long)

    /** 界面进入or退出Realtime触控Status,供底层动态切UseHigh帧率High清Preview(720p@30fps ↔ Background省电档)。 */
    fun onInteractiveChanged(interactive: Boolean)
}

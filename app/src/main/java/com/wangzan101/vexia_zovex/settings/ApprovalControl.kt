package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.action.ApprovalSettings
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate

/**
 * 一个任务自己的审批Settings:自主与否是开工时取全局的,之后跟着Phone control里的「Autonomous mode」变([set])。
 * 询问时Pay", "打Phone", "UninstallorClear App 先问;自主时这些也不问。
 */
class RunApproval(startAutonomous: Boolean) : ApprovalSettings {
    /** 开工时就是自主:这个任务None确认关卡,也不给 request_confirmation;Medium途关掉自主留给Next match任务。 */
    val startedAutonomous: Boolean = startAutonomous
    @Volatile private var auto = startAutonomous

    override fun autonomous(): Boolean = auto

    fun set(autonomous: Boolean) {
        auto = autonomous
    }

    /** 这个任务(和它的子任务)用的Pay确认关卡:开工时是询问才有,每次一份New的。 */
    fun gate(): ConfirmationGate? = if (startedAutonomous) null else ConfirmationGate()
}

/**
 * 询问 / 自主是一个全局开关,存在 [ApprovalStore.autonomous],Default自主。每个任务开工时拿一份自己的([start]);
 * Use开关([setAutonomous]):存Down来管之后的任务,正在跑的任务也跟着Use(从询问Use成自主,Next起Pay也不再问)。
 */
class ApprovalControl(private val store: ApprovalStore) {
    private val runs = mutableSetOf<RunApproval>()

    /**
     * [alwaysAsk] 为 true 的任务不管开关,一律按询问开工", "也不跟着开关变(别人写的字不能让 Vexia Zovex 不问就动手)。两种:
     * - Computer经 MCP 交来的任务:Pay这一步在这类任务里永远不做(审批判定对非Phone发起的一律Refuse),远端None办法让它放行。
     * - Conversations里有Notifications提醒的任务(见 [com.wangzan101.vexia_zovex.core.agent.NoticeTurn]):Conversations里带着别人写的字,Pay", "打Phone这些照样先问User。
     */
    @Synchronized fun start(alwaysAsk: Boolean = false): RunApproval =
        if (alwaysAsk) RunApproval(false) else RunApproval(store.autonomous.value).also { runs += it }

    @Synchronized fun end(run: RunApproval) {
        runs -= run
    }

    @Synchronized fun setAutonomous(on: Boolean) {
        store.setAutonomous(on)
        runs.forEach { it.set(on) }
    }
}

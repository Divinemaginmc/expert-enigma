package com.wangzan101.vexia_zovex.core.run

import com.wangzan101.vexia_zovex.core.action.ConfirmChoice
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.tool.Verb

@JvmInline value class RunId(val value: String) {
    init { require(value.isNotBlank()) }
    override fun toString(): String = value
}

/** 一次运行的不可变开局信息。Later步骤会补Capabilities", "资源预算与审批Fast照。 */
data class RunSpec(
    val id: RunId,
    val goal: String,
    val threadId: String,
    val priorTurns: List<Turn> = emptyList(),
    val provenance: RunProvenance = RunProvenance(),
    /** null 表示DefaultCapabilities；子 Run 可给严格子集。 */
    val capabilities: Set<String>? = null,
    /** 条件检查 Run 只AllowRead；Web导航作为取得Read对象的准备动作例外。 */
    val readOnly: Boolean = false,
    val parent: RunId? = null,
    val stepBudget: Int? = null,
    /**
     * false:这次不照学过的路线先做(回放),一From就交给Model。路线只记PhoneUp的How-tos,所以评测强制Web渠道时由评测跑器关掉;
     * 产品路径一律为 true。
     */
    val replay: Boolean = true,
    /** 由同一批次并行派发的子任务，宿主为它单独分配有Status的资源。 */
    val parallelChild: Boolean = false,
    val preauthorizedCallNumber: String? = null,
    /** Data source的 Run 只管这一个Mini apps：miniapp Tools只认这个 id，不给 miniapp_save；null 不限。 */
    val miniappScope: String? = null,
    /** Data source的 Run 是为 [miniappScope] 里哪条Data source跑的：写进去的行Source记成 `feed:<id>`（设计稿 §6），和Notifications类Data source直接写的一样。 */
    val miniappFeed: String? = null,
    /**
     * Talk的人不是主人(群里别人 @Vexia Zovex,主人没让别人用Phone):这一轮只Chat。不装任何Capabilities(Phone", "Browser", "Sandbox", "
     * 外部Server……),通用Tools只留 [GUEST_VERBS] 里那几样;碰主人Data的(Memory", "资料卡", "Skills", "知识", "之前的Records", "
     * Notifications", "Settings", "Scheduled)一样都不给。宿主同时不往Notes词里放主人的Memory和资料,也不从这一轮学东西。
     */
    val guest: Boolean = false,
) {
    init {
        require(goal.isNotBlank() && threadId.isNotBlank())
    }
}

/** [RunSpec.guest] 那一轮还给的通用Tools:等一等", "Could not finish it就Until", "搜Web", "Read web page。都不碰主人的Data。 */
val GUEST_VERBS: Set<Verb> = setOf(
    Verb.Wait, Verb.EndNotDone,
    Verb.WebSearch, Verb.WebFetch,
)

/** 从本次Conversations送给运行的Input。Cancel走控制通道,不会等在插话队列里。 */
sealed interface RunInput {
    /**
     * 插话是补充:撤掉还在等的Model请求,接在已有历史后面重问(做过的一概保留);Running的Tools照常做完", "结果照记,
     * 撤掉也不丢东西的Wait提前Until(见 [waitOrSteer])。
     */
    data class Steer(val messageId: String, val text: String) : RunInput
    /** 和 [Steer] 走同一条路(旧入口的Name)。 */
    data class Redirect(val messageId: String, val text: String) : RunInput
    data class Answer(val text: String, val askId: String? = null) : RunInput
    data class Confirm(val choice: ConfirmChoice, val askId: String? = null) : RunInput
    data class HandBack(val result: com.wangzan101.vexia_zovex.core.tool.HandBack, val askId: String? = null) : RunInput
    data object Cancel : RunInput
}

enum class InputReceipt { Accepted, NoPendingInteraction, NextTask, Closed }

sealed interface RunPhase {
    data object Queued : RunPhase
    data object Preparing : RunPhase
    data object Running : RunPhase
    data class WaitingUser(val askId: String? = null) : RunPhase
    data class Parked(val askId: String) : RunPhase
    data class Paused(val reason: String) : RunPhase
    data object Finishing : RunPhase
    data object Aftercare : RunPhase
    data object Ended : RunPhase
    data object Interrupted : RunPhase
}

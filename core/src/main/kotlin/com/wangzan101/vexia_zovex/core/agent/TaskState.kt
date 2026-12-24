package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.safety.verify.AnswerSource

/** 按首轮清单的顺序编号（从 1 From）；仅Package含Model已用证据确认的目标。 */
data class GoalChecklist(val items: List<String>, val confirmed: Set<Int>, val stale: Boolean)

/** 不经Model", "一Down做OK几步时的进度,任务卡片和Notifications据此写明在干什么。 */
sealed interface RunProgress {
    /** 照着记住的路线做,正在做第 [step]/[total] 步。 */
    data class Replay(val step: Int, val total: Int) : RunProgress
    /** 一次执行Model给的 [steps] 步(do_steps)。 */
    data class Batch(val steps: Int) : RunProgress
    /** Main model随工作回报的任务数量/边界进度;[name] 与 [boundary] 已按UserLanguage书写。 */
    data class Task(val name: String, val done: Int?, val total: Int?, val boundary: String?, val goals: GoalChecklist? = null) : RunProgress {
        val display: String get() = listOfNotNull(
            name.ifBlank { null },
            done?.let { d -> total?.let { "$d/$it" } ?: d.toString() },
            boundary?.ifBlank { null },
        ).joinToString(" · ")
    }
    /**
     * 另一个任务正用着 [app](界面Up的Name),这一步Stop来等它放开(Open app 时Model要了等)。
     * 只是在等别的任务,不要User做什么:界面Up照样算Working,不算「Needs you」。
     */
    data class WaitingForApp(val app: String) : RunProgress
}

sealed interface TaskState {
    /** 收尾了的几种:Answer了", "Error了", "Cancel了。 */
    sealed interface Terminal : TaskState
    /** Not started yet运行。 */
    data object Idle : TaskState
    /**
     * [note] 是ModelRecent一句话,None话时是RecentCalls的Tools名。
     * [tool] 是这一步要Calls的Tools;为空表示这一步还在等ModelReply(此时 [note] 仍是Previous的)。
     * [progress] 非空时这一步不经Model连做几步(回放路线", "批量执行)。
     * [reason] 是Model给这次Calls写的用意(Calls参数里的 reason);没写时为 null。
     * [narration] 是Model随这次Calls写的话(Progress notes,不是Answer);界面Up「在做什么」先用它,None再用 [reason]。
     * [preview] 是the current model请求已流出的可见Text，尚未确认是最终答复还是Tools进度。
     * [mcpConnector] 是此刻正在Calls的外部 MCP Connection器(Configuring里的Name);只在Calls进行期间非空。
     */
    data class Running(
        val step: Int, val note: String, val tool: String? = null, val progress: RunProgress? = null, val reason: String? = null,
        val narration: String? = null,
        val preview: String? = null,
        val mcpConnector: String? = null,
    ) : TaskState
    /** 一个Capabilities的前置条件此刻不满足,停在这里等(见 [GateReason]);条件满足orUser点了Resume后Restore Running。 */
    data class Held(val reason: GateReason) : TaskState
    /** Pay时 [item]/[amount]/[address] 在接管卡片Up单独列出;用 [AgentLoop.resumeAfterTakeover] 交回结局。 */
    data class WaitingTakeover(
        val reason: String, val message: String,
        val item: String? = null, val amount: String? = null, val address: String? = null,
    ) : TaskState
    data class WaitingInput(val prompt: String, val options: List<String>? = null) : TaskState
    /**
     * 等UserApprove一次要花钱orTools声明要问的Actions;用 [AgentLoop.answerConfirmation] Answer,等到Answer", "Cancelor超时(超时按Decline)。
     * [taskWide] 时卡片多给「这次任务内同类都Allow」(见 [com.wangzan101.vexia_zovex.core.action.Risk.taskWide]),否则只能Approve这一次。
     */
    data class WaitingConfirmation(val request: ConfirmationRequest, val taskWide: Boolean = false) : TaskState
    /**
     * ModelDon’t sendTool calling的Reply就是 [answer](原样给User看)。核对有三种结果:
     * [reviewed] 为 false 是什么也没核对(Chat", "Answer里None可核对的Value", "也没请CheckModel),这时 [verified] 也是 false,界面不打标;
     * 核对过而且都对Up时 [verified] 为 true;核对过却Couldn’t verify时 [verified] 为 false,[note] 是原因。
     * [unconfirmed] 是退回一次后仍没对Up的那几处(Answer照样交出,这几处标成未确认)。
     * [sources] 是代码从证据账本里找到的", "支撑Answer的那几次Read(Model不写依据)。
     * 学东西(经验路线", "个人Skills", "App 知识)看判过的结局,不看这里的核对,见 [LearnGate]。
     */
    data class Succeeded(
        val answer: String, val verified: Boolean = true, val note: String? = null,
        val sources: List<AnswerSource> = emptyList(), val unconfirmed: List<String> = emptyList(),
        val reviewed: Boolean = true,
    ) : Terminal {
        /** 核对过却Couldn’t verify(界面标出", "评测记成 unverified)。 */
        val doubtful: Boolean get() = reviewed && !verified
    }
    /** [kind] 由产生Error的代码自己给出,不从 [reason] Text里猜。 */
    data class Failed(val reason: String, val kind: FailKind, val code: FailureCode? = null) : Terminal
    data object Cancelled : Terminal
}

/**
 * 为什么Stop来等:由给出这个前置条件的Capabilities定(核心不认识具体是什么)。[code] 是Run records里 state 事件的Name,
 * [why] 是给User看的Speak明(可为空),[resumable] 为 true 时User可以点「Resume」,否则条件满足后AutomaticResume。
 * [needsYou] 为 true 时要User在PhoneUp动一Down手才能接着做(界面Up算「Needs you」,不只是等条件)。
 * [ref] 是点了这条原因要跳去的Conversations(目前只有等座位用:等的是哪个ConversationsIn usePhone);None就不跳。
 */
data class GateReason(val code: String, val why: String = " ", val resumable: Boolean = false, val needsYou: Boolean = false, val ref: String? = null) {
    /** Not started yet", "排在From队列里(并行已满", "同一Conversations已有任务):轮到时AutomaticFrom,点「Resume」不能让它插队。 */
    val queued: Boolean get() = code == QUEUED

    /** 已经From", "等别的任务用完Phone(Phone座位满了):仍算Working,不算Queue", "不Needs you;轮到时Automatic接着做。 */
    val waitingSeat: Boolean get() = code == WAITING_SEAT

    companion object {
        const val QUEUED = "queued"
        const val WAITING_SEAT = "waiting_seat"

        /** Queue等From;[why] 是给User看的那句(比如前面还有几个任务)。 */
        fun queued(why: String) = GateReason(QUEUED, why)

        /** 等Phone座位;[why] 写在等谁,[ref] 是那个Conversations。 */
        fun waitingSeat(why: String, ref: String?) = GateReason(WAITING_SEAT, why, ref = ref)
    }
}

/** 任务Error的Source。 */
enum class FailKind {
    /** Agent Calls end_not_done,如实Speak做不成。 */
    GaveUp,
    /** Model callsError", "Back异常,orStopActions却None给出结果。 */
    Model,
    /** Actions保护触发,安全Stop。 */
    Guard,
    StepLimit,
    /** 每任务or每Providers的 Token 预算用完；不再发收尾请求。 */
    TokenLimit,
    /** Scheduled task跑过了Settings里的最长运行Time,Stop;和预算用完一样,Speak明不了How-tos灵不灵。 */
    TimeLimit,
    /** Runtime不满足orError(Phone control助手", "None障碍", "没配Model", "Virtual display断开等)。 */
    Environment,
    /**
     * 已受理,执行它的任务Serveror进程Medium途没了(被系统停掉", "进程被杀)。
     * 打分和RuntimeError一样不算 Agent 的错;学东西", "Skills试用都不当成做不成(只有 [GaveUp]", "[StepLimit] 算)。
     */
    Interrupted,
}


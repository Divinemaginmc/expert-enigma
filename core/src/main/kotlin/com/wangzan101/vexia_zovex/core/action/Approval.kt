package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunProvenance

/**
 * 一个动作的风险等级(记进审批Records,Check据此知道任务做过对外的事)。[Read] 只看or只在界面间移动;[Change] 在界面UpChange东西(点", "Type);
 * [External] 把东西交给别人(Send", "Submit);[Irreversible] 做了收不回(Pay", "Place order", "Delete);[Unknown] 看不清点的是什么。
 */
enum class ActionRisk { Read, Change, External, Irreversible, Unknown;

    /** 会影响屏幕之外的世界(or拿不准会不会)。 */
    val outward: Boolean get() = this == External || this == Irreversible || this == Unknown
}

/**
 * [payment] 为 true 时这一步真要花钱(Pay", "Place order,or屏Up有应付金额时的确认):询问时先问User。
 * [ask] 不为空时是不在屏Up", "Tools按这次的参数声明要问的一步(拨号", "ResetClear),询问时也先问User,
 * 给User看的就是它;Approve只放行一字不差的这一步。
 */
data class Risk(val level: ActionRisk, val payment: Boolean = false, val ask: ConfirmationRequest? = null) {
    /**
     * 这类确认能不能「这次任务内同类都Allow」:Tools声明要问的([ask])", "不花钱的一步都能(如拨号);
     * 只有花钱的照旧每次都问。放行按同类(动作", "App", "对象)分,Use对象照旧问。
     */
    val taskWide: Boolean get() = ask != null && !payment
}

/**
 * User在确认卡片Up的Choose:Approve这一次,这次任务内同类都Approve([Task],花钱的确认不给,见 [Risk.taskWide];
 * 同类见 [com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate.sameKind]),orDecline。
 */
enum class ConfirmChoice { Once, Task, Deny;

    val approved: Boolean get() = this != Deny
}

/** 询问 / 自主:此刻是不是Autonomous mode(Medium途Use成自主时,正在跑的任务从Next起照它)。由Settings提供,Test里Use成固定Value。 */
fun interface ApprovalSettings {
    /** Autonomous mode:连Pay也不先问。 */
    fun autonomous(): Boolean

    companion object {
        /** 询问(Default):Pay和Tools声明要问的那几步(拨号", "ResetClear,见 [Risk.ask])先问。 */
        val ASK = ApprovalSettings { false }
    }
}

sealed interface Approval {
    /** None问。 */
    data object Allow : Approval
    /** 要User这一次的Approve(有一次性Approve就核对并用掉它)。 */
    data object Ask : Approval
    /** 本次运行不能向User要Approve，动作必须Stop。 */
    data object Deny : Approval
}

/**
 * 审批判定:纯函数。要问的只有三类:花钱(只在PhoneUp问)", "Tools声明要问的(拨号", "ResetClear,见 [Risk.ask])。
 * 机主自己的任务([RunProvenance.ownerTask]:PhoneUp", "机主私聊渠道", "Scheduled)里不可逆的一步(发短信", "删一条", "挂Phone)照做;
 * 要问的在PhoneUp问,渠道里在那段私聊里问,Scheduled task问机主绑定的渠道(问不到就不做)。
 * 群聊", "From a computer的(MCP)", "子任务照旧:花钱", "要问的", "不可逆的都不做。
 */
object ApprovalPolicy {
    fun decide(risk: Risk, run: RunProvenance = RunProvenance()): Approval = when {
        // Pay只在PhoneUp", "有人在时问
        risk.payment -> if (run.origin == RunOrigin.Ui && run.attendance != Attendance.Unattended) Approval.Ask else Approval.Deny
        // 群聊", "Computer", "子任务:要问的", "不可逆的都不做;Read only", "界面Change动", "对外但可Undo的照做
        !run.ownerTask -> if (risk.ask != null || risk.level == ActionRisk.Irreversible) Approval.Deny else Approval.Allow
        risk.ask == null -> Approval.Allow
        // PhoneUp没人(None人Value守的Phone任务)问不到;Scheduled task问不问得到由问的那一侧看有None绑定的渠道
        run.origin == RunOrigin.Ui && run.attendance == Attendance.Unattended -> Approval.Deny
        else -> Approval.Ask
    }
}

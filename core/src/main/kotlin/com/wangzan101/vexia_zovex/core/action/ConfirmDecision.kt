package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationGate
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import com.wangzan101.vexia_zovex.core.safety.gate.Irreversible
import com.wangzan101.vexia_zovex.core.safety.gate.IrreversibleDetector
import com.wangzan101.vexia_zovex.core.safety.gate.Permit
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.interfaces
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.run.RunProvenance

/** 一次动作执行前的审批Conclusion。 */
sealed interface Decision {
    /** None判,or判过放行(含Pay时User的Approve对Up了)。 */
    data object Clear : Decision
    /** 放行,但找不到点在哪个元素Up:Run records里留痕。 */
    data class Traced(val detail: String) : Decision
    /** 找不到点在哪个元素Up,这一Source不盲点。 */
    data object Unresolved : Decision
    /**
     * 这一步要User这一次的Approve(花钱,or [ask] 不为空时是Tools声明要问的不在屏Up的一步),NoneReady的。
     * 有 [ask] 时Calls方能问人就当场问(见 [FollowUp.approve])。
     */
    data class Required(val hit: Irreversible, val ask: ConfirmationRequest? = null) : Decision
    /** 有Approve,但和这一步对不Up;那次Approve已作废。 */
    data class Mismatch(val hit: Irreversible, val reason: String) : Decision
    /** 要花钱,本次运行却问不到Phone旁的User,直接Refuse。 */
    data class Denied(val hit: Irreversible) : Decision
    /** 作用在 Vexia Zovex 自己身Up,不做。 */
    data object OwnApp : Decision
}

/**
 * 不可逆判定", "审批与Approve核对。整个代码库里只有这里Calls [IrreversibleDetector] 的判定和 [ConfirmationGate.permits]
 * (有Test守着),各Source只在 [OriginPolicy] 里写明哪里不同;问不问由 [ApprovalPolicy.decide] 定(Pay和Tools声明要问的拨号", "ResetClear问)。
 */
class ConfirmDecision(
    private val tools: ToolDispatcher,
    private val confirmations: ConfirmationGate?,
    private val approvals: ApprovalSettings = ApprovalSettings.ASK,
    private val risks: RiskJudge = ClassifiedRisk,
    private val recorder: ActionRecorder? = null,
    private val provenance: RunProvenance = RunProvenance(),
    /** 开工就是自主执行(None确认关卡):Pay也不问,界面目标猜测也不阻断动作;Medium途Use成自主看 [ApprovalSettings.autonomous]。 */
    private val autonomous: Boolean = false,
    /** Vexia Zovex 自己的Package名:作用在它Up面的写Actions一律不做(不自己给自己点Approve", "Change a setting)。 */
    private val selfPackage: String? = null,
) {
    /**
     * 刚判过的这一步是对外动作(Send", "Submit:判定命Medium", "放行后要做的)时它所在的网站or App(见 [OutwardPacing.siteOf]),
     * 执行入口据此和Up一次对外动作隔开;不是为 null。自主执行时也认(By model手里那一屏判,不另Reading the screen),节奏不因此失效。
     */
    var outwardSite: String? = null
        private set

    /** 判定放在锁屏Wait之后:按此刻重New读的一屏判。 */
    suspend fun judge(tool: String, args: JsonObject, origin: Origin): Decision {
        outwardSite = null
        if (autonomous || approvals.autonomous()) {
            val target = tools.gateTarget(tool)
            if (IrreversibleDetector.needsCheck(target, args)) {
                val aim = tools.interfaces.actionTarget(tools.declared(tool), args)
                outwardSite = outward(IrreversibleDetector.classify(target, aim.args, aim.aimed), aim.aimed)
            }
            return Decision.Clear
        }
        val policy = origin.policy
        val target = tools.gateTarget(tool)
        // 这一步落在哪里由界面一侧给出;点View image找到的 @vN 时参数已Use成它登记的坐标和找的Text
        val aim = tools.interfaces.actionTarget(tools.declared(tool), args)
        val checked = aim.args
        if (ownApp(tool, args, aim.aimed)) return Decision.OwnApp
        tools.approvalRisk(tool, checked)?.let { declared ->
            return approve(tool, checked, origin, null, declared, null, null, null) ?: Decision.Clear
        }
        if (confirmations == null && !policy.judgeWithoutGate) return Decision.Clear
        val verb = tools.verb(tool)
        val typing = if (verb == Verb.TypeText) (args["text"] as? JsonPrimitive)?.contentOrNull else null
        // None可判的不可逆字样的动作(一般Change动", "界面间移动)不花钱,None问
        if (!IrreversibleDetector.needsCheck(target, args)) return Decision.Clear
        val snap = aim.aimed
        val fresh = aim.now()
        if (ownApp(tool, args, fresh)) return Decision.OwnApp
        // 复看确认过的所见Text(@vN 才有):Reading the screen里NoneText时(自绘界面)Pay的Approve按它核对象
        val seen = aim.seen
        val hit = IrreversibleDetector.classify(target, checked, snap, fresh)
        val risk = risks.assess(verb, hit) { fresh ?: snap }
        outwardSite = outward(hit, fresh ?: snap)
        approve(tool, checked, origin, hit, risk, fresh ?: snap, typing, seen)?.let { return it }
        if (hit != null || !IrreversibleDetector.unresolved(target, checked, snap, fresh)) return Decision.Clear
        return if (policy.refuseUnresolved) Decision.Unresolved else Decision.Traced(unresolvedDetail(args, aim.readAgeMs, fresh != null))
    }

    /** 命Medium的是Send", "Submit时this screen的网站or App。 */
    private fun outward(hit: Irreversible?, screen: ScreenSnapshot?): String? =
        if (hit?.action == IrrevAction.send || hit?.action == IrrevAction.submit) OutwardPacing.siteOf(screen?.packageName, screen?.web != null) else null

    /** 写Actions作用在 Vexia Zovex 自己身Up:屏Up是 Vexia Zovex,or要Open Vexia Zovex(含它的ApplyDetails页)。 */
    private fun ownApp(tool: String, args: JsonObject, screen: ScreenSnapshot?): Boolean {
        val self = selfPackage ?: return false
        if (!tools.writesScreen(tool)) return false
        if (screen?.packageName == self) return true
        return listOf("package", "uri").any { k -> (args[k] as? JsonPrimitive)?.contentOrNull?.let { self in it } == true }
    }

    /** 按Source判;要花钱时核对User的一次性Approve。放行为 null。 */
    private fun approve(
        tool: String, checked: JsonObject, origin: Origin, hit: Irreversible?, risk: Risk, screen: ScreenSnapshot?,
        typing: String?, seen: String?,
    ): Decision? {
        val policy = origin.policy
        // 没命Medium不可逆判定的(Tools自己声明的风险):有申报按申报记,否则按动作落在的元素记成「Other」
        val asked = hit ?: risk.ask?.let { Irreversible(it.action, it.content) } ?: Irreversible(IrrevAction.other,
            screen?.let { ClassifiedRisk.target(tools.verb(tool), checked, it) }?.name?.trim()?.takeIf { it.isNotEmpty() } ?: tool)
        // 对外", "要花钱和没放行的都Remember;界面Up的Change动不记
        fun audit(decision: String) {
            if (decision != "allowed" || risk.level.outward || risk.payment) recorder?.approval(origin, tool, asked, risk, decision)
        }
        when (ApprovalPolicy.decide(risk, provenance)) {
            Approval.Allow -> return null.also { audit("allowed") }
            Approval.Deny -> return Decision.Denied(asked).also { audit("denied") }
            Approval.Ask -> Unit
        }
        val required = Decision.Required(asked, risk.ask)
        val gate = confirmations?.takeIf { policy.usesGrant } ?: return required.also { audit("required") }
        // User这次任务里选过「同类都Allow」的那类(只有 Risk.taskWide 的才可能有):不再问
        if (risk.taskWide && risk.ask?.let(gate::allowsForTask) == true) return null.also { audit("allowed") }
        val permit = risk.ask?.let { gate.permitsExactly(it, origin.step) } ?: gate.permits(asked, screen, origin.step, typing, listOfNotNull(seen))
        return when (val p = permit) {
            Permit.Allowed -> null.also { audit("allowed") }
            Permit.NoGrant -> required.also { audit("required") }
            is Permit.Mismatch -> Decision.Mismatch(asked, p.reason).also { audit("mismatch") }
        }
    }

    /** 留痕:点的是哪个编号", "那次Reading the screen多久以前,or点的坐标。 */
    private fun unresolvedDetail(args: JsonObject, readAgeMs: Long?, freshRead: Boolean): String {
        fun arg(k: String) = args[k]?.let { (it as? JsonPrimitive)?.contentOrNull ?: it.toString() }
        val ref = arg("ref")
        return if (ref != null) {
            val sid = arg("snapshotId")
            "ref=$ref snapshotId=$sid age=${readAgeMs?.let { "${it}ms" } ?: "unknown"}"
        } else "x=${arg("x")},y=${arg("y")} freshRead=$freshRead"
    }

    companion object {
        /**
         * 不Reading the screen的预判(LargeSmallModel分工用):按Up一次Reading the screen,这一步可能是不可逆的,or不知道点的是什么(View image得来", "找不到元素);
         * 这样的一步交Main model做。
         */
        fun mayBeIrreversible(tools: ToolDispatcher, tool: String, args: JsonObject): Boolean {
            val target = tools.gateTarget(tool)
            if (!IrreversibleDetector.needsCheck(target, args)) return false
            val aim = tools.interfaces.actionTarget(tools.declared(tool), args)
            val checked = aim.args
            val snap = aim.aimed
            return aim.bySight || IrreversibleDetector.classify(target, checked, snap) != null ||
                IrreversibleDetector.unresolved(target, checked, snap)
        }
    }
}

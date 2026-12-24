package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import com.wangzan101.vexia_zovex.core.safety.gate.Irreversible
import com.wangzan101.vexia_zovex.core.safety.gate.IrreversibleDetector
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.wangzan101.vexia_zovex.core.tool.Verb

/**
 * 一个动作的风险。[hit] 是不可逆判定的结果(None判or没命Medium为 null);[screen] 是判定所依据的那一屏,用到时才读。
 * Tools自己声明风险之后Use掉实现即可,判定和审批NoneChange。
 */
fun interface RiskJudge {
    fun assess(verb: Verb?, hit: Irreversible?, screen: () -> ScreenSnapshot?): Risk
}

/** 按现有的不可逆判定和Reading the screen信号分级;花不花钱按动作类别和屏Up的应付金额认,不按 App。 */
object ClassifiedRisk : RiskJudge {
    /** Change界面Up东西的动作;其余写Actions(Back", "Swipe", "Open app", "Open URL)只是在界面间移动。 */
    private val CHANGE_VERBS = setOf(Verb.Tap, Verb.TypeText, Verb.ClearText, Verb.PressKey, Verb.Upload, Verb.Interact)

    /** 这个动作会Change界面Up的东西(不只是在界面间移动);不可逆", "对外的动作也都是这几种动作做出来的。 */
    fun changesState(verb: Verb?): Boolean = verb in CHANGE_VERBS

    override fun assess(verb: Verb?, hit: Irreversible?, screen: () -> ScreenSnapshot?): Risk {
        val level = when (hit?.action) {
            null -> if (verb in CHANGE_VERBS) ActionRisk.Change else ActionRisk.Read
            IrrevAction.send, IrrevAction.submit -> ActionRisk.External
            IrrevAction.pay, IrrevAction.order, IrrevAction.delete -> ActionRisk.Irreversible
            IrrevAction.other -> ActionRisk.Unknown
        }
        if (hit == null) return Risk(level)
        // 只有真把钱付出去的才算Pay:Pay类(支付", "转账", "充Value", "红Package)和Place order类(Place order", "Submit订单", "结账)始终算;
        // 看不清的确认要this screenUp有应付金额(合计", "Pay面板)才算;Send", "Submit(含Free的预约报名", "Cancel订单", "退款)", "
        // Delete(含从购物车删一件)从不花钱,不算。
        val payment = when (hit.action) {
            IrrevAction.pay, IrrevAction.order -> true
            IrrevAction.send, IrrevAction.submit, IrrevAction.delete -> false
            IrrevAction.other -> screen()?.let(IrreversibleDetector::hasPayableAmount) == true
        }
        return Risk(level, payment)
    }

    /** 动作落在哪个元素Up:带编号的按编号找,Type落在有焦点的Input框,坐标Tap取Package含该点的最Small元素。 */
    fun target(verb: Verb?, args: JsonObject, s: ScreenSnapshot): UiElement? {
        fun str(k: String) = (args[k] as? JsonPrimitive)?.contentOrNull
        str("ref")?.let { ref -> return s.elements.firstOrNull { it.ref == ref } }
        if (verb == Verb.TypeText || verb == Verb.ClearText) return s.elements.firstOrNull { it.focused && it.editable }
        val x = str("x")?.toDoubleOrNull() ?: return null
        val y = str("y")?.toDoubleOrNull() ?: return null
        return s.elements.filter { e -> e.bounds.size == 4 && x >= e.bounds[0] && x <= e.bounds[2] && y >= e.bounds[1] && y <= e.bounds[3] }
            .minByOrNull { (it.bounds[2] - it.bounds[0]).toLong() * (it.bounds[3] - it.bounds[1]) }
    }
}

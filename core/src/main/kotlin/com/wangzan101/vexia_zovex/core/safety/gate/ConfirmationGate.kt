package com.wangzan101.vexia_zovex.core.safety.gate

import com.wangzan101.vexia_zovex.core.action.ConfirmChoice
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import com.wangzan101.vexia_zovex.core.screen.uistate.Hant
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import java.math.BigDecimal
import kotlin.math.abs

/** Model申报的一次要花钱的Actions;字段已去首尾空白", "截短,界面Up照此Show。[app] 是Package名。 */
data class ConfirmationRequest(val action: IrrevAction, val target: String, val content: String, val amount: String?, val app: String)

sealed interface DeclareResult {
    /** 申报的 App 和前台不一致(or读不到前台),不交给User。 */
    data object Mismatch : DeclareResult
    /** 本任务里User已经Refuse过同一 App 的同类Actions,不再问。 */
    data object Declined : DeclareResult
    /** Pay不走这里,走接管。 */
    data object Unsupported : DeclareResult
    data object Pending : DeclareResult
}

sealed interface Permit {
    data object Allowed : Permit
    /** NoneApprove。 */
    data object NoGrant : Permit
    /** 有Approve,但和这一步对不Up(or已过期);这次Approve已作废。 */
    data class Mismatch(val reason: String) : Permit
}

/**
 * User对一次要问的Actions(花钱", "拨号", "ResetClear)的Approve:放行它给的那一个匹配Actions。
 * Approve绑定申报Content:同一前台 App", "同类动作", "对象出Now屏Up(Send时在Title栏),Send时要发的字与申报相等,
 * 应付Context里申报的金额在屏Up;普通页面Up的价格", "待遇和区间不是应付金额,不参与核对;
 * Down一次要问的ActionsNone论对不对得Up都用掉它。Medium间点别处", "Swipe", "Back都不作废它(Approve的是那一步本身)。
 * 只能Approve这一次;只在一次任务内有效,任务From和Until时 [reset]。
 * 例外:能「这次任务内同类都Allow」的确认(见 [com.wangzan101.vexia_zovex.core.action.Risk.taskWide])User这样选了之后,
 * 同类([sameKind])的Next不再问([allowsForTask]),同样到任务Until为止。
 * 任务循环和界面Answer可能在不同线程,读写都加锁。
 */
class ConfirmationGate {
    private var pending: ConfirmationRequest? = null
    private var grant: ConfirmationRequest? = null
    private val declined = mutableSetOf<Pair<IrrevAction, String>>()
    /** 正在问的那次能不能选「这次任务内同类都Allow」。 */
    private var pendingTaskWide = false
    /** 这次任务内UserApprove过「同类都Allow」的那几类。 */
    private val taskGrants = mutableSetOf<SameKind>()

    /** [taskWide]:这次确认给不给「这次任务内同类都Allow」(见 [com.wangzan101.vexia_zovex.core.action.Risk.taskWide])。 */
    @Synchronized fun declare(req: ConfirmationRequest, foregroundApp: String?, taskWide: Boolean = false): DeclareResult {
        if (req.action == IrrevAction.pay) return DeclareResult.Unsupported
        if (req.action to req.app in declined) return DeclareResult.Declined
        if (foregroundApp == null || foregroundApp != req.app) return DeclareResult.Mismatch
        pending = req
        pendingTaskWide = taskWide
        return DeclareResult.Pending
    }

    /** 这一步(Tools声明要问的申报)属于User这次任务里已经Approve过「同类都Allow」的那类。 */
    @Synchronized fun allowsForTask(ask: ConfirmationRequest): Boolean = sameKind(ask) in taskGrants

    /** [step] 是Answer所在的Steps(Approve不按Steps过期,参数只为Calls方一致)。 */
    fun decide(approved: Boolean, step: Int = 0) {
        decide(if (approved) ConfirmChoice.Once else ConfirmChoice.Deny, step)
    }

    /** 按User的Choose记一次性Approve。 */
    @Synchronized fun decide(choice: ConfirmChoice, step: Int) {
        val req = pending ?: return
        pending = null
        if (!choice.approved) {
            declined += req.action to req.app
            return
        }
        // 本任务内同类都Allow:记成这一类,不另留一次性Approve(否则这次放行没用掉它,会留到别的一步Up对不Up)
        if (choice == ConfirmChoice.Task && pendingTaskWide) taskGrants += sameKind(req) else grant = req
    }

    /**
     * [screen] 是此刻的一屏;[typing] 是这一步要Input并Enter的Text(type_text 时)。
     * [seen] 是View image找到的点复看确认过的所见Text:Reading the screen里NoneText(自绘界面)时,对象可以对它核,
     * 要发的字读不到也就不核(画面Up的字核不了)。有Approve时不论结果都用掉它。Pay永远不放行。
     */
    @Synchronized fun permits(hit: Irreversible, screen: ScreenSnapshot?, step: Int, typing: String? = null, seen: List<String> = emptyList()): Permit {
        val g = grant ?: return Permit.NoGrant
        grant = null
        val r = g
        val reason = when {
            hit.action == IrrevAction.pay -> "payment is never approved here"
            hit.action != r.action -> "approved ${r.action.name} but this step is ${hit.action.name}"
            screen?.packageName == null || screen.packageName != r.app -> "approved in ${r.app} but the screen shows ${screen?.packageName ?: "unknown"}"
            !targetShown(r, screen) && !(textless(screen) && seenShows(r, seen)) -> "the target \"${r.target}\" is not shown " + (if (r.action == IrrevAction.send) "in the title area" else "on the screen")
            r.action == IrrevAction.send && !contentMatches(r.content, screen, typing) && !(textless(screen) && seenShows(r, seen)) -> "the text to send is not exactly what was approved"
            amountBinds(hit, screen) && !amountShown(r.amount, screen, hit.matched) -> "the approved amount ${r.amount ?: "(none)"} is not on the screen"
            else -> return Permit.Allowed
        }
        return Permit.Mismatch(reason)
    }

    /**
     * 不在屏Up的一步(Tools声明了要问,如会Change动东西的 Root command):Approve的就是这一条,申报一字不差才放行。
     * 有Approve时不论结果都用掉它。
     */
    @Synchronized fun permitsExactly(ask: ConfirmationRequest, step: Int): Permit {
        val g = grant ?: return Permit.NoGrant
        grant = null
        return when {
            g != ask -> Permit.Mismatch("approved a different action than this one")
            else -> Permit.Allowed
        }
    }

    /** Reading the screen里一个带字的元素都None(自绘界面", "画布)。 */
    private fun textless(s: ScreenSnapshot) = s.elements.none { it.name.isNotBlank() }

    /** 申报的对象出Now复看确认过的所见Text里(至少两个字)。 */
    private fun seenShows(r: ConfirmationRequest, seen: List<String>): Boolean {
        val t = norm(r.target).take(MATCH_CHARS)
        return t.length >= 2 && seen.any { t in norm(it) }
    }

    /** 有一次已Approve", "还没用掉的Actions。 */
    val hasGrant: Boolean @Synchronized get() = grant != null

    /** UserApprove了", "还没被用掉的那次Actions;None为 null。 */
    val granted: ConfirmationRequest? @Synchronized get() = grant

    @Synchronized fun reset() {
        pending = null
        grant = null
        declined.clear()
        taskGrants.clear()
    }

    /**
     * 对象要在屏Up不可Edit的Text里(Input框里打的不算),至少两个字;
     * Send时只认屏幕顶部的Title栏(Chat对象的Name在那里),其余动作屏Up任何地方都行。
     */
    private fun targetShown(r: ConfirmationRequest, s: ScreenSnapshot): Boolean {
        val t = norm(r.target).take(MATCH_CHARS)
        if (t.length < 2) return false
        return s.elements.any { e ->
            !e.editable && t in norm(e.name) && (r.action != IrrevAction.send || (e.bounds.size == 4 && e.bounds[1] <= TITLE_BAND))
        }
    }

    /**
     * 要发的就是Approve的那段话:点Send时某个Input框里的字和它相等,type_text Enter时要Input的字和它相等。
     * 申报被截短(以 … 结尾)时比前缀。
     */
    private fun contentMatches(content: String, s: ScreenSnapshot, typing: String?): Boolean {
        val capped = content.endsWith("…")
        val c = norm(content.removeSuffix("…"))
        fun same(x: String) = norm(x).let { if (capped) it.startsWith(c) else it == c }
        if (typing != null) return same(typing)
        return s.elements.any { it.editable && !it.hint && same(it.name) }
    }

    /**
     * 金额是否参与这次核对,和风险分类Use同一个应付Context。明确Place order", "Tools声明的金额动作始终要金额;
     * 普通Submit", "Delete只有屏Up有合计orPay面板时才要,避免把页面里的区间or待遇当成Pay并反复要权。
     */
    private fun amountBinds(hit: Irreversible, s: ScreenSnapshot): Boolean = when (hit.action) {
        IrrevAction.order, IrrevAction.pay, IrrevAction.other -> true
        IrrevAction.send -> false
        IrrevAction.submit, IrrevAction.delete -> IrreversibleDetector.hasPayableAmount(s)
    }

    /**
     * 申报的金额只和屏Up带币种(¥/￥", "元", "$)的数比:「已售25件」「满25减3」不算;Input框和Notes语里的不算;
     * 紧挨着优惠", "减", "抵扣", "运费", "券", "红Package", "已省(or带负号)的金额不算。
     * 有合计/实付/应付/总计时:可Scroll区外的每个合计都要等于申报的金额;都在Scroll区里时看离按钮Recent的那个;
     * 合计字样在", "金额读不出(同一行后面几段拼起来也读不出)时不放行。
     * None合计时要等于可Scroll区之外最Large的那个金额。申报里None数字不放行。
     */
    private fun amountShown(amount: String?, s: ScreenSnapshot, button: String): Boolean {
        val declared = amount?.let { currencyFree(it) }?.let { NUMBER.find(it)?.value }?.toBigDecimalOrNull() ?: return false
        fun same(x: BigDecimal) = x.compareTo(declared) == 0
        val shown = s.elements.filter { !it.editable && !it.hint }
        val scrollables = s.elements.filter { it.scrollable }
        fun outside(e: UiElement) = scrollables.none { inside(e, it) }
        val labels = shown.filter { e -> TOTAL_LABELS.any { it in Hant.fold(e.name) } }
        if (labels.isNotEmpty()) {
            val totals = labels.map { it to totalOf(it, shown) }
            if (totals.any { it.second == null }) return false
            val out = totals.filter { outside(it.first) }
            if (out.isNotEmpty()) return out.all { same(it.second!!) }
            val b = shown.firstOrNull { it.name.trim() == button }
            val near = totals.minByOrNull { (e, _) -> if (b == null) -top(e) else abs(centerY(e) - centerY(b)) }!!
            return same(near.second!!)
        }
        val largest = shown.filter(::outside).flatMap { amounts(it.name) }.maxOrNull() ?: return false
        return same(largest)
    }

    /** 合计标签后面的金额:先看它自己,再把同一行Right边的几段按横向顺序拼Up去看。 */
    private fun totalOf(label: UiElement, shown: List<UiElement>): BigDecimal? {
        fun after(text: String) = TOTAL_LABELS.mapNotNull { w -> text.indexOf(w).takeIf { it >= 0 }?.let { text.substring(it + w.length) } }
            .firstNotNullOfOrNull { amounts(it).firstOrNull() }
        return after(Hant.fold(label.name)) ?: after(Hant.fold(IrreversibleDetector.rowText(label, shown)))
    }

    private fun currencyFree(t: String) = t.replace(THOUSANDS, " ")

    /** 带币种的金额,去掉紧挨着优惠一类字样or带负号的。 */
    private fun amounts(name: String): List<BigDecimal> {
        val t = currencyFree(Hant.fold(name))
        return CURRENCY.findAll(t).filter { m ->
            val before = t.substring(maxOf(0, m.range.first - DISCOUNT_WINDOW), m.range.first)
            DISCOUNTS.none { it in before } && !before.trimEnd().endsWith("-")
        }.mapNotNull { m -> m.groupValues[1].ifEmpty { m.groupValues[2] }.toBigDecimalOrNull() }.toList()
    }

    private fun top(e: UiElement) = if (e.bounds.size == 4) e.bounds[1] else 0
    private fun centerY(e: UiElement) = if (e.bounds.size == 4) (e.bounds[1] + e.bounds[3]) / 2 else 0

    private fun inside(c: UiElement, p: UiElement): Boolean {
        val a = c.bounds; val b = p.bounds
        return a.size == 4 && b.size == 4 && a[0] >= b[0] && a[1] >= b[1] && a[2] <= b[2] && a[3] <= b[3]
    }


    private fun norm(s: String) = s.filterNot { it.isWhitespace() }.lowercase()

    /** 「同类」:同一种动作", "同一个 App(orCapabilities)", "同一个对象;Content不算(每次存的Files名", "发的字可以不同)。 */
    data class SameKind(val action: IrrevAction, val app: String, val target: String)

    companion object {
        fun sameKind(r: ConfirmationRequest) = SameKind(r.action, r.app, r.target.trim())

        const val MATCH_CHARS = 20
        /** Send对象要在这条线(0–999)以Up:屏幕顶部约 15% 的Title栏。 */
        const val TITLE_BAND = 150
        private val NUMBER = Regex("\\d+(\\.\\d+)?")
        private val CURRENCY = Regex("[¥￥$＄]\\s*(\\d+(?:\\.\\d+)?)|(\\d+(?:\\.\\d+)?)\\s*元")
        private val THOUSANDS = Regex("(?<=\\d),(?=\\d{3}(?!\\d))")
        private val TOTAL_LABELS = IrreversibleDetector.TOTAL_LABELS
        private val DISCOUNTS = listOf("优惠", "减", "抵扣", "运费", "券", "红Package", "已省")
        private const val DISCOUNT_WINDOW = 4
    }
}

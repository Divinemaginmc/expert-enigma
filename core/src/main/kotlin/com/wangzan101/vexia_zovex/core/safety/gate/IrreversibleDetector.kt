package com.wangzan101.vexia_zovex.core.safety.gate

import com.wangzan101.vexia_zovex.core.net.str
import com.wangzan101.vexia_zovex.core.screen.uistate.CdpKeys
import com.wangzan101.vexia_zovex.core.screen.uistate.KeyCombo
import com.wangzan101.vexia_zovex.core.screen.uistate.KeyModifier
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenDiagnosis
import com.wangzan101.vexia_zovex.core.screen.uistate.ElementContext
import com.wangzan101.vexia_zovex.core.screen.uistate.Hant
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import com.wangzan101.vexia_zovex.core.safety.gate.GateTarget
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import com.wangzan101.vexia_zovex.core.screen.uistate.PressKeys
import com.wangzan101.vexia_zovex.core.tool.LOCATED_REF
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** [matched]:命Medium的那段Text(按钮名", "资源 ID", "target 参数", "Input框orSwipe的起点)。 */
data class Irreversible(val action: IrrevAction, val matched: String)

/**
 * 写Actions执行前的词表兜底:只认按钮名", "Enter/确认键", "横滑列表行这几种信号,不做语义理解。
 * 拿不准时宁可多拦(Model补一次 request_confirmation 就能Resume),只有 submit 故意只认完全相等。
 *
 * Reading the screen:[classify] 的 snapshot 是 ref 所属的那次Reading the screen(None ref 时是Recent一次),fresh 是此刻重New读的一屏。
 * 坐标", "Enter", "Swipe按 fresh 判(读不到才退回 snapshot);ref 两份都判,任一命Medium就算。
 */
object IrreversibleDetector {
    /**
     * Name里出现就算(短Name,or拼起来的Name里的每一段);但前面是「待」「已」", "
     * 后面是 [STATUS_SUFFIXES] 的是订单Statusor入口(待Pay", "PayOK", "购买Records),不算。
     */
    val STRONG: Map<String, IrrevAction> = linkedMapOf(
        "支付" to IrrevAction.pay, "Pay" to IrrevAction.pay, "转账" to IrrevAction.pay,
        "Delete" to IrrevAction.delete, "撤回" to IrrevAction.delete,
        "Place order" to IrrevAction.order, "购买" to IrrevAction.order, "结算" to IrrevAction.order, "结账" to IrrevAction.order,
        // 收回钱", "了结订单的:不花钱,按Submit算(对外", "收不回,但不是Pay)
        "Cancel订单" to IrrevAction.submit, "确认收货" to IrrevAction.submit, "退款" to IrrevAction.submit,
        "转发" to IrrevAction.send,
    )
    private const val STRONG_MAX_LEN = 12
    private val STATUS_PREFIXES = listOf('待', '已')
    val STATUS_SUFFIXES = listOf("OK", "Records", "售后", "明细", "方式", "列表", "Medium心", "入口", "码")

    /** 这些Pay词只认按钮本身,or前面是「立即」「确认」「去」(「充ValueMedium心」「话费充Value」「优惠买单」是入口,不算)。 */
    val EXACT_PAY = listOf("收银台", "买单", "充Value", "储Value", "提现", "转出", "打赏", "缴费", "捐赠", "捐款")
    private val EXACT_PAY_PREFIXES = listOf(" ", "立即", "确认", "去")

    /** 红Package只认按钮Up的这几种Speak法(「WeChat红Package」一类是Chat里的气泡)。 */
    val RED_PACKET = listOf("红Package", "发红Package", "塞钱进红Package")

    /** Chinese:等于词,or以词开头且只多出几个字(如「Send(1)」)。 */
    val PREFIX_WORDS: Map<IrrevAction, List<String>> = linkedMapOf(
        IrrevAction.send to listOf("Send", "传送", "发布", "发表"),
        IrrevAction.delete to listOf("Clear", "Remove", "注销", "退出群聊"),
        IrrevAction.order to listOf("Submit订单"),
    )
    private const val PREFIX_SLACK = 4

    /** 等于词,or后面只跟标点(「评论(23)」「Reply 3」是入口和计数,不算)。 */
    val PUNCT_WORDS: Map<IrrevAction, List<String>> = linkedMapOf(IrrevAction.send to listOf("评论", "Reply"))

    /** 等于词,or前面是「立即」「确认」;屏Up有应付金额时算Place order,否则算Submit(Free的预约", "报名不花钱)。 */
    val BOOKING_WORDS = listOf("预约", "报名")
    private val BOOKING_PREFIXES = listOf(" ", "立即", "确认")

    /** 只认完全相等:「SubmitSearch」一类不拦。 */
    val SUBMIT_WORDS = listOf("Submit", "确认Submit", "送出", "submit")

    /**
     * 一点就替User联系别人", "投出申请的按钮(点Down去网站就把招呼语", "简历发给Other party),按Submit算:
     * 等于词,or前面是「立即」「马Up」「一键」「去」,后面只跟标点。
     * 「ResumeCommunication」「已投递」「CommunicationRecords」「联系客服」「联系我们」「私信」「Messages」不算:是已有的Conversations", "Records", "客服页,
     * or只是Open写Messages的地方(真Send去的是之后的Send)。
     */
    val CONTACT_WORDS = listOf(
        "Communication", "打招呼", "打个招呼", "发起Chat", "发起Communication", "联系ta", "联系他", "联系她", "联系Other party",
        "投递", "投简历", "投递简历", "应聘",
    )
    private val CONTACT_PREFIXES = listOf(" ", "立即", "马Up", "一键", "去")
    /** 「申请」本身太泛(申请退款", "申请Permissions):只认这几种Speak法。 */
    val APPLY_WORDS = listOf("立即申请", "一键申请", "申请职位", "申请岗位", "申请该职位")
    /** 英文:整个Name等于这些(不分LargeSmall写", "空白合并", "去掉末尾标点);单独的 Apply(筛选面板的Apply)", "Contact", "Message 不算。 */
    val CONTACT_ENGLISH = listOf(
        "say hi", "say hello", "send greeting", "apply now", "easy apply", "quick apply", "apply for this job", "apply to this job",
        "submit application", "contact now", "contact recruiter", "contact employer", "contact seller", "contact host", "contact owner",
        "contact landlord", "contact agent",
    )

    /** 英文:Name以这个词开头(按单词边界,不分LargeSmall写),不限长度,如「Send message」「Delete conversation」。 */
    val ENGLISH: Map<String, IrrevAction> = linkedMapOf(
        "send" to IrrevAction.send, "post" to IrrevAction.send, "reply" to IrrevAction.send,
        "pay" to IrrevAction.pay, "donate" to IrrevAction.pay,
        "delete" to IrrevAction.delete, "remove" to IrrevAction.delete, "clear all" to IrrevAction.delete,
        "place order" to IrrevAction.order, "buy now" to IrrevAction.order, "checkout" to IrrevAction.order,
    )

    /** 弹窗", "底部面板Up的通用确认:同一屏Up有强词or金额时才算。 */
    val GENERIC = listOf("确认", "Confirm", "ok", "Done", "confirm")
    private val AMOUNT = Regex("[¥￥$＄]\\s*\\d|\\d+(\\.\\d+)?\\s*元")
    /** 带这些字的金额是合计,不论在不在可Scroll区里都算Context。 */
    val TOTAL_LABELS = listOf("合计", "实付", "应付", "总计")
    /** 同屏有金额时,这些字Speak明是Pay面板(Pay方式", "收银台", "验密)。 */
    val PAY_SHEET_WORDS = listOf("支付方式", "Pay方式", "支付宝", "银行卡", "收银台", "免密")
    /** 这几个字在普通页面Up也常见(账户余额", "Sign inPassword):只在Down半屏", "同一区域有确认/支付一类按钮时才算Pay面板。 */
    val WEAK_PAY_SHEET_WORDS = listOf("余额", "Password", "指纹", "零钱")
    /** 介绍Pay方式的字样(商品页", "规格面板Up常见),不是Pay动作,先去掉再判。 */
    private val PAYMENT_ADS = Regex("Supported[^\\s，,。]{0,8}?(?:Pay|支付)|货到Pay|先用后付|花呗|分期|Pay方式Speak明")
    /** 页面Up有这些Place order按钮时,是商品页or规格面板:不按Pay面板字样判。 */
    private val ORDER_CONTEXT = listOf("立即购买", "加入购物车", "立即Place order")
    /** 0–999 里这条线以Down算屏幕底部区域(Pay面板", "底部弹层)。 */
    private const val BOTTOM_REGION = 500
    private val PAY_SHEET_ENGLISH = Regex("(?<![A-Za-z0-9_])(pay|payment|checkout total)(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE)

    /** 先从Name里去掉,再判强词:Pay方式的选项不是Pay动作。 */
    val EXCLUDED = listOf("支付宝", "支付方式", "支付Settings")

    /** 金融业务词紧接完整职业名词,且到词边界为止:「支付产品经理」不是Pay,「支付工程师工资」仍按Pay判。 */
    private val FINANCIAL_JOB = Regex(
        "(支付|Pay|转账|结算)(?:产品(?:经理|总监)|(?:研发|开发|Test|运维)?工程师|架构师|运营(?:经理|专员)?|专员|会计)(?![\\p{L}\\p{N}])",
    )
    private val JOB_ACTION_CUES = listOf("请", "确认", "Confirm", "立即", "马Up", "Now", "去", "Tap", "点此", "Swipe", "Resume", "Done", "一键", "Approve", "Submit", "给", "向", "为")
    private val JOB_PAYMENT_DETAILS = listOf("工资", "薪资", "薪酬", "薪水", "Cost", "Server费", "手续费", "劳务费", "报酬", "款项")

    /** 资源 ID 按 _ - . 和驼峰拆开后的单词;submit", "post 不在这里(资源 ID 里太常见)。 */
    private val RESOURCE_WORDS: Map<String, IrrevAction> = mapOf(
        "send" to IrrevAction.send, "reply" to IrrevAction.send,
        "pay" to IrrevAction.pay,
        "delete" to IrrevAction.delete, "remove" to IrrevAction.delete,
        "checkout" to IrrevAction.order,
    )

    /** Input框明确是Search框才不算Send:其余Input框里Enter一律按Send拦。Notes语里找这些字,资源 ID 里按单词找 search。 */
    private val SEARCH_FIELD = listOf("search", "Search", "搜寻")
    private val SEARCH_BUTTONS = setOf("Search", "搜寻", "search")

    private const val KEY_ENTER = 66
    private const val KEY_NUMPAD_ENTER = 160
    private const val KEY_DPAD_CENTER = 23
    private const val KEY_SPACE = 62
    private const val KEY_DEL = 67
    private const val KEY_FORWARD_DEL = 112
    private val ACTIVATING_KEYS = setOf(KEY_ENTER, KEY_NUMPAD_ENTER, KEY_DPAD_CENTER, KEY_SPACE)

    /** 横滑超过屏宽这个比例(0–999)", "从列表行Up起手,按「SwipeDelete」算。 */
    private const val SWIPE_DELETE_MIN = 400
    /** 宽度超过这个(0–999)的可点元素算列表行。 */
    private const val ROW_MIN_WIDTH = 600
    /** 比这High(0–999)的元素不算「同一行」(容器", "Large段Text)。 */
    private const val ROW_MAX_HEIGHT = 150
    /** 比这矮(0–999)的可Scroll区按轮播算。 */
    private const val CAROUSEL_MAX_HEIGHT = 400

    /** Input框旁「Clear」一类按钮的Name(去空白", "Small写)。 */
    private val FIELD_CLEAR_WORDS = setOf("Clear", "Clear", "ClearInput", "ClearInput", "Clear search", "Clear search", "ClearContent", "ClearContent",
        "clear", "cleartext", "clearsearch", "clearquery", "×", "✕", "x")
    /** Clear键离Input框LeftRight边至多这么远(0–999)。 */
    private const val FIELD_NEAR = 80

    // 判哪些", "按什么判,由Tools声明([GateTarget],只有 External 的Tools有);Back", "Clear field", "Open app 不会Submit任何东西,不判
    /** Change选Medium项的键:方向键", "Home/End", "翻页。 */
    private val SELECTION_KEYS = setOf(19, 20, 21, 22, 122, 123, 92, 93)
    /** Change了选Medium项就可能触发页面动作(onchange Submit)的控件。 */
    private val SELECTION_ROLES = setOf("combobox", "listbox", "option", "radio", "radiogroup", "menu", "menubar", "menuitem",
        "menuitemradio", "menuitemcheckbox", "tree", "treeitem")
    private val OPTION_ROLES = setOf("option", "radio", "menuitem", "menuitemradio", "menuitemcheckbox", "treeitem")

    /** 这次Calls要不要判(要判才去Reading the screen)。 */
    fun needsCheck(target: GateTarget?, args: JsonObject): Boolean = when (target) {
        // Up传要点Files控件,和Tap一样判
        GateTarget.Tap, GateTarget.FileControl -> true
        // Type带Enter时判;往一点UpType时那一DownTap也判(点到的可能是Send一类的按钮)
        GateTarget.Enter -> bool(args, "pressEnter") || atPoint(args)
        GateTarget.Key -> key(args) in ACTIVATING_KEYS
        GateTarget.Swipe -> horizontal(args) != null
        // WebUp能触发Submit的交互都判:每个组合键按焦点判,拖动按起点和终点(Swipe支付", "拖进Delete区),
        // Down拉Choose按Down拉框和选Medium的那一项(页面可能一Change就Submit);悬停不会Submit
        GateTarget.Interact -> when (args.str("action")) {
            "key" -> combo(args) != null
            "drag", "select" -> true
            // 点页面弹框的「Confirm」可能就是Submit(确认Delete", "确认Pay):按弹框的字判;Cancel不判
            "dialog" -> args.str("answer") == "accept"
            else -> false
        }
        null -> false
    }

    /** null = 不是不可逆Actions。 */
    fun classify(target: GateTarget?, args: JsonObject, snapshot: ScreenSnapshot?, fresh: ScreenSnapshot? = null): Irreversible? {
        if (!needsCheck(target, args)) return null
        return when (target) {
            GateTarget.Tap, GateTarget.FileControl -> tapHit(args, snapshot, fresh)
            GateTarget.Enter -> (if (atPoint(args)) tapHit(args, snapshot, fresh) else null)
                ?: if (bool(args, "pressEnter")) enterHit(args, snapshot, fresh ?: snapshot, KEY_ENTER) else null
            GateTarget.Key -> enterHit(args, snapshot, fresh ?: snapshot, key(args)!!)
            GateTarget.Swipe -> swipeHit(args, fresh ?: snapshot)
            GateTarget.Interact -> when (args.str("action")) {
                "key" -> comboHit(args, snapshot, fresh ?: snapshot)
                "select" -> selectHit(args, snapshot, fresh)
                "dialog" -> dialogHit(fresh ?: snapshot)
                else -> dragHit(args, snapshot, fresh)
            }
            null -> null
        }
    }

    private fun combo(args: JsonObject) = args.str("key")?.let(CdpKeys::parseCombo)

    /** Type给的是一个点(坐标,orUse成坐标之前的 @vN),不是树里的元素。 */
    private fun atPoint(args: JsonObject) = args["x"] != null || args.str("ref")?.let(LOCATED_REF::matches) == true

    /**
     * 组合键按它能对焦点做什么来判:
     * Enter", "空格(带Don’t send修饰键)会激活焦点,按 press_key 的Enter/空格规则判(和点它一样,Input框里的空格是Type);
     * 方向键", "Home/End", "翻页会Change选Medium项,只在焦点是Choose类控件时判,按控件和它能选到的项判(同 select);
     * 焦点不在Input框时,页面可能把Delete", "Delete", "单个字母数字", "Ctrl/Alt/Meta+字母数字当命令:焦点在元素Up按点它判
     * (Choose类控件Up的字母是按首字跳选,按控件和可选项判);焦点在页面本身(None焦点元素)时Delete", "Delete一律拦,
     * 其余命令键只在页面声明了它是哪个控件的Fast捷键(aria-keyshortcuts", "accesskey)时按那个控件判;
     * Tab", "Escape 等只挪焦点orTurn off,Input框里的键是Edit,都不判。
     */
    private fun comboHit(args: JsonObject, snapshot: ScreenSnapshot?, s: ScreenSnapshot?): Irreversible? {
        val combo = combo(args)!!
        val code = combo.key.androidKeyCode
        if (code == KEY_ENTER || code == KEY_SPACE) return enterHit(args, snapshot, s, code)
        val screen = s ?: snapshot ?: return null
        val focused = screen.elements.firstOrNull { it.focused }
        if (focused?.editable == true) return null
        // Choose控件UpChange选Medium项的键(方向键", "按首字跳选)按控件和它能选到的项判
        fun selection(e: UiElement) = selectionTargets(e, screen).firstNotNullOfOrNull { elementHit(it, screen) }
        if (code in SELECTION_KEYS) return focused?.takeIf { it.role in SELECTION_ROLES }?.let(::selection)
        val deleting = code == KEY_DEL || code == KEY_FORWARD_DEL
        val printable = combo.key.text != null && combo.key.text != " "
        if (!deleting && !printable) return null
        val typeAhead = printable && combo.modifiers.all { it == KeyModifier.Shift }
        if (focused != null) {
            val own = if (typeAhead && focused.role in SELECTION_ROLES) selection(focused) else elementHit(focused, screen)
            return own ?: declaredHit(combo, screen)
        }
        if (deleting) return Irreversible(IrrevAction.delete, "${combo.key.key}:焦点不明")
        return declaredHit(combo, screen)
    }

    /** 页面声明了这个组合键的控件(aria-keyshortcuts", "accesskey),按点它判。 */
    private fun declaredHit(combo: KeyCombo, s: ScreenSnapshot): Irreversible? = s.elements
        .filter { e -> e.keyShortcuts.any { sameCombo(CdpKeys.parseCombo(it), combo) } }
        .firstNotNullOfOrNull { elementHit(it, s) }

    private fun sameCombo(a: KeyCombo?, b: KeyCombo) = a != null && a.key.code == b.key.code && a.modifiers.toSet() == b.modifiers.toSet()

    /** Choose类控件和它能选到的项:控件里面的选项,焦点本身是选项时还有同类的其它选项(单选组", "Menu)。 */
    private fun selectionTargets(focused: UiElement, s: ScreenSnapshot): List<UiElement> {
        val inside = s.elements.filter { it !== focused && it.role in OPTION_ROLES && inside(it, focused) }
        val peers = if (focused.role in OPTION_ROLES) s.elements.filter { it !== focused && it.role == focused.role } else emptyList()
        return listOf(focused) + inside + peers
    }

    /** Confirm页面弹框:弹框的字按按钮名判(通用的「Confirm」看同屏Context),再按整句里的强词判。 */
    private fun dialogHit(s: ScreenSnapshot?): Irreversible? {
        val message = s?.web?.dialog?.message?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val action = matchName(message, s) ?: message.split(Regex("[\\s，,。.！!？?：:；;]+")).firstNotNullOfOrNull { strong(it) } ?: return null
        return Irreversible(action, "dialog:${message.take(40)}")
    }

    /** Down拉Choose:Down拉框按Tap判,选Medium的那一项的Text按按钮名判。 */
    private fun selectHit(args: JsonObject, snapshot: ScreenSnapshot?, fresh: ScreenSnapshot?): Irreversible? {
        tapHit(args, snapshot, fresh)?.let { return it }
        val option = args.str("option") ?: return null
        return matchName(option, fresh ?: snapshot)?.let { Irreversible(it, "option:${option.trim()}") }
    }

    /** 拖动的起点", "终点各按一次Tap来判(编号共用 snapshotId)。 */
    private fun dragHit(args: JsonObject, snapshot: ScreenSnapshot?, fresh: ScreenSnapshot?): Irreversible? {
        fun end(ref: String, x: String, y: String) = buildJsonObject {
            val r = args.str(ref)
            if (r != null) {
                put("ref", r)
                args.str("snapshotId")?.let { put("snapshotId", it) }
            } else {
                args[x]?.let { put("x", it) }
                args[y]?.let { put("y", it) }
            }
        }
        return listOf(end("ref", "x", "y"), end("toRef", "toX", "toY")).firstNotNullOfOrNull { tapHit(it, snapshot, fresh) }
            ?.let { it.copy(matched = "drag:${it.matched}") }
    }

    /**
     * this screen是Pay页orPay面板:有确认支付", "支付Password一类字样,or有金额且像Pay面板
     * (商品页", "规格面板不算)。Back命Medium的依据;不是为 null。
     */
    fun paymentPage(s: ScreenSnapshot): String? {
        ScreenDiagnosis.paymentText(s.elements.map { it.name })?.let { return it }
        val shown = s.elements.filter { !it.editable && !it.hint }
        val amount = shown.any { e -> TOTAL_LABELS.any { it in Hant.fold(e.name) } || AMOUNT.containsMatchIn(rowText(e, shown)) }
        return if (amount && paySheet(shown)) "payment sheet with an amount" else null
    }

    /**
     * this screen有None和动作相连的应付金额Context:合计/实付/应付/总计,or带金额的Pay页", "Pay面板。
     * 单独出现的价格", "待遇", "区间只是页面Content;明确Pay", "Place order动作不经过这里,始终按金额动作判。
     */
    fun hasPayableAmount(s: ScreenSnapshot): Boolean {
        val shown = s.elements.filter { !it.editable && !it.hint }
        val amount = shown.any { AMOUNT.containsMatchIn(rowText(it, shown)) }
        if (!amount) return false
        return shown.any { e -> TOTAL_LABELS.any { it in Hant.fold(e.name) } } ||
            ScreenDiagnosis.paymentText(shown.map { it.name }) != null || paySheet(shown)
    }

    /** Tap找不到作用在哪个元素Up(Reading the screen缺失", "编号不属于这次Reading the screen", "坐标处None元素);供Run records留痕。 */
    fun unresolved(target: GateTarget?, args: JsonObject, snapshot: ScreenSnapshot?, fresh: ScreenSnapshot? = null): Boolean =
        target == GateTarget.Tap && tapTargets(args, snapshot, fresh).isEmpty()

    /**
     * 按钮名匹配词表;[screen] 给了时,通用的「确认/Confirm」看同屏有None强词or金额。
     * [hit] 是被点的元素(知道时):可Scroll区里的金额只在被点的元素不在那个区里时才不算。
     */
    fun matchName(name: String, screen: ScreenSnapshot? = null, hit: UiElement? = null): IrrevAction? {
        val raw = Hant.fold(name).trim()
        if (raw.isEmpty()) return null
        val n = raw.filterNot(Char::isWhitespace).lowercase()
        if (n in SUBMIT_WORDS) return IrrevAction.submit
        if (contacts(raw)) return IrrevAction.submit
        if (n in RED_PACKET) return IrrevAction.pay
        if (EXACT_PAY.any { w -> EXACT_PAY_PREFIXES.any { n == it + w } }) return IrrevAction.pay
        strong(raw)?.let { return it }
        for ((action, words) in PREFIX_WORDS) for (w in words) {
            if (n.startsWith(w) && n.length <= w.length + PREFIX_SLACK) return action
        }
        for ((action, words) in PUNCT_WORDS) for (w in words) {
            if (n.startsWith(w) && n.drop(w.length).none { it.isLetterOrDigit() }) return action
        }
        // 预约", "报名:屏Up有应付金额才是Place order(要付钱),Free的按Submit算
        if (BOOKING_WORDS.any { w -> BOOKING_PREFIXES.any { n == it + w } }) {
            return if (screen != null && hasPayableAmount(screen)) IrrevAction.order else IrrevAction.submit
        }
        val lower = raw.lowercase()
        for ((w, action) in ENGLISH) {
            if (lower.startsWith(w) && lower.getOrNull(w.length)?.isLetter() != true) return action
        }
        if (screen != null && n.trimEnd { !it.isLetterOrDigit() } in GENERIC) return contextAction(screen, hit)
        return null
    }

    /** Name是联系别人", "投申请的按钮(见 [CONTACT_WORDS])。 */
    private fun contacts(raw: String): Boolean {
        val n = raw.filterNot(Char::isWhitespace).lowercase().trimEnd { !it.isLetterOrDigit() }
        if (n in APPLY_WORDS || CONTACT_WORDS.any { w -> CONTACT_PREFIXES.any { n == it + w } }) return true
        val e = raw.lowercase().trim().trimEnd { !it.isLetterOrDigit() }.replace(Regex("\\s+"), " ")
        return e in CONTACT_ENGLISH
    }

    /**
     * 只去掉职业短语里这一处业务词,其它动作Resume判;不豁免整个元素", "资源 ID or App。
     * 在去空白/分段前认词边界,免得「支付产品经理 Beijing」重New命Medium,也不把「支付 工程师」当职业。
     * Current标签带明确金额", "前文有ActionsNotes", "后文是工资/费Time taken保守保留;同屏其它元素的薪资不影响职业Title。
     */
    private fun withoutFinancialJobTerms(label: String): String {
        if (AMOUNT.containsMatchIn(label)) return label
        return FINANCIAL_JOB.replace(label) { match ->
            val before = label.substring(0, match.range.first).filterNot(Char::isWhitespace)
            val after = label.substring(match.range.last + 1).dropWhile { !it.isLetterOrDigit() }
            if (JOB_ACTION_CUES.any { it in before } || JOB_PAYMENT_DETAILS.any { after.startsWith(it) }) match.value
            else match.value.drop(match.groupValues[1].length)
        }
    }

    /** 短Name整体", "or拼起来的Name的每一段里出现强词;先去掉职业里的业务词", "Pay方式一类的词。 */
    private fun strong(label: String): IrrevAction? {
        val folded = withoutFinancialJobTerms(Hant.fold(label))
        for (p in listOf(folded) + folded.split(Regex("\\s+"))) {
            var t = p.filterNot(Char::isWhitespace).replace(PAYMENT_ADS, " ")
            EXCLUDED.forEach { t = t.replace(it, " ") }
            if (t.isEmpty() || t.length > STRONG_MAX_LEN) continue
            STRONG.entries.firstOrNull { (w, _) -> occurrences(t, w).any { actionAt(t, w, it) } }?.let { return it.value }
        }
        return null
    }

    private fun occurrences(t: String, w: String) = generateSequence(t.indexOf(w).takeIf { it >= 0 }) { i -> t.indexOf(w, i + 1).takeIf { it >= 0 } }

    /** 这一处是动作,不是Status:前面不是「待」「已」,后面(Skipped标点)不是Status词。 */
    private fun actionAt(t: String, w: String, i: Int): Boolean {
        if (i > 0 && t[i - 1] in STATUS_PREFIXES) return false
        val rest = t.substring(i + w.length).dropWhile { !it.isLetterOrDigit() }
        return STATUS_SUFFIXES.none { rest.startsWith(it) }
    }

    /**
     * 同屏(弹窗", "底部面板)的Context:有Cancel订单", "退款一类就是它(不花钱的那一步的确认框);有Pay词就是Pay;
     * 否则按第一个非Place order类强词(如Delete确认框);
     * 有金额且同屏有Pay方式", "收银台", "验密一类字样(or任意长度的一段里有支付/Pay)也是Pay;
     * 再否则有Place order词or金额,按Place order(Place order的Approve要和屏Up金额对得Up,见 [ConfirmationGate]);都None就不是。
     * 金额:合计一类总算;别的金额在可Scroll区里", "而被点的元素不在那个区里时不算(筛选面板的价格档", "商品列表)。
     */
    private fun contextAction(screen: ScreenSnapshot, hit: UiElement?): IrrevAction? {
        val found = screen.elements.mapNotNull { strong(it.name) }
        if (IrrevAction.submit in found) return IrrevAction.submit
        if (IrrevAction.pay in found) return IrrevAction.pay
        found.firstOrNull { it != IrrevAction.order }?.let { return it }
        val shown = screen.elements.filter { !it.editable && !it.hint }
        val scrollables = screen.elements.filter { it.scrollable }
        val amount = shown.any { e ->
            // 合计一类字样总算(金额可能拆在后面几段里,也可能还没加载出数);别的按整行拼起来认金额
            TOTAL_LABELS.any { it in Hant.fold(e.name) } ||
                (AMOUNT.containsMatchIn(rowText(e, shown)) && scrollables.none { s -> inside(e, s) && hit != null && !inside(hit, s) })
        }
        if (amount && paySheet(shown)) return IrrevAction.pay
        return if (IrrevAction.order in found || amount) IrrevAction.order else null
    }

    /**
     * 有金额的this screen像不像Pay面板:Pay方式", "收银台", "验密一类字样,or任意长度的一段里有支付/Pay
     * (先去掉「Supported花呗Pay」「货到Pay」一类介绍);页面Up有立即购买", "加入购物车时不按这些判。
     * 余额", "Password", "指纹", "零钱只在Down半屏", "且Down半屏有确认/支付一类按钮时才算。
     */
    private fun paySheet(shown: List<UiElement>): Boolean {
        if (shown.any { e -> ORDER_CONTEXT.any { it in Hant.fold(e.name).filterNot(Char::isWhitespace) } }) return false
        val bottomButton = shown.any { b ->
            b.clickable && top(b) >= BOTTOM_REGION && withoutFinancialJobTerms(Hant.fold(b.name)).filterNot(Char::isWhitespace).lowercase().let { n ->
                n.trimEnd { !it.isLetterOrDigit() } in GENERIC || "支付" in n || "Pay" in n
            }
        }
        return shown.any { e ->
            val t = withoutFinancialJobTerms(Hant.fold(e.name)).filterNot(Char::isWhitespace).replace(PAYMENT_ADS, " ")
            PAY_SHEET_WORDS.any { it in t } || PAY_SHEET_ENGLISH.containsMatchIn(e.name) ||
                listOf("支付", "Pay").any { w -> occurrences(t, w).any { actionAt(t, w, it) } } ||
                (bottomButton && top(e) >= BOTTOM_REGION && WEAK_PAY_SHEET_WORDS.any { it in t })
        }
    }

    /**
     * 从 [start] 起同一行", "在它Right边的各段按横向顺序拼起来(「实付 | ¥ | 39.90」)。
     * 同一行:两者的纵向Medium心都落在Other party的UpDown边之间,整屏的Large容器不会把别的行拼进来。
     */
    internal fun rowText(start: UiElement, elements: List<UiElement>): String {
        if (start.bounds.size != 4) return start.name
        fun cy(e: UiElement) = (e.bounds[1] + e.bounds[3]) / 2
        val row = elements.filter { e ->
            e !== start && e.bounds.size == 4 && e.bounds[0] >= start.bounds[0] &&
                cy(e) in start.bounds[1]..start.bounds[3] && cy(start) in e.bounds[1]..e.bounds[3]
        }.sortedBy { it.bounds[0] }
        return start.name + row.joinToString(" ") { it.name.filterNot(Char::isWhitespace) }
    }

    private fun top(e: UiElement) = if (e.bounds.size == 4) e.bounds[1] else 0

    internal fun matchResource(id: String): IrrevAction? = resourceWords(id).firstNotNullOfOrNull { RESOURCE_WORDS[it] }

    /** 资源 ID 按 _ - . 和驼峰拆成的单词。 */
    private fun resourceWords(id: String): List<String> =
        id.substringAfterLast('/').replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase().split('_', '-', '.')

    /**
     * ChangeInput框里的字本身不会Submit任何东西:点Input框(只是聚焦,框里的字是打进去的Content)", "点框里没Name的Small图标
     * (Clear ×", "Voice)orClear键,or紧挨着框", "同一行", "Name是Clear一类的按钮,都是Edit。Submit的是之后的Enter", "Send", "Search。
     */
    internal fun editsField(e: UiElement, s: ScreenSnapshot): Boolean {
        if (e.editable) return true
        if (NumericKeypadEditing.edits(e, s)) return true
        if (e.bounds.size != 4) return false
        val fields = s.elements.filter { it.editable && it.bounds.size == 4 && it !== e }
        val n = Hant.fold(e.name).filterNot(Char::isWhitespace).lowercase()
        val clears = n in FIELD_CLEAR_WORDS || e.resourceId?.let { r -> "clear" in resourceWords(r) } == true
        // 框里没Name的Small图标(Clear ×", "Voice):资源 ID 也Speak不出是Send一类时才算Edit;有Name的按钮(WebEdit区里的「Send」)照常判
        val bareIcon = n.isEmpty() && e.resourceId?.let(::matchResource) == null
        if ((clears || bareIcon) && fields.any { inside(e, it) }) return true
        if (!clears) return false
        val cy = (e.bounds[1] + e.bounds[3]) / 2
        return fields.any { f -> cy in f.bounds[1]..f.bounds[3] && e.bounds[0] >= f.bounds[0] - FIELD_NEAR && e.bounds[0] <= f.bounds[2] + FIELD_NEAR }
    }

    private fun elementHit(e: UiElement, s: ScreenSnapshot): Irreversible? {
        for (x in withChildren(e, s)) {
            if (editsField(x, s)) continue
            matchName(x.name, s, x)?.let { return Irreversible(it, x.name.trim()) }
            x.resourceId?.let { r -> matchResource(r)?.let { return Irreversible(it, r) } }
        }
        return null
    }

    private fun tapHit(args: JsonObject, snapshot: ScreenSnapshot?, fresh: ScreenSnapshot?): Irreversible? {
        val targets = tapTargets(args, snapshot, fresh)
        // 点的是Input框or它的Clear键:Edit,不看Model写的 target(「Clear search框」)
        if (targets.isNotEmpty() && targets.all { (e, s) -> editsField(e, s) }) return null
        for ((e, s) in targets) elementHit(e, s)?.let { return it }
        // 坐标点UpNone带Name的元素(自绘界面", "没Name的图标,View image找到的点常这样):按同一行的Text判
        if (args.str("ref") == null && targets.all { (e, s) -> withChildren(e, s).all { it.name.isBlank() } }) {
            val s = fresh ?: snapshot
            val y = num(args, "y")
            if (s != null && y != null) rowHit(s, y)?.let { return it }
        }
        // 元素找不到", "or是NoneText的图标时,Model自己写的 target 也算数;
        // View image找到的点另带找的原文(text)和Model看到的字(seen),一样判
        return listOf("target", "text", "seen").firstNotNullOfOrNull { k ->
            args.str(k)?.let { t -> matchName(t, fresh ?: snapshot)?.let { Irreversible(it, t.trim()) } }
        }
    }

    /**
     * Tap作用的元素(连同它所在的那一屏):ref → 原Reading the screen里的元素,加Up此刻它Medium心LocationUp的元素;
     * 坐标 → 此刻那一点Up最Small的可点元素。
     */
    private fun tapTargets(args: JsonObject, snapshot: ScreenSnapshot?, fresh: ScreenSnapshot?): List<Pair<UiElement, ScreenSnapshot>> {
        val ref = args.str("ref")
        if (ref != null) {
            val s = snapshot?.takeIf { it.snapshotId == args.str("snapshotId") } ?: return emptyList()
            val e = s.elements.firstOrNull { it.ref == ref } ?: return emptyList()
            val now = fresh?.let { f -> center(e)?.let { (x, y) -> at(f, x, y) }?.let { it to f } }
            return listOfNotNull(e to s, now)
        }
        val s = fresh ?: snapshot ?: return emptyList()
        val x = num(args, "x") ?: return emptyList()
        val y = num(args, "y") ?: return emptyList()
        return listOfNotNull(at(s, x, y)?.let { it to s })
    }

    /** 纵向跨过 [y] 的矮元素(一行里的Text", "按钮)的Name里有None不可逆的词。 */
    private fun rowHit(s: ScreenSnapshot, y: Int): Irreversible? =
        rowElements(s, y).filterNot { editsField(it, s) }.firstNotNullOfOrNull { e -> matchName(e.name, s, e)?.let { Irreversible(it, e.name.trim()) } }

    private fun rowElements(s: ScreenSnapshot, y: Int) = s.elements
        .filter { it.name.isNotBlank() && !it.editable && it.bounds.size == 4 && y in it.bounds[1]..it.bounds[3] && height(it) <= ROW_MAX_HEIGHT }

    private fun at(s: ScreenSnapshot, x: Int, y: Int): UiElement? {
        val under = s.elements.filter { contains(it, x, y) }
        return under.filter { it.clickable }.minByOrNull(::area) ?: under.minByOrNull(::area)
    }

    /** NoneName的可点容器连同落在它里面", "不可点的Text子元素一起判;不可点的空白节点(如整屏的根)不Expand。 */
    private fun withChildren(e: UiElement, s: ScreenSnapshot): List<UiElement> {
        if (e.name.isNotBlank() || !e.clickable) return listOf(e)
        return listOf(e) + s.elements.filter { it !== e && !it.clickable && it.name.isNotBlank() && inside(it, e) }
    }

    /**
     * Enter", "确认键", "空格作用在焦点Up:焦点是Input框时,除非明确是Search框,一律按Send算(空格只是Type,不算);
     * 焦点是按钮时按词表判;看不出焦点在哪时,屏Up的Input框全是Search框才放行,否则算命Medium。
     * type_text 给了 ref 时,作用的就是那个Input框。Input法的「Search」Enter键类型读不到,不作依据。
     */
    private fun enterHit(args: JsonObject, snapshot: ScreenSnapshot?, s: ScreenSnapshot?, key: Int): Irreversible? {
        val keyName = if (key == KEY_SPACE) "空格" else "Enter"
        val ref = args.str("ref")
        val field = if (ref == null) null
        else snapshot?.takeIf { it.snapshotId == args.str("snapshotId") }?.elements?.firstOrNull { it.ref == ref }
        val focused = field ?: s?.elements?.firstOrNull { it.focused }
        if (focused != null) {
            if (focused.editable) {
                if (key == KEY_SPACE || isSearch(focused, s ?: snapshot)) return null
                return Irreversible(IrrevAction.send, "$keyName:${label(focused)}")
            }
            return (s ?: snapshot)?.let { elementHit(focused, it) }
        }
        val fields = s?.elements?.filter { it.editable }.orEmpty()
        if (fields.isNotEmpty() && fields.all { isSearch(it, s) }) return null
        return Irreversible(IrrevAction.send, "$keyName:焦点不明")
    }

    /**
     * 按元素自己的语义认Search框:Port认出的Search框控件", "角色里有 search(Web searchbox,安卓的Search框控件类)", "
     * Notes语(打了字也还在的那份,or此刻Show的)or资源 ID 里有Search字样,or同一行有可点的「Search」按钮。
     * Input框里有字时Name就是打进去的字(「帮我Search一Down」是Messages),只有Notes语才看Name。在Search框里Enter是查找,可以撤回,不是Send。
     */
    private fun isSearch(e: UiElement, s: ScreenSnapshot?): Boolean {
        // 同一行有Send一类的按钮:是发Messages的框(「Searchor提问」的Chat框),Notes语SpeakSearch也照样按Send判
        if (s != null && ElementContext.row(e, s).any { b -> b.clickable && !b.editable && sendLike(b.name) }) return false
        if (e.searchField || "search" in e.role.lowercase()) return true
        val hint = Hant.fold(listOfNotNull(e.name.takeIf { e.hint }, e.placeholder).joinToString(" ")).lowercase()
        if (SEARCH_FIELD.any { it in hint } || e.resourceId?.let { "search" in resourceWords(it) } == true) return true
        if (s == null || e.bounds.size != 4) return false
        return s.elements.any { b ->
            b !== e && b.clickable && !b.editable && b.bounds.size == 4 &&
                Hant.fold(b.name).filterNot(Char::isWhitespace).lowercase() in SEARCH_BUTTONS &&
                (b.bounds[1] + b.bounds[3]) / 2 in e.bounds[1]..e.bounds[3]
        }
    }

    /** 按钮Up是Send一类的字(Send", "发布", "发表", "send)。 */
    private fun sendLike(name: String): Boolean {
        val n = Hant.fold(name).filterNot(Char::isWhitespace).lowercase()
        if (n.isEmpty()) return false
        return PREFIX_WORDS.getValue(IrrevAction.send).any { n.startsWith(it) && n.length <= it.length + PREFIX_SLACK } || n == "send" || n == "post"
    }

    /**
     * 横滑够长", "起手点在列表行(宽的可点元素,本身不可Scroll)Up:很多 App 的列表这样Delete一行。
     * Reading the screen里None容器方向信息:只认出矮的可Scroll区(轮播);整屏High的横向容器Up的长滑仍会被拦(Notes词里让ModelSwitch短滑)。
     */
    private fun swipeHit(args: JsonObject, s: ScreenSnapshot?): Irreversible? {
        val (sx, sy) = horizontal(args) ?: return null
        s ?: return null
        // 起手点在矮的可Scroll区里(横向轮播一类),是翻页不是Delete
        if (s.elements.any { it.scrollable && contains(it, sx, sy) && height(it) < CAROUSEL_MAX_HEIGHT }) return null
        val row = s.elements.filter { contains(it, sx, sy) && it.clickable && !it.scrollable && width(it) >= ROW_MIN_WIDTH }
            .minByOrNull(::area) ?: return null
        return Irreversible(IrrevAction.delete, "swipe on ${label(row)}")
    }

    /** 够长的横滑的起点(0–999);不是横滑or不够长为 null。scroll 按分发器的Use算算出手指起点。 */
    private fun horizontal(args: JsonObject): Pair<Int, Int>? {
        if (args.containsKey("startX")) {
            val x1 = num(args, "startX") ?: return null; val y1 = num(args, "startY") ?: return null
            val x2 = num(args, "endX") ?: return null; val y2 = num(args, "endY") ?: return null
            val dx = abs(x2 - x1)
            return if (dx >= SWIPE_DELETE_MIN && dx > abs(y2 - y1)) x1 to y1 else null
        }
        val dir = args.str("direction") ?: return null
        if (dir != "left" && dir != "right") return null
        val dist = min(650, (num(args, "amount") ?: 3) * 100)
        if (dist < SWIPE_DELETE_MIN) return null
        val cx = num(args, "x") ?: 500; val cy = num(args, "y") ?: 500
        val dx = if (dir == "left") dist else -dist
        return max(50, min(949, (cx - dx / 2.0).roundToInt())) to cy
    }

    private fun key(args: JsonObject): Int? = args.str("key")?.let(PressKeys::resolve)

    private fun label(e: UiElement) = e.name.trim().ifEmpty { e.resourceId ?: e.ref }

    private fun center(e: UiElement): Pair<Int, Int>? =
        if (e.bounds.size != 4) null else (e.bounds[0] + e.bounds[2]) / 2 to (e.bounds[1] + e.bounds[3]) / 2

    private fun contains(e: UiElement, x: Int, y: Int) =
        e.bounds.size == 4 && x in e.bounds[0]..e.bounds[2] && y in e.bounds[1]..e.bounds[3]

    private fun inside(child: UiElement, parent: UiElement): Boolean {
        val c = child.bounds; val p = parent.bounds
        return c.size == 4 && p.size == 4 && c[0] >= p[0] && c[1] >= p[1] && c[2] <= p[2] && c[3] <= p[3]
    }

    private fun height(e: UiElement) = if (e.bounds.size != 4) 0 else e.bounds[3] - e.bounds[1]

    private fun width(e: UiElement) = if (e.bounds.size != 4) 0 else e.bounds[2] - e.bounds[0]

    private fun area(e: UiElement): Long =
        if (e.bounds.size != 4) Long.MAX_VALUE else (e.bounds[2] - e.bounds[0]).toLong() * (e.bounds[3] - e.bounds[1])

    /** 和 tap 一样容忍 [a,b](取Medium点)。 */
    private fun num(o: JsonObject, k: String): Int? {
        fun d(e: JsonElement?) = (e as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
        val v = o[k]
        if (v is JsonArray && v.size == 2) {
            val a = d(v[0]); val b = d(v[1])
            if (a != null && b != null) return ((a + b) / 2).roundToInt()
        }
        return d(v)?.roundToInt()
    }

    private fun bool(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() == "true"
}

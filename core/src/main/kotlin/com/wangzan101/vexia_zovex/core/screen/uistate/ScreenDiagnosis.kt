package com.wangzan101.vexia_zovex.core.screen.uistate

enum class ScreenState(val wire: String) {
    NORMAL("normal"),
    /** None窗口orNone可读元素。 */
    BLANK("blank"),
    /** 界面在持续变化,还没加载完。 */
    LOADING("loading"),
    /** 有明确依据认定的防截屏页面。 */
    PROTECTED("protected"),
    /** 画面持续Unavailable;黑像素本身不能证明是防截屏还是Virtual displayNone合成出Content。 */
    CAPTURE_UNAVAILABLE("capture_unavailable"),
    /** Sign in", "CAPTCHA", "支付等需要User亲自处理的页面。 */
    NEEDS_HUMAN("needs_human"),
}

/**
 * [takeoverReason] 是建议 hand_to_user Use的 reason;[cause] 是判定依据的BriefSpeak明。
 * 例外:[ScreenDiagnosis.UNSUPPORTED_BROWSER](网站RefuseBuilt-in browser)不需要人,state 为 NORMAL", "needsHuman 为 false,该Use路线。
 */
data class ScreenCheck(
    val state: ScreenState,
    val currentApp: String?,
    val needsHuman: Boolean,
    val takeoverReason: String? = null,
    val cause: String? = null,
)

/**
 * Port采集到的事实。[blackFrames] 是每次界面安静时画面是否全黑的结果,按Time顺序;拿不到画面时为空。
 * [hasWindow] 是有读得到根节点的 App 窗口;[anyWindow] 是有 App 窗口(根节点读不到也算)。
 * [foregroundApp] 是窗口读不到时按焦点窗口or最Up面的任务得知的前台 App;不知道为 null。
 */
data class ScreenFacts(
    val currentApp: String?,
    val hasWindow: Boolean,
    val readableElements: Int,
    val changing: Boolean,
    val blackFrames: List<Boolean>,
    val texts: List<String>,
    val passwordField: Boolean,
    val anyWindow: Boolean = hasWindow,
    val foregroundApp: String? = null,
)

object ScreenDiagnosis {
    /** 屏Previous match App 窗口都None(Virtual display刚建OK时就是这样)。 */
    const val NO_WINDOW = "no window"
    const val UNREADABLE_WINDOW = "unreadable window"
    const val DISPLAY_CAPTURE_UNAVAILABLE = "display_capture_unavailable"
    const val DISPLAY_CAPTURE = "display_capture"
    /** Web:网站Not supportedBuilt-in browser(要求UseBrowserorDownload App)。 */
    const val UNSUPPORTED_BROWSER = "unsupported_browser"

    private val CAPTCHA = listOf(
        "captcha", "人机Verify", "Security check", "滑块Verify", "拖动滑块", "向RightSwipeDone", "请DoneVerify", "verify you are human", "not a robot",
    )
    private val PAYMENT = listOf(
        "支付Password", "确认支付", "确认Pay", "立即支付", "InputPassword支付", "payment password", "confirm payment", "pay now",
    )
    private val SMS_CODE = listOf(
        "GetCAPTCHA", "SendCAPTCHA", "短信CAPTCHA", "get code", "send code", "verification code",
    )

    /** 屏UpText里第一个Pay字样(确认支付", "支付Password一类);None为 null。 */
    fun paymentText(texts: List<String>): String? {
        val text = Hant.fold(texts.joinToString("\n")).lowercase()
        return PAYMENT.firstOrNull { it in text }
    }

    fun classify(f: ScreenFacts): ScreenCheck {
        val text = Hant.fold(f.texts.joinToString("\n")).lowercase()
        fun hit(words: List<String>) = words.firstOrNull { it in text }
        fun human(reason: String, cause: String) = ScreenCheck(ScreenState.NEEDS_HUMAN, f.currentApp, true, reason, cause)

        // 页面切Use时画面也可能短暂全黑:界面还在变就按加载Medium处理
        if (f.changing && f.blackFrames.any { it }) {
            return ScreenCheck(ScreenState.LOADING, f.currentApp, false, cause = "black frame while the screen keeps changing")
        }
        val human = when {
            hit(CAPTCHA) != null -> "captcha" to "captcha text: ${hit(CAPTCHA)}"
            hit(PAYMENT) != null -> "payment" to "payment text: ${hit(PAYMENT)}"
            f.passwordField -> "login" to "password field"
            hit(SMS_CODE) != null -> "login" to "verification code text: ${hit(SMS_CODE)}"
            else -> null
        }
        // 两次安静时都全黑,只能Confirm画面不能用。黑像素不能区分安全窗口和Virtual display合成Error。
        // 树够用就降级走控件;树也None信息时才需要User在自己的屏幕Up接管。
        if ((f.hasWindow || f.anyWindow || f.foregroundApp != null) && f.blackFrames.size >= 2 && f.blackFrames.all { it }) {
            val needsHuman = human != null || f.readableElements == 0
            return ScreenCheck(
                ScreenState.CAPTURE_UNAVAILABLE,
                f.currentApp ?: f.foregroundApp,
                needsHuman,
                if (needsHuman) human?.first ?: DISPLAY_CAPTURE else null,
                "frames stay black; secure window and display rendering failure cannot be distinguished",
            )
        }
        human?.let { (reason, cause) -> return human(reason, cause) }
        // Event activity alone is not evidence that usable content is still loading:
        // animations, timers and video can keep emitting events indefinitely.
        if (f.changing && (!f.hasWindow || f.readableElements == 0)) {
            return ScreenCheck(ScreenState.LOADING, f.currentApp, false, cause = "screen keeps changing without readable content")
        }
        if (!f.hasWindow || f.readableElements == 0) {
            val cause = when {
                f.hasWindow -> "no readable elements"
                f.anyWindow || f.foregroundApp != null -> UNREADABLE_WINDOW
                else -> NO_WINDOW
            }
            return ScreenCheck(ScreenState.BLANK, f.currentApp ?: f.foregroundApp, false, cause = cause)
        }
        return ScreenCheck(ScreenState.NORMAL, f.currentApp, false)
    }
}

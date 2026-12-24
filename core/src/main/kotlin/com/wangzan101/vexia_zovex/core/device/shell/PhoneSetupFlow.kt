package com.wangzan101.vexia_zovex.core.device.shell

/** Steer的六步,按通常的顺序;Vexia Zovex 能替User点Settings时None障碍挪到最前面,见 [SetupInputs.accessibilityFirst]。 */
enum class SetupStep { DeveloperOptions, UsbDebugging, Accessibility, WirelessDebugging, PairingCode, Connect }

/** [Skipped]:UserSkipped了这一步(只有None障碍能Skipped)。 */
enum class StepMark { Done, Current, Todo, Failed, Skipped }

enum class SetupPhase {
    /** 等User做某一步。 */
    Guide,
    /** 正在Pairing", "Connection", "启动:Show进度。 */
    Working,
    Success,
    /** Error:[SetupView.failure] 给原因和修复,[SetupView.suspect] 指出最可能要回去重做的一步。 */
    Failed,
    /** 这个环境里None能起助手的路(见 [PhoneSetupFlow.unavailable]):一From就Speak明,不给走不通的步骤。 */
    Unavailable,
}

/** PairingNotifications频道的Look:[Off] 被关掉,Notifications发不出来;[Lowered] 被User调成不在屏幕顶部弹出,还能Down拉Notifications栏去填。 */
enum class PairingChannelHealth { Ready, Lowered, Off }

/** Pairing code要填在Notifications里,Notifications这边没准备OK地方。 */
enum class PairingNotifyIssue {
    /** 没Allow Vexia Zovex 发Notifications(Permissionsor整个 App 的Notifications开关)。 */
    NotificationsOff,
    /** 「Pairing」这一类Notifications被关掉了。 */
    ChannelOff,
    /** 「Pairing」Notifications不会弹出:不挡,只提醒。 */
    NotHeadsUp,
}

/**
 * Steer页的Input:系统Settings里读到的开关", "User自己的确认和助手的Status。
 * 读到的开关只用来Automatic打勾和给Notes,不拦死:有的Phone读不到or读不准,User点了「我已经Open了,Next」([confirmed])就往Down走。
 * [wirelessDebugging] 为 null 表示This phone读不到这个开关(不按原版写Settings项):不拦着,当作开着往Down走。
 * [confirmed] 是UserSpeak已经做OK几步;[revisit] 是User在清单里点了前面的某一步,要回去重做。
 * [repair] 是User在Settings页点了「Pair again」:即便已在运行,也回到Pairing那一步,直到New的PairingFrom。
 * [usbDebugging] 开着时,Wi-Fi 断开", "Wireless debugging被系统关掉后助手也不会停。
 * [accessibility] 是 Vexia Zovex 的Accessibility service在运行:Pairing时由它读出Pairing code;User可以Skipped([accessibilitySkipped]),退回在Notifications里填。
 * [accessibilityFirst]:This phone Vexia Zovex 能替User点系统Settings(开Developer options", "Open pairing),None障碍挪到第一步;
 * 否则和原来一样按Developer options", "USB debugging", "None障碍的顺序,None障碍RecommendedSkipped。
 * [accessibilityConfirmationPending] 只在 [accessibilityFirst] 时有用:None障碍开了还要User回到 Vexia Zovex 确认,确认后由 Vexia Zovex 接着点。
 * [restrictedSettings] 是系统可能拦着不让Turn on accessibility(没从Apply商店装的 App 要Allow restricted settings in Vexia Zovex’s app info)。
 * [notificationsAllowed]", "[pairingChannel] 决定Pairing code能不能填在Notifications里。
 * Down面三项决定要不要给「ChangeStart from a computer」(见 [SetupView.usbFallback]):
 * [wirelessMissing] 是系统里根本NoneWireless debugging这一项(原版开机时总会写OK这项Settings,读不到就是系统没带这个功能);
 * [stalledMs] 是停在Wireless debugging", "Pairing(还没找到Pairing窗口)", "Connect automatically这几处多久None进展(见 [PhoneSetupFlow.stallPoint]);
 * [usbAsked] 是User点了「找不到Wireless debugging?」,or卡片已经出现过(出现后不再收回,免得一会儿有一会儿没)。
 * [restart] 是助手停了以后靠什么再起来(见 [HelperRestart]):只用 USB 启动命令起过时,Wireless debugging和Pairing两步记作Skipped,
 * 助手停了就停在Connection一步Speak它停了", "给命令,不退回Wireless debugging一步。
 * [developerSettingsMissing] 是系统里打不开「Developer options」页(Skipped去的 Intent None页面接):和 [wirelessMissing] 一起成立时,
 * User既开不了 USB debugging也开不了Wireless debugging,见 [PhoneSetupFlow.unavailable]。
 */
data class SetupInputs(
    val developerOptions: Boolean,
    val wirelessDebugging: Boolean?,
    val status: BuiltinShellStatus,
    val discovery: PairingDiscovery = PairingDiscovery.Idle,
    val notificationsAllowed: Boolean = true,
    val pairingChannel: PairingChannelHealth = PairingChannelHealth.Ready,
    val repair: Boolean = false,
    val usbDebugging: Boolean = true,
    val accessibility: Boolean = true,
    val accessibilitySkipped: Boolean = false,
    val restrictedSettings: Boolean = false,
    val confirmed: Set<SetupStep> = emptySet(),
    val revisit: SetupStep? = null,
    val wirelessMissing: Boolean = false,
    val stalledMs: Long = 0L,
    val usbAsked: Boolean = false,
    val restart: HelperRestart = HelperRestart.None,
    val developerSettingsMissing: Boolean = false,
    val accessibilityFirst: Boolean = false,
    val accessibilityConfirmationPending: Boolean = false,
)

/** PairingorConnectionFailed时最可能的原因:[step] 这一步读到是关着的;[unreadable] 为真是This phone根本读不到。 */
data class SetupSuspect(val step: SetupStep, val unreadable: Boolean)

data class SetupView(
    val phase: SetupPhase,
    val marks: Map<SetupStep, StepMark>,
    /** 此刻该做的一步(Guide 和 Failed 时);Working/Success 时为 null。 */
    val current: SetupStep?,
    val failure: BuiltinShellStatus.Failed? = null,
    /** Pairing窗口已经找到:NotesUser去Notifications里填码。 */
    val portFound: Boolean = false,
    /** 停在Pairing一步时Notifications这边的问题;[needsNotifications] 为真时要先修OK才能在Notifications里填码。 */
    val notifyIssue: PairingNotifyIssue? = null,
    /** Pairing一步时None障碍开着:Vexia Zovex 自己读Pairing code,None去Notifications里填。 */
    val autoRead: Boolean = false,
    /** None障碍一步时给出「去Apply信息AllowRestricted制的Settings」的入口。 */
    val showAppInfo: Boolean = false,
    /** Error时最可能要回去重做的前一步,界面给一个回去的按钮。 */
    val suspect: SetupSuspect? = null,
    /** Current这一步是User点回来重做的:界面给「Back to where I was」。 */
    val revisiting: Boolean = false,
    /** 在Current这一步给「ChangeStart from a computer」的卡片:Wireless debugging多半用不了,or者卡住了。Works走Down去时不给。 */
    val usbFallback: Boolean = false,
    /** 助手停了以后靠什么再起来(照抄 [SetupInputs.restart]):OK页的提醒", "「ChangeStart from a computer」卡片怎么Speak看它。 */
    val restart: HelperRestart = HelperRestart.None,
    val canConfirmAccessibility: Boolean = false,
    /** 清单里各步的先后,见 [PhoneSetupFlow.order]。 */
    val order: List<SetupStep> = SetupStep.entries,
) {
    /** Notifications发不出来(没Allow,or「Pairing」Notifications被关):Pairing code要填在Notifications里,先修OK。 */
    val needsNotifications: Boolean
        get() = notifyIssue == PairingNotifyIssue.NotificationsOff || notifyIssue == PairingNotifyIssue.ChannelOff
}

/**
 * Steer页的Status机:每次Input变化(系统Settings开关", "User确认", "助手Status", "找Pairing窗口的进度)都重New算一遍,不存Medium间Status。
 * OK只看助手:连Up了就算SettingsOK,不管前面读到什么。前面几步读到做OK了就Automatic打勾;读到没做OK", "User也没确认,就停在那一步,
 * 但User随时可以点「我已经Open了,Next」往Down走,所以哪一步都不会卡死。
 * 读到开关被关掉", "又没确认过时,不管助手之前怎样,都退回那一步。
 */
object PhoneSetupFlow {
    /** Pairing", "Connection时可能因为前面的开关没开而Error的几类(Pairing code不对Speak明Pairing窗口开着,不算)。 */
    private val SWITCH_RELATED = setOf(BuiltinShellFailure.PairingWindowClosed, BuiltinShellFailure.ConnectFailed, BuiltinShellFailure.Unknown)

    /** User能点回去重做的几步:Connect automatically那一步None要User做的事。 */
    val REVISITABLE: Set<SetupStep> = SetupStep.entries.toSet() - SetupStep.Connect

    /** 有「我已经Open了,Next」的几步:读的是系统开关(None障碍另有Skipped)。 */
    val CONFIRMABLE: Set<SetupStep> = setOf(SetupStep.DeveloperOptions, SetupStep.UsbDebugging, SetupStep.WirelessDebugging)

    /** 停在 [stallPoint] 这么久None进展,就给「ChangeStart from a computer」。 */
    const val STALL_MS = 45_000L

    /** 这几类ErrorSpeak明Wireless debugging这条路走不通,给「ChangeStart from a computer」:找不到Pairing窗口", "连不Up", "Computer起的助手停了。 */
    private val USB_FAILURES = setOf(BuiltinShellFailure.PairingWindowClosed, BuiltinShellFailure.ConnectFailed, BuiltinShellFailure.UsbHelperStopped)

    fun view(i: SetupInputs): SetupView {
        if (unavailable(i)) return SetupView(SetupPhase.Unavailable, SetupStep.entries.associateWith { StepMark.Todo }, null, restart = i.restart, order = order(i))
        return steps(i).let { it.copy(usbFallback = usbFallback(it, i), restart = i.restart, order = order(i)) }
    }

    /** 清单的先后:[SetupInputs.accessibilityFirst] 时None障碍在最前面,其余照旧。 */
    fun order(i: SetupInputs): List<SetupStep> =
        if (i.accessibilityFirst) listOf(SetupStep.Accessibility) + (SetupStep.entries - SetupStep.Accessibility) else SetupStep.entries

    private fun rank(step: SetupStep, i: SetupInputs): Int = order(i).indexOf(step)

    /**
     * 这个环境能不能Set up phone control:系统里打不开Developer options页", "也NoneWireless debugging这一项,就None能起助手的路
     * (USB debugging和Wireless debugging都在Developer options里,Computer启动也要 USB debugging)。助手已经在运行", "正在起来,or以前起来过,
     * Speak明有别的路,不算。
     */
    fun unavailable(developerSettingsMissing: Boolean, wirelessMissing: Boolean, status: BuiltinShellStatus, restart: HelperRestart): Boolean =
        developerSettingsMissing && wirelessMissing && restart == HelperRestart.None &&
            status != BuiltinShellStatus.Running && status != BuiltinShellStatus.Connecting

    fun unavailable(i: SetupInputs): Boolean =
        unavailable(i.developerSettingsMissing, i.wirelessMissing, i.status, i.restart)

    /**
     * 卡住计时算在哪一处:停在Wireless debugging一步", "停在Pairing一步还没找到Pairing窗口(系统一直NonePairingServer)", "正在Connect automatically。
     * 前面几步要User自己去系统Settings里找,花多久都Works,不算;Use了地方就从头算。
     */
    fun stallPoint(v: SetupView): SetupStep? = when {
        v.phase == SetupPhase.Working -> SetupStep.Connect
        v.phase != SetupPhase.Guide -> null
        v.current == SetupStep.WirelessDebugging -> SetupStep.WirelessDebugging
        v.current == SetupStep.PairingCode && !v.portFound -> SetupStep.PairingCode
        else -> null
    }

    /**
     * 要不要给「ChangeStart from a computer」:系统NoneWireless debugging", "UserSpeak找不到,都只在走到Wireless debugging这一步以后给(Computer启动也要先做完前两步);
     * Pairing", "Connection failed在Up面几类里,or者UserSpeak开了", "助手却读到关着;在 [stallPoint] 停了 [STALL_MS] 以Up。别的时候不给。
     */
    private fun usbFallback(v: SetupView, i: SetupInputs): Boolean {
        if (v.phase == SetupPhase.Success) return false
        val reachedWireless = v.phase == SetupPhase.Working || (v.current != null && v.current >= SetupStep.WirelessDebugging)
        return (reachedWireless && (i.wirelessMissing || i.usbAsked)) ||
            v.failure?.reason in USB_FAILURES ||
            (v.phase == SetupPhase.Failed && v.suspect?.step == SetupStep.WirelessDebugging) ||
            (stallPoint(v) != null && i.stalledMs >= STALL_MS)
    }

    private fun steps(i: SetupInputs): SetupView {
        val status = effectiveStatus(i.status, i.repair)
        if (status == BuiltinShellStatus.Running) return SetupView(SetupPhase.Success, marks(SetupStep.entries.size, i), null)
        val natural = natural(i, status)
        // Connecting时以进度为准;读到更前面的一步被关掉时先回那一步
        val back = i.revisit?.takeIf { it in REVISITABLE && status != BuiltinShellStatus.Connecting } ?: return natural
        val earlier = natural.phase == SetupPhase.Guide && natural.current != null && rank(natural.current, i) < rank(back, i)
        if (earlier) return natural
        // 别的步骤照旧打勾or标Error,原来停着的那一步先变回待做
        val marks = natural.marks.mapValues { (_, m) -> if (m == StepMark.Current) StepMark.Todo else m } + (back to StepMark.Current)
        return guide(back, i).copy(marks = marks, revisiting = true)
    }

    /**
     * None回头重做时的Look。Connecting(Package括助手Use手", "刚起来等交接)以进度为准,不因为读到Wireless debugging is off就退回那一步:
     * Computer起的助手", "能替UserTurn on Wireless debugging时,都NoneUser去开。USB 启动命令起的助手停了,同样不往Wireless debugging引。
     */
    private fun natural(i: SetupInputs, status: BuiltinShellStatus): SetupView {
        if (i.accessibilityFirst && (i.accessibilityConfirmationPending || blocks(SetupStep.Accessibility, i))) return guide(SetupStep.Accessibility, i)
        if (blocks(SetupStep.DeveloperOptions, i)) return guide(SetupStep.DeveloperOptions, i)
        if (blocks(SetupStep.UsbDebugging, i)) return guide(SetupStep.UsbDebugging, i)
        if (blocks(SetupStep.Accessibility, i)) return guide(SetupStep.Accessibility, i)
        if (status == BuiltinShellStatus.Connecting) return working(i)
        if (status is BuiltinShellStatus.Failed && status.reason == BuiltinShellFailure.UsbHelperStopped) {
            return SetupView(
                SetupPhase.Failed, marks(rank(SetupStep.Connect, i), i, current = SetupStep.Connect, mark = StepMark.Failed), SetupStep.Connect,
                failure = status,
            )
        }
        // 读不到开关时以助手的Speak法为准;User确认过就不拦
        val wirelessConfirmed = SetupStep.WirelessDebugging in i.confirmed
        val wirelessOff = !wirelessConfirmed &&
            (i.wirelessDebugging == false || (i.wirelessDebugging == null && status == BuiltinShellStatus.WirelessDebuggingOff))
        if (wirelessOff) return guide(SetupStep.WirelessDebugging, i)
        // UserSpeak开了,助手却读到关着", "不去连:不一直转圈,指出是哪一步并给回去的按钮
        if (status == BuiltinShellStatus.WirelessDebuggingOff && wirelessConfirmed && i.wirelessDebugging != true) {
            return SetupView(
                SetupPhase.Failed, marks(rank(SetupStep.Connect, i), i, current = SetupStep.Connect, mark = StepMark.Failed), SetupStep.Connect,
                suspect = SetupSuspect(SetupStep.WirelessDebugging, unreadable = i.wirelessDebugging == null),
            )
        }
        return when (status) {
            BuiltinShellStatus.Running -> error("handled above")
            BuiltinShellStatus.Connecting -> error("handled above")
            // Pairing过", "Wireless debugging开着而Status还没跟Up:实现马Up会Automatic连,先Show「Connecting」
            BuiltinShellStatus.WirelessDebuggingOff -> working(i)
            BuiltinShellStatus.NotPaired -> guide(SetupStep.PairingCode, i)
            is BuiltinShellStatus.Failed -> {
                val step = if (status.reason.duringPairing || status.fix == BuiltinShellFix.RePair) SetupStep.PairingCode else SetupStep.Connect
                SetupView(
                    SetupPhase.Failed, marks(rank(step, i), i, current = step, mark = StepMark.Failed), step, failure = status,
                    portFound = step == SetupStep.PairingCode && i.discovery is PairingDiscovery.Found,
                    notifyIssue = notifyIssue(step, i),
                    autoRead = step == SetupStep.PairingCode && i.accessibility,
                    suspect = if (status.reason in SWITCH_RELATED) suspect(i) else null,
                )
            }
        }
    }

    private fun working(i: SetupInputs) = SetupView(SetupPhase.Working, marks(rank(SetupStep.Connect, i), i, current = SetupStep.Connect), null)

    /** 读到这一步没做OK,User也没确认(None障碍还可以Skipped):停在这一步。 */
    private fun blocks(step: SetupStep, i: SetupInputs): Boolean =
        detected(step, i) == false && step !in i.confirmed && !(step == SetupStep.Accessibility && i.accessibilitySkipped)

    /** 从系统Settings读到的这一步做没做OK;读不到", "or这一步不是开关时为 null。 */
    fun detected(step: SetupStep, i: SetupInputs): Boolean? = when (step) {
        SetupStep.DeveloperOptions -> i.developerOptions
        SetupStep.UsbDebugging -> i.usbDebugging
        SetupStep.Accessibility -> i.accessibility
        SetupStep.WirelessDebugging -> i.wirelessDebugging
        SetupStep.PairingCode, SetupStep.Connect -> null
    }

    /** Pairing", "Connection要靠Developer options和Wireless debugging:按顺序找第一个读到关着(User确认过才走到这里)or读不到的。 */
    private fun suspect(i: SetupInputs): SetupSuspect? = when {
        !i.developerOptions -> SetupSuspect(SetupStep.DeveloperOptions, unreadable = false)
        i.wirelessDebugging != true -> SetupSuspect(SetupStep.WirelessDebugging, unreadable = i.wirelessDebugging == null)
        else -> null
    }

    private fun guide(step: SetupStep, i: SetupInputs) = SetupView(
        SetupPhase.Guide, marks(rank(step, i), i, current = step), step,
        portFound = step == SetupStep.PairingCode && i.discovery is PairingDiscovery.Found,
        notifyIssue = notifyIssue(step, i),
        autoRead = step == SetupStep.PairingCode && i.accessibility,
        showAppInfo = step == SetupStep.Accessibility && i.restrictedSettings,
        canConfirmAccessibility = step == SetupStep.Accessibility && i.accessibilityFirst && i.accessibilityConfirmationPending && i.accessibility,
    )

    private fun notifyIssue(step: SetupStep, i: SetupInputs): PairingNotifyIssue? = when {
        step != SetupStep.PairingCode -> null
        !i.notificationsAllowed -> PairingNotifyIssue.NotificationsOff
        i.pairingChannel == PairingChannelHealth.Off -> PairingNotifyIssue.ChannelOff
        i.pairingChannel == PairingChannelHealth.Lowered -> PairingNotifyIssue.NotHeadsUp
        else -> null
    }

    /** 只用 USB 启动命令起过助手时没走的两步。 */
    private val WIRELESS_STEPS = setOf(SetupStep.WirelessDebugging, SetupStep.PairingCode)

    /** 前 [done] 步做完(Skipped的None障碍", "USB 启动时没走的Wireless debugging和Pairing记成Skipped),[current] 这一步打 [mark],其余待做。 */
    private fun marks(done: Int, i: SetupInputs, current: SetupStep? = null, mark: StepMark = StepMark.Current): Map<SetupStep, StepMark> =
        SetupStep.entries.associateWith { s ->
            val before = rank(s, i) < done
            when {
                before && s == SetupStep.Accessibility && !i.accessibility && s !in i.confirmed -> StepMark.Skipped
                before && s in WIRELESS_STEPS && (i.restart == HelperRestart.UsbCommand || i.restart == HelperRestart.LocalPort) -> StepMark.Skipped
                before -> StepMark.Done
                s == current -> mark
                else -> StepMark.Todo
            }
        }

    /** 「Pair again」时,PairingFrom([BuiltinShellStatus.Connecting])之前助手在不在运行都当作还Not paired。 */
    fun effectiveStatus(status: BuiltinShellStatus, repair: Boolean): BuiltinShellStatus =
        if (repair && status !is BuiltinShellStatus.Connecting) BuiltinShellStatus.NotPaired else status
}

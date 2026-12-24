package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupCopy
import com.wangzan101.vexia_zovex.R
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.ui.components.keepsKeyboard
import com.wangzan101.vexia_zovex.about.Diagnostics
import com.wangzan101.vexia_zovex.about.DiagnosticsCollector
import com.wangzan101.vexia_zovex.about.setupInputs
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFailure
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFix
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestart
import com.wangzan101.vexia_zovex.core.device.shell.PairingCode
import com.wangzan101.vexia_zovex.core.device.shell.PairingNotifyIssue
import com.wangzan101.vexia_zovex.core.device.shell.PhoneSetupFlow
import com.wangzan101.vexia_zovex.core.device.shell.SetupPhase
import com.wangzan101.vexia_zovex.core.device.shell.SetupStep
import com.wangzan101.vexia_zovex.core.device.shell.SetupView
import com.wangzan101.vexia_zovex.core.device.shell.StepMark
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.SystemStatus
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.cap.phone.setup.DeveloperOptionsProfile
import com.wangzan101.vexia_zovex.cap.phone.setup.DeveloperOptionsProfiles
import com.wangzan101.vexia_zovex.cap.phone.setup.AssistOutcome
import com.wangzan101.vexia_zovex.cap.phone.setup.runAssistedDeveloperSetup
import com.wangzan101.vexia_zovex.ui.components.PageBackground
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.TopBar
import com.wangzan101.vexia_zovex.ui.components.PlainListTheme
import com.wangzan101.vexia_zovex.ui.components.Hairline
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.BarIconButton
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.cardSurface
import com.wangzan101.vexia_zovex.ui.components.ProgressDots
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.settings.ui.models.refresh
import com.wangzan101.vexia_zovex.setup.ui.Onboarding
import com.wangzan101.vexia_zovex.setup.ui.OnboardingStep
import com.wangzan101.vexia_zovex.ui.DiagnosticsSheet

/** User确认做OK几步,转屏", "进Background后还在。 */
private val StepSetSaver = Saver<Set<SetupStep>, String>(
    save = { set -> set.joinToString(",") { it.name } },
    restore = { s -> s.split(',').mapNotNull { n -> SetupStep.entries.firstOrNull { it.name == n } }.toSet() },
)

/**
 * 「Set up phone control」Steer页:接UpRealtimeStatus。每一步按系统开关Automatic打勾,读不到or读不准时User点「我已经Open了,Next」;
 * 点清单里前面的某一步可以回去重做。停在Pairing一步时From找Pairing窗口:None障碍开着就由 Vexia Zovex 自己读Pairing code,否则发带Input框的Notifications。
 * 安卓 11 以Up", "Vexia Zovex 认得This phone的Settings页时,多一层Automatic协助:None障碍挪到第一步,开了以后由 Vexia Zovex 替User点开Developer options", "
 * USB debugging和Pairing窗口。手动的按钮一直都在;AutomaticActionsMedium途没成,就退回原来的手动步骤并Speak一句。[repair] 是从Settings页「Pair again」进来的。
 */
@Composable
fun PhoneSetupScreen(status: SystemStatus, repair: Boolean, onFix: (Fix) -> Unit, onboarding: Boolean = false, onClose: () -> Unit) {
    val context = LocalContext.current
    val phone = remember { PhoneServices.of(context) }
    val pairing = phone.pairing
    val discovery by phone.shellControl.pairingDiscovery.collectAsState()
    val scanning by phone.shellManager.scanningPorts.collectAsState()
    val shell = status.builtinShell
    var repairStarted by rememberSaveable { mutableStateOf(false) }
    if (repair && !repairStarted) { repairStarted = true; pairing.startRepair() }
    val repairing by pairing.repairing.collectAsState()
    var confirmed by rememberSaveable(stateSaver = StepSetSaver) { mutableStateOf(emptySet<SetupStep>()) }
    var revisit by rememberSaveable { mutableStateOf<SetupStep?>(null) }
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    var accessibilitySkipped by rememberSaveable { mutableStateOf(false) }
    var accessibilityConfirmationPending by rememberSaveable {
        mutableStateOf(status.accessibility != AccessibilityState.On)
    }
    // 能Automatic协助时None障碍排第一步;定Down来就不再Change回去,免得清单Medium途Use顺序
    var accessibilityFirst by rememberSaveable { mutableStateOf(false) }
    // AutomaticActions没成:这次Steer剩Down的都走手动
    var assistFailed by rememberSaveable { mutableStateOf(false) }
    // User自己选了Set up manually(「⋯」里,orAutomaticSettings时点「Stop」)
    var manualChosen by rememberSaveable { mutableStateOf(false) }
    // Vexia Zovex 正在系统Settings里替User点
    var assisting by remember { mutableStateOf(false) }

    var diagnosticsOpen by rememberSaveable { mutableStateOf(false) }
    var usbAsked by rememberSaveable { mutableStateOf(false) }
    var stalledMs by remember { mutableLongStateOf(0L) }

    val inputs = status.setupInputs(discovery, repairing, accessibilitySkipped, confirmed, revisit, stalledMs, usbAsked)
        .copy(accessibilityFirst = accessibilityFirst, accessibilityConfirmationPending = accessibilityFirst && accessibilityConfirmationPending)
    val confirmationPending = inputs.accessibilityConfirmationPending
    val view = PhoneSetupFlow.view(inputs)
    val navigationScope = rememberCoroutineScope()
    var navigation by remember { mutableStateOf<Job?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val activityState by lifecycle.currentStateFlow.collectAsState()
    val profileLookup = remember { CompletableDeferred<DeveloperOptionsProfile?>() }
    var developerProfile by remember { mutableStateOf<DeveloperOptionsProfile?>(null) }
    LaunchedEffect(Unit) {
        developerProfile = DeveloperOptionsProfiles.forDevice()
        profileLookup.complete(developerProfile)
        if (developerProfile != null && status.sdkInt >= Build.VERSION_CODES.R) accessibilityFirst = true
    }
    val assistAvailable = accessibilityFirst && developerProfile != null && !assistFailed && !manualChosen
    val assistDeveloperOptions = assistAvailable && inputs.accessibility && !view.revisiting
    val assistPairing = assistDeveloperOptions &&
        (view.current == SetupStep.PairingCode || (view.current == SetupStep.WirelessDebugging &&
            PhoneSetupFlow.effectiveStatus(shell, repairing) == BuiltinShellStatus.NotPaired))

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { navigation?.cancel() }

    fun openAccessibility() {
        if (!accessibilityFirst) {
            onFix(Fix.OpenAccessibility)
            return
        }
        navigation?.cancel()
        accessibilityConfirmationPending = true
        pairing.end(keepRepairing = true)
        onFix(Fix.OpenAccessibility)
    }

    fun startAssistedSetup(service: ScreenAccessibility) {
        navigation?.cancel()
        navigation = navigationScope.launch {
            val profile = profileLookup.await() ?: return@launch
            if (lifecycle.currentState != Lifecycle.State.RESUMED) return@launch
            assisting = true
            try {
                if (runAssistedDeveloperSetup(phone, context, service, profile) == AssistOutcome.Failed) assistFailed = true
            } finally {
                assisting = false
            }
        }
    }

    fun confirmAccessibility() {
        if (!confirmationPending || lifecycle.currentState != Lifecycle.State.RESUMED) return
        val service = ScreenAccessibility.instance.value ?: return
        accessibilityConfirmationPending = false
        revisit = null
        if (!view.revisiting && assistAvailable) startAssistedSetup(service)
    }

    /** 「Start automatic setup」「Try automatic setup again」:None障碍开着就从头接着点,做过的几步会Skipped。 */
    fun startAssist() {
        val service = ScreenAccessibility.instance.value ?: return
        assistFailed = false
        manualChosen = false
        accessibilityConfirmationPending = false
        revisit = null
        startAssistedSetup(service)
    }

    /** Change成Set up manually:Stop正在做的AutomaticActions;还停在None障碍一步时和原来的「Skipped」一样往Down走。 */
    fun chooseManual() {
        navigation?.cancel()
        manualChosen = true
        if (view.current == SetupStep.Accessibility) {
            accessibilityConfirmationPending = false
            accessibilitySkipped = true
            revisit = null
        }
    }

    fun openDeveloperSetting(manual: Fix) {
        val service = ScreenAccessibility.instance.value
        if (!assistDeveloperOptions || service == null) {
            onFix(manual)
            return
        }
        startAssistedSetup(service)
    }

    fun openPairing(assist: Boolean) {
        navigation?.cancel()
        val service = ScreenAccessibility.instance.value
        if (assist && service != null) {
            startAssistedSetup(service)
            return
        }
        pairing.begin()
        onFix(Fix.OpenWirelessDebugging)
    }
    // 停在同一处None进展时计时,Use了地方从头算;到了时限就None再数
    val stallPoint = PhoneSetupFlow.stallPoint(view)
    LaunchedEffect(stallPoint) {
        stalledMs = 0L
        if (stallPoint == null) return@LaunchedEffect
        val start = SystemClock.elapsedRealtime()
        while (stalledMs < PhoneSetupFlow.STALL_MS) {
            delay(1_000L)
            stalledMs = SystemClock.elapsedRealtime() - start
        }
    }
    // 「ChangeStart from a computer」出现过就留着,不因为又FromConnection而收回
    LaunchedEffect(view.usbFallback) { if (view.usbFallback) usbAsked = true }
    // Other开关检测到Turn on后可以回到原步骤；None障碍会等User确认。
    val revisitDetected = revisit?.let { PhoneSetupFlow.detected(it, inputs) }
    var revisitSawOff by rememberSaveable(revisit) { mutableStateOf(false) }
    LaunchedEffect(revisit, revisitDetected) {
        if (revisitDetected == false) revisitSawOff = true
        else if (revisitDetected == true && revisitSawOff && !confirmationPending) revisit = null
    }
    // FromConnectionor已经OK:以助手为准,不再停在回头的那一步
    LaunchedEffect(view.phase) { if (view.phase == SetupPhase.Working || view.phase == SetupPhase.Success) revisit = null }
    // 到了Pairing一步:From找Pairing窗口;Notifications没Allow就在这时请求(Pairing code要填在Notifications里)。
    // 「Pairing」Notifications被关掉要去系统Settings里开,不AutomaticSkipped去,页面Up给按钮
    LaunchedEffect(view.current) {
        if (!confirmationPending && view.current == SetupStep.PairingCode) pairing.begin()
    }
    // 停在Pairing一步时LeaveSteer页,多半是自己切去系统SettingsOpen pairing(不一定点「Open Wireless debugging」):从这时起再看 10 分钟,
    // 免得Steer页放久了,读Pairing code", "弹填码Notifications都已经停了
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!confirmationPending && view.current == SetupStep.PairingCode) pairing.begin()
    }
    // 走到Pairing一步后None障碍被系统断开:不退回None障碍一步,
    // 和Skipped一样留在Pairing一步", "ChangeSpeak在Notifications里填;又连Up了照样自己读
    LaunchedEffect(view.current) {
        if (view.current == SetupStep.PairingCode) accessibilitySkipped = true
    }
    val notificationsOff = view.notifyIssue == PairingNotifyIssue.NotificationsOff
    LaunchedEffect(notificationsOff, activityState) {
        if (!confirmationPending && notificationsOff && !askedNotifications &&
            activityState == Lifecycle.State.RESUMED && navigation?.isActive != true
        ) {
            askedNotifications = true
            onFix(Fix.AllowNotifications)
        }
    }
    LaunchedEffect(view.phase) { if (view.phase == SetupPhase.Success) phone.setupPrompt.clear() }
    // OpenSteer页时把「Start from a computer」的Script备OK(助手不在时带New口令)
    LaunchedEffect(Unit) { phone.shellManager.usbScript.refresh() }
    val usbCommand = remember { phone.shellManager.usbScript.command() }

    val copyUsbCommand = {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(PhoneSetupCopy.USB_TITLE, usbCommand))
        Toast.makeText(context, PhoneSetupCopy.USB_COPIED, Toast.LENGTH_SHORT).show()
    }
    // 没配OK就不Settings了:撤掉PairingNotifications", "不再找Pairing窗口(填码Notifications一到Pairing一步就放进Notifications栏,不撤会挂着;end 也UntilPair again)。
    // 正在Pairing", "Connection时让它做完,配OK了留着「Paired」
    val close = {
        navigation?.cancel()
        if (view.phase == SetupPhase.Guide || view.phase == SetupPhase.Failed) pairing.end() else pairing.cancelRepair()
        onClose()
    }
    BackHandler(onBack = close)
    val auto = assistAvailable && !view.revisiting
    val canRetryAssist = accessibilityFirst && developerProfile != null && inputs.accessibility && (assistFailed || manualChosen)
    PhoneSetupContent(
        view = view,
        screen = SetupScreens.pick(view, inputs.wirelessMissing, auto, assisting),
        progress = AutoProgress(
            developerOptions = inputs.developerOptions, usbDebugging = inputs.usbDebugging,
            wirelessDebugging = inputs.wirelessDebugging == true, computer = inputs.wirelessMissing,
        ),
        onStartAssist = ::startAssist,
        onManual = if (accessibilityFirst && !manualChosen) ::chooseManual else null,
        onRetryAssist = if (canRetryAssist) ::startAssist else null,
        onStepAction = { step ->
            when (step) {
                SetupStep.DeveloperOptions -> openDeveloperSetting(Fix.OpenAboutPhone)
                SetupStep.UsbDebugging -> openDeveloperSetting(Fix.OpenUsbDebugging)
                SetupStep.Accessibility -> openAccessibility()
                SetupStep.WirelessDebugging -> if (assistPairing) openPairing(true) else onFix(Fix.OpenDeveloperOptions)
                SetupStep.PairingCode -> openPairing(assistPairing)
                SetupStep.Connect -> Unit
            }
        },
        onFailureFix = { fix ->
            when (fix) {
                BuiltinShellFix.Retry -> onFix(Fix.RetryPhoneHelper)
                BuiltinShellFix.RePair -> openPairing(assistPairing)
                BuiltinShellFix.OpenWifi -> onFix(Fix.OpenWifi)
                BuiltinShellFix.OpenWirelessDebugging -> onFix(Fix.OpenWirelessDebugging)
                BuiltinShellFix.RunUsbCommand -> copyUsbCommand()
            }
        },
        onAllowNotifications = { onFix(Fix.AllowNotifications) },
        onOpenPairingChannel = { onFix(Fix.OpenPairingChannel) },
        headsUpLowered = status.notificationsAllowed && (status.attentionLowered || status.resultLowered),
        onOpenHeadsUp = { onFix(if (status.attentionLowered) Fix.OpenAttentionChannel else Fix.OpenResultChannel) },
        onConfirmStep = { step ->
            if (step == SetupStep.Accessibility) confirmAccessibility()
            else { confirmed = confirmed + step; revisit = null }
        },
        onSubmit = { code, port -> pairing.submit(code, port) },
        onClose = close,
        onAppInfo = { onFix(Fix.OpenAppInfo) },
        onSkipAccessibility = { accessibilityConfirmationPending = false; accessibilitySkipped = true; revisit = null },
        onRevisit = { step -> revisit = step },
        onboarding = onboarding,
        onDiagnostics = { diagnosticsOpen = true },
        scanning = scanning,
        onConnectPort = { port ->
            phone.pairing.scope.launch {
                phone.sharedShell.reconnect()
                phone.shellManager.connectWithPort(port)
            }
        },
        usbCommand = usbCommand,
        onAskUsb = { usbAsked = true },
        onCopyUsbCommand = copyUsbCommand,
        assistPairing = assistPairing,
        assistAccessibility = accessibilityFirst && !view.revisiting,
        assistDeveloperOptions = assistDeveloperOptions,
        onManualDeveloperOptions = { onFix(Fix.OpenAboutPhone) },
        assistFailed = assistFailed,
    )
    // 卡在哪一步都能把Diagnostics发给作者:用的是Steer页此刻的Input,User确认过的步骤也在里面
    if (diagnosticsOpen) {
        DiagnosticsSheet(load = { Diagnostics.render(DiagnosticsCollector.collect(context, status, inputs)) }, onDismiss = { diagnosticsOpen = false })
    }
}

/** Steer页此刻画哪一屏,见 [SetupScreens.pick]。OK和「Settings不了」看 [SetupPhase],不在这里。 */
enum class SetupScreen {
    /** From:一句话,一个「Turn on accessibility」。 */
    Start,
    /** None障碍开着,等User点「Start automatic setup」(刚开OKNone障碍回来,orAutomaticSettingsMedium途回到了 Vexia Zovex)。 */
    Ready,
    /** Vexia Zovex 正在系统Settings里替User点,orConnecting。 */
    Running,
    /** 系统里NoneWireless debugging,Developer options and USB debugging已经开OK:用Computer运行一次启动命令。 */
    Computer,
    /** Set up manually:步骤清单。 */
    Checklist,
}

/** AutomaticSettings那一屏的进度:读到的几个开关;[computer] 为真是NoneWireless debugging,Last一项是「Start from a computer」。 */
data class AutoProgress(
    val developerOptions: Boolean = false,
    val usbDebugging: Boolean = false,
    val wirelessDebugging: Boolean = false,
    val computer: Boolean = false,
)

internal object SetupScreens {
    /** 还停在这几步时,NoneWireless debugging的Phone也先把它们做完,再给Computer命令。 */
    private val BEFORE_COMPUTER = setOf(SetupStep.Accessibility, SetupStep.DeveloperOptions, SetupStep.UsbDebugging)

    /**
     * User只做一件事(Turn on accessibility),其余由 Vexia Zovex Automatic做;结果是OK", "Failed(转手动清单)", "NoneWireless debugging(转Computer命令)三种之一。
     * [auto] 是This phone能AutomaticSettings", "User也没选手动;[assisting] 是 Vexia Zovex 此刻正在系统Settings里点。
     * NoneWireless debugging([wirelessMissing])时,不管Automatic还是手动,前几步做完就Use成Computer命令那一屏。
     */
    fun pick(view: SetupView, wirelessMissing: Boolean, auto: Boolean, assisting: Boolean): SetupScreen = when {
        assisting && auto -> SetupScreen.Running
        wirelessMissing && view.current !in BEFORE_COMPUTER -> SetupScreen.Computer
        !auto -> SetupScreen.Checklist
        view.phase == SetupPhase.Working -> SetupScreen.Running
        view.phase == SetupPhase.Failed -> SetupScreen.Checklist
        view.current == SetupStep.Accessibility && !view.canConfirmAccessibility -> SetupScreen.Start
        else -> SetupScreen.Ready
    }
}

/**
 * Don’t sendStatus的Steer页,便于Test。[screen] 决定画哪一屏(见 [SetupScreen]):From", "确认", "AutomaticSettingsMedium", "Computer命令是居Medium的一屏一件事,
 * 底部一个主按钮;[SetupScreen.Checklist] 是Set up manually的步骤清单:做完的打勾写「On」,Current一步Expand,后面的变灰,
 * Current一步里一个主按钮,其余是浅灰底的次按钮;少见的情况收进「遇到问题?」。
 * 读开关的几步都有 [onConfirmStep](「On,Next」);做完的步骤带Arrow可以点,[onRevisit] 回去重做,传 null 是Back to where I was。
 * [onboarding] 为真时是首次Up手的Last一步,底部多一排分页点。[onSubmit] 收到的码已经校验过是 6 digits。
 * Pairing一步Notifications发不出来时([SetupView.needsNotifications]),先修Notifications是主按钮:[onAllowNotifications] or [onOpenPairingChannel]。
 * 顶栏「…」里是「Set up manually」([onManual],AutomaticSettings时才有)和「Copy diagnostics」([onDiagnostics]);Error时Error的那一步里也有诊断。
 * 除了OK,哪个阶段都能Leave(「Not now」orBack):不把User困在这一页。
 * [scanning] 为真时Connection一步Speak明正在本机找Port;连不Up时 [onConnectPort] 收User填的Wireless debuggingPort(已校验 1–65535)。
 * [usbCommand] 不为空时才有「ChangeStart from a computer」:清单里只在Wireless debugging一步有一条「找不到Wireless debugging?」([onAskUsb]);
 * [SetupView.usbFallback] 为真时,在Current这一步里给命令和Copy按钮([onCopyUsbCommand])。
 * [onRetryAssist] 不为空时,清单底部有「Try automatic setup again」。
 * [SetupPhase.Unavailable] 时这个环境Settings不了Phone control:只有一张Speak明卡片和「Got it」,不列步骤。
 */
@Composable
fun PhoneSetupContent(
    view: SetupView,
    onStepAction: (SetupStep) -> Unit,
    onFailureFix: (BuiltinShellFix) -> Unit,
    onAllowNotifications: () -> Unit,
    onConfirmStep: (SetupStep) -> Unit,
    onSubmit: (code: String, port: Int?) -> Unit,
    onClose: () -> Unit,
    screen: SetupScreen = SetupScreen.Checklist,
    progress: AutoProgress = AutoProgress(),
    onStartAssist: () -> Unit = {},
    onManual: (() -> Unit)? = null,
    onRetryAssist: (() -> Unit)? = null,
    headsUpLowered: Boolean = false,
    onOpenHeadsUp: () -> Unit = {},
    onAppInfo: () -> Unit = {},
    onSkipAccessibility: () -> Unit = {},
    onRevisit: (SetupStep?) -> Unit = {},
    onboarding: Boolean = false,
    onOpenPairingChannel: () -> Unit = {},
    onDiagnostics: (() -> Unit)? = null,
    scanning: Boolean = false,
    onConnectPort: ((Int) -> Unit)? = null,
    usbCommand: String? = null,
    onAskUsb: () -> Unit = {},
    onCopyUsbCommand: () -> Unit = {},
    assistPairing: Boolean = false,
    assistAccessibility: Boolean = false,
    assistDeveloperOptions: Boolean = false,
    onManualDeveloperOptions: () -> Unit = {},
    assistFailed: Boolean = false,
) {
    val canRevisit = view.phase == SetupPhase.Guide || view.phase == SetupPhase.Failed
    fun revisitable(step: SetupStep) = canRevisit && step != view.current && step in PhoneSetupFlow.REVISITABLE &&
        view.marks.getValue(step) in setOf(StepMark.Done, StepMark.Skipped, StepMark.Failed)
    var moreOpen by remember { mutableStateOf(false) }
    // OK", "Settings不了时不分屏;Computer命令那一屏要有命令才画得出来
    val shown = when {
        view.phase == SetupPhase.Success || view.phase == SetupPhase.Unavailable -> null
        screen == SetupScreen.Computer && usbCommand == null -> SetupScreen.Checklist
        else -> screen
    }
    val checklist = shown == SetupScreen.Checklist
    val manualEntry = onManual.takeIf { shown != null && !checklist }
    PlainListTheme {
        val c = VexiaZovexTheme.colors
        PageBackground {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                val moreLabel = stringResource(R.string.more)
                val title = when {
                    !checklist -> " "
                    onRetryAssist != null || assistFailed -> stringResource(R.string.phone_manual)
                    else -> PhoneSetupCopy.BAR_TITLE
                }
                TopBar(
                    title, VexiaZovexIcons.Back, onClose, stringResource(R.string.back),
                    right = if (onDiagnostics != null || manualEntry != null) {
                        { Box(Modifier.testTag("setup-more")) { BarIconButton(VexiaZovexIcons.More, moreLabel, { moreOpen = true }) } }
                    } else null,
                )
                when {
                    view.phase == SetupPhase.Unavailable -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        // 这个环境None能起助手的路:只Speak明,不列走不通的步骤
                        GroupCard {
                            Column(Modifier.padding(16.dp).testTag("setup-unavailable")) {
                                Text(PhoneSetupCopy.UNAVAILABLE, style = VexiaZovexType.BodyStrong, color = c.ink)
                                Text(PhoneSetupCopy.UNAVAILABLE_REASON, Modifier.padding(top = 6.dp), style = VexiaZovexType.Caption, color = c.ink2)
                            }
                        }
                    }
                    view.phase == SetupPhase.Success -> Centered(Modifier.weight(1f)) {
                        Hero({ ArtTile(VexiaZovexIcons.Check, dark = true) }, PhoneSetupCopy.SUCCESS_LINE, PhoneSetupCopy.SUCCESS_SUB, Modifier.testTag("setup-success"))
                        Text(
                            PhoneSetupCopy.successNote(view.restart), Modifier.padding(top = 20.dp, start = 24.dp, end = 24.dp),
                            style = VexiaZovexType.Hint, color = c.ink3, textAlign = TextAlign.Center,
                        )
                    }
                    shown == SetupScreen.Start -> Centered(Modifier.weight(1f)) {
                        Hero({ ArtTile(VexiaZovexIcons.Phone, dark = false) }, stringResource(R.string.phone_hero_title), stringResource(R.string.phone_hero_lead), Modifier.testTag("setup-start"))
                    }
                    shown == SetupScreen.Ready -> Centered(Modifier.weight(1f)) {
                        Hero(
                            { ArtTile(VexiaZovexIcons.Check, dark = true) },
                            stringResource(if (view.canConfirmAccessibility) R.string.phone_ready_title else R.string.phone_hero_title),
                            stringResource(R.string.phone_ready_lead), Modifier.testTag("setup-ready"),
                        )
                    }
                    shown == SetupScreen.Running -> Centered(Modifier.weight(1f)) {
                        Hero({ Ring() }, stringResource(R.string.phone_running_title), null, Modifier.testTag("setup-running"))
                        RunList(progress, view.phase == SetupPhase.Working)
                    }
                    shown == SetupScreen.Computer -> ComputerStart(view, usbCommand!!, onCopyUsbCommand, Modifier.weight(1f))
                    else -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
                        val working = view.phase == SetupPhase.Working
                        if (assistFailed) {
                            Text(
                                stringResource(R.string.phone_assist_failed), Modifier.padding(start = 6.dp, end = 6.dp, bottom = 12.dp).testTag("setup-assist-failed"),
                                style = VexiaZovexType.Caption, color = c.ink2,
                            )
                        }
                        GroupCard {
                            view.order.forEachIndexed { index, step ->
                                val mark = view.marks.getValue(step)
                                val connecting = working && step == SetupStep.Connect
                                val value = when (mark) {
                                    StepMark.Done -> PhoneSetupCopy.step(step).done
                                    StepMark.Skipped -> PhoneSetupCopy.ACCESSIBILITY_SKIPPED
                                    else -> null
                                }
                                StepRow(
                                    step, index + 1, mark, expanded = step == view.current || connecting, first = index == 0, value = value,
                                    onClick = if (revisitable(step)) ({ onRevisit(step) }) else null,
                                ) {
                                    if (step == view.current) CurrentStepBody(
                                        step, view, onStepAction, onFailureFix, onAllowNotifications, onOpenPairingChannel, headsUpLowered, onOpenHeadsUp,
                                        onConfirmStep, onSubmit, onAppInfo, onSkipAccessibility, onRevisit, onDiagnostics, onConnectPort,
                                        assistPairing, assistAccessibility, assistDeveloperOptions, onManualDeveloperOptions,
                                        onAskUsb = if (usbCommand != null && !view.usbFallback) onAskUsb else null,
                                    )
                                    if (connecting) WorkingLine(scanning)
                                    if (usbCommand != null && view.usbFallback && (step == view.current || connecting)) {
                                        UsbStartCard(view.restart, usbCommand, onCopyUsbCommand)
                                    }
                                }
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) {
                    if (onboarding) ProgressDots(Onboarding.DOTS, Onboarding.dot(OnboardingStep.Phone), Modifier.padding(bottom = 14.dp))
                    val later = @Composable {
                        VexiaZovexButton(PhoneSetupCopy.LATER, onClose, Modifier.fillMaxWidth().testTag("setup-later"), kind = ButtonKind.Text, size = ButtonSize.Medium)
                    }
                    when {
                        view.phase == SetupPhase.Success -> VexiaZovexButton(
                            if (onboarding) PhoneSetupCopy.START_USING else PhoneSetupCopy.SUCCESS_DONE, onClose,
                            Modifier.fillMaxWidth().testTag("setup-done"),
                        )
                        view.phase == SetupPhase.Unavailable -> VexiaZovexButton(stringResource(R.string.ok_got_it), onClose, Modifier.fillMaxWidth().testTag("setup-got-it"))
                        shown == SetupScreen.Start -> {
                            VexiaZovexButton(stringResource(R.string.phone_hero_action), { onStepAction(SetupStep.Accessibility) }, Modifier.fillMaxWidth().testTag("setup-action"))
                            // 没从Apply商店装的 App,系统可能不让Turn on accessibility:先去Apply信息里AllowRestricted制的Settings
                            if (view.showAppInfo) VexiaZovexButton(
                                PhoneSetupCopy.APP_INFO, onAppInfo, Modifier.padding(top = 10.dp).fillMaxWidth().testTag("setup-app-info"), kind = ButtonKind.Tonal,
                            )
                            later()
                        }
                        shown == SetupScreen.Ready -> {
                            VexiaZovexButton(stringResource(R.string.phone_ready_action), onStartAssist, Modifier.fillMaxWidth().testTag("setup-start-assist"))
                            later()
                        }
                        shown == SetupScreen.Running -> VexiaZovexButton(
                            stringResource(R.string.phone_running_stop), { onManual?.invoke() }, Modifier.fillMaxWidth().testTag("setup-stop-assist"),
                            kind = ButtonKind.Text, size = ButtonSize.Medium,
                        )
                        shown == SetupScreen.Computer -> {
                            WaitLine(if (view.phase == SetupPhase.Working) PhoneSetupCopy.WORKING else stringResource(R.string.phone_computer_waiting))
                            later()
                        }
                        else -> {
                            onRetryAssist?.let {
                                VexiaZovexButton(stringResource(R.string.phone_retry_assist), it, Modifier.fillMaxWidth().testTag("setup-retry-assist"), kind = ButtonKind.Tonal)
                            }
                            later()
                        }
                    }
                }
            }
        }
        if (moreOpen) {
            val actions = listOfNotNull(
                manualEntry?.let { SheetAction(stringResource(R.string.phone_manual), VexiaZovexIcons.Lines, onClick = it) },
                onDiagnostics?.let { SheetAction(PhoneSetupCopy.DIAGNOSTICS, VexiaZovexIcons.Copy, onClick = it) },
            )
            ActionSheet(null, actions, onDismiss = { moreOpen = false })
        }
    }
}

/** 一屏一件事时,Content在Medium间;放不Down时能Scroll。 */
@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

/** Medium间的Large图", "LargeTitle和一句灰字。 */
@Composable
private fun Hero(art: @Composable () -> Unit, title: String, lead: String?, modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        art()
        Text(title, Modifier.padding(top = 24.dp), style = HeroTitle, color = c.ink, textAlign = TextAlign.Center)
        lead?.let { Text(it, Modifier.padding(top = 8.dp), style = VexiaZovexType.Body, color = c.ink2, textAlign = TextAlign.Center) }
    }
}

private val HeroTitle = VexiaZovexType.LargeTitle.copy(fontSize = 23.sp, lineHeight = 30.sp)
private val ArtShape = RoundedCornerShape(32.dp)

/** 圆角方块里一个图标:[dark] 是深底浅图标(做OK了),否则白底。 */
@Composable
private fun ArtTile(icon: ImageVector, dark: Boolean) {
    val c = VexiaZovexTheme.colors
    Box(Modifier.size(104.dp).background(if (dark) c.ink else c.surface, ArtShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(44.dp), tint = if (dark) c.surface else c.ink)
    }
}

/** AutomaticSettings时转着的圈,Medium间是Phone。 */
@Composable
private fun Ring() {
    val c = VexiaZovexTheme.colors
    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.fillMaxSize(), color = c.ink, trackColor = c.hair, strokeWidth = 3.dp)
        Icon(VexiaZovexIcons.Phone, null, Modifier.size(36.dp), tint = c.ink)
    }
}

/** AutomaticSettings的几项:做OK打勾,正在做的转圈,后面的灰色。[connecting] 时只剩Last一项。 */
@Composable
private fun RunList(p: AutoProgress, connecting: Boolean) {
    val c = VexiaZovexTheme.colors
    val items = buildList {
        add(stringResource(R.string.phone_run_dev) to p.developerOptions)
        add(stringResource(R.string.phone_run_usb) to p.usbDebugging)
        if (p.computer) add(stringResource(R.string.phone_run_computer) to false)
        else {
            add(stringResource(R.string.phone_run_wireless) to (p.wirelessDebugging || connecting))
            add(stringResource(R.string.phone_run_connect) to false)
        }
    }
    val current = items.indexOfFirst { !it.second }
    Column(Modifier.padding(top = 26.dp).width(220.dp).testTag("setup-run-list"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEachIndexed { i, (label, done) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    when {
                        done -> DoneDot(20.dp)
                        i == current -> CircularProgressIndicator(Modifier.size(16.dp), color = c.ink, strokeWidth = 2.dp)
                        else -> Box(Modifier.size(18.dp).border(1.5.dp, c.ink3.copy(alpha = 0.6f), CircleShape))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(label, style = VexiaZovexType.Body, color = if (done || i == current) c.ink else c.ink3)
            }
        }
    }
}

/** 做OK了:深色圆点里一个勾。 */
@Composable
private fun DoneDot(size: Dp) {
    val c = VexiaZovexTheme.colors
    Box(Modifier.size(size).background(c.ink, CircleShape), contentAlignment = Alignment.Center) {
        Icon(VexiaZovexIcons.Check, null, Modifier.size(size * 0.6f), tint = c.surface)
    }
}

/** 底部一行:Small圈加一句在等什么。 */
@Composable
private fun WaitLine(text: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).testTag("setup-waiting"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        CircularProgressIndicator(Modifier.size(13.dp), color = VexiaZovexTheme.colors.ink2, strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink2)
    }
}

/**
 * NoneWireless debugging的Phone:Developer options and USB debugging已经开OK,剩Down的是用USB cable连Computer运行一次启动命令。
 * 助手本来就是这样起的", "Now停了([HelperRestart.UsbCommand])时,TitleSpeak「再运行一次」,Up面写停的原因。
 */
@Composable
private fun ComputerStart(view: SetupView, command: String, onCopy: () -> Unit, modifier: Modifier) {
    val c = VexiaZovexTheme.colors
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).testTag("setup-computer")) {
        Hero(
            { ArtTile(VexiaZovexIcons.Desktop, dark = false) },
            stringResource(if (view.restart == HelperRestart.UsbCommand) R.string.phone_usb_again_title else R.string.phone_computer_title),
            stringResource(R.string.phone_computer_lead),
        )
        view.failure?.let { f ->
            val fc = PhoneSetupCopy.failure(f.reason)
            Column(Modifier.padding(top = 20.dp).fillMaxWidth().background(c.surface, VexiaZovexShapes.Chip).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(fc.title, style = VexiaZovexType.BodyStrong, color = c.ink)
                Text(fc.body, Modifier.padding(top = 2.dp), style = VexiaZovexType.Caption, color = c.ink2)
            }
        }
        Row(Modifier.padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            DoneDot(24.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.phone_computer_done), Modifier.weight(1f), style = VexiaZovexType.Body, color = c.ink2)
            Text(PhoneSetupCopy.step(SetupStep.UsbDebugging).done, style = VexiaZovexType.Caption, color = c.ink3)
        }
        Row(Modifier.padding(top = 18.dp)) {
            Box(Modifier.size(24.dp).background(c.ink, CircleShape), contentAlignment = Alignment.Center) {
                Text("2", style = VexiaZovexType.Label.copy(fontWeight = FontWeight.Bold), color = c.surface)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.phone_computer_run), style = VexiaZovexType.BodyStrong, color = c.ink)
                Text(stringResource(R.string.phone_computer_hint), Modifier.padding(top = 3.dp), style = VexiaZovexType.Caption, color = c.ink2)
                CommandBlock(command, onCopy, Modifier.padding(top = 12.dp))
            }
        }
    }
}

/** 深色底的命令,RightDown角「Copy」。 */
@Composable
private fun CommandBlock(command: String, onCopy: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(CommandBg, VexiaZovexShapes.Chip).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp)) {
        Text(command, Modifier.testTag("setup-usb-command"), fontFamily = FontFamily.Monospace, style = VexiaZovexType.Hint, color = CommandInk)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            Row(
                Modifier.background(CommandButton, VexiaZovexShapes.Tile).clickable(onClick = onCopy).padding(horizontal = 12.dp, vertical = 6.dp).testTag("setup-usb-copy"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(VexiaZovexIcons.Copy, null, Modifier.size(14.dp), tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text(PhoneSetupCopy.USB_COPY, style = VexiaZovexType.Label, color = Color.White)
            }
        }
    }
}

private val CommandBg = Color(0xFF141416)
private val CommandInk = Color(0xFFD9D9DE)
private val CommandButton = Color(0xFF2C2C30)

/**
 * 清单里的另一条路:用ComputerVia USB USB cable起助手。放在Current这一步里:Title", "一句Speak明", "命令和Copy按钮。
 * 助手本来就是这样起的([HelperRestart.UsbCommand])时,TitleSpeak「再运行一次」。
 */
@Composable
internal fun UsbStartCard(restart: HelperRestart, command: String, onCopy: () -> Unit) {
    val c = VexiaZovexTheme.colors
    val (title, body) = PhoneSetupCopy.usbCard(restart)
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().background(c.bg, VexiaZovexShapes.Chip).padding(12.dp).testTag("setup-usb")) {
        Text(title, style = VexiaZovexType.BodyStrong, color = c.ink)
        Text(body, Modifier.padding(top = 2.dp), style = VexiaZovexType.Caption, color = c.ink2)
        CommandBlock(command, onCopy, Modifier.padding(top = 10.dp))
    }
}

/** 清单里的一行:Left边是记号(做完打勾", "Current一步实心编号", "没轮到的空心编号),Right边Title和灰字Status;[expanded] 时Down面放这一步的Content。 */
@Composable
private fun StepRow(
    step: SetupStep,
    number: Int,
    mark: StepMark,
    expanded: Boolean,
    first: Boolean,
    value: String?,
    onClick: (() -> Unit)?,
    body: @Composable () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    val title = PhoneSetupCopy.step(step).title
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).testTag("setup-step-${step.name}")) {
        if (!first) Hairline(start = 60.dp)
        Row(
            Modifier.fillMaxWidth().heightIn(min = VexiaZovexSize.RowMin).padding(horizontal = 16.dp),
            verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically,
        ) {
            StepMarker(number, mark, expanded)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).padding(vertical = if (expanded) 15.dp else 11.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title, Modifier.weight(1f), style = if (expanded) VexiaZovexType.BodyStrong else VexiaZovexType.Body,
                        color = if (mark == StepMark.Todo || mark == StepMark.Skipped) c.ink3 else c.ink,
                    )
                    value?.let { Text(it, Modifier.padding(start = 12.dp), style = VexiaZovexType.Caption, color = c.ink3) }
                    if (onClick != null) {
                        Spacer(Modifier.width(10.dp))
                        RowChevron()
                    }
                }
                body()
            }
        }
    }
}

@Composable
private fun StepMarker(n: Int, mark: StepMark, expanded: Boolean) {
    val c = VexiaZovexTheme.colors
    Box(Modifier.width(30.dp).then(if (expanded) Modifier.padding(top = 14.dp) else Modifier), contentAlignment = Alignment.Center) {
        when (mark) {
            StepMark.Done -> DoneDot(24.dp)
            StepMark.Failed -> Icon(VexiaZovexIcons.Exclaim, null, Modifier.size(20.dp), tint = c.bad)
            StepMark.Current -> Box(Modifier.size(24.dp).background(c.ink, CircleShape), contentAlignment = Alignment.Center) {
                Text("$n", style = VexiaZovexType.Label.copy(fontWeight = FontWeight.Bold), color = c.surface)
            }
            StepMark.Todo, StepMark.Skipped -> Box(
                Modifier.size(24.dp).border(1.dp, c.ink3.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center,
            ) {
                Text(if (mark == StepMark.Skipped) "–" else "$n", style = VexiaZovexType.Hint.copy(fontWeight = FontWeight.SemiBold), color = c.ink3)
            }
        }
    }
}

/** Current一步里的一个按钮:第一个 [primary] 的画成主按钮,其余都是Text链接。 */
private class StepAction(val text: String, val tag: String, val primary: Boolean, val onClick: () -> Unit)

@Composable
private fun CurrentStepBody(
    step: SetupStep,
    view: SetupView,
    onStepAction: (SetupStep) -> Unit,
    onFailureFix: (BuiltinShellFix) -> Unit,
    onAllowNotifications: () -> Unit,
    onOpenPairingChannel: () -> Unit,
    headsUpLowered: Boolean,
    onOpenHeadsUp: () -> Unit,
    onConfirmStep: (SetupStep) -> Unit,
    onSubmit: (String, Int?) -> Unit,
    onAppInfo: () -> Unit,
    onSkipAccessibility: () -> Unit,
    onRevisit: (SetupStep?) -> Unit,
    onDiagnostics: (() -> Unit)?,
    onConnectPort: ((Int) -> Unit)?,
    assistPairing: Boolean,
    assistAccessibility: Boolean,
    assistDeveloperOptions: Boolean,
    onManualDeveloperOptions: () -> Unit,
    onAskUsb: (() -> Unit)?,
) {
    val c = VexiaZovexTheme.colors
    val copy = PhoneSetupCopy.step(step)
    if (view.canConfirmAccessibility && step == SetupStep.Accessibility) {
        BodyText(stringResource(R.string.phone_step_a11y_confirm_body))
        StepActions(listOf(StepAction(PhoneSetupCopy.TURNED_ON_NEXT, "setup-confirm", true) { onConfirmStep(step) }))
        return
    }
    val actions = mutableListOf<StepAction>()
    var manualOpen by rememberSaveable(step) { mutableStateOf(false) }
    // 少见的情况:Error", "要回前面哪一步", "Notifications有问题。只在发生时出现,各是一块浅色底
    view.failure?.let { f ->
        val fc = PhoneSetupCopy.failure(f.reason)
        Column(Modifier.padding(top = 8.dp).fillMaxWidth().background(c.badSoft, VexiaZovexShapes.Chip).padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(fc.title, style = VexiaZovexType.BodyStrong, color = c.bad)
            Text(fc.body, Modifier.padding(top = 2.dp), style = VexiaZovexType.Caption, color = c.ink2)
        }
        // 要再运行 USB 命令时,Down面的卡片里就有命令和Copy按钮,不再重复一个
        if (f.fix != BuiltinShellFix.RunUsbCommand || !view.usbFallback) {
            actions += StepAction(PhoneSetupCopy.fixLabel(f.fix), "setup-fix", true) { onFailureFix(f.fix) }
        }
        if (view.phase == SetupPhase.Failed) onDiagnostics?.let { actions += StepAction(PhoneSetupCopy.DIAGNOSTICS, "setup-diagnostics-failed", false, it) }
    }
    // Failed时最可能的原因在前面哪一步:Speak清楚,给回去的按钮
    view.suspect?.let { s ->
        Notice(PhoneSetupCopy.suspect(s), "setup-suspect")
        actions += StepAction(PhoneSetupCopy.goBackTo(s.step), "setup-suspect-back", view.failure == null) { onRevisit(s.step) }
    }
    // NoneNone障碍时Pairing code只能填在Notifications里:Notifications发不出来就先修它,这是这一步的主按钮
    val fixNotificationsFirst = step == SetupStep.PairingCode && view.needsNotifications && !view.autoRead
    if (step == SetupStep.PairingCode) {
        when (view.notifyIssue) {
            PairingNotifyIssue.NotificationsOff -> {
                Notice(PhoneSetupCopy.NEED_NOTIFICATIONS, null)
                actions += StepAction(PhoneSetupCopy.ALLOW_NOTIFICATIONS, "setup-notify-fix", fixNotificationsFirst, onAllowNotifications)
            }
            PairingNotifyIssue.ChannelOff -> {
                Notice(PhoneSetupCopy.PAIRING_CHANNEL_OFF, null)
                actions += StepAction(PhoneSetupCopy.OPEN_PAIRING_CHANNEL, "setup-notify-fix", fixNotificationsFirst, onOpenPairingChannel)
            }
            // 不弹出也能Down拉去填:只提醒,不抢主按钮;None障碍开着时用不UpNotifications,不提
            PairingNotifyIssue.NotHeadsUp -> if (!view.autoRead) {
                Notice(PhoneSetupCopy.PAIRING_LOWERED, "setup-pairing-lowered")
                actions += StepAction(PhoneSetupCopy.OPEN_HEADS_UP, "setup-pairing-lowered-open", false, onOpenPairingChannel)
            }
            null -> Unit
        }
        if (headsUpLowered && !view.needsNotifications) {
            Notice(PhoneSetupCopy.HEADS_UP_LOWERED, "setup-heads-up")
            actions += StepAction(PhoneSetupCopy.OPEN_HEADS_UP, "setup-heads-up-open", false, onOpenHeadsUp)
        }
    }

    // 一句Speak明。Pairing一步:None障碍开着就Speak Vexia Zovex 自己读码;没开就是三行「在Notifications里填码」
    val assistedDeveloper = assistDeveloperOptions && step == SetupStep.DeveloperOptions
    val a11y = step == SetupStep.Accessibility
    when {
        step == SetupStep.PairingCode && (assistPairing || view.autoRead) -> BodyText(
            if (assistPairing) stringResource(R.string.phone_step_pair_assisted_body) else PhoneSetupCopy.AUTO_READ_HINT, "setup-pairing-hint",
        )
        step == SetupStep.PairingCode -> NotifyGuide()
        a11y && assistAccessibility -> BodyText(stringResource(R.string.phone_step_a11y_assisted_body))
        assistedDeveloper -> BodyText(stringResource(R.string.phone_step_dev_assisted_body))
        assistPairing && step == SetupStep.WirelessDebugging -> BodyText(stringResource(R.string.phone_step_wireless_assisted_body))
        // Connection failed时Up面的ErrorSpeak明已经Speak了怎么办,不再Speak「几秒钟就OK」
        step == SetupStep.Connect && view.failure != null -> Unit
        else -> BodyText(copy.body)
    }
    if (step == SetupStep.PairingCode && view.portFound && !view.autoRead) {
        Text(PhoneSetupCopy.PORT_FOUND, Modifier.padding(top = 4.dp), style = VexiaZovexType.Caption, color = c.ok)
    }

    // 一个主按钮,其余是Text链接
    // 不能Automatic协助时和原来一样:None障碍一步RecommendedSkipped,Pairing后 Vexia Zovex 自己Open,也不会被「Restricted制的Settings」拦住
    val skipFirst = a11y && !assistAccessibility
    if (skipFirst) actions += StepAction(PhoneSetupCopy.ACCESSIBILITY_SKIP, "setup-skip-a11y", true, onSkipAccessibility)
    if (view.failure == null && copy.action != null) {
        val action = when {
            assistedDeveloper -> stringResource(R.string.phone_step_dev_assisted_action)
            assistPairing -> stringResource(R.string.phone_pair_assisted_action)
            else -> copy.action
        }
        actions += StepAction(action, "setup-action", !skipFirst && !fixNotificationsFirst) { onStepAction(step) }
        if (assistedDeveloper) actions += StepAction(PhoneSetupCopy.DEV_MANUAL, "setup-dev-manual", false, onManualDeveloperOptions)
    }
    if (a11y && view.showAppInfo) actions += StepAction(PhoneSetupCopy.APP_INFO, "setup-app-info", false, onAppInfo)
    if (a11y && !skipFirst) actions += StepAction(PhoneSetupCopy.ACCESSIBILITY_SKIP_MANUAL, "setup-skip-a11y", false, onSkipAccessibility)
    // 读到的开关只是参考:UserSpeakOpen了就往Down走,哪一步都不会卡死
    if (step in PhoneSetupFlow.CONFIRMABLE) actions += StepAction(PhoneSetupCopy.TURNED_ON_NEXT, "setup-confirm", false) { onConfirmStep(step) }
    if (step == SetupStep.PairingCode) actions += StepAction(PhoneSetupCopy.MANUAL_TOGGLE, "setup-manual", false) { manualOpen = !manualOpen }
    if (view.revisiting) actions += StepAction(PhoneSetupCopy.REVISIT_BACK, "setup-revisit-back", false) { onRevisit(null) }
    StepActions(actions)
    if (step == SetupStep.WirelessDebugging) onAskUsb?.let { AskLink(PhoneSetupCopy.USB_ASK, "setup-usb-ask", it) }

    if (step == SetupStep.PairingCode && manualOpen) ManualCode(askPort = !view.portFound, onSubmit = onSubmit)
    // Automatic找不到Port:让User照着「Wireless debugging」页面填
    if (step == SetupStep.Connect && view.failure?.reason == BuiltinShellFailure.ConnectFailed) onConnectPort?.let { ConnectPort(it) }
    Trouble(PhoneSetupCopy.trouble(step, assistedDeveloper, view.autoRead))
}

@Composable
private fun BodyText(text: String, tag: String? = null) {
    Text(text, Modifier.padding(top = 6.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier), style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink2)
}

/** 只在发生时出现的提醒:一块浅黄底,一两句话。 */
@Composable
private fun Notice(text: String, tag: String?) {
    Text(
        text,
        Modifier.padding(top = 8.dp).fillMaxWidth().background(VexiaZovexTheme.colors.warnSoft, VexiaZovexShapes.Chip)
            .padding(horizontal = 12.dp, vertical = 9.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier),
        style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepActions(actions: List<StepAction>) {
    if (actions.isEmpty()) return
    val c = VexiaZovexTheme.colors
    val primary = actions.firstOrNull { it.primary }
    val ordered = listOfNotNull(primary) + actions.filter { it !== primary }
    FlowRow(
        Modifier.padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ordered.forEach { a ->
            VexiaZovexButton(
                a.text, a.onClick, Modifier.testTag(a.tag),
                kind = if (a === primary) ButtonKind.Primary else ButtonKind.Tonal, size = ButtonSize.Medium,
            )
        }
    }
}

/** 灰字加Arrow的一行,点了Expand另一条路。 */
@Composable
private fun AskLink(text: String, tag: String, onClick: () -> Unit) {
    val c = VexiaZovexTheme.colors
    Row(Modifier.padding(top = 10.dp).heightIn(min = 36.dp).clickable(onClick = onClick).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = VexiaZovexType.Caption, color = c.ink2)
        Spacer(Modifier.width(6.dp))
        RowChevron()
    }
}

/** 「遇到问题?」:平时收着,点开是几行少见情况的处理办法。 */
@Composable
private fun Trouble(lines: List<String>) {
    if (lines.isEmpty()) return
    val c = VexiaZovexTheme.colors
    var open by rememberSaveable(lines) { mutableStateOf(false) }
    Text(
        PhoneSetupCopy.TROUBLE, Modifier.padding(top = 6.dp).clickable { open = !open }.padding(vertical = 4.dp).testTag("setup-trouble"),
        style = VexiaZovexType.Hint, color = c.ink3,
    )
    if (!open) return
    lines.forEach { Text("· $it", Modifier.padding(top = 2.dp), style = VexiaZovexType.Hint, color = c.ink2) }
}

/** None障碍没开:三行Speak清楚Pairing code怎么填进Notifications,NoneLeavePairing窗口。 */
@Composable
private fun NotifyGuide() {
    val c = VexiaZovexTheme.colors
    Column(Modifier.padding(top = 6.dp).testTag("setup-pairing-guide"), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        PhoneSetupCopy.NOTIFY_GUIDE.forEachIndexed { i, line ->
            Row {
                Text("${i + 1}.", Modifier.width(18.dp), style = VexiaZovexType.Caption, color = c.ink3)
                Text(line, Modifier.weight(1f), style = VexiaZovexType.Caption, color = c.ink2)
            }
        }
    }
}

/** Notifications没弹出来时的兜底:在 App 里直接填码(找不到Pairing窗口时连带填Port)。 */
@Composable
private fun ManualCode(askPort: Boolean, onSubmit: (String, Int?) -> Unit) {
    var code by rememberSaveable { mutableStateOf(" ") }
    var port by rememberSaveable { mutableStateOf(" ") }
    var error by remember { mutableStateOf<String?>(null) }
    Text(PhoneSetupCopy.MANUAL_HINT, Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3)
    VexiaZovexTextField(
        code, { code = it; error = null }, Modifier.fillMaxWidth().padding(top = 6.dp).keepsKeyboard().testTag("setup-code"),
        label = { Text(PhoneSetupCopy.CODE_LABEL) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
    if (askPort) {
        VexiaZovexTextField(
            port, { port = it; error = null }, Modifier.fillMaxWidth().padding(top = 6.dp).keepsKeyboard().testTag("setup-port"),
            label = { Text(PhoneSetupCopy.PORT_LABEL) }, supportingText = { Text(PhoneSetupCopy.PORT_HINT) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
    error?.let { Text(it, Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.bad) }
    PillButton(PhoneSetupCopy.SUBMIT, primary = true, tag = "setup-submit") {
        val c = PairingCode.normalize(code)
        val p = if (askPort && port.isNotBlank()) PairingCode.port(port) else null
        error = when {
            c == null -> PhoneSetupCopy.CODE_INVALID
            askPort && port.isNotBlank() && p == null -> PhoneSetupCopy.PORT_INVALID
            else -> null
        }
        if (error == null && c != null) onSubmit(c, p)
    }
}

/** User填的Wireless debuggingPort:可能整段粘了「IP Address和Port」(取Last一个冒号后面)", "带空格or全角数字;不在 1–65535 为 null。 */
internal object ConnectPortInput {
    fun parse(text: String): Int? {
        val tail = text.substringAfterLast(':').substringAfterLast('：')
        val digits = tail.filterNot { it.isWhitespace() }.map { c -> if (c in '０'..'９') '0' + (c - '０') else c }.joinToString(" ")
        return PairingCode.port(digits)
    }
}

/** 连不Up时的兜底:填「Wireless debugging」页面Up的Port,点「Connection」。 */
@Composable
private fun ConnectPort(onConnect: (Int) -> Unit) {
    var port by rememberSaveable { mutableStateOf(" ") }
    var invalid by remember { mutableStateOf(false) }
    VexiaZovexTextField(
        port, { port = it; invalid = false }, Modifier.fillMaxWidth().padding(top = 10.dp).keepsKeyboard().testTag("setup-connect-port"),
        label = { Text(PhoneSetupCopy.CONNECT_PORT_LABEL) },
        supportingText = { Text(if (invalid) PhoneSetupCopy.PORT_INVALID else PhoneSetupCopy.CONNECT_PORT_HINT, color = if (invalid) VexiaZovexTheme.colors.bad else VexiaZovexTheme.colors.ink3) },
        singleLine = true, isError = invalid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    PillButton(PhoneSetupCopy.CONNECT_PORT_SUBMIT, primary = false, tag = "setup-connect-port-submit") {
        val p = ConnectPortInput.parse(port)
        invalid = p == null
        if (p != null) onConnect(p)
    }
}

@Composable
private fun WorkingLine(scanning: Boolean) {
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(Modifier.size(14.dp), color = VexiaZovexTheme.colors.accent, strokeWidth = 2.dp)
        Text(
            if (scanning) PhoneSetupCopy.SCANNING_PORTS else PhoneSetupCopy.WORKING, Modifier.testTag("setup-working"),
            style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink2,
        )
    }
}

@Composable
private fun PillButton(text: String, primary: Boolean, tag: String? = null, onClick: () -> Unit) {
    VexiaZovexButton(
        text, onClick, Modifier.padding(top = 10.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier),
        kind = if (primary) ButtonKind.Primary else ButtonKind.Tonal, size = ButtonSize.Small,
    )
}

// ---------- Settings页「Advanced」 ----------

// ---------- Conversations页 ----------

/** 任务要用Phone而Phone control没准备OK时,任务卡片Down面的一行。 */
@Composable
fun PhoneSetupLine(onOpen: () -> Unit) {
    val shape = VexiaZovexShapes.Card
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).cardSurface(VexiaZovexTheme.colors, shape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(PhoneSetupCopy.DEGRADED_LINE, Modifier.weight(1f), style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink2)
        Text(
            PhoneSetupCopy.DEGRADED_ACTION, Modifier.clickable(onClick = onOpen).padding(4.dp).testTag("phone-setup-open"),
            style = VexiaZovexType.Body.copy(fontWeight = FontWeight.SemiBold), color = VexiaZovexTheme.colors.ink,
        )
    }
}

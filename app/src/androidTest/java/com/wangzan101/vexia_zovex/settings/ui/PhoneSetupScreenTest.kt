package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupCopy
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestart
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFailure
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFix
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.PairingChannelHealth
import com.wangzan101.vexia_zovex.core.device.shell.PairingDiscovery
import com.wangzan101.vexia_zovex.core.device.shell.PhoneSetupFlow
import com.wangzan101.vexia_zovex.core.device.shell.SetupInputs
import com.wangzan101.vexia_zovex.core.device.shell.SetupStep
import com.wangzan101.vexia_zovex.core.device.shell.SetupSuspect
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Steer页和「Advanced」里的Phone control几行(只用假Data,不碰系统Settings)。 */
@RunWith(AndroidJUnit4::class)
class PhoneSetupScreenTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()

    private fun show(
        inputs: SetupInputs,
        headsUpLowered: Boolean = false,
        diagnostics: Boolean = false,
        scanning: Boolean = false,
        assistPairing: Boolean = false,
        assistDeveloperOptions: Boolean = false,
        assistAccessibility: Boolean = false,
        assistFailed: Boolean = false,
        screen: SetupScreen = SetupScreen.Checklist,
        progress: AutoProgress = AutoProgress(),
        retry: Boolean = false,
        usbCommand: String? = null,
    ) = compose.setContent {
        PhoneSetupContent(
            view = PhoneSetupFlow.view(inputs),
            onStepAction = { calls += "step $it" },
            onFailureFix = { calls += "fix $it" },
            onAllowNotifications = { calls += "notify" },
            onConfirmStep = { calls += "confirm $it" },
            onSubmit = { c, p -> calls += "submit $c $p" },
            onClose = { calls += "close" },
            headsUpLowered = headsUpLowered,
            onOpenHeadsUp = { calls += "headsUp" },
            onAppInfo = { calls += "appInfo" },
            onSkipAccessibility = { calls += "skipA11y" },
            onRevisit = { calls += "revisit $it" },
            onOpenPairingChannel = { calls += "pairingChannel" },
            onDiagnostics = if (diagnostics) ({ calls += "diagnostics" }) else null,
            scanning = scanning,
            onConnectPort = { calls += "port $it" },
            assistPairing = assistPairing,
            assistDeveloperOptions = assistDeveloperOptions,
            onManualDeveloperOptions = { calls += "manual developer" },
            assistAccessibility = assistAccessibility,
            assistFailed = assistFailed,
            screen = screen,
            progress = progress,
            onStartAssist = { calls += "assist" },
            onManual = { calls += "manual" },
            onRetryAssist = if (retry) ({ calls += "retry" }) else null,
            usbCommand = usbCommand,
            onCopyUsbCommand = { calls += "copy" },
        )
    }

    private val a11yFirst = SetupInputs(false, false, BuiltinShellStatus.NotPaired, accessibility = false, accessibilityFirst = true, accessibilityConfirmationPending = true)

    /** From:一句话,主按钮Turn on accessibility;「⋯」里能Change成Set up manually;「Not now」Leave。 */
    @Test
    fun startScreenOpensAccessibilityAndOffersManualInMenu() {
        show(a11yFirst, screen = SetupScreen.Start)
        compose.onNodeWithTag("setup-start").assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.step(SetupStep.DeveloperOptions).title).assertDoesNotExist()
        compose.onNodeWithTag("setup-action").performClick()
        compose.onNodeWithTag("setup-more").performClick()
        compose.onNodeWithText(InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.phone_manual)).performClick()
        compose.onNodeWithTag("setup-later").performClick()
        assertEquals(listOf("step Accessibility", "manual", "close"), calls)
    }

    /** None障碍开OK回来:点「Start automatic setup」才From替User点。 */
    @Test
    fun readyScreenStartsAutomaticSetup() {
        show(a11yFirst.copy(accessibility = true), screen = SetupScreen.Ready)
        compose.onNodeWithTag("setup-ready").assertIsDisplayed()
        compose.onNodeWithTag("setup-start-assist").performClick()
        assertEquals(listOf("assist"), calls)
    }

    /** AutomaticSettingsMedium:列出几项进度,NoneWireless debugging时Last一项是Start from a computer;「Stop」Change成手动。 */
    @Test
    fun runningScreenShowsProgressAndCanStop() {
        show(a11yFirst.copy(accessibility = true), screen = SetupScreen.Running, progress = AutoProgress(developerOptions = true, computer = true))
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithTag("setup-run-list").assertIsDisplayed()
        compose.onNodeWithText(ctx.getString(R.string.phone_run_computer)).assertIsDisplayed()
        compose.onNodeWithText(ctx.getString(R.string.phone_run_wireless)).assertDoesNotExist()
        compose.onNodeWithTag("setup-stop-assist").performClick()
        assertEquals(listOf("manual"), calls)
    }

    /** NoneWireless debugging:一屏写清用Computer运行一次,命令能Copy,底部在等Computer。 */
    @Test
    fun computerScreenGivesTheCommand() {
        show(
            SetupInputs(true, null, BuiltinShellStatus.NotPaired, wirelessMissing = true), screen = SetupScreen.Computer,
            usbCommand = "adb shell sh /sdcard/usb-start.sh",
        )
        compose.onNodeWithTag("setup-computer").assertIsDisplayed()
        compose.onNodeWithTag("setup-waiting").assertIsDisplayed()
        compose.onNodeWithTag("setup-usb-copy").performScrollTo().performClick()
        assertEquals(listOf("copy"), calls)
    }

    /** Automatic没成转手动:Up面一句Speak明,底部「Try automatic setup again」。 */
    @Test
    fun manualChecklistOffersRetry() {
        show(SetupInputs(false, false, BuiltinShellStatus.NotPaired), assistFailed = true, retry = true)
        compose.onNodeWithTag("setup-assist-failed").assertIsDisplayed()
        compose.onNodeWithTag("setup-retry-assist").performClick()
        assertEquals(listOf("retry"), calls)
    }

    /** 连不Up:「Not now」还在,能照着「Wireless debugging」页面填Port;填错当场Notes,不去连。 */
    @Test
    fun failedConnectOffersLaterAndManualPort() {
        show(SetupInputs(true, true, BuiltinShellStatus.Failed(BuiltinShellFailure.ConnectFailed)))
        compose.onNodeWithTag("setup-later").assertIsDisplayed()
        compose.onNodeWithTag("setup-connect-port").performScrollTo().performTextInput("70000")
        compose.onNodeWithTag("setup-connect-port-submit").performScrollTo().performClick()
        compose.onNodeWithText(PhoneSetupCopy.PORT_INVALID).assertExists()
        compose.onNodeWithTag("setup-connect-port").performTextClearance()
        compose.onNodeWithTag("setup-connect-port").performTextInput("41235")
        compose.onNodeWithTag("setup-connect-port-submit").performScrollTo().performClick()
        compose.onNodeWithTag("setup-later").performClick()
        assertEquals(listOf("port 41235", "close"), calls)
    }

    /** 这个环境NoneDeveloper options和Wireless debugging:一From就Speak明,不列步骤,「Got it」Leave。 */
    @Test
    fun unavailableEnvironmentExplainsUpFrontWithoutSteps() {
        show(SetupInputs(false, false, BuiltinShellStatus.NotPaired, wirelessMissing = true, developerSettingsMissing = true))
        compose.onNodeWithTag("setup-unavailable").assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.UNAVAILABLE).assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.step(SetupStep.DeveloperOptions).title).assertDoesNotExist()
        compose.onNodeWithTag("setup-later").assertDoesNotExist()
        compose.onNodeWithTag("setup-got-it").performClick()
        assertEquals(listOf("close"), calls)
    }

    /** Connecting:也能「Not now」;在本机找Port时照实Speak。 */
    @Test
    fun workingOffersLaterAndShowsPortSearch() {
        show(SetupInputs(true, true, BuiltinShellStatus.Connecting), scanning = true)
        compose.onNodeWithText(PhoneSetupCopy.SCANNING_PORTS).assertIsDisplayed()
        compose.onNodeWithTag("setup-connect-port").assertDoesNotExist()
        compose.onNodeWithTag("setup-later").assertIsDisplayed().performClick()
        assertEquals(listOf("close"), calls)
    }

    /** Error在Pairing一步(码不对)时不给填ConnectionPort,「Not now」照样在。 */
    @Test
    fun pairingFailureHasLaterButNoConnectPort() {
        show(SetupInputs(true, true, BuiltinShellStatus.Failed(BuiltinShellFailure.WrongCode)))
        compose.onNodeWithTag("setup-later").assertIsDisplayed()
        compose.onNodeWithTag("setup-connect-port").assertDoesNotExist()
    }

    /** 走到Pairing一步", "None障碍Skipped了:Pairing code只能填在Notifications里。 */
    private val pairingWithoutA11y = SetupInputs(true, true, BuiltinShellStatus.NotPaired, accessibility = false, accessibilitySkipped = true)

    /** 「Copy diagnostics」一直在顶栏「…」里;Error时Error的那一步里也有一条链接。 */
    @Test
    fun diagnosticsInTopBarMenuAndInFailedStep() {
        show(SetupInputs(true, true, BuiltinShellStatus.Failed(BuiltinShellFailure.ConnectFailed)), diagnostics = true)
        compose.onNodeWithTag("setup-diagnostics-failed").performScrollTo().performClick()
        compose.onNodeWithTag("setup-more").assertIsDisplayed().performClick()
        // Menu里那一项(Error那一步里的链接带 tag,排除掉)
        compose.onNode(hasText(PhoneSetupCopy.DIAGNOSTICS) and !hasTestTag("setup-diagnostics-failed")).performClick()
        assertEquals(listOf("diagnostics", "diagnostics"), calls)
    }

    @Test
    fun diagnosticsMenuInGuidePhase() {
        show(SetupInputs(false, false, BuiltinShellStatus.NotPaired), diagnostics = true)
        compose.onNodeWithTag("setup-more").assertIsDisplayed()
        compose.onNodeWithTag("setup-diagnostics-failed").assertDoesNotExist()
    }

    /** 少见情况收在「遇到问题?」里,点开才出现。 */
    @Test
    fun troubleTipsAreFoldedUntilTapped() {
        show(SetupInputs(true, false, BuiltinShellStatus.NotPaired, usbDebugging = false))
        val tip = PhoneSetupCopy.trouble(SetupStep.UsbDebugging, assistedDeveloper = false, autoRead = false).first()
        compose.onNodeWithText(tip, substring = true).assertDoesNotExist()
        compose.onNodeWithTag("setup-trouble").performScrollTo().performClick()
        compose.onNodeWithText(tip, substring = true).assertIsDisplayed()
    }

    @Test
    fun firstStepOpensAboutPhone() {
        show(SetupInputs(false, false, BuiltinShellStatus.NotPaired))
        compose.onNodeWithText(PhoneSetupCopy.step(SetupStep.DeveloperOptions).title).assertIsDisplayed()
        compose.onNodeWithTag("setup-action").performClick()
        compose.onNodeWithTag("setup-dev-manual").assertDoesNotExist()
        compose.onNodeWithTag("setup-later").performClick()
        assertEquals(listOf("step DeveloperOptions", "close"), calls)
    }

    @Test
    fun supportedDeveloperStepOffersAutomaticAndManualRoutes() {
        show(SetupInputs(false, false, BuiltinShellStatus.NotPaired), assistDeveloperOptions = true)
        val action = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.phone_step_dev_assisted_action)
        compose.onNodeWithText(action).performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("setup-dev-manual").performScrollTo().performClick()
        assertEquals(listOf("step DeveloperOptions", "manual developer"), calls)
    }

    @Test
    fun accessibilityStepOpensSettingsOffersAppInfoAndCanBeSkipped() {
        show(SetupInputs(true, true, BuiltinShellStatus.NotPaired, accessibility = false, restrictedSettings = true))
        compose.onNodeWithText(PhoneSetupCopy.step(SetupStep.Accessibility).title).assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.ACCESSIBILITY_SKIP).assertIsDisplayed()
        compose.onNodeWithTag("setup-action").performClick()
        compose.onNodeWithTag("setup-app-info").performClick()
        compose.onNodeWithTag("setup-skip-a11y").performClick()
        assertEquals(listOf("step Accessibility", "appInfo", "skipA11y"), calls)
        // None障碍靠Skipped往Down走,不另给「On」
        compose.onNodeWithTag("setup-confirm").assertDoesNotExist()
    }

    @Test
    fun assistedAccessibilityComesFirstAndCanStillBeSkipped() {
        show(
            SetupInputs(false, false, BuiltinShellStatus.NotPaired, accessibility = false, accessibilityFirst = true, accessibilityConfirmationPending = true),
            assistAccessibility = true,
        )
        compose.onNodeWithTag("setup-step-Accessibility").assertIsDisplayed()
        compose.onNodeWithTag("setup-action").performScrollTo().performClick()
        compose.onNodeWithTag("setup-skip-a11y").performScrollTo().performClick()
        assertEquals(listOf("step Accessibility", "skipA11y"), calls)
    }

    @Test
    fun failedAssistFallsBackToTheManualStep() {
        show(SetupInputs(false, false, BuiltinShellStatus.NotPaired), assistFailed = true)
        compose.onNodeWithTag("setup-assist-failed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.step(SetupStep.DeveloperOptions).action!!).performScrollTo().performClick()
        compose.onNodeWithTag("setup-confirm").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("step DeveloperOptions"), calls)
    }

    @Test
    fun everySwitchStepHasAManualNext() {
        show(SetupInputs(false, false, BuiltinShellStatus.NotPaired, usbDebugging = false))
        compose.onNodeWithText(PhoneSetupCopy.TURNED_ON_NEXT).assertIsDisplayed()
        compose.onNodeWithTag("setup-confirm").performClick()
        assertEquals(listOf("confirm DeveloperOptions"), calls)
    }

    @Test
    fun wirelessStepHasAManualNext() {
        show(SetupInputs(true, false, BuiltinShellStatus.NotPaired))
        compose.onNodeWithTag("setup-confirm").performScrollTo().performClick()
        assertEquals(listOf("confirm WirelessDebugging"), calls)
    }

    @Test
    fun wirelessStepOffersAssistedPairingWithManualNext() {
        show(SetupInputs(true, false, BuiltinShellStatus.NotPaired), assistPairing = true)
        val action = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.phone_pair_assisted_action)
        compose.onNodeWithText(action).performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("setup-confirm").performScrollTo().performClick()
        assertEquals(listOf("step WirelessDebugging", "confirm WirelessDebugging"), calls)
    }

    @Test
    fun doneStepsCanBeTappedToRedo() {
        show(SetupInputs(true, true, BuiltinShellStatus.NotPaired))
        compose.onNodeWithTag("setup-step-UsbDebugging").performScrollTo().performClick()
        // 后面没做的不能点
        compose.onNodeWithTag("setup-step-Connect").assertHasNoClickAction()
        assertEquals(listOf("revisit UsbDebugging"), calls)
    }

    @Test
    fun revisitedStepOffersNextAndBack() {
        show(SetupInputs(true, true, BuiltinShellStatus.NotPaired, revisit = SetupStep.UsbDebugging))
        compose.onNodeWithText(PhoneSetupCopy.step(SetupStep.UsbDebugging).body).assertIsDisplayed()
        compose.onNodeWithTag("setup-confirm").performScrollTo().performClick()
        compose.onNodeWithTag("setup-revisit-back").performScrollTo().performClick()
        assertEquals(listOf("confirm UsbDebugging", "revisit null"), calls)
    }

    @Test
    fun connectionFailureSaysWhichStepToCheckAndGoesBack() {
        show(SetupInputs(true, null, BuiltinShellStatus.Failed(BuiltinShellFailure.ConnectFailed)))
        compose.onNodeWithText(PhoneSetupCopy.suspect(SetupSuspect(SetupStep.WirelessDebugging, unreadable = true))).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("setup-suspect-back").performScrollTo().performClick()
        assertEquals(listOf("revisit WirelessDebugging"), calls)
    }

    @Test
    fun pairingWithoutAccessibilityShowsTheThreeStepGuide() {
        show(pairingWithoutA11y)
        compose.onNodeWithTag("setup-pairing-guide").performScrollTo().assertIsDisplayed()
        PhoneSetupCopy.NOTIFY_GUIDE.forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithTag("setup-pairing-hint").assertDoesNotExist()
        // NotificationsOKOK:主按钮还是Open Wireless debugging,也None修Notifications的按钮
        compose.onNodeWithTag("setup-notify-fix").assertDoesNotExist()
        compose.onNodeWithTag("setup-action").performScrollTo().performClick()
        assertEquals(listOf("step PairingCode"), calls)
    }

    @Test
    fun pairingWithAccessibilityShowsTheAutoReadHint() {
        show(SetupInputs(true, true, BuiltinShellStatus.NotPaired))
        compose.onNodeWithText(PhoneSetupCopy.AUTO_READ_HINT).assertIsDisplayed()
        compose.onNodeWithTag("setup-pairing-guide").assertDoesNotExist()
    }

    @Test
    fun pairingAsksToAllowNotificationsFirstWhenTheyAreOff() {
        show(pairingWithoutA11y.copy(notificationsAllowed = false))
        compose.onNodeWithText(PhoneSetupCopy.NEED_NOTIFICATIONS).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("setup-notify-fix").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("notify"), calls)
    }

    @Test
    fun pairingOpensTheChannelSettingsWhenPairingNotificationsAreOff() {
        show(pairingWithoutA11y.copy(pairingChannel = PairingChannelHealth.Off))
        compose.onNodeWithText(PhoneSetupCopy.PAIRING_CHANNEL_OFF).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.OPEN_PAIRING_CHANNEL).performScrollTo().performClick()
        assertEquals(listOf("pairingChannel"), calls)
    }

    @Test
    fun pairingWarnsWhenPairingNotificationsDoNotPopUp() {
        show(pairingWithoutA11y.copy(pairingChannel = PairingChannelHealth.Lowered))
        compose.onNodeWithTag("setup-pairing-lowered").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("setup-notify-fix").assertDoesNotExist()
        compose.onNodeWithTag("setup-pairing-lowered-open").performScrollTo().performClick()
        assertEquals(listOf("pairingChannel"), calls)
    }

    @Test
    fun pairingStepWarnsWhenHeadsUpIsLowered() {
        show(SetupInputs(true, true, BuiltinShellStatus.NotPaired, PairingDiscovery.Searching, notificationsAllowed = true), headsUpLowered = true)
        compose.onNodeWithTag("setup-heads-up").assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.HEADS_UP_LOWERED).assertIsDisplayed()
        compose.onNodeWithTag("setup-heads-up-open").performClick()
        assertEquals(listOf("headsUp"), calls)
    }

    @Test
    fun pairingStepTakesAManualCode() {
        show(SetupInputs(true, true, BuiltinShellStatus.NotPaired, PairingDiscovery.Searching))
        compose.onNodeWithTag("setup-manual").performScrollTo().performClick()
        compose.onNodeWithTag("setup-code").performScrollTo().performTextInput("123 456")
        compose.onNodeWithTag("setup-port").performScrollTo().performTextInput("37001")
        // 真机Up键盘弹出来会把按钮挤到可见区Down面,先滚过去再点
        compose.onNodeWithTag("setup-submit").performScrollTo().performClick()
        assertEquals(listOf("submit 123456 37001"), calls)
    }

    @Test
    fun failureShowsReasonAndOneTapFix() {
        show(SetupInputs(true, true, BuiltinShellStatus.Failed(BuiltinShellFailure.HelperStartFailed)))
        compose.onNodeWithText(PhoneSetupCopy.failure(BuiltinShellFailure.HelperStartFailed).title).assertIsDisplayed()
        compose.onNodeWithTag("setup-fix").performClick()
        assertEquals(listOf("fix ${BuiltinShellFix.Retry}"), calls)
    }

    @Test
    fun successShowsOneScreenAndWaitsForTheDoneButton() {
        show(SetupInputs(true, true, BuiltinShellStatus.Running))
        compose.onNodeWithText(PhoneSetupCopy.SUCCESS_LINE).assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.step(SetupStep.DeveloperOptions).title).assertDoesNotExist()
        compose.onNodeWithText(PhoneSetupCopy.successNote(HelperRestart.None)).assertIsDisplayed()
        compose.onNodeWithText(PhoneSetupCopy.SUCCESS_DONE).assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag("setup-done").performClick()
        assertEquals(listOf("close"), calls)
    }

    /** 「ChangeStart from a computer」平时不出现:Wireless debugging一步只有一行「找不到Wireless debugging?」,点了才在这一步里出现命令和Copy。 */
    @Test
    fun usbCardAppearsOnlyWhenAskedOnTheWirelessStep() {
        val wirelessStep = SetupInputs(true, false, BuiltinShellStatus.NotPaired)
        compose.setContent {
            var asked by remember { mutableStateOf(false) }
            PhoneSetupContent(
                view = PhoneSetupFlow.view(wirelessStep.copy(usbAsked = asked)),
                onStepAction = {}, onFailureFix = {}, onAllowNotifications = {}, onConfirmStep = {}, onSubmit = { _, _ -> }, onClose = {},
                usbCommand = "adb shell sh /sdcard/usb-start.sh",
                onAskUsb = { asked = true },
                onCopyUsbCommand = { calls += "copy" },
            )
        }
        compose.onNodeWithTag("setup-usb").assertDoesNotExist()
        compose.onNodeWithTag("setup-usb-ask").performScrollTo().performClick()
        compose.onNodeWithTag("setup-usb-ask").assertDoesNotExist()
        compose.onNodeWithText(PhoneSetupCopy.USB_TITLE).assertExists()
        compose.onNodeWithTag("setup-usb-copy").performScrollTo().performClick()
        assertEquals(listOf("copy"), calls)
    }

    /** Works走到Pairing一步:None「找不到Wireless debugging?」,也None卡片。 */
    @Test
    fun normalPairingStepHasNoUsbOption() {
        compose.setContent {
            PhoneSetupContent(
                view = PhoneSetupFlow.view(SetupInputs(true, true, BuiltinShellStatus.NotPaired)),
                onStepAction = {}, onFailureFix = {}, onAllowNotifications = {}, onConfirmStep = {}, onSubmit = { _, _ -> }, onClose = {},
                usbCommand = "adb shell sh /sdcard/usb-start.sh",
            )
        }
        compose.onNodeWithTag("setup-usb").assertDoesNotExist()
        compose.onNodeWithTag("setup-usb-ask").assertDoesNotExist()
    }
}

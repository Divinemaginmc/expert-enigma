package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupCopy

import org.junit.Rule
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFailure
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFix
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestart
import com.wangzan101.vexia_zovex.core.device.shell.RootGrant
import com.wangzan101.vexia_zovex.core.device.shell.SetupStep
import com.wangzan101.vexia_zovex.core.device.shell.SetupSuspect
import com.wangzan101.vexia_zovex.settings.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSetupCopyTest {
    @get:Rule val texts = EnglishTexts()

    /** 给User看的字里不出现这些技术Speak法(系统Settings里本来就有的选项名除外,见Down)。 */
    private val jargon = listOf("shell", "Port", "mDNS", "TLS", "Binder", "uid", "进程")

    private fun allText(): List<String> = buildList {
        add(PhoneSetupCopy.INTRO)
        SetupStep.entries.forEach { addAll(PhoneSetupCopy.trouble(it, assistedDeveloper = false, autoRead = true)) }
        SetupStep.entries.forEach { val c = PhoneSetupCopy.step(it); add(c.title); add(c.body); c.action?.let(::add); add(c.done); add(c.brief) }
        BuiltinShellFailure.entries.forEach { val f = PhoneSetupCopy.failure(it); add(f.title); add(f.body) }
        BuiltinShellFix.entries.forEach { add(PhoneSetupCopy.fixLabel(it)) }
        statuses.forEach { add(PhoneSetupCopy.statusLine(it)); add(PhoneSetupCopy.statusLine(it, usbDebugging = false)) }
        statuses.forEach { add(PhoneSetupCopy.statusLine(it, rootStart = true)); add(PhoneSetupCopy.statusLine(it, shizukuStart = true)) }
        RootGrant.entries.forEach {
            add(PhoneSetupCopy.rootStartLine(it)); add(PhoneSetupCopy.rootStatusLine(it))
            add(PhoneSetupCopy.rootCommandsLine(true, it)); add(PhoneSetupCopy.rootCommandsLine(false, it))
        }
        addAll(listOf(
            PhoneSetupCopy.ROOT_START, PhoneSetupCopy.ROOT_COMMANDS, PhoneSetupCopy.ROOT_COMMANDS_TITLE, PhoneSetupCopy.ROOT_COMMANDS_WARNING,
            PhoneSetupCopy.ROOT_NOTE, PhoneSetupCopy.ROOT_COMMANDS_NOTE, PhoneSetupCopy.ROOT_AVAILABLE, PhoneSetupCopy.ROOT_AUTO,
            PhoneSetupCopy.ROOT_STATUS_TITLE, PhoneSetupCopy.ROOT_COMMANDS_GROUP,
            PhoneSetupCopy.rootEntryLine(false), PhoneSetupCopy.rootEntryLine(true),
        ))
        addAll(
            listOf(
                PhoneSetupCopy.SUCCESS_LINE, PhoneSetupCopy.SKIP_NOTE, PhoneSetupCopy.DEGRADED_LINE, PhoneSetupCopy.PORT_FOUND,
                PhoneSetupCopy.NEED_NOTIFICATIONS, PhoneSetupCopy.MANUAL_HINT, PhoneSetupCopy.NOTIFY_ENTER_TEXT,
                PhoneSetupCopy.NOTIFY_ENTER_TITLE, PhoneSetupCopy.NOTIFY_ACTION, PhoneSetupCopy.NOTIFY_INPUT_LABEL,
                PhoneSetupCopy.AUTO_READ_HINT, PhoneSetupCopy.ACCESSIBILITY_SKIP, PhoneSetupCopy.NOTIFY_WINDOW_FOUND,
                PhoneSetupCopy.NOTIFY_CODE_INVALID, PhoneSetupCopy.PAIRING_CHANNEL_OFF, PhoneSetupCopy.OPEN_PAIRING_CHANNEL,
                PhoneSetupCopy.PAIRING_LOWERED, PhoneSetupCopy.NOTIFY_DONE_TITLE, PhoneSetupCopy.NOTIFY_DONE_TEXT,
                PhoneSetupCopy.ACCESSIBILITY_SKIPPED, PhoneSetupCopy.APP_INFO, PhoneSetupCopy.TURNED_ON_NEXT,
                PhoneSetupCopy.REVISIT_BACK, PhoneSetupCopy.REVISIT_NOTE, PhoneSetupCopy.CONNECT_PORT_SUBMIT,
            ),
        )
        HelperRestart.entries.forEach { add(PhoneSetupCopy.successNote(it)) }
        suspects.forEach { add(PhoneSetupCopy.suspect(it)); add(PhoneSetupCopy.goBackTo(it.step)) }
        addAll(PhoneSetupCopy.NOTIFY_GUIDE)
        BuiltinShellFailure.entries.forEach { add(PhoneSetupCopy.notifyRetry(it)) }
    }

    private val suspects = listOf(
        SetupSuspect(SetupStep.DeveloperOptions, unreadable = false),
        SetupSuspect(SetupStep.WirelessDebugging, unreadable = false),
        SetupSuspect(SetupStep.WirelessDebugging, unreadable = true),
    )

    private val statuses = listOf(
        BuiltinShellStatus.NotPaired, BuiltinShellStatus.WirelessDebuggingOff, BuiltinShellStatus.Connecting, BuiltinShellStatus.Running,
    ) + BuiltinShellFailure.entries.map { BuiltinShellStatus.Failed(it) }

    @Test
    fun connectPortInputAcceptsOnlyValidPorts() {
        assertEquals(41235, ConnectPortInput.parse("41235"))
        assertEquals(41235, ConnectPortInput.parse(" 41 235 "))
        assertEquals(41235, ConnectPortInput.parse("４１２３５"))
        // 整段粘了「IP Address和Port」也行
        assertEquals(41235, ConnectPortInput.parse("192.0.2.10:41235"))
        assertEquals(41235, ConnectPortInput.parse("192.0.2.10：41235"))
        assertEquals(1, ConnectPortInput.parse("1"))
        assertEquals(65535, ConnectPortInput.parse("65535"))
        for (bad in listOf(" ", " ", "0", "65536", "70000", "abc", "41a35", "-1", "192.0.2.10:")) assertNull(bad, ConnectPortInput.parse(bad))
    }

    @Test
    fun reconnectOnlyWhenRetryingIsTheFix() {
        val reconnectable = statuses.filter { PhoneSetupCopy.canReconnect(it) }
        assertEquals(
            // root Rejected", "没回应:点Retry再问一次 su；Shizuku Server未跑/绑定Error同样直接点Retry；非Address on this network修正后也可Retry。
            listOf(
                BuiltinShellFailure.ConnectFailed, BuiltinShellFailure.NotLocal, BuiltinShellFailure.HelperStartFailed,
                BuiltinShellFailure.RootDenied, BuiltinShellFailure.RootNoAnswer,
                BuiltinShellFailure.ShizukuNotRunning, BuiltinShellFailure.ShizukuBindFailed, BuiltinShellFailure.Unknown,
            ),
            reconnectable.map { (it as BuiltinShellStatus.Failed).reason },
        )
        reconnectable.forEach { s ->
            assertEquals(Fix.RetryPhoneHelper, StatusCopy.directFix(Problem.PhoneHelper(s)))
        }
        // Not paired要走Steer;Wireless debugging is off要先Turn on;没 Wi-Fi 会自己Restore;Pairing失效要Pair again;Shizuku Not installed/no notification access要去Phone control页处理
        listOf(
            BuiltinShellStatus.NotPaired, BuiltinShellStatus.WirelessDebuggingOff, BuiltinShellStatus.Connecting,
            BuiltinShellStatus.Running, BuiltinShellStatus.Failed(BuiltinShellFailure.NoWifi),
            BuiltinShellStatus.Failed(BuiltinShellFailure.AuthorizationRevoked),
            BuiltinShellStatus.Failed(BuiltinShellFailure.ShizukuNotInstalled),
            BuiltinShellStatus.Failed(BuiltinShellFailure.ShizukuPermissionNeeded),
        ).forEach { assertFalse(PhoneSetupCopy.canReconnect(it)) }
    }

    @Test
    fun bannerAndFixForPhoneHelperProblem() {
        statuses.filter { it != BuiltinShellStatus.Running }.forEach { s ->
            val p = Problem.PhoneHelper(s)
            val fix = when {
                PhoneSetupCopy.canReconnect(s) -> Fix.RetryPhoneHelper
                // Wireless debugging isn’t allowed on this Wi-Fi yet:直接去亲手Open一次
                s == BuiltinShellStatus.Failed(BuiltinShellFailure.WifiNotAllowed) -> Fix.OpenWirelessDebugging
                s == BuiltinShellStatus.Failed(BuiltinShellFailure.ShizukuNotInstalled) ||
                    s == BuiltinShellStatus.Failed(BuiltinShellFailure.ShizukuPermissionNeeded) -> Fix.OpenPhoneHelper
                else -> Fix.OpenPhoneSetup
            }
            assertEquals(fix, StatusCopy.directFix(p))
            assertEquals(Fix.OpenPhoneSetup, StatusCopy.explain(p, "14").fix)
        }
    }

    @Test
    fun copyIsPlainChinese() {
        // 连不Up时要User照着「Wireless debugging」页面填Port:只有这一句直Speak「Port」
        val portAllowed = PhoneSetupCopy.failure(BuiltinShellFailure.ConnectFailed).body
        allText().forEach { t ->
            assertTrue("empty copy", t.isNotBlank())
            jargon.forEach { j -> if (!(j == "Port" && t == portAllowed)) assertFalse("「$j」 in: $t", t.contains(j, ignoreCase = true)) }
            // 只有系统里那个选项名本身带 adb
            if (t.contains("adb")) assertTrue(t, t.contains("「停用 adb Grant超时功能」"))
        }
    }

    @Test
    fun failuresAreDistinctAndActionable() {
        val titles = BuiltinShellFailure.entries.map { PhoneSetupCopy.failure(it).title }
        assertEquals(titles.size, titles.toSet().size)
        assertEquals("Pair again", PhoneSetupCopy.fixLabel(BuiltinShellStatus.Failed(BuiltinShellFailure.WrongCode).fix))
        assertEquals("Retry", PhoneSetupCopy.fixLabel(BuiltinShellStatus.Failed(BuiltinShellFailure.HelperStartFailed).fix))
    }

    /** USB 命令起的助手停了:Settings页", "横幅都直Speak停了", "再运行命令;不往Wireless debugging引(有的Phone根本None)。 */
    @Test
    fun usbHelperStoppedSaysHowToStartItAgain() {
        val stopped = BuiltinShellStatus.Failed(BuiltinShellFailure.UsbHelperStopped)
        assertEquals("Phone helper stopped", PhoneSetupCopy.failure(BuiltinShellFailure.UsbHelperStopped).title)
        val line = PhoneSetupCopy.statusLine(stopped)
        assertTrue(line, line.contains("USB 启动命令") && line.contains("再运行一次"))
        assertFalse(line, line.contains("Wireless debugging"))
        assertEquals(BuiltinShellFix.RunUsbCommand, stopped.fix)
        assertEquals("Copy", PhoneSetupCopy.fixLabel(stopped.fix))
        // 本来就是用命令起的:卡片Speak「再运行一次」,不Speak「打不开Wireless debugging」
        val (againTitle, againBody) = PhoneSetupCopy.usbCard(HelperRestart.UsbCommand)
        assertEquals("Run the start command again", againTitle)
        assertTrue(againBody.contains("重启后"))
        assertEquals(PhoneSetupCopy.USB_TITLE to PhoneSetupCopy.USB_BODY, PhoneSetupCopy.usbCard(HelperRestart.None))
        val banner = StatusCopy.banner(Problem.PhoneHelper(stopped))
        assertEquals("Phone helper stopped", banner.title)
        assertEquals(line, banner.detail)
        assertEquals("Can’t use Wireless debugging on this phone? Start from a computer instead", PhoneSetupCopy.USB_TITLE)
        assertEquals("Can’t find Wireless debugging?", PhoneSetupCopy.USB_ASK)
        assertTrue(PhoneSetupCopy.USB_BODY.contains("USB cable"))
        assertTrue(PhoneSetupCopy.USB_BODY.contains("重启后"))
    }

    /** 「用 root 启动」用不了时,Settings页", "横幅都直Speak原因和怎么办;Refuse", "没回应的给Retry。正In use root 启动时照实Speak。 */
    @Test
    fun rootStartStatusSaysWhyAndWhatToDo() {
        val denied = BuiltinShellStatus.Failed(BuiltinShellFailure.RootDenied)
        assertEquals("Root access was denied", PhoneSetupCopy.failure(BuiltinShellFailure.RootDenied).title)
        assertTrue(PhoneSetupCopy.statusLine(denied).contains("Retry"))
        assertTrue(PhoneSetupCopy.canReconnect(denied))
        val banner = StatusCopy.banner(Problem.PhoneHelper(denied))
        assertEquals("Root access was denied", banner.title)
        assertEquals(PhoneSetupCopy.RECONNECT, banner.link)
        val gone = BuiltinShellStatus.Failed(BuiltinShellFailure.RootUnavailable)
        assertTrue(PhoneSetupCopy.statusLine(gone).contains("找不到 su"))
        assertFalse(PhoneSetupCopy.canReconnect(gone))
        assertEquals("Phone helper not running; starting it with root…", PhoneSetupCopy.statusLine(BuiltinShellStatus.Connecting, rootStart = true))
        assertEquals(PhoneSetupCopy.statusLine(BuiltinShellStatus.Connecting), PhoneSetupCopy.statusLine(BuiltinShellStatus.Connecting, rootStart = false))
        // 经 root 起的不靠 Wi-Fi:USB debugging关着也不提醒断 Wi-Fi 会停
        assertEquals(PhoneSetupCopy.statusLine(BuiltinShellStatus.Running), PhoneSetupCopy.statusLine(BuiltinShellStatus.Running, usbDebugging = false, rootStart = true))
    }

    /** Automatic启动None开关:首次明确Grant,之后Automatic;Refuse和没回应都能亲手Retry。Root commands仍DefaultTurn off。 */
    @Test
    fun rootLinesFollowAuthorization() {
        assertEquals(PhoneSetupCopy.ROOT_PENDING, PhoneSetupCopy.rootStartLine(RootGrant.Pending))
        assertTrue(PhoneSetupCopy.rootStartLine(RootGrant.Unknown).contains("点这里Grant"))
        assertTrue(PhoneSetupCopy.rootStartLine(RootGrant.Granted).contains("已Grant"))
        assertTrue(PhoneSetupCopy.rootStartLine(RootGrant.Denied).contains("再问一次"))
        assertTrue(PhoneSetupCopy.rootStartLine(RootGrant.NoAnswer).contains("再问一次"))
        assertTrue(PhoneSetupCopy.rootStatusLine(RootGrant.Unknown).contains("检测到 su"))
        assertTrue(PhoneSetupCopy.rootStatusLine(RootGrant.Granted).contains("已Grant"))
        assertFalse(PhoneSetupCopy.rootStatusLine(RootGrant.Denied).contains("再问一次"))
        assertTrue(PhoneSetupCopy.rootCommandsLine(false, RootGrant.Unknown).contains("DefaultTurn off"))
        assertTrue(PhoneSetupCopy.rootCommandsLine(true, RootGrant.Granted).contains("On"))
        assertTrue(PhoneSetupCopy.rootCommandsLine(false, RootGrant.Denied).contains("保持Turn off"))
        assertTrue(PhoneSetupCopy.rootEntryLine(false).contains("Off"))
        assertTrue(PhoneSetupCopy.rootEntryLine(true).contains("On"))
        assertTrue(PhoneSetupCopy.ROOT_COMMANDS_WARNING.contains("Other App 的Data"))
        assertEquals("Allow Vexia Zovex 执行 Root command", PhoneSetupCopy.ROOT_COMMANDS)
        assertEquals("Start the phone helper with root", PhoneSetupCopy.ROOT_START)
    }

    /** USB 启动不承诺拔线后一定能用:OK页和重跑卡片都给出通用Restore办法。 */
    @Test
    fun usbCopyDoesNotPromiseUnplugSurvival() {
        listOf(
            PhoneSetupCopy.successNote(HelperRestart.UsbCommand),
            PhoneSetupCopy.usbCard(HelperRestart.UsbCommand).second,
        ).forEach { text ->
            assertTrue(text, text.contains("多数Phone"))
            assertTrue(text, text.contains("拔掉USB cable"))
            assertTrue(text, text.contains("再运行一次"))
            assertFalse(text, text.contains("拔掉USB cable也会Resume运行"))
        }
        // Wireless debugging路径的Notes不受 USB RestoreSpeak明影响
        assertFalse(PhoneSetupCopy.successNote(HelperRestart.Wireless).contains("拔掉USB cable"))
    }

    /** Shizuku Error文案", "Retry/Set up分支", "启动Medium/运行MediumStatus行和重启后Notes。 */
    @Test
    fun shizukuFailuresHaveClearCopyAndActions() {
        listOf(
            BuiltinShellFailure.ShizukuNotInstalled,
            BuiltinShellFailure.ShizukuPermissionNeeded,
        ).forEach { reason ->
            val st = BuiltinShellStatus.Failed(reason)
            assertFalse(reason.name, PhoneSetupCopy.canReconnect(st))
            assertEquals(Fix.OpenPhoneHelper, StatusCopy.directFix(Problem.PhoneHelper(st)))
            val banner = StatusCopy.banner(Problem.PhoneHelper(st))
            assertEquals(PhoneSetupCopy.failure(reason).title, banner.title)
            assertEquals(PhoneSetupCopy.failure(reason).body, banner.detail)
            assertEquals("Fix", banner.link)
        }

        listOf(
            BuiltinShellFailure.ShizukuNotRunning,
            BuiltinShellFailure.ShizukuBindFailed,
        ).forEach { reason ->
            val st = BuiltinShellStatus.Failed(reason)
            assertTrue(reason.name, PhoneSetupCopy.canReconnect(st))
            assertEquals(Fix.RetryPhoneHelper, StatusCopy.directFix(Problem.PhoneHelper(st)))
            val banner = StatusCopy.banner(Problem.PhoneHelper(st))
            assertEquals(PhoneSetupCopy.failure(reason).title, banner.title)
            assertEquals(PhoneSetupCopy.failure(reason).body, banner.detail)
            assertEquals(PhoneSetupCopy.RECONNECT, banner.link)
        }

        val notRunning = PhoneSetupCopy.failure(BuiltinShellFailure.ShizukuNotRunning)
        assertTrue(notRunning.title, notRunning.title.contains("未运行"))
        assertTrue(notRunning.body, notRunning.body.contains("Phone重启后"))

        assertTrue(PhoneSetupCopy.statusLine(BuiltinShellStatus.Connecting, shizukuStart = true).contains("Shizuku"))
        assertEquals(
            PhoneSetupCopy.statusLine(BuiltinShellStatus.Running, shizukuStart = true),
            PhoneSetupCopy.statusLine(BuiltinShellStatus.Running, usbDebugging = false, shizukuStart = true),
        )
        assertTrue(PhoneSetupCopy.successNote(HelperRestart.Shizuku).contains("Phone重启后"))
    }
}

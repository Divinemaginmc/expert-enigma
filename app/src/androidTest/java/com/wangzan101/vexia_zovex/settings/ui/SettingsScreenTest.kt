package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.core.device.shell.HelperRestart
import com.wangzan101.vexia_zovex.ChineseUi
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import com.wangzan101.vexia_zovex.core.search.WebSearchProvider
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.capsule.CapsuleMode
import com.wangzan101.vexia_zovex.core.agent.SpeedFlags
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.ShizukuPlatformState
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.Problem
import com.wangzan101.vexia_zovex.settings.SystemStatus
import com.wangzan101.vexia_zovex.settings.WebSearchConfig
import com.wangzan101.vexia_zovex.task.ParallelCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import androidx.compose.ui.Modifier
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import org.junit.runner.RunWith
import com.wangzan101.vexia_zovex.core.cap.phone.OperatingPace
import com.wangzan101.vexia_zovex.capsule.ui.CapsuleScreen
import com.wangzan101.vexia_zovex.ui.awaitOne
import com.wangzan101.vexia_zovex.ui.clickInDialog

@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val ready = SystemStatus(34, BuiltinShellStatus.Running, AccessibilityState.On, notificationsAllowed = true)

    private fun home(
        status: SystemStatus = ready,
        mainModel: String? = "DeepSeek",
        onProblem: (Problem) -> Unit = {},
        opened: MutableList<String> = mutableListOf(),
    ) {
        compose.setContent {
            SettingsContent(
                status = status, androidRelease = "14", mainModel = mainModel, onBack = {}, onProblem = onProblem,
                onOpenModels = { opened += "models" }, onOpenPhoneOps = { opened += "phone" },
                onOpenMessagingChannels = { opened += "messaging" }, onOpenProactive = { opened += "proactive" },
                capsuleMode = CapsuleMode.DuringTasks, onOpenCapsule = { opened += "capsule" },
                onOpenLanguage = { opened += "language" },
                computerAccess = false, onOpenComputerAccess = { opened += "computer" },
                mcpServersCount = 0, onOpenMcpServers = { opened += "mcp" },
                memorySummary = com.wangzan101.vexia_zovex.memory.ui.MemorySummary(memories = 12, skills = 3),
                onOpenMemory = { opened += "memory" }, onOpenSkills = { opened += "skills" },
                onOpenAdvanced = { opened += "advanced" },
                versionName = "0.1.0", onOpenAbout = { opened += "about" },
            )
        }
    }

    /** 页面是一整列ScrollContent:先把这一行滚进视口再断言orTap。 */
    private fun scrollTo(text: String) {
        compose.awaitOne(text).performScrollTo()
        compose.waitForIdle()
    }

    /** 首页的行:组名和行名可能同字(「Model」),行总在组名Down面,取Last一个。 */
    private fun homeRow(text: String) = compose.onAllNodesWithText(text).onLast().performScrollTo()

    @Test
    fun homeShowsGroupsStatusAndValues() {
        home()
        // 一切Works时顶Up不放Status卡
        compose.onNodeWithTag("settings-status").assertDoesNotExist()
        // 首页不写组名(「Model」只剩那一行本身),也NoneAutomaticArchive和SaveActionsScreenshot
        compose.onAllNodesWithText("Model").assertCountEquals(1)
        for (gone in listOf("Capabilities", "Remote", "Preferences", "系统", "Data与隐私", "AutomaticArchiveConversations", "SaveActionsScreenshot")) compose.onAllNodesWithText(gone).assertCountEquals(0)
        // 首页只ShowModel", "Phone control", "Permissions和Versions等常用Status;Notifications开没开在Permissions页
        for (v in listOf("DeepSeek", "Ready", "0.1.0")) {
            scrollTo(v)
            compose.onNodeWithText(v).assertIsDisplayed()
        }
    }

    @Test
    fun homeOmitsStaticEntrySubtitles() {
        compose.setContent {
            SettingsContent(
                status = ready, androidRelease = "14", mainModel = "DeepSeek", onBack = {}, onProblem = {}, onOpenModels = {},
                onOpenMessagingChannels = {}, onOpenProactive = {},
                capsuleMode = CapsuleMode.Always, onOpenCapsule = {},
                onOpenBackup = {}, onOpenPersonas = {}, onOpenAdvanced = {},
                versionName = "0.1.0", onOpenAbout = {},
            )
        }
        val staticCopy = listOf(
            "Model已Configuring · Phone controlReady",
            "Model", "Providers与 Token usage",
            "Realtime voice · 运营商Phone",
            "在WeChat里给 Vexia Zovex 安排任务",
            "Read所选 App 的Notifications",
            "Autonomous mode", "Operating pace", "StepsUp限与Sound",
            "用别的 App 时，在屏幕Up看任务进展",
            "Choose Vexia Zovex 和YouTalk的方式",
            "什么时候弹出", "去系统里Change",
            "把Personal Assistant设为 Vexia Zovex 首屏",
            "Memory", "Skills", "Actions路线与网站Sign in",
            "把AllDataExport成一个 ZIP Files，or从 ZIP Restore",
            "管理Saved tasks的Name和Content",
            "Per-app pace禁用和屏幕ShareLicense",
            "DefaultTurn off · 本机可信Configuring",
            "Extensions", "网络", "Runtime与维护",
        )
        for (text in staticCopy) compose.onAllNodesWithText(text).assertCountEquals(0)
        for (value in listOf("DeepSeek", "Ready", "0.1.0")) {
            scrollTo(value)
            compose.onNodeWithText(value).assertIsDisplayed()
        }
    }

    @Test
    fun homeRowsOpenTheirPages() {
        val opened = mutableListOf<String>()
        home(opened = opened)
        // 首页:Capabilities", "Remote", "Preferences", "系统;Scheduled task", "Files这些Open来做事的在Sidebar
        // Skills在「Capabilities」末尾(MCP servers后面),Memory在「Preferences」里PersonaDown面;ConnectionComputer在「Remote」里接在Messaging channels后面;Notifications在Permissions页,首页None这一行
        for (t in listOf("Model", "Phone control", "Read notifications", "MCP servers", "Skills", "Messaging channels", "ConnectionComputer", "Floating capsule", "Language and appearance", "Memory", "Advanced", "关于 Vexia Zovex")) {
            homeRow(t).performClick()
        }
        assertEquals(listOf("models", "phone", "proactive", "mcp", "skills", "messaging", "computer", "capsule", "language", "memory", "advanced", "about"), opened)
        compose.onAllNodesWithTag("settings-notifications").assertCountEquals(0)
        // Skills写有几个,Memory写有几条
        compose.onNodeWithText("3 个").assertExists()
        compose.onNodeWithText("12 条").assertExists()
        // App access在Phone control页里,首页不再单列
        for (t in listOf("Scheduled task", "Files", "Mini apps", "Memory与Skills", "Saved tasks", "App access", "任务运行")) compose.onAllNodesWithText(t).assertCountEquals(0)
    }

    /** Advanced只留两组:Extensions(Plugins", "Runtime)和Other(Network proxy", "Developer options),各行Open原来的子页;Compatibility self-check和Script建Scheduled task不在这里。 */
    @Test
    fun advancedRowsOpenTheirPages() {
        val opened = mutableListOf<String>()
        compose.setContent {
            AdvancedSettingsContent(
                onBack = {}, proxy = " ", onOpenProxy = { opened += "proxy" },
                sandbox = SandboxStatus.Ready(network = false), onOpenSandbox = { opened += "sandbox" },
                pluginsCount = 0, onOpenPlugins = { opened += "plugins" },
                showDeveloper = true, onOpenDeveloper = { opened += "dev" },
            )
        }
        for (t in listOf("Restore与修复", "Environment variables", "Web search", "PhoneDirectory", "Compatibility self-check", "AllowScript创建Scheduled task")) compose.onAllNodesWithText(t).assertCountEquals(0)
        for (t in listOf("Plugins", "Runtime", "Network proxy", "Developer options")) {
            scrollTo(t)
            compose.onNodeWithText(t).performClick()
        }
        assertEquals(listOf("plugins", "sandbox", "proxy", "dev"), opened)
    }

    /** 发布版的Advanced与Other里NoneDeveloper options。 */
    @Test
    fun developerRowHiddenInRelease() {
        compose.setContent { AdvancedSettingsContent(onBack = {}, showDeveloper = false) }
        compose.onAllNodesWithText("Developer options").assertCountEquals(0)
    }

    /** 有问题时Status卡变成Notes,按钮把问题交给 onProblem。 */
    @Test
    fun statusCardTurnsIntoFixPrompt() {
        val clicked = mutableListOf<Problem>()
        home(
            SystemStatus(34, BuiltinShellStatus.WirelessDebuggingOff, AccessibilityState.On, notificationsAllowed = true),
            onProblem = { clicked += it },
        )
        compose.onNodeWithText("Wireless debugging is off").assertIsDisplayed()
        compose.onAllNodesWithText("All set").assertCountEquals(0)
        compose.onNodeWithText("Needs attention").assertIsDisplayed()
        compose.awaitOne("Turn on").performClick()
        assertEquals(listOf<Problem>(Problem.PhoneHelper(BuiltinShellStatus.WirelessDebuggingOff)), clicked)
    }

    @Test
    fun noModelAndOldSystem() {
        home(SystemStatus(30, BuiltinShellStatus.Running, AccessibilityState.EnabledNotRunning, notificationsAllowed = false), mainModel = null)
        compose.onNodeWithText("Phone control unavailable").assertIsDisplayed()
        compose.onNodeWithText("Not set").assertIsDisplayed()
        compose.onNodeWithText("Not supported").assertIsDisplayed()
    }

    /** 「Autonomous mode」在Phone control的「While working」里;点开关or整行都切Use(Default开由 ApprovalStore 管,这里只看行和开关)。 */
    @Test
    fun autonomousSwitchToggles() {
        val toggled = mutableListOf<Boolean>()
        var on by mutableStateOf(true)
        compose.setContent {
            PhoneOpsScreen(ready, "14", onProblem = {}, onBack = {}, autonomous = on, onAutonomous = { toggled += it; on = it })
        }
        val title = "Autonomous mode"
        compose.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("work-autonomous").assertIsOn().performClick()
        compose.onNodeWithTag("work-autonomous").assertIsOff()
        compose.onNodeWithText(title).performClick()
        compose.onNodeWithTag("work-autonomous").assertIsOn()
        assertEquals(listOf(false, true), toggled)
    }

    /** Phone control › While working的Operating pace:一行,Right边写全局档位,点了OpenOperating pace页。 */
    @Test
    fun operatingPaceIsOneRowOpeningItsPage() {
        var opened = 0
        compose.setContent {
            PhoneOpsScreen(ready, "14", onProblem = {}, onBack = {}, operatingPace = OperatingPace.HUMAN, onOpenPace = { opened++ })
        }
        compose.onNodeWithText("While working").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("work-pace").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Human-like").assertIsDisplayed()
        compose.onNodeWithTag("work-pace").performClick()
        assertEquals(1, opened)
    }

    /** 首页「Floating capsule」一行写着Current的Choose。 */
    @Test
    fun capsuleRowShowsCurrentChoice() {
        compose.setContent {
            SettingsContent(status = ready, androidRelease = "14", mainModel = "m", onBack = {}, onProblem = {}, onOpenModels = {}, capsuleMode = CapsuleMode.Always)
        }
        compose.awaitOne("Always").assertIsDisplayed()
    }

    /** Floating capsule子页三选一,选了回调NewValue;关掉后样式SettingsCollapse来。 */
    @Test
    fun capsulePageOffersThreeChoices() {
        var mode by mutableStateOf(CapsuleMode.DuringTasks)
        val picked = mutableListOf<CapsuleMode>()
        compose.setContent { CapsuleScreen(mode, onMode = { picked += it; mode = it }, onBack = {}) }
        compose.awaitOne("During tasks").assertIsDisplayed()
        compose.onNodeWithText("Turn off").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Auto-hide at screen edge").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Hide capsule in fullscreen").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Available in Quick Settings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("几秒没碰后的Show程度", substring = true).assertDoesNotExist()
        compose.onNodeWithText("前台Apply铺满屏幕", substring = true).assertDoesNotExist()
        // 脚注在三个选项Down面,矮屏orLarge字号时要滚一Down才看得到
        compose.onNodeWithText("胶囊不见了", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Always").performScrollTo().performClick()
        compose.onNodeWithText("Turn off").performScrollTo().performClick()
        assertEquals(listOf(CapsuleMode.Always, CapsuleMode.Off), picked)
        // 关着时样式和行为Settings都Collapse来,只留「None胶囊也能叫出 Vexia Zovex」
        compose.onNodeWithText("Auto-hide at screen edge").assertDoesNotExist()
        compose.onNodeWithTag("capsule-idle-opacity").assertDoesNotExist()
        compose.onNodeWithText("None胶囊也能叫出 Vexia Zovex").performScrollTo().assertIsDisplayed()
    }

    /** Developer options:Experiments一组只有直接Open页面(有Vision model时加View image定位),已转正的提速和装入样板都不在了。 */
    @Test
    fun developerOptionsKeepsOnlyUnsettledSwitches() {
        val changed = mutableListOf<SpeedFlags>()
        var flags by mutableStateOf(SpeedFlags.OFF)
        compose.setContent {
            DeveloperOptionsScreen(
                flags, onSpeed = { flags = it; changed += it }, onBack = {},
                grounding = GroundingSetting("qwen-vl", verified = false), onMiniAppSelfTest = { emptyList() },
            )
        }
        compose.onNodeWithText("Experiments").assertIsDisplayed()
        compose.onNodeWithText("Vision grounding verified").assertIsDisplayed()
        for (gone in listOf("速度", "先读元素，必要时View image", "Actions后带回屏幕变化", "有把握时连做几步", "简单步骤交给Light model",
            "照着Up次的How-tos做", "New屏幕元素表格", "装入样板Mini apps")) compose.onAllNodesWithText(gone).assertCountEquals(0)
        compose.onNodeWithText("Open the target page directly").performClick()
        assertEquals(listOf(SpeedFlags(deepLinks = true)), changed)
        scrollTo("Mini app self-test")
        compose.onNodeWithText("Mini app self-test").assertIsDisplayed()
    }

    /** 「Vision grounding verified」挪到Developer options:有Vision model才出现,点了切Use。 */
    @Test
    fun groundingSwitchShowsOnlyWithVisionModel() {
        val toggled = mutableListOf<Boolean>()
        var grounding by mutableStateOf<GroundingSetting?>(null)
        compose.setContent {
            DeveloperOptionsScreen(SpeedFlags.OFF, onSpeed = {}, onBack = {}, grounding = grounding, onGrounding = { toggled += it })
        }
        compose.onNodeWithText(GroundingCopy.TITLE).assertDoesNotExist()
        grounding = GroundingSetting("qwen-vl-max", verified = false)
        scrollTo(GroundingCopy.TITLE)
        compose.onNodeWithText(GroundingCopy.TITLE).performClick()
        assertEquals(listOf(true), toggled)
    }

    private class Calls { var reset = 0; val network = mutableListOf<Boolean>() }

    private fun advanced(status: SandboxStatus, network: Boolean = false, isolationIssue: Boolean = false): Calls {
        val c = Calls()
        compose.setContent {
            Column {
                AdvancedSection(
                    status = status, networkAllowed = network, isolationIssue = isolationIssue,
                    onNetworkChange = { c.network += it }, onReset = { c.reset++ },
                )
            }
        }
        return c
    }

    @Test
    fun unsupportedHidesAdvanced() {
        advanced(SandboxStatus.Unsupported("Not supported on this device (needs arm64)"))
        compose.onAllNodesWithText(SandboxCopy.NETWORK_TITLE).assertCountEquals(0)
        compose.onAllNodesWithText("Reset environment").assertCountEquals(0)
    }

    @Test
    fun advancedHasNoInstallOrSandboxWording() {
        advanced(SandboxStatus.NotInstalled)
        compose.onNodeWithText(SandboxCopy.NETWORK_TITLE).assertIsDisplayed()
        compose.onNodeWithText("Reset environment").assertIsDisplayed()
        for (t in listOf("Sandbox", "安装Sandbox", "软件源", "ClearWorkspace")) compose.onAllNodesWithText(t, substring = true).assertCountEquals(0)
    }

    @Test
    fun resetAsksFirst() {
        val c = advanced(SandboxStatus.Ready(network = false))
        compose.onNodeWithText("Reset environment").performClick()
        assertEquals(0, c.reset)
        compose.onNodeWithText(SandboxCopy.RESET_BODY).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, c.reset)
        compose.onNodeWithText("Reset environment").performClick()
        compose.onNodeWithText("Reset").performClick()
        assertEquals(1, c.reset)
    }

    @Test
    fun isolationIssueShown() {
        advanced(SandboxStatus.Ready(network = true), network = true, isolationIssue = true)
        compose.onNodeWithText(SandboxCopy.NETWORK_SUBTITLE).assertIsDisplayed()
        compose.onNodeWithText(SandboxCopy.ISOLATION_UNAVAILABLE).assertIsDisplayed()
    }

    @Test
    fun networkToggleReportsChange() {
        val c = advanced(SandboxStatus.Ready(network = false))
        compose.onNodeWithTag("sandbox-network").performClick()
        assertTrue(c.network == listOf(true))
    }

    /** Space used:每个Chat workspaces一行,点了弹出能做的事;有任务在跑的写明不能清", "NoneClear;Clear先确认,确认后才回调。 */
    @Test
    fun usageClearsAWorkspaceOnlyAfterConfirming() {
        val usage = com.wangzan101.vexia_zovex.cap.sandbox.SandboxUsage(
            runtime = 300L shl 20, skills = 2L shl 20,
            workspaces = listOf(
                com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceUsage("c-a", "a", "查Delivery", 5L shl 20, busy = true),
                com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceUsage("c-b", "b", "Edit表格", 1L shl 20, busy = false),
                com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceUsage("c-gone", null, null, 1024, busy = false),
            ),
        )
        val cleared = mutableListOf<String>()
        var all = 0
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AdvancedSection(
                    status = SandboxStatus.Ready(network = false), networkAllowed = false, isolationIssue = false,
                    onNetworkChange = {}, onReset = {}, usage = usage,
                    onClearWorkspace = { cleared += it.dirName }, onClearAll = { all++ },
                )
            }
        }
        compose.onNodeWithText(SandboxCopy.USAGE_TITLE).assertExists()
        compose.onNodeWithText("Deleted chat").assertExists()
        compose.onNodeWithText("A task is running in this chat; it can’t be cleared now").assertExists()
        compose.onNodeWithText("查Delivery").performScrollTo().performClick()
        compose.onAllNodesWithText(SandboxCopy.CLEAR).assertCountEquals(0)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Edit表格").performScrollTo().performClick()
        compose.onNodeWithText(SandboxCopy.clearBody(usage.workspaces[1])).assertIsDisplayed()
        assertEquals(emptyList<String>(), cleared)
        compose.onNodeWithText(SandboxCopy.CLEAR).performClick()
        assertEquals(listOf("c-b"), cleared)
        compose.onNodeWithText(SandboxCopy.CLEAR_ALL).performScrollTo().performClick()
        compose.onNodeWithText(SandboxCopy.CLEAR_ALL_BODY).assertIsDisplayed()
        compose.onNodeWithText(SandboxCopy.CLEAR).performClick()
        assertEquals(1, all)
    }

    /** Phone control:术语副Title", "修复Connection的DirectorySpeak明删掉;系统Versions没问题时不占一行。 */
    @Test
    fun phoneOpsOmitsRedundantSubtitles() {
        compose.setContent { PhoneOpsScreen(ready, "14", onProblem = {}, onBack = {}) }
        compose.onAllNodesWithText("Read和Actions", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Use了PhoneSettings", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("满足").assertCountEquals(0)
        compose.onAllNodesWithText("安卓 14").assertCountEquals(0)
    }

    /**
     * Phone control页一页Speak完:Status卡", "Connection(连着时收成一行,点开就地Expand;root 只在有时出现)", "App access", "页底一张卡;
     * None二级页,None断开;None障碍等旧行都不再占行。
     */
    @Test
    fun phoneOpsShowsStatusConnectionSplashAndFolders() {
        var opened = 0
        var status by mutableStateOf(
            ready.copy(shizuku = ShizukuPlatformState(installed = false, running = false, permissionGranted = false), wirelessPaired = true),
        )
        compose.setContent {
            PhoneOpsScreen(
                status, "14", onProblem = { opened += 1000 }, onBack = {},
                onRepair = { opened++ }, usbCommand = "adb shell sh /x",
                onGrantShizuku = { opened += 100 }, onOpenShizukuGuide = { opened += 10 },
                splashSkip = true, onSplashSkip = {}, folders = listOf("Download"), onOpenFolders = { opened += 10000 },
                blockedApps = 2, onOpenAppAccess = { opened += 100000 },
                onOpenSelfCheck = { opened += 1000000 },
            )
        }
        compose.onNodeWithText("Vexia Zovex can use this phone").assertIsDisplayed()
        for (gone in listOf("Accessibility service", "Phone data", "Advanced settings", "保持在线", "断开并收回Grant", "Ready")) {
            compose.onAllNodesWithText(gone).assertCountEquals(0)
        }
        // 连着时收成一行,写经哪条路;点开才有几条路,没 root 的Phone不列 root
        compose.onAllNodesWithTag("phone-wireless").assertCountEquals(0)
        compose.onNodeWithTag("phone-connection").performScrollTo().performClick()
        compose.onNodeWithTag("phone-wireless").performScrollTo().performClick()
        compose.onNodeWithTag("phone-shizuku-status").performScrollTo().performClick()
        compose.onAllNodesWithTag("helper-start-root").assertCountEquals(0)
        compose.onNodeWithTag("helper-start-usb").performScrollTo().performClick()
        compose.onNodeWithText("adb shell sh /x").assertExists()
        compose.onNodeWithText("Skip splash ads").performScrollTo().assertExists()
        // Folder access在「While working」一组(和App access一起),写选了几个
        compose.onNodeWithText("1 个").performScrollTo().assertExists()
        compose.onNodeWithTag("phone-folders").performScrollTo().performClick()
        // App access在「While working」一组,写禁用了几个,点了OpenApp access页
        compose.onNodeWithText("Blocked 2 个").performScrollTo().assertExists()
        compose.onNodeWithTag("phone-app-access").performScrollTo().performClick()
        // 页尾Compatibility self-check,点了Open自检页
        compose.onNodeWithTag("phone-self-check").performScrollTo().performClick()
        assertEquals(1110011, opened)
        // Shizuku 在跑没Grant:点了Grant access,不再有选启动方式的开关
        status = status.copy(shizuku = ShizukuPlatformState(installed = true, running = true, permissionGranted = false))
        compose.onNodeWithText("Running · Permission needed", substring = true).assertExists()
        compose.onAllNodesWithTag("helper-start-prefer").assertCountEquals(0)
        compose.onNodeWithTag("phone-shizuku-status").performScrollTo().performClick()
        assertEquals(1110111, opened)
        // None障碍没开:Status卡写问题
        status = ready.copy(accessibility = AccessibilityState.Off)
        compose.onAllNodesWithText("Vexia Zovex can use this phone").assertCountEquals(0)
        compose.onNodeWithTag("phone-ops-status").performScrollTo().assertIsDisplayed()
    }

    /** Permissions页列出干活要用的和Used by features的Permissions,每项一行。 */
    @Test
    fun permissionsPageListsBothGroups() {
        compose.setContent { PermissionsScreen(ready, onBack = {}) }
        for (tag in listOf("perm-notifications", "perm-battery", "perm-exactalarm", "perm-notificationaccess", "perm-phone", "perm-contacts")) {
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
    }

    /** Built-in helper没连Up时ConnectionDefaultExpand,有 root 的Phone列出 root。 */
    @Test
    fun connectionOpensWhenHelperIsDown() {
        compose.setContent {
            PhoneOpsScreen(ready.copy(builtinShell = BuiltinShellStatus.WirelessDebuggingOff), "14", onProblem = {}, onBack = {}, rootPresent = true)
        }
        compose.onNodeWithTag("phone-wireless").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("helper-start-root").performScrollTo().assertIsDisplayed()
    }

    /**
     * 「While working」只有App access和Operating pace:Autonomous mode去掉(Pay一律先问),口袋模式一直开着", "只在Down面Speak一句;
     * 亮屏", "Mute", "并行", "Steps这些照旧不放出来;安卓 12 以DownPhone control用不了,「While working」整组不Show。
     */
    @Test
    fun workRowsLiveInPhoneOps() {
        var status by mutableStateOf(ready)
        compose.setContent {
            PhoneOpsScreen(status, "14", onProblem = {}, onBack = {}, blockedApps = 0, operatingPace = OperatingPace.FAST, pocketAvailable = true)
        }
        for (t in listOf("屏幕保持常亮", "被Actions的 App Mute", "同时ActionsPhone", "每个任务的StepsUp限", "任务做完Automatic锁屏", "每个任务的 Token 预算", "Autonomous mode", "口袋模式")) {
            compose.onAllNodesWithText(t).assertCountEquals(0)
        }
        compose.onNodeWithTag("work-pace").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("放进口袋Automatic黑屏防误触", substring = true).performScrollTo().assertIsDisplayed()
        status = ready.copy(sdkInt = 30)
        compose.onAllNodesWithText("While working").assertCountEquals(0)
        compose.onAllNodesWithTag("work-pace").assertCountEquals(0)
    }

    /** Floating capsule:两条滑杆Speak明删掉,三模式差异Speak明保留。 */
    @Test
    fun capsuleOmitsSliderDetails() {
        compose.setContent { CapsuleScreen(CapsuleMode.DuringTasks, onMode = {}, onBack = {}) }
        compose.onAllNodesWithText("几秒没碰后", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("整体缩放", substring = true).assertCountEquals(0)
        compose.onNodeWithText("During tasks").assertIsDisplayed()
    }

    /** Web search的入口收进了「Model」页,Settings首页不再有这一行。 */
    @Test
    fun webSearchRowIsNotOnHome() {
        compose.setContent {
            SettingsContent(status = ready, androidRelease = "14", mainModel = "DeepSeek", onBack = {}, onProblem = {}, onOpenModels = {})
        }
        compose.onNodeWithText("Web search").assertDoesNotExist()
    }

    /** Web search子页:关着只有开关;开了列出Providers。缺必填的密钥时写明", "不存,填Up就存。 */
    @Test
    fun webSearchPageSavesOnlyWhatIsComplete() {
        val saved = mutableListOf<WebSearchConfig>()
        compose.setContent { WebSearchScreen(WebSearchConfig(), onSave = { saved += it }, onBack = {}) }
        compose.onAllNodesWithText("Jina").assertCountEquals(0)
        compose.onNodeWithTag("web-search-enabled").performClick()
        compose.waitForIdle()
        assertEquals(true, saved.last().enabled)
        compose.onNodeWithTag("web-search-provider-jina").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Jina 需Needs an API key才能Use。").performScrollTo().assertIsDisplayed()
        assertEquals(WebSearchProvider.You, saved.last().provider)
        compose.onNodeWithTag("web-search-key").performScrollTo().performTextInput("k1")
        compose.waitForIdle()
        assertEquals(WebSearchProvider.Jina, saved.last().provider)
        assertEquals("k1", saved.last().current.apiKey)
    }
}


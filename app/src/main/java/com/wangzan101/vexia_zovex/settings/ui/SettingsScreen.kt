package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupCopy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.wangzan101.vexia_zovex.core.agent.SpeedFlags
import com.wangzan101.vexia_zovex.ui.components.focusHighlightTarget
import com.wangzan101.vexia_zovex.telegram.ui.TelegramEntryStatus
import com.wangzan101.vexia_zovex.wechat.ui.WechatEntryStatus
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.wangzan101.vexia_zovex.ui.components.ValueTone
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxState
import com.wangzan101.vexia_zovex.cap.web.WebProxy
import com.wangzan101.vexia_zovex.capsule.CapsuleMode
import com.wangzan101.vexia_zovex.capsule.CapsuleSetup
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.settings.NetProxyStore
import com.wangzan101.vexia_zovex.settings.Prerequisites
import com.wangzan101.vexia_zovex.settings.Problem
import com.wangzan101.vexia_zovex.settings.ProviderConnection
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.SystemStatus
import com.wangzan101.vexia_zovex.settings.WebSearchConfig
import com.wangzan101.vexia_zovex.settings.WebSearchSettings
import com.wangzan101.vexia_zovex.settings.configFor
import com.wangzan101.vexia_zovex.settings.setVisionGroundingVerified
import com.wangzan101.vexia_zovex.ui.NavSlide
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.FocusTargetHost
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.LocalFocusTarget
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.PageScrolls
import com.wangzan101.vexia_zovex.ui.components.PillTone
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.StateCard
import com.wangzan101.vexia_zovex.ui.components.StatusPill
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.channel.ChannelConnectionState
import com.wangzan101.vexia_zovex.telegram.ui.TelegramSettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.about.ui.AboutCopy
import com.wangzan101.vexia_zovex.about.ui.TrailingValue
import com.wangzan101.vexia_zovex.backup.ui.BackupScreen
import com.wangzan101.vexia_zovex.calls.ui.CallSettingsScreen
import com.wangzan101.vexia_zovex.capsule.ui.CapsuleEntriesScreen
import com.wangzan101.vexia_zovex.capsule.ui.CapsuleScreen
import com.wangzan101.vexia_zovex.capsule.ui.CapsuleSettingsCopy
import com.wangzan101.vexia_zovex.files.ui.DeviceDirectoriesScreen
import com.wangzan101.vexia_zovex.mcp.ui.McpScreen
import com.wangzan101.vexia_zovex.mcp.ui.McpServersScreen
import com.wangzan101.vexia_zovex.memory.ui.Link
import com.wangzan101.vexia_zovex.plugin.ui.PluginsScreen
import com.wangzan101.vexia_zovex.selfcheck.ui.SelfCheckScreen
import com.wangzan101.vexia_zovex.settings.ui.models.edit
import com.wangzan101.vexia_zovex.settings.ui.models.refresh
import com.wangzan101.vexia_zovex.task.ui.RecommendedTasksScreen
import com.wangzan101.vexia_zovex.task.ui.RunStatsScreen
import com.wangzan101.vexia_zovex.ui.openInBrowser
import com.wangzan101.vexia_zovex.memory.MemoryRuntime
import com.wangzan101.vexia_zovex.memory.ui.MemorySummary
import com.wangzan101.vexia_zovex.memory.ui.rememberMemorySummary
import com.wangzan101.vexia_zovex.wechat.ui.WechatSettingsScreen

private const val SHIZUKU_SETUP_GUIDE_URL = "https://shizuku.rikka.app/guide/setup/"

/**
 * Settings页:总Status卡 + 常用 / 我的Data / Other。Advanced与Other只增加一层,各子页Back来时的页面。
 * Model页由 [onOpenModels]", "Memory页由 [onOpenMemory]", "Skills页由 [onOpenSkills]", "关于页由 [onOpenAbout] 交给 Activity。
 * 修复动作由 [onFix] 交给 Activity 去做(请求Permissions", "跳转系统Settings)。
 */
@Composable
fun SettingsScreen(
    store: ProviderStore,
    status: SystemStatus,
    androidRelease: String,
    onFix: (Fix) -> Unit,
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenMemory: (() -> Unit)? = null,
    onOpenSkills: (() -> Unit)? = null,
    onOpenFiles: () -> Unit = {},
    onOpenPlans: () -> Unit = {},
    /** Mini apps列表页(Settings「Capabilities」里「Mini apps」一行)。 */
    onOpenMiniApps: () -> Unit = {},
    /** 查到的NewVersions号;有它时「关于 Vexia Zovex」一行写「x 可Update」带红点。 */
    updateVersion: String? = null,
    onOpenAbout: () -> Unit = {},
    /** Saved tasks页点一条:开New chat", "把它填进Input框。 */
    onUseSavedTask: (String) -> Unit = {},
    /** Back to chat页Open一段Conversations(「别的 AI 的Conversations」里点进去用)。 */
    onOpenConversation: ((String) -> Unit)? = null,
    /** 外部 MCP server Settings(outbound);为空时不Show入口。 */
    mcpServers: com.wangzan101.vexia_zovex.settings.McpServerStore? = null,
    /** PersonaSettings;为空时不Show入口。 */
    onOpenPersonas: (() -> Unit)? = null,
    /**
     * 别处要直接Open的子页(修复里的「去Phone control」", "Sidebar的「Saved tasks」)。
     * 这样Open的页Back时回到原来的地方,不先退到Settings首页;从它再点进去的Down一层照常一层层Back。
     */
    openPage: SettingsPage? = null,
    /** 和 [openPage] 一起:Open后亮出的那一行(SettingsFocusKey)。 */
    openFocus: String? = null,
    onPageOpened: () -> Unit = {},
    /** ModelDown的子页(用量", "Voice input", "Read aloud", "Call mode", "Voice services", "Images/Video model),由 Activity 路由Open。 */
    onOpenModelRoute: ((SettingsModelRoute) -> Unit)? = null,
    /** Open流程某一步的执行Conversations(流程页的「View执行Conversations」)。 */
) {
    val configs by store.configs.collectAsState()
    val roles by store.roles.collectAsState()
    val groups by store.groups.collectAsState()
    // Developer options里的「Vision grounding verified」跟着Vision model(View imageUse main model时是Main model那条Configuring)
    val visionConfig = remember(configs, roles) { store.configFor(ModelRole.Vision) }
    var page by rememberSaveable { mutableStateOf(openPage ?: SettingsPage.Home) }
    // 直接Open的那一页:在它Up面Back就LeaveSettings
    var entry by rememberSaveable { mutableStateOf(openPage) }
    // Settings里跨分支跳到的那页和跳出的那页(见 SettingsJump);存成两个枚举,转屏后还在
    var jumpFrom by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    var jumpTo by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    fun setJump(v: SettingsJump?) { jumpFrom = v?.from; jumpTo = v?.to }
    // 进子页时Current页Leave组合,它自己记的ScrollLocation随之丢掉;有子页可进的几页在这里记,回来接着刚才的Location
    val pageScrolls = rememberSaveable(saver = PageScrolls.Saver) { PageScrolls() }
    val focusHost = remember { FocusTargetHost() }
    var explaining by remember { mutableStateOf<Problem?>(null) }

    LaunchedEffect(openPage) {
        if (openPage != null) {
            focusHost.clear()
            openFocus?.let(focusHost::request)
            page = openPage
            entry = openPage
            onPageOpened()
        }
    }

    fun fix(f: Fix) = when (f) {
        Fix.AddModel -> onOpenModels()
        // Shizuku 待Grant之类:到Phone control页,亮出 Shizuku 那一行
        Fix.OpenPhoneHelper -> { focusHost.request(SettingsFocusKey.SHIZUKU); page = SettingsPage.PhoneOps }
        else -> onFix(f)
    }
    val onProblem: (Problem) -> Unit = { p -> StatusCopy.directFix(p)?.let(::fix) ?: run { explaining = p } }
    // 功能页缺Permissions时的Notes:跳到Permissions页亮出那一行,Back回到功能页
    fun openPermission(from: SettingsPage, key: String) {
        setJump(SettingsJump(from, SettingsPage.Permissions))
        focusHost.request(key)
        page = SettingsPage.Permissions
    }

    val context = LocalContext.current
    val recommendedTasks = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).recommendedTasks }
    val shellManager = remember { com.wangzan101.vexia_zovex.cap.phone.PhoneServices.of(context).shellManager }
    val root = remember { shellManager.root }
    val rootState by root.state.collectAsState()
    LaunchedEffect(Unit) { root.refresh() }
    val wechat = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).wechat }
    val wechatState by wechat.state.collectAsState()
    val telegram = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).telegram }
    val telegramState by telegram.state.collectAsState()
    val discord = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).discord }
    val slack = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).slack }
    val flags = remember { FeatureFlags.get(context) }
    var splashSkip by remember { mutableStateOf(flags.splashSkip()) }
    var operatingPace by remember { mutableStateOf(flags.operatingPace()) }
    val capsuleMode by remember(flags) { flags.capsuleModeChanges() }.collectAsState(flags.capsuleMode())
    var capsuleIdleOpacity by remember { mutableStateOf(flags.capsuleIdleOpacity()) }
    var capsuleCardScale by remember { mutableStateOf(flags.capsuleCardScale()) }
    // UseLanguage时界面会重建,这里每次进来读一次即可
    val language = remember { AppLanguage.current(context) }
    var speed by remember { mutableStateOf(flags.speedFlags()) }
    val scope = rememberCoroutineScope()
    val sandboxStatus by remember { SandboxState.get(context) }.status.collectAsState()
    // Network proxy:只在这里Change;读Settings要解密", "看Browser支Not supported要加载 WebView,都放到Background
    val proxies = remember { NetProxyStore.get(context) }
    var proxy by remember { mutableStateOf<String?>(null) }
    var browserProxy by remember { mutableStateOf<WebProxy.Mode?>(null) }
    var editingProxy by remember { mutableStateOf(false) }
    LaunchedEffect(proxy) {
        if (proxy == null) proxy = withContext(Dispatchers.IO) { proxies.get() }
        browserProxy = withContext(Dispatchers.IO) { WebProxy.mode() }
    }
    val searchSettings = remember { WebSearchSettings.get(context) }
    var webSearch by remember { mutableStateOf<WebSearchConfig?>(null) }
    LaunchedEffect(Unit) { webSearch = withContext(Dispatchers.IO) { searchSettings.get() } }
    // Web search页Change了就存:一次一条按先后写,Type时后一次不会被前一次盖掉
    val searchWrites = remember { Dispatchers.IO.limitedParallelism(1) }
    val deviceDirectories = remember { com.wangzan101.vexia_zovex.settings.DeviceDirectoryStore.get(context) }
    val envVars = remember { com.wangzan101.vexia_zovex.settings.EnvVarStore.get(context) }
    val mcp = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).mcp }
    val mcpServerList = mcpServers?.servers?.collectAsState()?.value
    val mcpNetworkOn by mcp.settings.enabled.collectAsState()
    val mcpUsbOn by mcp.usb.enabled.collectAsState()
    val relayConfig by mcp.relaySettings.config.collectAsState()
    val tailscaleConfig by mcp.tailscaleSettings.config.collectAsState()
    // Remote(Tailscale or网关)开着也算开着
    val mcpOn = mcpNetworkOn || mcpUsbOn || remember(relayConfig, tailscaleConfig) { mcp.remoteOn }
    val mcpClients by mcp.oauth.clients.collectAsState()
    val mcpTokenClients by mcp.tokenClients.clients.collectAsState()
    val pluginRegistry = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).plugins }
    val pluginRecords by pluginRegistry.plugins.collectAsState()
    // Developer options只在调试版和性能Test版里列出:发布版的各开关按评测结果统一定DefaultValue。
    // 主动Capabilities不在里面:入口在Settings首页,每个Versions都有,Default关着
    val showDeveloper = com.wangzan101.vexia_zovex.record.DetailedTraces.supportedBuild
    // 顶栏Back按钮和系统Back键都回到Up一层(见 parent()),不要在子页里另写一份;Leave时丢掉还没用掉的定位请求
    val back: () -> Unit = {
        focusHost.clear()
        val from = page
        val jump = jumpFrom?.let { f -> jumpTo?.let { t -> SettingsJump(f, t) } }
        when (val to = page.backTo(entry, jump)) {
            null -> { entry = null; onBack() }
            else -> page = to
        }
        if (jump?.to == from) setJump(null)
    }

    if (page != SettingsPage.Home) BackHandler { back() }

    // SettingsSearch:Search框的字记在这里,从结果点进子页再回来还在;Capabilities条件和Down面各入口的Show条件一致
    var searchQuery by rememberSaveable { mutableStateOf(" ") }
    val searchAvailable = buildSet {
        if (status.sdkInt >= Prerequisites.MIN_SDK) add(SettingsRequirement.Recovery)
        if (sandboxStatus !is SandboxStatus.Unsupported) add(SettingsRequirement.Sandbox)
        if (mcpServers != null) add(SettingsRequirement.McpServers)
        if (rootState.suPresent) add(SettingsRequirement.Root)
        if (showDeveloper) add(SettingsRequirement.Developer)
        if (onOpenPersonas != null) add(SettingsRequirement.Personas)
        if (onOpenMemory != null) add(SettingsRequirement.Memory)
        if (onOpenModelRoute != null) add(SettingsRequirement.ModelSubPages)
    }
    val openSearchResult: (SettingsDestination) -> Unit = { d ->
        // 每次跳转先丢掉Up一次没用掉的定位请求,只有页内条目才发New的
        focusHost.clear()
        when (d) {
            is SettingsDestination.Page -> {
                d.item?.let(focusHost::request)
                if (d.page == SettingsPage.Home) {
                    searchQuery = " "
                } else {
                    page = d.page
                }
            }
            SettingsDestination.Models -> onOpenModels()
            is SettingsDestination.ModelRoute -> onOpenModelRoute?.invoke(d.route)
            SettingsDestination.Plans -> onOpenPlans()
            SettingsDestination.Files -> onOpenFiles()
            SettingsDestination.MiniApps -> onOpenMiniApps()
            SettingsDestination.Personas -> onOpenPersonas?.invoke()
            SettingsDestination.Memory -> onOpenMemory?.invoke()
            SettingsDestination.Skills -> onOpenSkills?.invoke()
            SettingsDestination.Proxy -> editingProxy = true
            SettingsDestination.About -> onOpenAbout()
        }
    }

    val visiblePage = when {
        !showDeveloper && (page == SettingsPage.Developer || page == SettingsPage.RunStats || page == SettingsPage.ProactiveDiag) -> SettingsPage.Home
        page == SettingsPage.Root && !rootState.suPresent -> SettingsPage.Advanced
        else -> page
    }
    CompositionLocalProvider(LocalFocusTarget provides focusHost) {
    NavSlide(visiblePage, depth = { it.depth() }) { currentPage ->
    when (currentPage) {
        SettingsPage.Home -> SettingsContent(
            status = status, androidRelease = androidRelease,
            mainModel = roles.main?.let { id -> configs.firstOrNull { it.id == id } }?.let(ProviderConnection::displayName)
                ?: roles.mainGroup?.let { id -> groups.firstOrNull { it.id == id }?.name },
            onBack = onBack, onProblem = onProblem, onOpenModels = onOpenModels,
            onOpenPhoneOps = { page = SettingsPage.PhoneOps },
            permissions = permissionsSummary(status), onOpenPermissions = { page = SettingsPage.Permissions },
            onOpenMessagingChannels = { page = SettingsPage.MessagingChannels },
            wechatState = wechatState,
            telegramState = telegramState,
            discord = discord,
            slack = slack,
            onOpenProactive = { page = SettingsPage.Proactive },
            readNotices = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).proactive.enabled }.collectAsState().value,
            computerAccess = mcpOn, connectedAis = mcpClients.size + mcpTokenClients.size, onOpenComputerAccess = { page = SettingsPage.ComputerAccess },
            mcpServersCount = mcpServerList?.size, onOpenMcpServers = { page = SettingsPage.McpServers },
            memorySummary = rememberMemorySummary(remember { MemoryRuntime.of(context) }).value,
            onOpenMemory = onOpenMemory, onOpenSkills = onOpenSkills,
            capsuleMode = capsuleMode, onOpenCapsule = { page = SettingsPage.Capsule },
            language = language, onOpenLanguage = { page = SettingsPage.Language },
            onOpenBackup = { page = SettingsPage.Backup },
            onOpenPersonas = onOpenPersonas,
            onOpenAdvanced = { page = SettingsPage.Advanced },
            versionName = BuildConfig.VERSION_NAME, updateVersion = updateVersion, onOpenAbout = onOpenAbout,
            searchQuery = searchQuery, onSearchQuery = { searchQuery = it },
            searchAvailable = searchAvailable, onOpenSearchResult = openSearchResult,
            scrollState = pageScrolls.of(SettingsPage.Home),
        )
        SettingsPage.Advanced -> AdvancedSettingsContent(
            proxy = proxy, proxyNote = proxy?.let { NetProxyCopy.subtitle(it, browserProxy) }, onOpenProxy = { editingProxy = true },
            sandbox = sandboxStatus, onOpenSandbox = { page = SettingsPage.Sandbox },
            pluginsCount = pluginRecords.size, onOpenPlugins = { page = SettingsPage.Plugins },
            showRoot = rootState.suPresent, rootCommands = rootState.commands, onOpenRoot = { page = SettingsPage.Root },
            showDeveloper = showDeveloper, onOpenDeveloper = { page = SettingsPage.Developer },
            onBack = back,
            scrollState = pageScrolls.of(SettingsPage.Advanced),
        )
        SettingsPage.AppAccess -> AppAccessScreen(onBack = back)
        SettingsPage.MessagingChannels -> MessagingChannelsScreen(
            wechatState = wechatState,
            wechatBound = wechat.store.account() != null,
            onOpenWechat = { page = SettingsPage.Wechat },
            telegramState = telegramState,
            telegramBound = telegram.store.account() != null,
            onOpenTelegram = { page = SettingsPage.Telegram },
            discord = discord,
            onOpenDiscord = { page = SettingsPage.Discord },
            slack = slack,
            onOpenSlack = { page = SettingsPage.Slack },
            onBack = back,
            scrollState = pageScrolls.of(SettingsPage.MessagingChannels),
        )
        SettingsPage.Wechat -> WechatSettingsScreen(wechat, onBack = back)
        SettingsPage.Telegram -> TelegramSettingsScreen(telegram, onBack = back)
        SettingsPage.Discord -> com.wangzan101.vexia_zovex.discord.ui.DiscordSettingsScreen(discord, onBack = back)
        SettingsPage.Slack -> com.wangzan101.vexia_zovex.slack.ui.SlackSettingsScreen(slack, onBack = back)
        SettingsPage.PhoneOps -> {
            // Open这一页时把「Start from a computer」的Script备OK(助手不在时带New口令),和Settings向导一样
            LaunchedEffect(Unit) { shellManager.usbScript.refresh() }
            var folderRoots by remember { mutableStateOf<List<String>>(emptyList()) }
            LaunchedEffect(Unit) {
                folderRoots = withContext(Dispatchers.IO) {
                    val roots = com.wangzan101.vexia_zovex.cap.sandbox.GrantedFolderFiles(context, deviceDirectories).roots()
                    buildList {
                        addAll(roots.keys)
                        if (deviceDirectories.download().enabled) add(com.wangzan101.vexia_zovex.core.cap.sandbox.FolderFiles.DOWNLOAD)
                    }
                }
            }
            val usbCommand = remember { shellManager.usbScript.command() }
            PhoneOpsScreen(
                status, androidRelease, onProblem, onBack = back,
                onRefreshShizuku = { shellManager.refreshShizukuAsync() },
                onRepair = { onFix(Fix.RepairPhoneHelper) },
                rootPresent = rootState.suPresent,
                usbCommand = usbCommand,
                onCopyUsbCommand = {
                    context.getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText(PhoneSetupCopy.USB_TITLE, usbCommand))
                    android.widget.Toast.makeText(context, PhoneSetupCopy.USB_COPIED, android.widget.Toast.LENGTH_SHORT).show()
                },
                onGrantShizuku = {
                    if (!shellManager.shizuku.openGrantPermissionOrApp(context)) {
                        openInBrowser(context, SHIZUKU_SETUP_GUIDE_URL)
                    }
                },
                onOpenShizukuGuide = { openInBrowser(context, SHIZUKU_SETUP_GUIDE_URL) },
                onOpenRoot = { setJump(SettingsJump(SettingsPage.PhoneOps, SettingsPage.Root)); page = SettingsPage.Root },
                splashSkip = splashSkip,
                onSplashSkip = { flags.setSplashSkip(it); splashSkip = it },
                folders = folderRoots,
                onOpenFolders = { page = SettingsPage.DeviceDirectories },
                onOpenSelfCheck = { page = SettingsPage.SelfCheck },
                blockedApps = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).appAccess.state }.collectAsState().value.blocked.size,
                onOpenAppAccess = { page = SettingsPage.AppAccess },
                autonomous = remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).approvals }.autonomous.collectAsState().value,
                onAutonomous = { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).approvalControl.setAutonomous(it) },
                operatingPace = operatingPace, onOpenPace = { page = SettingsPage.AppPace },
                pocketAvailable = remember { com.wangzan101.vexia_zovex.pocket.PocketGuardManager.sensorsAvailable(context) },
                screenOff = {
                    com.wangzan101.vexia_zovex.task.ui.ScreenOffGroup((context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).deviceAccess.settings) {
                        openPermission(SettingsPage.PhoneOps, it)
                    }
                },
                scrollState = pageScrolls.of(SettingsPage.PhoneOps),
            )
        }
        SettingsPage.Permissions -> PermissionsScreen(status, onBack = back, scrollState = pageScrolls.of(SettingsPage.Permissions), onFix = ::fix)
        SettingsPage.AppPace -> AppPaceScreen(operatingPace, onGlobal = { flags.setOperatingPace(it); operatingPace = it }, flags, onBack = back)
        SettingsPage.Language -> LanguageScreen(language, onLanguage = { AppLanguage.set(context, it) }, onBack = back)
        SettingsPage.Recommendations -> RecommendedTasksScreen(recommendedTasks, onBack = back, onUse = onUseSavedTask)
        SettingsPage.Capsule -> CapsuleScreen(
            capsuleMode, onMode = {
                flags.setCapsuleMode(it)
                if (CapsuleSetup.needsAccessibility(it, ScreenAccessibility.instance.value != null)) onFix(Fix.OpenAccessibility)
            }, onBack = back,
            idleOpacity = capsuleIdleOpacity,
            onIdleOpacity = { flags.setCapsuleIdleOpacity(it); capsuleIdleOpacity = it },
            cardScale = capsuleCardScale,
            onCardScale = { flags.setCapsuleCardScale(it); capsuleCardScale = it },
            onOpenEntries = { page = SettingsPage.CapsuleEntries },
        )
        SettingsPage.CapsuleEntries -> CapsuleEntriesScreen(onBack = back)
        SettingsPage.Plugins -> PluginsScreen(
            pluginRegistry, onBack = back,
            envVarCount = envVars.changes.collectAsState(envVars.all()).value.size,
            onOpenEnvVars = { page = SettingsPage.EnvVars },
        )
        SettingsPage.EnvVars -> EnvVarSettingsScreen(envVars, onBack = back)
        SettingsPage.WebSearch -> webSearch?.let { initial ->
            WebSearchScreen(
                initial,
                onSave = { config ->
                    webSearch = config
                    scope.launch(searchWrites) { searchSettings.set(config) }
                },
                onBack = back,
            )
        }
        SettingsPage.Sandbox -> SandboxScreen(onBack = back)
        SettingsPage.SelfCheck -> SelfCheckScreen(status, onBack = back)
        SettingsPage.ComputerAccess -> McpScreen(mcp, onBack = back, onOpenConversation = onOpenConversation)
        SettingsPage.McpServers -> mcpServers?.let { McpServersScreen(it, onBack = back) }
        SettingsPage.Root -> RootScreen(helperRow = status.sdkInt >= Prerequisites.MIN_SDK, onBack = back)
        SettingsPage.Developer -> DeveloperOptionsScreen(
            speed, onSpeed = { flags.setSpeed(it); speed = it }, onBack = back,
            grounding = visionConfig?.let { GroundingSetting(it.model, it.capabilities.groundingVerified) },
            onGrounding = { verified -> scope.launch { withContext(Dispatchers.IO) { store.setVisionGroundingVerified(verified) } } },
            onOpenRunStats = { page = SettingsPage.RunStats },
            onOpenProactiveDiag = { page = SettingsPage.ProactiveDiag },
            onMiniAppSelfTest = {
                val miniApps = com.wangzan101.vexia_zovex.miniapp.MiniApps.get(context)
                val fails = withContext(Dispatchers.IO) { miniApps.selfTest() } + miniApps.probeSelfTest()
                android.util.Log.i("MiniApps", "self-test: ${if (fails.isEmpty()) "passed" else fails.joinToString(" | ")}")
                fails
            },
            scrollState = pageScrolls.of(SettingsPage.Developer),
        )
        SettingsPage.DeviceDirectories -> DeviceDirectoriesScreen(
            deviceDirectories,
            remember { com.wangzan101.vexia_zovex.cap.phone.PhoneServices.of(context).hub },
            onBack = back,
        )
        SettingsPage.RunStats -> RunStatsScreen(remember { (context.applicationContext as com.wangzan101.vexia_zovex.VexiaZovexApp).runRecords.metrics }, onBack = back)
        SettingsPage.Proactive -> com.wangzan101.vexia_zovex.proactive.ProactiveScreen(onBack = back,
            onOpenPermission = { openPermission(SettingsPage.Proactive, it) })
        SettingsPage.ProactiveDiag -> com.wangzan101.vexia_zovex.proactive.ui.ProactiveDiagScreen(onBack = back)
        SettingsPage.Backup -> BackupScreen(onBack = back)
    }
    }
    }

    if (editingProxy) NetProxyDialog(
        initial = proxy.orEmpty(),
        onDismiss = { editingProxy = false },
        onSave = { v ->
            scope.launch {
                withContext(Dispatchers.IO) { proxies.set(v) }
                proxy = v.trim()
                editingProxy = false
            }
        },
    )

    explaining?.let { p ->
        val e = StatusCopy.explain(p, androidRelease)
        VexiaZovexDialog(
            onDismissRequest = { explaining = null },
            title = { Text(e.title) },
            text = {
                Column {
                    Text(e.body)
                    e.secondaryAction?.let { (label, destination) ->
                        TextButton(onClick = {
                            explaining = null
                            fix(destination)
                        }) { Text(label) }
                    }
                }
            },
            confirmButton = {
                if (e.action != null && e.fix != null) {
                    TextButton({ explaining = null; fix(e.fix) }) { Text(e.action) }
                } else {
                    TextButton({ explaining = null }) { Text(stringResource(R.string.ok_got_it)) }
                }
            },
            dismissButton = if (e.fix != null) ({ TextButton({ explaining = null }) { Text(stringResource(R.string.cancel)) } }) else null,
        )
    }

}

/** Don’t sendStatus的Settings首页,便于Test。首页只列常用入口,AdvancedCapabilities统一从 [onOpenAdvanced] 进入。 */
@Composable
internal fun SettingsContent(
    status: SystemStatus,
    androidRelease: String,
    /** CurrentMain model的Name;NoneReady的Main model时为空。 */
    mainModel: String?,
    onBack: () -> Unit,
    onProblem: (Problem) -> Unit,
    onOpenModels: () -> Unit,
    onOpenPhoneOps: () -> Unit = {},
    /** 「Permissions」一行Right边写的(All on / 几项要处理);为空时不Show这一行。 */
    permissions: Pair<String, ValueTone>? = null,
    onOpenPermissions: () -> Unit = {},
    onOpenMessagingChannels: () -> Unit = {},
    wechatState: ChannelConnectionState = ChannelConnectionState.NeedsBinding,
    telegramState: ChannelConnectionState = ChannelConnectionState.NeedsBinding,
    discord: com.wangzan101.vexia_zovex.discord.DiscordRuntime? = null,
    slack: com.wangzan101.vexia_zovex.slack.SlackRuntime? = null,
    /** 「Read notifications」的入口,在「Capabilities」里;[readNotices] 开着None写在那一行Right边。 */
    onOpenProactive: () -> Unit = {},
    readNotices: Boolean = false,
    /** App access里禁用了几个 App;有才在那一行Right边写。 */
    /** 「ConnectionComputer」开着None,写在那一行Right边;为空时不Show这一行。在「Remote」里。 */
    computerAccess: Boolean? = null,
    /** 经Grant接入的 AI 有几个:开着", "有的时候Line end写它,否则写开没开。 */
    connectedAis: Int = 0,
    onOpenComputerAccess: () -> Unit = {},
    /** 加了几个 MCP servers;为空时不Show这一行。在「Capabilities」里。 */
    mcpServersCount: Int? = null,
    onOpenMcpServers: () -> Unit = {},
    /** Memory和Skills各几条", "几条Skills等You确认;为空(还没读出来)时Line end先不写。 */
    memorySummary: MemorySummary? = null,
    /** Memory页(「Data与隐私」第一行)", "Skills页(「Capabilities」Last一行)的入口;为空时不Show那一行。 */
    onOpenMemory: (() -> Unit)? = null,
    onOpenSkills: (() -> Unit)? = null,
    /** Floating capsule此刻的Choose,写在「Floating capsule」一行的Right边。 */
    capsuleMode: CapsuleMode = CapsuleMode.DEFAULT,
    onOpenCapsule: () -> Unit = {},
    /** 此刻选的界面Language,写在「Language and appearance」一行的Right边。 */
    language: AppLanguage = AppLanguage.System,
    onOpenLanguage: () -> Unit = {},
    onOpenBackup: (() -> Unit)? = null,
    onOpenPersonas: (() -> Unit)? = null,
    onOpenAdvanced: () -> Unit = {},
    /** Web search此刻的Settings,写在「Model」组那一行Right边;为空(还没读出来)时不Show这一行。 */
    versionName: String = " ",
    updateVersion: String? = null,
    onOpenAbout: () -> Unit = {},
    /** AutomaticArchive:多久NoneNewMessages的ConversationsAutomaticArchive;0 表示Turn off。 */
    /** 顶UpSearch框里的字;非空时这一页Use成Search results,Back键先Clear它。Status由切页的一方持有,从结果点进子页再回来还在。 */
    searchQuery: String = " ",
    onSearchQuery: (String) -> Unit = {},
    /** 此刻具备的Capabilities:要某种Capabilities的入口(见 [SettingsSearchIndex])在Settings里不Show时,Search里也不出现。 */
    searchAvailable: Set<SettingsRequirement> = emptySet(),
    onOpenSearchResult: (SettingsDestination) -> Unit = {},
    /** 这一页的ScrollStatus;切页的一方给进来,从子页回来才停得住。 */
    scrollState: ScrollState = rememberScrollState(),
) {
    val check = Prerequisites.check(status, hasMainModel = mainModel != null)
    if (searchQuery.isNotEmpty()) BackHandler { onSearchQuery(" ") }
    PageScaffold(stringResource(R.string.settings_title), onBack, scrollState = scrollState, viewportModifier = Modifier.imePadding()) {
        SettingsSearchBar(searchQuery, onSearchQuery)
        Spacer(Modifier.height(12.dp))
        if (searchQuery.isNotBlank()) {
            SettingsSearchResults(searchQuery, remember(searchAvailable) { SettingsSearchIndex.available(searchAvailable) }, onOpenSearchResult)
            return@PageScaffold
        }

        StatusSummary(check, onProblem)

        // 首页不写组名:每一行的Name已经Speak清是什么,同类的放进一张卡,卡与卡之间留空(见 docs/dev/ui.md「Other页面」)
        GroupCard {
            ListRow(VexiaZovexIcons.Spark, stringResource(R.string.settings_model), first = true, onClick = onOpenModels) {
                RowValue(mainModel ?: stringResource(R.string.settings_not_set))
                RowChevron()
            }
            // Web search的入口在「Model」页里(SettingsSearch照样能直接搜到)
        }

        // Sidebar放YouOpen来做事的入口(Scheduled task", "Mini apps", "Files……);Vexia Zovex 在背后用", "You偶尔来看和纠正的(Memory", "Skills", "Persona)在Settings,见 docs/dev/ui.md「东西放哪」
        // Vexia Zovex What it can do——ActionsPhone(能碰哪些 App 在Phone control页里)", "能Read notifications", "能用 MCP servers的Tools", "学会的Skills
        CardGap()
        GroupCard {
            ListRow(VexiaZovexIcons.Phone, stringResource(R.string.settings_phone_ops), first = true, onClick = onOpenPhoneOps) {
                PhoneOpsPill(status)
                RowChevron()
            }
            // 一直要开着的系统Permissions归在这一页;功能页缺了只出Notes,点了Skipped来
            permissions?.let { (value, tone) ->
                ListRow(VexiaZovexIcons.Shield, stringResource(R.string.settings_permissions), onClick = onOpenPermissions, modifier = Modifier.testTag("settings-permissions")) {
                    RowValue(value, tone); RowChevron()
                }
            }
            ListRow(VexiaZovexIcons.Ripple, stringResource(R.string.proactive_title), onClick = onOpenProactive) {
                RowValue(stringResource(if (readNotices) R.string.state_on else R.string.state_off)); RowChevron()
            }
            mcpServersCount?.let { count ->
                ListRow(VexiaZovexIcons.Link, stringResource(R.string.mcp_servers_title), onClick = onOpenMcpServers) {
                    RowValue(stringResource(R.string.mcp_servers_count, count)); RowChevron()
                }
            }
            // Skills是 Vexia Zovex 会做的事:写有几个
            onOpenSkills?.let { open ->
                ListRow(VexiaZovexIcons.Wrench, stringResource(R.string.memory_skills), onClick = open, modifier = Modifier.testTag("settings-skills")) {
                    memorySummary?.let { s -> RowValue(pluralStringResource(R.plurals.settings_skills_count, s.skills, s.skills)) }
                    RowChevron()
                }
            }
        }

        // 在Phone外面找 Vexia Zovex——Chat软件里发任务", "ComputerUp的 AI 把事交给Phone
        CardGap()
        GroupCard {
            ListRow(VexiaZovexIcons.Chats, stringResource(R.string.messaging_channels_title), first = true, onClick = onOpenMessagingChannels) {
                MessagingChannelsSummary(wechatState, telegramState, discord, slack)
                RowChevron()
            }
            computerAccess?.let { on ->
                ListRow(VexiaZovexIcons.Link, stringResource(R.string.mcp_title), onClick = onOpenComputerAccess) {
                    RowValue(if (on && connectedAis > 0) stringResource(R.string.connect_ais_in_use, connectedAis)
                        else stringResource(if (on) R.string.state_on else R.string.state_off))
                    RowChevron()
                }
            }
        }

        // Vexia Zovex 是谁", "记得什么:Persona(Line end是NowIn use的,主界面UpNone别的地方Show它)", "Memory
        if (onOpenPersonas != null || onOpenMemory != null) {
        CardGap()
        GroupCard {
            onOpenPersonas?.let { open ->
                val personas = (LocalContext.current.applicationContext as? com.wangzan101.vexia_zovex.VexiaZovexApp)?.personas
                ListRow(VexiaZovexIcons.Person, stringResource(R.string.persona_title), first = true, onClick = open) {
                    if (personas != null) RowValue(personaSummaryValue(personas))
                    RowChevron()
                }
            }
            onOpenMemory?.let { open ->
                ListRow(
                    VexiaZovexIcons.Book, stringResource(R.string.memory_memory), first = onOpenPersonas == null, onClick = open,
                    modifier = Modifier.testTag("settings-memory"),
                ) {
                    memorySummary?.let { RowValue(pluralStringResource(R.plurals.settings_memory_count, it.memories, it.memories)) }
                    RowChevron()
                }
            }
        }
        }

        // 界面:Floating capsule", "Language and appearance(Notifications开没开", "弹不弹出在Permissions页「Notifications」一行)
        CardGap()
        GroupCard {
            ListRow(VexiaZovexIcons.Ring, CapsuleSettingsCopy.TITLE, first = true, onClick = onOpenCapsule) {
                RowValue(if (capsuleMode == CapsuleMode.Off) stringResource(R.string.state_turned_off) else CapsuleSettingsCopy.label(capsuleMode))
                RowChevron()
            }
            ListRow(VexiaZovexIcons.Globe, stringResource(R.string.settings_language_appearance), onClick = onOpenLanguage) {
                RowValue(languageLabel(language))
                RowChevron()
            }
        }

        CardGap()
        GroupCard {
            onOpenBackup?.let {
                ListRow(VexiaZovexIcons.Data, stringResource(R.string.backup_title), first = true, onClick = it) { RowChevron() }
            }
            ListRow(VexiaZovexIcons.Sliders, stringResource(R.string.settings_advanced), first = onOpenBackup == null, onClick = onOpenAdvanced) { RowChevron() }
        }

        // 关于不是Settings(看Versions", "Check for updates),单独一张卡放在Last
        CardGap()
        GroupCard {
            ListRow(VexiaZovexIcons.Info, stringResource(R.string.settings_about), first = true, onClick = onOpenAbout) {
                TrailingValue(AboutCopy.settingsValue(updateVersion, versionName))
                RowChevron()
            }
        }
    }
}

/** 首页卡与卡之间的空:None组名,只靠这段空分开(卡片自己底Down已有 8dp)。 */
@Composable
private fun CardGap() = Spacer(Modifier.height(12.dp))

/**
 * Advanced:只留真正Advanced的。Extensions(Plugins", "Files与计算环境", "root)和Other(Network proxy", "Developer options)。
 * User平时会找的都放回它该在的页:Web search在首页Model groups,保持在线的开关和Device folders在Phone control,Environment variables在Plugins。
 */
@Composable
fun AdvancedSettingsContent(
    onBack: () -> Unit,
    proxy: String? = null,
    proxyNote: String? = null,
    onOpenProxy: () -> Unit = {},
    sandbox: SandboxStatus? = null,
    onOpenSandbox: () -> Unit = {},
    pluginsCount: Int? = null,
    onOpenPlugins: () -> Unit = {},
    showRoot: Boolean = false,
    rootCommands: Boolean = false,
    onOpenRoot: () -> Unit = {},
    showDeveloper: Boolean = false,
    onOpenDeveloper: () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
) {
    PageScaffold(stringResource(R.string.settings_advanced), onBack, scrollState = scrollState) {
        val sandboxRow = sandbox?.takeIf { it !is SandboxStatus.Unsupported }
        if (pluginsCount != null || sandboxRow != null || showRoot) {
            GroupLabel(stringResource(R.string.settings_extensions))
            GroupCard {
                var first = true
                fun take(): Boolean = first.also { first = false }
                pluginsCount?.let {
                    ListRow(VexiaZovexIcons.Cube, stringResource(R.string.plugins_title), first = take(), onClick = onOpenPlugins) {
                        RowValue(trPlural(R.plurals.plugins_count, it)); RowChevron()
                    }
                }
                if (sandboxRow != null) {
                    ListRow(VexiaZovexIcons.Terminal, stringResource(R.string.settings_sandbox), stringResource(R.string.settings_sandbox_sub), first = take(), onClick = onOpenSandbox) {
                        RowValue(sandboxValue(sandboxRow)); RowChevron()
                    }
                }
                if (showRoot) {
                    ListRow(VexiaZovexIcons.Key, PhoneSetupCopy.ROOT_GROUP, PhoneSetupCopy.rootEntryLine(rootCommands), first = take(), onClick = onOpenRoot) {
                        RowChevron()
                    }
                }
            }
        }
        GroupLabel(stringResource(R.string.settings_advanced_other))
        GroupCard {
            var first = true
            fun take(): Boolean = first.also { first = false }
            proxy?.let {
                ListRow(VexiaZovexIcons.Cloud, NetProxyCopy.TITLE, proxyNote, first = take(), onClick = onOpenProxy) {
                    RowValue(NetProxyCopy.value(it)); RowChevron()
                }
            }
            if (showDeveloper) {
                ListRow(VexiaZovexIcons.Code, stringResource(R.string.settings_developer), first = take(), onClick = onOpenDeveloper) { RowChevron() }
            }
        }
    }
}

/** 「Phone control」一Line end部的Status胶囊:None障碍和Built-in helper都就绪才是「Ready」。 */
@Composable
private fun PhoneOpsPill(status: SystemStatus) {
    when {
        status.sdkInt < Prerequisites.MIN_SDK -> StatusPill(stringResource(R.string.pill_unsupported), PillTone.Neutral)
        status.builtinShell == BuiltinShellStatus.Running && status.accessibility == AccessibilityState.On -> StatusPill(stringResource(R.string.pill_available), PillTone.Ok)
        else -> StatusPill(stringResource(R.string.pill_needs_attention), PillTone.Warn)
    }
}

private fun sandboxValue(s: SandboxStatus): String = when (s) {
    is SandboxStatus.Ready -> tr(R.string.sandbox_ready)
    is SandboxStatus.Installing -> tr(R.string.sandbox_preparing)
    is SandboxStatus.Broken -> tr(R.string.pill_needs_attention)
    else -> tr(R.string.sandbox_not_prepared)
}

/**
 * 页面顶Up的总Status:有要先处理的问题时Show第一个([Prerequisites.Check.headline]),带修复按钮;否则不Show。
 * Notifications", "焦点这类不挡任务的提醒不占这里:Notifications在Preferences里的「Notifications」一行和Notifications页,焦点在Phone control页的「系统Versions」一行。
 */
@Composable
private fun StatusSummary(check: Prerequisites.Check, onProblem: (Problem) -> Unit) {
    val problem = check.headline
    // 一切Works时不占Location:那张卡点不了,只是多一行字;有事要处理时才出现。
    if (problem != null) {
        val copy = StatusCopy.banner(problem)
        StateCard(
            VexiaZovexIcons.Exclaim, copy.title, copy.detail,
            if (problem in check.blockers) TileTone.Bad else TileTone.Warn,
            Modifier.testTag("settings-status"),
        ) {
            VexiaZovexButton(copy.link, { onProblem(problem) }, kind = ButtonKind.Tonal, size = ButtonSize.Small)
        }
    }
}

/**
 * Settings首页「Notifications」一行点了去哪(NotificationsNone自己的页,都交给系统):关着时Grant access;「Needs you」or「Task results」
 * 不会弹出时直接Open那一种Notifications的系统Settings;其余Open系统里 Vexia Zovex 的NotificationsSettings,几种Notifications都在那里。
 */
internal fun notificationsFix(status: SystemStatus): Fix = when {
    !status.notificationsAllowed -> Fix.AllowNotifications
    status.attentionLowered -> Fix.OpenAttentionChannel
    status.resultLowered -> Fix.OpenResultChannel
    else -> Fix.AllowNotifications
}

package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptAuth
import com.wangzan101.vexia_zovex.core.model.oauth.OpenRouterAuth
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.voice.SystemSpeech
import com.wangzan101.vexia_zovex.settings.ChatGptSignIns
import com.wangzan101.vexia_zovex.i18n.tr
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.settings.ModelContextSettings
import com.wangzan101.vexia_zovex.settings.DecisionSettings
import com.wangzan101.vexia_zovex.settings.ModelOption
import com.wangzan101.vexia_zovex.settings.ModelOptions
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.VoiceChoice
import com.wangzan101.vexia_zovex.voice.model.VoiceCatalogSnapshot
import com.wangzan101.vexia_zovex.settings.VoiceSettings
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.PageBackground
import com.wangzan101.vexia_zovex.ui.components.PageIntro
import com.wangzan101.vexia_zovex.ui.components.ProgressDots
import com.wangzan101.vexia_zovex.ui.components.TopBar
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.settings.ui.JevSettingsScreen
import com.wangzan101.vexia_zovex.settings.ui.UsageCopy
import com.wangzan101.vexia_zovex.setup.ui.Onboarding
import com.wangzan101.vexia_zovex.setup.ui.OnboardingStep
import com.wangzan101.vexia_zovex.ui.NavSlide
import com.wangzan101.vexia_zovex.ui.rememberPageStates
import com.wangzan101.vexia_zovex.ui.Route
import com.wangzan101.vexia_zovex.ui.openInBrowser
import com.wangzan101.vexia_zovex.voice.ui.VoiceHubSection
import com.wangzan101.vexia_zovex.voice.ui.voiceState

/**
 * Set up a model:Roles(Main model", "Vision model", "Light model)和Providers两块。首次Up手时 [onboarding] 为真
 * (Providers在前,底部有分页点和「Next」);Settings › Model([ModelsScreen])也是这一页,Title和Steer语不同,None底部按钮。
 * 选Roles", "ProvidersDetails", "Providers的AllModel是这一页里的子页面。Up手时「Next」选OKMain model才可点,点了调 [onDone];
 * 「Not now」一直能点,同样调 [onDone],没配Model也能进 App。
 */
@Composable
fun ModelSetupScreen(
    store: ProviderStore, onboarding: Boolean, onBack: () -> Unit, onDone: () -> Unit,
    /** Settings里点「Speech to text」卡片去Choose页;Up手流程不传,卡片就不出现。 */
    onOpenSpeech: (() -> Unit)? = null,
    /** Settings里点「Voice model」卡片Set up页;Up手流程不传,卡片就不出现。 */
    onOpenVoice: (() -> Unit)? = null,
    /** Settings里点「Image model」卡片Set up页;Up手流程不传,卡片就不出现。 */
    onOpenImage: (() -> Unit)? = null,
    /** Settings里点「Video model」卡片Set up页;Up手流程不传,卡片就不出现。 */
    onOpenVideo: (() -> Unit)? = null,
    /** Settings里View token usage;Up手流程不传。 */
    onOpenUsage: (() -> Unit)? = null,
    /** Settings里Open统一Speech modelsDirectory;Up手流程不传。 */
    onOpenVoiceCatalog: (() -> Unit)? = null,
    /** Settings里Open「Voice call」Choose页;Up手流程不传。 */
    onOpenCallMode: (() -> Unit)? = null,
    /** Open「Web search」;为 null 时Model页不Show这一行(Up手流程)。 */
    onOpenWebSearch: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val vm = remember {
        val signIns = (context.applicationContext as? VexiaZovexApp)?.chatGptSignIn ?: ChatGptSignIns(scope)
        val voiceModels = com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(context.applicationContext)
        val voiceAccounts = voiceModels.credentialStore?.let {
            com.wangzan101.vexia_zovex.voice.model.VoiceAccountManager(voiceModels.catalog, it)
        }
        ModelSetupViewModel(
            store, scope, browser = AndroidSignInBrowser(context.applicationContext), signIns = signIns,
            speech = (context.applicationContext as? VexiaZovexApp)?.speech,
            systemSpeech = {
                val silent = (context.applicationContext as? VexiaZovexApp)?.speech?.systemSilent?.value ?: false
                SystemSpeech.capability(context.applicationContext, silent)
            },
            voiceAccounts = voiceAccounts,
        )
    }
    val ui by vm.state.collectAsState()
    val voiceSettings = if (onOpenVoice != null) (context.applicationContext as? VoiceSettings.Owner)?.voiceSettings else null
    val voiceState = voiceSettings?.state?.collectAsState()?.value
    val voiceChoice = voiceState?.choice
    // 子页里Change了Read aloud/通话的Choose,回到这页要马Up看到,所以直接跟Directory走,不等 vm Down次同步
    val liveVoiceCatalog = if (onOpenCallMode != null) {
        remember { com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(context) }.catalog.state.collectAsState().value
    } else null
    var picking by rememberSaveable { mutableStateOf<ModelRole?>(null) }
    var pickingFallbackRole by rememberSaveable { mutableStateOf<ModelRole?>(null) }
    var pickingFallbackSlot by rememberSaveable { mutableStateOf<Int?>(null) }
    var groupsOpen by rememberSaveable { mutableStateOf(false) }
    // " " 表示New,null 表示不在Edit组
    var groupEditing by rememberSaveable { mutableStateOf<String?>(null) }
    var openProvider by rememberSaveable { mutableStateOf<String?>(null) }
    var allModels by rememberSaveable { mutableStateOf(false) }
    var openDecision by rememberSaveable { mutableStateOf(false) }
    var fallbacksOpen by rememberSaveable { mutableStateOf(false) }
    var showProviders by rememberSaveable { mutableStateOf(false) }
    // 「Providers」页里摊开的「Add provider」Directory按哪一样筛OK;从别的页带着Roles进来时用
    var providersFilter by rememberSaveable { mutableStateOf<VendorFilter?>(null) }
    var formOnly by rememberSaveable { mutableStateOf<List<String>?>(null) }
    // Open填 Key 页,只给这几个预设(一家的几个Address;Local models两个;Custom一个),先选OK [preset]
    fun openKeyForm(presets: List<String>, preset: String) {
        formOnly = presets
        vm.selectPreset(preset)
        vm.openForm()
    }
    // 「Sign in with an account」:Directory底部点开的Small面板,列三家
    var accountsSheet by rememberSaveable { mutableStateOf(false) }
    // 别的页(Images", "Video)要求OpenDirectory并筛OK:直接到Providers页的Directory
    val requested by VendorDirectoryRequest.pending.collectAsState()
    LaunchedEffect(requested) {
        val ask = requested ?: return@LaunchedEffect
        VendorDirectoryRequest.pending.value = null
        if (onOpenImage == null) return@LaunchedEffect
        showProviders = true
        val v = com.wangzan101.vexia_zovex.settings.Vendors.byId(ask.vendor)
        if (v != null && v.presets.isNotEmpty()) {
            providersFilter = null
            openKeyForm(v.presets, v.presets.first())
        } else {
            providersFilter = VendorFilter.of(ask.ability)
        }
    }
    // 从Providers页的DirectoryAddOK(Providers多了一家):在Choose页/Up手流程里Open的Providers页Collapse来,回到原来那页;
    // 从Settings里进的留在Providers页看New加的这家
    var providerCount by remember { mutableStateOf(ui.providers.size) }
    LaunchedEffect(ui.providers.size, ui.formOpen) {
        // 填 Key 页存OK后留着看结果,那时不收(看完点「Done」再收)
        if (!ui.formOpen) {
            if (ui.providers.size > providerCount && showProviders &&
                (onboarding || picking != null || pickingFallbackSlot != null)
            ) {
                showProviders = false
                providersFilter = null
            }
            providerCount = ui.providers.size
        }
    }
    // 表单关Up(存OKorBack)时忘掉「只给这一家」
    var formWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(ui.formOpen) { if (formWasOpen && !ui.formOpen) formOnly = null; formWasOpen = ui.formOpen }
    val searchSettings = remember { if (onOpenWebSearch != null) com.wangzan101.vexia_zovex.settings.WebSearchSettings.get(context) else null }
    // 「Advanced settings」开着时,从它进去的各页Back落回它
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    // AccountSign in的面板:在Add表单和ProvidersDetails里都能Open,Sign inMedium关掉也不打断Sign in
    var signInSheet by rememberSaveable { mutableStateOf<SignInKind?>(null) }

    // Sign in with an accountOK:Collapse面板,Open这一家的Details(看Account和Model", "设Main model)
    LaunchedEffect(ui.signedInProvider) {
        val id = ui.signedInProvider ?: return@LaunchedEffect
        signInSheet = null
        if (picking == null && pickingFallbackSlot == null) {
            openProvider = id
            allModels = false
            showProviders = false
            providersFilter = null
        } else if (showProviders) {
            showProviders = false
            providersFilter = null
        }
        vm.signedInShown()
    }
    // ChatGPT Sign inOK照旧留在这一页(第一次会Speak明In use套餐额度),面板Collapse
    LaunchedEffect(ui.chatGptAccount?.signedIn, ui.chatGptSignIn) {
        if (signInSheet == SignInKind.ChatGpt && ui.chatGptAccount?.signedIn == true && ui.chatGptSignIn == ListState.Idle) signInSheet = null
    }

    val provider = openProvider?.let { id -> ui.providers.firstOrNull { it.id == id } }
    val role = picking
    // Directory里点了一家去哪:已经接了的开Details;有Chat预设的去填 Key 页(Directory留着,Back落回Directory);
    // 只有Voice的去VoiceAccount,只有Search的去Web search,只做Video的(可灵)去Video页
    val directoryActions = VendorDirectoryActions(
        pick = { v ->
            val connected = ui.providers.firstOrNull { com.wangzan101.vexia_zovex.settings.Vendors.of(it) == v }
            when {
                connected != null -> { openProvider = connected.id; allModels = false }
                v.presets.isNotEmpty() -> openKeyForm(v.presets, v.presets.first())
                v.voice != null -> onOpenVoiceCatalog?.invoke()
                v.search != null -> onOpenWebSearch?.invoke()
                else -> { VideoVendorRequest.pending.value = v.id; onOpenVideo?.invoke() }
            }
        },
        signIn = { accountsSheet = true },
        local = { openKeyForm(LOCAL_PRESETS, LOCAL_PRESETS.first()) },
        custom = { com.wangzan101.vexia_zovex.settings.ProviderPresets.custom.label.let { openKeyForm(listOf(it), it) } },
    )
    val actions = ModelSetupActions(
        selectPreset = vm::selectPreset, setKind = vm::setKind, setBaseUrl = vm::setBaseUrl, setAccountId = vm::setAccountId, setApiKey = vm::setApiKey,
        setModel = vm::setModel, setManual = vm::setManual, setName = vm::setName, setNickname = vm::setNickname,
        testAndSave = vm::testAndSave,
        saveUntested = vm::saveWithoutTest,
        openForm = vm::openForm, closeForm = vm::closeForm,
        // 从Providers页面进Details时留着 showProviders:Back落回Providers页面,不是Model页
        openProvider = {
            if (ui.formOpen) vm.closeForm()
            openProvider = it
            allModels = false
        }, pickRole = { picking = it },
        openDirectory = { providersFilter = it; showProviders = true },
        directory = directoryActions.takeIf { onboarding },
        pickFallback = { pickingFallbackRole = ModelRole.Main; pickingFallbackSlot = it },
        pickRoleFallback = { r, s -> pickingFallbackRole = r; pickingFallbackSlot = s },
        clearFallback = vm::clearFallback,
        moveFallback = vm::moveFallback,
        openProviders = { providersFilter = null; showProviders = true },
        openGroups = { groupsOpen = true },
        openFallbacks = { fallbacksOpen = true },
        next = onDone, openSpeech = onOpenSpeech,
        openVoice = onOpenVoice, openImage = onOpenImage, openVideo = onOpenVideo, openUsage = onOpenUsage,
        openVoiceCatalog = onOpenVoiceCatalog, openCallMode = onOpenCallMode,
        openDecision = { openDecision = true }, openSignIn = { signInSheet = it },
        openAdvanced = { advancedOpen = true }, openWebSearch = onOpenWebSearch,
        setReasoningEffort = vm::setReasoningEffort, setModelContext = vm::setModelContext,
    )
    // 内部子页:标识稳定(UseData不重演动画)", "带着层级(决定Swipe方向)
    // Providers页", "Details叠在Open它的那一页Up面,深一层
    val base: ModelSubPage = when {
        pickingFallbackSlot != null -> ModelSubPage.FallbackPick(pickingFallbackRole ?: ModelRole.Main, pickingFallbackSlot!!, fallbacksOpen)
        fallbacksOpen -> ModelSubPage.Fallbacks
        role != null -> ModelSubPage.RolePick(role)
        advancedOpen -> ModelSubPage.Advanced
        else -> ModelSubPage.Main
    }
    val under: ModelSubPage = if (showProviders) ModelSubPage.Providers(base.depth + 1) else base
    val origin: ModelSubPage = when {
        openDecision -> ModelSubPage.Decision
        groupEditing != null -> ModelSubPage.GroupEdit(groupEditing ?: " ")
        groupsOpen -> ModelSubPage.Groups
        provider != null && allModels -> ModelSubPage.AllModels(provider.id, under.depth + 2)
        provider != null -> ModelSubPage.Detail(provider.id, under.depth + 1)
        else -> under
    }
    // 「只给哪几个预设」跟着页面走:表单关Up时会清掉,滑出去的那一页照着自己的画完
    val subPage = if (ui.formOpen) ModelSubPage.AddProvider(origin.depth + 1, formOnly) else origin
    // Use页动画期间旧页还在渲染:Providers刚删掉时Details页也能从缓存里拿到Data画完退出
    var heldProviders by remember { mutableStateOf(ui.providers) }
    if (ui.providers.isNotEmpty()) heldProviders = ui.providers
    // 填 Key 页同理:Back时表单马UpClear,滑出的那几帧用关Up前Last的Look,不闪出别的表单
    var heldUi by remember { mutableStateOf(ui) }
    if (ui.formOpen) heldUi = ui
    // 子页的ScrollLocation等:Back到Up一层时原样Restore,退出的子页丢掉(规则见 PageStates)
    val pageStates = rememberPageStates()
    NavSlide(subPage, depth = { it.depth }, states = pageStates) { page ->
    when (page) {
        is ModelSubPage.AddProvider -> {
            val shown = if (ui.formOpen) ui else heldUi
            // 存OK看完结果再关:从Choose页/Up手流程进来的,Providers页也一起Collapse,回到原来那页
            val close = {
                if (ui.saved != null && showProviders && (onboarding || picking != null || pickingFallbackSlot != null)) {
                    showProviders = false
                    providersFilter = null
                }
                vm.closeForm()
            }
            BackHandler(onBack = close)
            // Title写这一家;Local models", "Custom endpoint用Directory里那一行的Name
            val presets = page.only ?: listOf(shown.form.preset)
            val vendor = com.wangzan101.vexia_zovex.settings.Vendors.byPreset(presets.first())
            val title = when {
                vendor != null -> vendor.name
                presets.all { AddForm.presetFor(it).selfHosted } -> stringResource(R.string.vendor_local)
                presets == listOf(com.wangzan101.vexia_zovex.settings.ProviderPresets.custom.label) -> stringResource(R.string.vendor_custom)
                else -> ModelsCopy.ADD_PROVIDER
            }
            Page(title, onBack = close) {
                VendorKeyForm(shown, actions, presets, vendor, VendorFormActions(
                    useCustomUrl = vm::useCustomUrl, testAndSave = { vm.testAndSave(stay = true) }, done = close,
                ))
            }
        }
        is ModelSubPage.Decision -> JevSettingsScreen(remember { DecisionSettings.get(context) }, onBack = { openDecision = false })
        is ModelSubPage.Detail, is ModelSubPage.AllModels -> {
            val pid = if (page is ModelSubPage.Detail) page.id else (page as ModelSubPage.AllModels).id
            val p = ui.providers.firstOrNull { it.id == pid } ?: heldProviders.firstOrNull { it.id == pid }
            if (p != null) {
                LaunchedEffect(p.id) { vm.ensureListed() }
                val accountKind = when {
                    p.kind == ProviderConfig.Kind.Xai -> SignInKind.Xai
                    p.signIn == ProviderStore.OPENROUTER_SIGN_IN -> SignInKind.OpenRouter
                    else -> null
                }
                val detailActions = ProviderDetailActions(
                    refresh = { vm.refresh(p.id) }, changeKey = { vm.changeKey(p.id, it) },
                    addKey = { vm.addProviderKey(p.id, it) },
                    removeKey = { vm.removeProviderKey(p.id, it) },
                    reactivateKeys = { vm.reactivateProviderKeys(p.id) },
                    remove = { vm.removeProvider(p.id); openProvider = null; allModels = false },
                    use = { r, model, done -> vm.useFromProvider(r, p.id, model, done) },
                    clearPick = vm::clearManualPick,
                    setVision = { model, sees -> vm.setModelVision(p.id, model, sees) },
                    setServiceTier = { model, tier -> vm.setModelServiceTier(p.id, model, tier) },
                    showAll = { allModels = true },
                    retestModel = { model -> vm.retestModel(p.id, model) },
                    voiceUsage = vm::providerVoiceUsage,
                    // ChatGPT 照旧直接去BrowserSign in;xAI", "OpenRouter 先OpenSpeak明面板
                    signIn = { if (accountKind != null) signInSheet = accountKind else vm.signInWithChatGpt() },
                    signOut = { if (accountKind != null) vm.signOutAccount(p.id) else vm.signOutChatGpt(p.id) },
                    manageUsage = {
                        openInBrowser(context, when (accountKind) {
                            SignInKind.Xai -> ModelsCopy.ACCOUNT_MANAGE_URL
                            SignInKind.OpenRouter -> OpenRouterAuth.KEYS_PAGE
                            else -> ChatGptAuth.USAGE_URL
                        })
                    },
                    useAsMain = { vm.useAsMain(p.id) },
                    rename = { vm.renameProvider(p.id, it) },
                    updateBaseUrl = { vm.updateBaseUrl(p.id, it) },
                    saveHeaders = { headers, done -> vm.saveProviderHeaders(p.id, headers, done) },
                )
                if (page is ModelSubPage.AllModels) {
                    BackHandler { allModels = false }
                    AllModelsContent(ui, p, detailActions, onBack = { allModels = false })
                } else {
                    BackHandler { openProvider = null }
                    ProviderDetailContent(ui, p, detailActions, onBack = { openProvider = null })
                }
            }
        }
        is ModelSubPage.Advanced -> {
            BackHandler { advancedOpen = false }
            Page(stringResource(R.string.models_advanced), onBack = { advancedOpen = false }) {
                AdvancedModelsContent(ui, actions)
            }
        }
        is ModelSubPage.Fallbacks -> {
            BackHandler { fallbacksOpen = false }
            Page(stringResource(R.string.models_fallbacks), onBack = { fallbacksOpen = false }) {
                for (r in ModelRole.entries) FallbackSection(ui, r, actions.pickRoleFallback, actions.clearFallback, actions.moveFallback)
                // Voice input", "Read aloudError时Use用的Model也放在这里(两个Roles页只管选哪个)
                (liveVoiceCatalog?.takeIf { it.legacyMigrationComplete } ?: ui.sttCatalog)?.let { voiceCatalog ->
                    val voiceVm = com.wangzan101.vexia_zovex.voice.ui.rememberVoiceCatalogViewModel(
                        remember { com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(context) },
                    )
                    com.wangzan101.vexia_zovex.voice.ui.VoiceFallbackSection(
                        com.wangzan101.vexia_zovex.voice.model.VoiceCapability.STT, voiceCatalog, ui.providers, voiceVm,
                    )
                    com.wangzan101.vexia_zovex.voice.ui.VoiceFallbackSection(
                        com.wangzan101.vexia_zovex.voice.model.VoiceCapability.TTS, voiceCatalog, ui.providers, voiceVm,
                    )
                }
            }
        }
        is ModelSubPage.Groups -> {
            BackHandler { groupsOpen = false }
            ModelGroupsScreen(
                ui, onBack = { groupsOpen = false },
                onNew = { groupEditing = " " },
                onEdit = { groupEditing = it },
            )
        }
        is ModelSubPage.GroupEdit -> {
            BackHandler { groupEditing = null }
            ModelGroupEditorScreen(
                ui, page.id.takeIf { it.isNotEmpty() },
                onBack = { groupEditing = null },
                onSave = { vm.saveGroup(it) },
                onDelete = { vm.deleteGroup(it) },
                ensureConfig = { p, m -> vm.ensureConfig(p, m) },
                onSetContext = vm::setModelContext,
            )
        }
        is ModelSubPage.Providers -> {
            val close = { showProviders = false; providersFilter = null }
            BackHandler(onBack = close)
            Page(ModelsCopy.PROVIDERS, onBack = close) {
                val added = AddedVendors(ui.providers, liveVoiceCatalog, remember(ui.providers) { searchSettings?.get() })
                VendorProvidersSection(ui, actions, added, directoryActions, providersFilter ?: VendorFilter.All)
            }
        }
        is ModelSubPage.FallbackPick -> {
            val role = page.role
            val slot = page.slot
            BackHandler { pickingFallbackSlot = null; pickingFallbackRole = null }
            LaunchedEffect(role, slot) { vm.ensureListed(); vm.clearManualPick() }
            RolePickerContent(
                ui, role,
                RolePickerActions(
                    pick = { pid, model ->
                        vm.pickFallback(role, slot, pid, model) {
                            pickingFallbackSlot = null
                            pickingFallbackRole = null
                        }
                    },
                    pickManual = { pid, model ->
                        vm.pickFallbackManual(role, slot, pid, model) {
                            pickingFallbackSlot = null
                            pickingFallbackRole = null
                        }
                    },
                    addProvider = { providersFilter = VendorFilter.Chat; showProviders = true },
                ),
                onBack = { pickingFallbackSlot = null; pickingFallbackRole = null },
                titleOverride = ModelsCopy.fallbackLabel(role, slot),
                hintOverride = " ",
                pickedOverride = { pid, model ->
                    ui.roles.fallbacks(role).getOrNull(slot)?.let { id -> ui.configs.firstOrNull { it.id == id } }
                        ?.let { it.providerId == pid && it.model == model } == true
                },
                exclude = { pid, model ->
                    val primaryCfg = ui.configs.firstOrNull { it.id == ui.roles.resolve(role) }
                    primaryCfg != null && primaryCfg.providerId == pid && primaryCfg.model == model
                },
                clearAction = { vm.clearFallback(role, slot); pickingFallbackSlot = null; pickingFallbackRole = null },
                clearSelected = ui.roles.fallbacks(role).getOrNull(slot) == null,
            )
        }
        is ModelSubPage.RolePick -> {
            val role = page.role
            BackHandler { picking = null }
            LaunchedEffect(role) { vm.ensureListed(); vm.clearManualPick() }
            RolePickerContent(
                ui, role,
                RolePickerActions(
                    pick = { pid, model -> vm.pick(role, pid, model) { picking = null } },
                    pickManual = { pid, model -> vm.pickManual(role, pid, model) { picking = null } },
                    choose = { vm.choose(role, it); picking = null },
                    chooseGroup = { vm.chooseGroup(role, it); picking = null },
                    manageGroups = { picking = null; groupsOpen = true },
                    addProvider = { providersFilter = VendorFilter.Chat; showProviders = true },
                ),
                onBack = { picking = null },
            )
        }
        is ModelSubPage.Main -> {
            if (ui.chatGptWelcome) ChatGptWelcome(vm::dismissChatGptWelcome)
            BackHandler(onBack = onBack)
            ModelSetupContent(ui, onboarding, actions, voiceChoice = voiceChoice, readAloudOn = voiceState?.enabled ?: false,
                liveVoiceCatalog = liveVoiceCatalog, onBack = onBack)
        }
    }
    }

    if (accountsSheet) AccountsSheet(
        ui, onOpen = { accountsSheet = false; signInSheet = it },
        openProvider = { accountsSheet = false; openProvider = it; allModels = false },
        dismiss = { accountsSheet = false },
    )
    signInSheet?.let { kind ->
        SignInSheet(
            ui, kind,
            SignInSheetActions(
                start = { k -> k.account?.let(vm::signInWithAccount) ?: vm.signInWithChatGpt() },
                cancel = { k -> if (k.account != null) vm.cancelAccountSignIn() else vm.cancelChatGptSignIn() },
                // Use an API key instead:去这一家自己的填 Key 页
                useApiKey = { k ->
                    signInSheet = null
                    k.keyPreset?.let { preset ->
                        openKeyForm(com.wangzan101.vexia_zovex.settings.Vendors.byPreset(preset)?.presets ?: listOf(preset), preset)
                    }
                },
                dismiss = {
                    signInSheet = null
                    // Error的原因看过了;还在Sign in的不打断
                    if (!ui.accountSignIn.running) vm.dismissAccountFailure()
                },
            ),
        )
    }
}

/** Local models的两个预设。 */
private val LOCAL_PRESETS = listOf("Ollama", "LM Studio")

/**
 * Model页内部的子页:标识用稳定Value(Providers id", "Roles", "槽位),Data变了不重演Use页动画;
 * [depth] 决定Swipe方向——主页 0,Providers列表和各Choose页 1,Details 1(主页直进)or 2(从Providers列表进),AllModel再深一层。
 */
private sealed class ModelSubPage(val depth: Int) {
    data object Main : ModelSubPage(0)
    /** 「Advanced settings」:Light model", "Thinking effort", "Context", "Backup models", "Model groups", "Decision model的入口。 */
    data object Advanced : ModelSubPage(1)
    data object Decision : ModelSubPage(2)
    /** 「Providers」页(含Down面摊开的「Add provider」Directory):比Open它的那一页深一层。 */
    data class Providers(val level: Int) : ModelSubPage(level)
    data object Groups : ModelSubPage(2)
    /** id 为空串表示New组。 */
    data class GroupEdit(val id: String) : ModelSubPage(3)
    data class AddProvider(val level: Int, val only: List<String>? = null) : ModelSubPage(level)
    data class Detail(val id: String, val level: Int) : ModelSubPage(level)
    data class AllModels(val id: String, val level: Int) : ModelSubPage(level)
    /** 「Backup models」:各Roles的Failover链。 */
    data object Fallbacks : ModelSubPage(2)
    data class FallbackPick(val role: ModelRole, val slot: Int, val fromFallbacks: Boolean = false) : ModelSubPage(if (fromFallbacks) 3 else 1)
    /** Light model从「Advanced settings」里选,比主页直进的两个Roles深一层。 */
    data class RolePick(val role: ModelRole) : ModelSubPage(if (role == ModelRole.Light) 2 else 1)
}

/** 主页面Up的All动作。 */
class ModelSetupActions(
    val selectPreset: (String) -> Unit = {},
    val setKind: (ProviderConfig.Kind) -> Unit = {},
    val setBaseUrl: (String) -> Unit = {},
    val setAccountId: (String) -> Unit = {},
    val setApiKey: (String) -> Unit = {},
    val setModel: (String) -> Unit = {},
    /** 「Enter a model name yourself」的开和收。 */
    val setManual: (Boolean) -> Unit = {},
    val setName: (String) -> Unit = {},
    /** Add时填的Account nickname(见 [com.wangzan101.vexia_zovex.settings.Provider.nickname])。 */
    val setNickname: (String) -> Unit = {},
    val testAndSave: () -> Unit = {},
    /** 不Test,直接Save(见 [ModelSetupViewModel.saveWithoutTest])。 */
    val saveUntested: () -> Unit = {},
    val openForm: () -> Unit = {},
    val closeForm: () -> Unit = {},
    val openProvider: (String) -> Unit = {},
    val pickRole: (ModelRole) -> Unit = {},
    val pickFallback: (Int) -> Unit = {},
    val pickRoleFallback: (ModelRole, Int) -> Unit = { _, _ -> },
    val clearFallback: (ModelRole, Int) -> Unit = { _, _ -> },
    val moveFallback: (ModelRole, Int, Int) -> Unit = { _, _, _ -> },
    /** Open「Providers」页(Connected的Providers + Add表单)。 */
    val openProviders: () -> Unit = {},
    /** Open「Add provider」Directory,按这一样筛OK。 */
    val openDirectory: (VendorFilter) -> Unit = {},
    /** Up手时No providers yet:Directory直接摊在页面Up,点一家的去向。Settings里None。 */
    val directory: VendorDirectoryActions? = null,
    /** Open「Speech to text」的Choose页;为 null 时不Show这张卡(Up手流程)。 */
    val openSpeech: (() -> Unit)? = null,
    /** Open「Voice model」Settings页;为 null 时不Show这张卡(Up手流程)。 */
    val openVoice: (() -> Unit)? = null,
    /** Open「Image model」Settings页;为 null 时不Show这张卡(Up手流程)。 */
    val openImage: (() -> Unit)? = null,
    /** Open「Video model」Settings页;为 null 时不Show这张卡(Up手流程)。 */
    val openVideo: (() -> Unit)? = null,
    /** Open「Backup models」子页(各Roles的Failover链)。 */
    val openFallbacks: () -> Unit = {},
    /** Open Token usage;为 null 时不Show入口(Up手流程)。 */
    val openUsage: (() -> Unit)? = null,
    /** Open统一Speech modelsDirectory;为 null 时不Show入口(Up手流程)。 */
    val openVoiceCatalog: (() -> Unit)? = null,
    /** Open「Voice call」Choose页;为 null 时不Show(Up手流程)。 */
    val openCallMode: (() -> Unit)? = null,
    /** Independent opt-in decision service; the three model roles remain unchanged. */
    val openDecision: (() -> Unit)? = null,
    val next: () -> Unit = {},
    /** Open一家AccountSign in的Speak明面板。 */
    val openSignIn: (SignInKind) -> Unit = {},
    /** OpenModel groups管理页;Up手流程不Show入口。 */
    val openGroups: () -> Unit = {},
    /** Open「Advanced settings」子页。 */
    val openAdvanced: () -> Unit = {},
    /** Open「Web search」;为 null 时不Show这一行(Up手流程)。 */
    val openWebSearch: (() -> Unit)? = null,
    val setReasoningEffort: (ModelRole, String?) -> Unit = { _, _ -> },
    val setModelContext: (String, ModelContextSettings) -> Boolean = { _, _ -> false },
)

/**
 * Don’t sendStatus的主页面,便于Test。Change动当场Worked(TestPass就存DownProviders,Roles选完就用),
 * 所以Settings里进来只有Back;Up手时底部留「Next」,键盘弹出时藏起来,把地方让给表单。
 */
@Composable
fun ModelSetupContent(
    ui: ModelSetupUi, onboarding: Boolean, actions: ModelSetupActions,
    voiceChoice: VoiceChoice? = null, readAloudOn: Boolean = false,
    liveVoiceCatalog: VoiceCatalogSnapshot? = null, onBack: () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    // 表单Collapse(TestPass存OK了,orCancel)后页面UpNone要Type的地方,顺手Collapse键盘
    val focus = LocalFocusManager.current
    LaunchedEffect(ui.showForm) { if (!ui.showForm) focus.clearFocus() }
    val onPick = actions.pickRole
    val scrollState = rememberSaveable(saver = androidx.compose.foundation.ScrollState.Saver) {
        androidx.compose.foundation.ScrollState(initial = 0)
    }
    PageBackground {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).windowInsetsPadding(WindowInsets.ime)) {
            TopBar(if (onboarding) ModelSetupCopy.TITLE else ModelsCopy.TITLE, VexiaZovexIcons.Back, onBack, stringResource(R.string.back))
            Column(Modifier.weight(1f).verticalScroll(scrollState).padding(horizontal = 16.dp)) {
                if (onboarding) {
                    PageIntro(ModelSetupCopy.LEAD)
                }
                // Up手时先连Providers再选Model;Settings里先看Roles
                if (onboarding) {
                    ProvidersSection(ui, actions)
                    // 还没Providers时Main model选不了:不放这张卡,页面只做「选一家」;连OK后紧跟在ProvidersDown面
                    if (ui.providers.isNotEmpty()) {
                        RolesSection(ui, onPick)
                        FooterNote(ModelSetupCopy.ONBOARDING_NOTE)
                    }
                } else {
                    // Providers入口的副Title:写Providers数,池里有多把 Key 时再带Up Key 数
                    val providerSubtitle = KeyPoolCopy.providersSubtitle(
                        ui.providers.size,
                        ui.providers.sumOf { p -> ui.providerKeyMap[p.id]?.size ?: 0 },
                    )
                    // Providers和 Token usage放一张卡;Providers数写在Right边
                    GroupCard {
                        ListRow(VexiaZovexIcons.Key, ModelsCopy.PROVIDERS, first = true, onClick = actions.openProviders) {
                            RowValue(providerSubtitle)
                            RowChevron()
                        }
                        actions.openUsage?.let { openUsage ->
                            ListRow(VexiaZovexIcons.Chart, UsageCopy.TITLE, onClick = openUsage) { RowChevron() }
                        }
                    }
                    // 存DownProviders", "Recommended的Model没试Pass时的Speak明和「Choose main model」(Up手时在Providers一组Down面)
                    ProbeNote(ui, actions)
                    // 迁移到VoiceDirectory后,三种Roles和SourceAccount收成一组「Voice」;迁移前仍是旧的分散入口
                    // Settings页的 vm Don’t sendVoice控制器,迁移与否直接看Directory本身
                    val voiceCatalog = liveVoiceCatalog?.takeIf { it.legacyMigrationComplete } ?: ui.sttCatalog
                    val hubOpen = voiceCatalog != null && actions.openSpeech != null && actions.openVoice != null &&
                        actions.openCallMode != null && actions.openVoiceCatalog != null
                    if (voiceCatalog != null && hubOpen) {
                        RolesSection(ui, onPick)
                        GenerateSection(actions.openImage, actions.openVideo)
                        VoiceHubSection(
                            voiceCatalog, ui.providers, readAloudOn,
                            onStt = actions.openSpeech!!, onTts = actions.openVoice!!,
                            onCallMode = actions.openCallMode!!,
                        )
                    } else {
                        RolesSection(ui, onPick, actions.openVoice, voiceChoice)
                        SpeechSection(ui, actions.openSpeech)
                        GenerateSection(actions.openImage, actions.openVideo)
                        VoiceCatalogSection(actions.openVoiceCatalog)
                    }
                    WebSearchSection(actions.openWebSearch)
                    // 不设也能Works用的调法(Light model", "Thinking effort", "Context", "Backup models", "Model groups", "Decision model)收在一页里
                    GroupCard {
                        ListRow(VexiaZovexIcons.Sliders, stringResource(R.string.models_advanced), stringResource(R.string.models_advanced_sub),
                            first = true, onClick = actions.openAdvanced, modifier = Modifier.testTag("models-advanced")) { RowChevron() }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            // 看键盘实际占的High度;isImeVisible 在系统第一次Report前Default是 true,会把按钮误藏
            if (onboarding && WindowInsets.ime.getBottom(LocalDensity.current) == 0) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) {
                    ProgressDots(Onboarding.DOTS, Onboarding.dot(OnboardingStep.Model), Modifier.padding(bottom = 14.dp))
                    VexiaZovexButton(ModelSetupCopy.NEXT, actions.next, Modifier.fillMaxWidth().testTag("setup-next"), enabled = ui.canNext)
                    // None Key", "不ThinkSign in也能先进 App:和「Next」一样往后走,和Phone control那一步的「Not now」一个Look
                    VexiaZovexButton(
                        stringResource(R.string.phone_later), actions.next, Modifier.fillMaxWidth().testTag("setup-later"),
                        kind = ButtonKind.Text, size = ButtonSize.Medium,
                    )
                }
            }
        }
    }
}

/** Set up a model页(Up手时)和Add provider表单的Text(纯函数,便于Test)。Roles的Speak法在 [ModelsCopy]。 */
object ModelSetupCopy {
    val TITLE: String get() = tr(R.string.model_setup_title)
    val LEAD: String get() = tr(R.string.model_setup_lead)
    val ONBOARDING_NOTE: String get() = tr(R.string.model_setup_onboarding_note)
    val CANCEL: String get() = tr(R.string.cancel)
    val KIND: String get() = tr(R.string.model_kind)
    val BASE_URL: String get() = tr(R.string.model_base_url)
    val NAME: String get() = tr(R.string.model_provider_name)
    val NAME_HINT: String get() = tr(R.string.model_provider_name_hint)
    const val API_KEY = "API key"
    val KEY_OPTIONAL: String get() = tr(R.string.model_key_optional)
    /** 填 Key 的LargeInput框:可以一次贴多把,逗号orUse行分开,Automatic轮Use。 */
    val KEY_POOL_HINT: String get() = tr(R.string.model_key_pool_hint)
    val KEY_INVISIBLE_REMOVED: String get() = tr(R.string.model_key_invisible_removed)
    val KEY_ILLEGAL: String get() = tr(R.string.model_key_illegal_chars)
    val KEY_WEBSITE: String get() = tr(R.string.model_key_website)
    val TEST_AND_SAVE: String get() = tr(R.string.model_test_save)
    val TESTING: String get() = tr(R.string.model_testing)
    val PICK_MAIN: String get() = tr(R.string.model_pick_main)
    val SELF_HOSTED_NOTE: String get() = tr(R.string.model_self_hosted_note)
    val MODEL_NAME: String get() = tr(R.string.model_manual_name)
    val MANUAL_ON: String get() = tr(R.string.model_manual_on)
    val MANUAL_OFF: String get() = tr(R.string.model_manual_off)
    val SAVE_UNTESTED: String get() = tr(R.string.model_save_untested)
    val SAVE_UNTESTED_TITLE: String get() = tr(R.string.model_save_untested_title)
    val SAVE_UNTESTED_BODY: String get() = tr(R.string.model_save_untested_body)
    val SAVE_UNTESTED_CONFIRM: String get() = tr(R.string.model_save_untested_confirm)

    /** Typed inModel name时举的例子,按API type类型(各家Model name的Look不同)。 */
    fun modelExample(kind: ProviderConfig.Kind): String = tr(
        when (kind) {
            ProviderConfig.Kind.Gemini -> R.string.model_example_gemini
            ProviderConfig.Kind.Anthropic -> R.string.model_example_anthropic
            ProviderConfig.Kind.OpenAiResponses, ProviderConfig.Kind.ChatGpt -> R.string.model_example_openai
            ProviderConfig.Kind.Xai -> R.string.model_example_grok
            ProviderConfig.Kind.OpenAiCompat -> R.string.model_example_compat
        },
    )

    /** Custom URL是某家官方Address时的建议;API type类型和那家对不Up时补一句。 */
    fun presetSuggestion(f: AddForm): String {
        val preset = f.suggestedPreset ?: return " "
        val match = tr(R.string.model_preset_match, preset.label)
        return if (!f.presetKindMismatch) match
        else match + tr(R.string.sentence_sep) + tr(R.string.model_preset_kind_mismatch, preset.label, ModelsCopy.kindLabel(preset.kind), ModelsCopy.kindLabel(f.kind))
    }

    fun usePreset(label: String) = tr(R.string.model_use_preset, label)
    val NEXT: String get() = tr(R.string.next)

    fun failed(reason: String) = tr(R.string.model_failed, reason)

    /** Model的Capabilities标签:(Text, 是否Accent color)。API type没给", "User也没Speak", "按预设推断的标「未确认」。只作参考,不拦Choose。 */
    fun tags(o: ModelOption, forVision: Boolean = false): List<Pair<String, Boolean>> = buildList {
        val caps = o.capabilities
        val visionKnown = o.visionKnown || o.visionByUser != null
        if (o.typed) add(tr(R.string.cap_typed) to false)
        if (forVision) {
            add((if (visionKnown) tr(R.string.cap_vision) else tr(R.string.cap_vision_unconfirmed)) to false)
        } else {
            when {
                !caps.toolCalls -> add(tr(R.string.cap_no_tools) to false)
                o.toolCallsKnown -> add(tr(R.string.cap_tools) to true)
                else -> add(tr(R.string.cap_tools_unconfirmed) to false)
            }
            if (caps.vision && visionKnown) add(tr(R.string.cap_vision) to false)
        }
        if (caps.reasoning) add(tr(R.string.cap_reasoning) to false)
        if (o.contextKnown) add(ModelOptions.contextLabel(caps.contextTokens) to false)
    }
}

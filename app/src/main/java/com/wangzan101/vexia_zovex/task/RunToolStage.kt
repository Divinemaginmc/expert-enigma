package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.core.screen.uistate.IdleScroll
import com.wangzan101.vexia_zovex.core.screen.uistate.PlacePace
import kotlin.random.Random
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import com.wangzan101.vexia_zovex.cap.sandbox.GrantedFolderFiles
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.phone.setup.RootShell
import com.wangzan101.vexia_zovex.cap.root.RootCommands
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.core.agent.AgentLoop
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.channel.AndroidChannelOwnerPort
import com.wangzan101.vexia_zovex.core.run.ChildAgentRunner
import com.wangzan101.vexia_zovex.core.screen.vision.VisionService
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.media.BitmapImageOps
import com.wangzan101.vexia_zovex.cap.web.LazyWebPort
import com.wangzan101.vexia_zovex.cap.web.WebStack
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import com.wangzan101.vexia_zovex.core.assembly.toolDispatcher
import com.wangzan101.vexia_zovex.core.assembly.pagePacing
import com.wangzan101.vexia_zovex.core.cap.web.WEB

private const val DEVICE_FILES_CAPABILITY = "device_files"

/** 与核心 TaskTools.phoneFiles 相同的条件:只有机主主任务能拿到DeviceFiles,子任务", "群聊", "MCP", "Read only运行都不给。 */
internal fun allowsDeviceFiles(runSpec: RunSpec): Boolean {
    val capabilities = runSpec.capabilities
    return runSpec.provenance.ownerTask && runSpec.provenance.origin != RunOrigin.Child &&
        !runSpec.readOnly &&
        (capabilities == null || DEVICE_FILES_CAPABILITY in capabilities)
}

internal fun allowsFolderGrants(status: SandboxStatus, runSpec: RunSpec) =
    status !is SandboxStatus.Unsupported && allowsDeviceFiles(runSpec)

// 运行装配:Tools分发器
internal suspend fun TaskRun.assembleTools(a: RunAssembly, m: RunModels, ph: RunPhone, mem: RunMemory, rec: RunRecord, pr: RunPrompt, web: LazyWebPort?): RunTools {
    var webStack by a::webStack
    var dispatcher by a::dispatcher
    val resources = a.resources
    val side = a.side
    val model = m.model
    val vision = m.vision
    val visionFallbacks = m.visionFallbacks
    val appAccess = ph.appAccess
    val metrics = ph.metrics
    val pace = ph.pace
    val accessedPhone = ph.accessedPhone
    val speed = mem.speed
    val memory = mem.memory
    val taskMemory = mem.taskMemory
    val utterances = mem.utterances
    val catalog = mem.catalog
    val sink = rec.sink
    val userScreens = pr.userScreens
    val basePrompt = pr.basePrompt
    val personaLabel = pr.personaLabel
    val runSpec = pr.runSpec
    // 外部 MCP server 只在主任务接;子任务/条件检查/评测不接,避免绕过父任务审批", "影响评测可复现
    if (!conditionCheck && !guest) {
        // 连Up的当场归 resources:收尾(含Cancel", "Error", "连到一半被停)关作用域时一起关,stdio server 的进程和Sandbox租约跟着放掉
        mcpConnections = (service.application as VexiaZovexApp).mcpServers.connectionsFor(
            resources,
            com.wangzan101.vexia_zovex.mcp.ConversationMcpResultStore(SandboxDirs(service), workspaceKey),
            workspaceKey.wire,
        )
        // Connection failed", "超过总时限没连Up的只在任务卡片UpNotes一句,不打断任务;Details在Settings页的健康Status里
        mcpConnections?.failures?.takeIf { it.isNotEmpty() }?.let { failures ->
            val store = (service.application as VexiaZovexApp).mcpServers
            val names = store.servers.value.associate { it.id to it.name }
            (runState._state.value as? TaskState.Running)?.let {
                publish(it.copy(note = tr(R.string.mcp_servers_run_failed, failures.joinToString(", ") { f -> names[f.first] ?: f.first })))
            }
        }
    }
    // 各Source能拿到哪些Capabilities统一查 OriginCapabilities;Down面只再叠加本次运行的条件
    val allowed = OriginCapabilities.of(provenance)
    // 询问 / 自主:From a computer的", "Conversations里有Notifications提醒(别人写的字)的任务不管开关,照样先问;
    // 评测给了AutomaticAnswer确认的,是在测确认关卡,也按询问跑
    val evalAsks = env.evalHooks.autoDecideConfirmation != null
    val runApproval = (service.application as VexiaZovexApp).approvalControl.start(alwaysAsk = allowed.alwaysAsk || noticeTainted || evalAsks)
        .also { a.approval = it }
    // Plugins:Environment variables", "Tools规格", "Notes词钩子共用同一个Script入口
    val pluginRunner = com.wangzan101.vexia_zovex.plugin.PluginScriptRunner(
        envProvider = { com.wangzan101.vexia_zovex.settings.EnvVarStore.get(service).all() })
    val pluginTools = (service.application as VexiaZovexApp).plugins.toolSpecs()
    val promptHook = com.wangzan101.vexia_zovex.plugin.PluginPromptHook(
        (service.application as VexiaZovexApp).plugins, pluginRunner, { model.name },
        { com.wangzan101.vexia_zovex.settings.EnvVarStore.get(service).all() })
    // Mini apps(设计稿 §10.1):不是条件检查就装Up;存OK", "写进去之后Conversations里画卡片(run::addMiniApp)。
    // 子任务也拿这一份:它的 RunSpec Read only,只剩 miniapp_open", "miniapp_query,范围跟着父任务。取不到就当None,不挡任务
    val miniApps = runCatching {
        val apps = com.wangzan101.vexia_zovex.miniapp.MiniApps
        if (apps.toolsWanted(conditionCheck)) apps.get(service).taskPort(this::addMiniApp) else null
    }.onFailure { VexiaZovexLog.w(TaskRun.TAG, "mini apps unavailable for this task", it) }.getOrNull()
    val searchSettings = com.wangzan101.vexia_zovex.settings.WebSearchSettings.get(service)
    // Vision model主任务和子代理共用一份:子代理也Can see images,发给Model的图也按同一编码
    val visionService = vision?.let {
        VisionService(it, BitmapImageOps, fallbacks = visionFallbacks, onModelSwitch = { from, to, _ ->
            sink.event(RunEvent.State(System.currentTimeMillis(), "vision_fallback", "${from.name} -> ${to.name}"))
        })
    }
    // 子代理(spawn_agent):机主自己的任务(PhoneUp", "私聊渠道", "Scheduled)和From a computer的任务(MCP)都给;子任务和主任务同一套确认,MCP 里Pay照样先问。
    // 子任务和主任务一样能点", "能滑", "能填:一次只派一个时共用主任务的Phone屏(主任务这时在等它),并排派的各开一个WebTabs
    val childRunner = if (allowed.childAgents && web != null) ChildAgentRunner(
        create = { childSpec, childResources ->
            val childWeb = if (childSpec.parallelChild) {
                WebStack.childPort(service, childSpec.id.value, metrics.widthPixels, metrics.heightPixels,
                    metrics.densityDpi, childResources, env.evalHooks.webAssetLoaders)
            } else web
            val childTools = toolDispatcher(accessedPhone, model.capabilities.vision,
                web = childWeb, webPacing = { pace.pagePacing() }, webPlacePace = { PlacePace.of(catalog.sitePace(it)) },
                webIdleScroll = { IdleScroll(Random.Default) },
                appPacing = { pace.appPacing() }, appTempo = { pace.of(it).tempo }, appCapped = { pace.capped(it) }, appIdleScroll = { IdleScroll(Random.Default) },
                vision = visionService, imageOps = BitmapImageOps,
                sandbox = sandbox, workspace = { workspaceKey.wire }, runSpec = childSpec,
                conversationId = conversationId, inlineScreen = speed.inlineScreen,
                stableRefs = speed.inlineScreen, deepLinks = speed.deepLinks,
                adaptiveVision = speed.adaptiveVision,
                // 子代理也能搜", "能不开BrowserRead web page:并行查资料时不必都退回Browser
                webSearch = searchSettings.service(), webFetch = searchSettings.fetch(),
                miniapps = miniApps)
            childTools.manualControl = manualControl
            AgentLoop(model, childTools, basePrompt, maxSteps = childSpec.stepBudget ?: AgentLoop.UNLIMITED_STEPS,
                // 子任务跟着询问 / 自主;询问时它也过关卡,子任务里花钱的一步一律不做
                confirmations = runApproval.gate(), approvals = runApproval, autonomous = runApproval.startedAutonomous,
                promptTransform = { promptHook.transform(it) },
                // 子任务也ActionsPhone(一次只派一个时,见 SpawnAgent):和主任务同一道每步关卡,也不碰 Vexia Zovex 自己的界面
                gate = gate?.let { g -> stepGate(ph, g) { childTools.surface } } ?: {}, selfPackage = service.packageName,
                reviewFinalAnswer = false, flags = speed, outwardPacing = pace.outwardPacing(), personaLabel = personaLabel)
        },
        store = (service.application as VexiaZovexApp).childRuns,
        ownerAlive = { job?.isActive == true },
    ).also { children = it } else null
    // 自身Port:只给PhoneUp的 UI 主任务;子任务", "条件检查", "Scheduled", "渠道", "MCP 都None。
    // StatusRead onlyTools一直给;Actions类Tools等UserOpen「Allow Vexia Zovex Actions自己的界面」。
    val selfPort = if (allowed.selfPort && !conditionCheck) {
        (service.application as? VexiaZovexApp)?.let { app -> com.wangzan101.vexia_zovex.self.AndroidSelfPort(app, conversationId, key) }
    } else null
    val deviceImports = if (allowed.deviceImports && !runSpec.readOnly) {
        DeviceWorkspaceImports(SandboxDirs(service), sandbox::freeBytes, DeviceImportStore.get(service),
            resolveWorkspace = { workspaceKey }, conversationIdFor = { conversationId })
    } else null
    val folders = if (allowsFolderGrants(sandbox.status(), runSpec)) sandbox.folderFiles as? GrantedFolderFiles else null
    // Photos里找到的FilesCopy进Workspace:读媒体同一项Permissions,Scheduled", "渠道任务也能用
    val mediaImports = deviceImports ?: if (!runSpec.readOnly) {
        DeviceWorkspaceImports(SandboxDirs(service), sandbox::freeBytes, DeviceImportStore.get(service),
            resolveWorkspace = { workspaceKey }, conversationIdFor = { conversationId })
    } else null
    val tools = toolDispatcher(accessedPhone, model.capabilities.vision, catalog, recordFrames = true,
        vision = visionService,
        phoneData = (service.application as VexiaZovexApp).phoneData.takeIf { !conditionCheck },
        mediaImporter = mediaImports?.takeIf { !conditionCheck }?.let { imports ->
            val phoneData = (service.application as VexiaZovexApp).phoneData
            com.wangzan101.vexia_zovex.core.cap.phonedata.MediaImporter { id, workspace ->
                val (uri, name) = phoneData.mediaSource(id)
                imports.fromMedia(uri.toString(), name, workspace) {
                    service.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(id)
                }
            }
        },
        phoneCalls = (service.application as VexiaZovexApp).callPort.takeIf {
            !conditionCheck && (service.application as VexiaZovexApp).calls.settings.state.value.enabled
        },
        // settings_list", "settings_set 一直给;能Change的只有 SelfConfigImpl 列出的几项可逆Preferences
        selfConfig = com.wangzan101.vexia_zovex.settings.SelfConfigImpl(FeatureFlags.get(service)),
        stableRefs = speed.inlineScreen, inlineScreen = speed.inlineScreen,
        adaptiveVision = speed.adaptiveVision,
        deepLinks = speed.deepLinks, memory = memory, profile = if (memory != null) memoryRuntime.profile() else null,
        taskMemory = taskMemory,
        utterances = utterances, conversationId = conversationId,
        web = web,
        // 同一个网站一页一页看:Operating pace选了慢一些的档位时Use页前补足停留;「Fast」只等页面加载完
        webPacing = { pace.pagePacing() },
        // 停留时Human-like一样把页面轻轻滚几Down
        webIdleScroll = { IdleScroll(Random.Default) },
        // 在 App 里一步一步Actions:动作之间停一会儿,限制浏览Fast慢的 App 停得更久", "屏数有Up限
        // (全局档位 + Settings里的按Apply覆盖)
        appPacing = { pace.appPacing() },
        appTempo = { pace.of(it).tempo },
        appCapped = { pace.capped(it) },
        appIdleScroll = { IdleScroll(Random.Default) },
        // Up传只认CurrentWorkspace里的普通Files(与Sandbox同一套路径规则);SkillsDirectory", "Workspace外一律越界
        workspacePath = web?.let { { p: String -> sandbox.uploadCheck(workspaceKey, p) } },
        // 同ProjectConversations共用 p:<projectId>,其余按Conversations隔离
        sandbox = sandbox, workspace = { workspaceKey.wire },
        deviceFiles = deviceImports?.takeIf { allowsDeviceFiles(runSpec) }?.let { imports ->
            AndroidDeviceFiles(phoneServices.hub, com.wangzan101.vexia_zovex.settings.DeviceDirectoryStore.get(service), imports, folders)
        },
        audio = audioPort,
        image = imagePort,
        // 存Photos由User在Conversations里Speak，不另外确认；张数内部固定
        imageSaveEnabled = true,
        imageAskBeforeSave = false,
        imageMaxPerTask = com.wangzan101.vexia_zovex.settings.ImageSettingsState.MAX_PER_TASK,
        video = videoPort,
        videoGeneration = videoGenerationPort,
        // 时长", "比例", "清晰度由Model每次按User的话传;这里只是没Speak时的兜底
        videoMaxPerTask = com.wangzan101.vexia_zovex.settings.VideoSettingsState.MAX_PER_TASK,
        videoDurationSec = com.wangzan101.vexia_zovex.settings.VideoSettingsState.DEFAULT_DURATION_SEC,
        videoAspect = com.wangzan101.vexia_zovex.settings.VideoSettingsState.DEFAULT_ASPECT,
        videoResolution = com.wangzan101.vexia_zovex.settings.VideoSettingsState.DEFAULT_RESOLUTION,
        transcribeProvider = ::transcribePort,
        // 存Audio和存Images一样:User在Conversations里叫存就存,不另外确认
        audioSaveEnabled = true,
        audioAskBeforeSave = false,
        audioSpeakTool = audioSettings.state.value.speakTool,
        onSandboxCommand = { phoneRuntime.sandboxNote(StatusCopy.sandboxCommand(it, phoneRuntime.sandboxOnline())) },
        onSandboxProgress = { phoneRuntime.sandboxNote(StatusCopy.sandboxProgress(it, phoneRuntime.sandboxOnline())) },
        onSandboxPreparing = { phoneRuntime.sandboxNote(StatusCopy.RUNTIME_PREPARING) },
        onSandboxScript = { phoneRuntime.sandboxNote(StatusCopy.sandboxScript(phoneRuntime.sandboxOnline())) },
        imageOps = BitmapImageOps, runSpec = runSpec,
        userScreens = userScreens,
        // Scheduled计划:PhoneUp和Messaging channels里都能建;渠道里建的Remember渠道,到点结果发回那里
        scheduleTrigger = when {
            !allowed.schedule -> null
            provenance.origin != RunOrigin.Channel -> { trigger -> TriggerRuntime.schedule(service, trigger) }
            else -> channelPeer?.let { peer -> { trigger -> TriggerRuntime.schedule(service, trigger.copy(channelPeer = peer)) } }
        },
        scheduleAdmin = if (allowed.scheduleAdmin) LocalScheduleAdmin(service) else null,
        childHost = childRunner,
        // User要求时写DownorChange写个人Skills(和自学收Down的放在同一处,Settings里立刻能看到)
        personalSkills = memoryRuntime.skills(),
        // User在Conversations里给链接时Import别人的Skills(进Unknown)
        skillFetch = com.wangzan101.vexia_zovex.skills.SkillSources.fetch,
        // 这个Conversations之前几轮的Run records(Read only;history_read 只认 runSpec 里这个Conversations的轮次)
        runRecords = (service.application as VexiaZovexApp).runRecords.reader(),
        // 这两天的Notifications原文和存着的各天", "各周", "各月的归纳(主动Capabilities攒Down的):给机主自己的任务;主动Capabilities没开时不去碰它
        notices = if (allowed.notices && !conditionCheck && FeatureFlags.get(service).proactive()) {
            (service.application as VexiaZovexApp).proactive.noticeSource()
        } else null,
        // 机主结果推送:机主绑了渠道就给机主自己的任务,发不发由Model按User的话定;绑定Fast照", "复查与同文幂等都在Send器一侧
        channelOwner = if (allowed.channelOwner && !conditionCheck) {
            AndroidChannelOwnerPort(service.application as VexiaZovexApp, key).takeIf { it.channels().isNotEmpty() }
        } else null,
        mcpServers = mcpEndpoints(),
        // 仅User明确Configuring并启Time taken提供通用Search;否则Resume用BrowserSearch。
        webSearch = searchSettings.service(),
        // 不开BrowserRead web page:一直给(直接取);Web search选了 Ollama 时先经 Ollama 取
        webFetch = searchSettings.fetch(),
        // 已 root 的PhoneUpUserOpen了「Allow Vexia Zovex 执行 Root command」才登记 root Tools(子任务", "条件检查不给)
        root = phoneServices.shellManager.root.takeIf { !conditionCheck && it.commandsAllowed() }
            ?.let { r -> RootCommands(RootShell::su, r::commandsAllowed) { a -> if (a == null) r.suGone() else r.commandsDenied(a) } },
        // 看/Actions Vexia Zovex 自己:有自身Port(Phone UI 主任务)就都给
        self = selfPort,
        selfOperate = selfPort,
        pluginTools = pluginTools, pluginScriptRunner = pluginRunner,
        pluginArgsDir = java.io.File(service.cacheDir, "plugin-args"),
        miniapps = miniApps,
        // Settings里Sign in了 ChatGPT Skydive", "This phone开得了 WebRTC 才给(条件检查", "子任务不给)
        skydive = skydivePort(conditionCheck || provenance.origin == RunOrigin.Child))
    dispatcher = tools
    tools.manualControl = manualControl
    manualTargetNow = target@{
        if (stopPressed || job?.isActive != true || takeover?.handedOver == true) return@target null
        val frame = runState._frames.value ?: return@target null
        if (dispatcher?.surface == WEB) {
            val stack = webStack ?: return@target null
            val tab = stack.pool.current(key) ?: return@target null
            if (!runState._webOpen.value || stack.handedOver || stack.onBorrowedTab) return@target null
            TaskRun.ManualTarget(stack.screen, "web:${tab.id}", frame.width, frame.height, stack.host.width, stack.host.height)
        } else {
            val p = phone ?: return@target null
            val display = p.display.current ?: return@target null
            if (runState._webOpen.value || !a.previewAllowed()) return@target null
            TaskRun.ManualTarget(accessedPhone, "phone:${display.displayId}", frame.width, frame.height, display.width, display.height)
        }
    }
    side.launch { manualControl.state.collect { loop?.state?.value?.let(::publish) } }
    return RunTools(runApproval, promptHook, tools)
}

/** 这个任务的 Skydive 入口:Sign in了且PhoneSupported才有。 */
private fun TaskRun.skydivePort(excluded: Boolean): com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydivePort? {
    if (excluded) return null
    val store = com.wangzan101.vexia_zovex.settings.SkydiveAccountStore.get(service)
    if (store.account.value == null || !com.wangzan101.vexia_zovex.cap.phone.skydive.AndroidSkydivePort.supported(service)) return null
    return com.wangzan101.vexia_zovex.cap.phone.skydive.AndroidSkydivePort(
        service, com.wangzan101.vexia_zovex.settings.ProviderStore.shortHttp,
        display = { phone?.display?.current },
        credentials = { fresh -> store.tokens.get(fresh) },
    )
}

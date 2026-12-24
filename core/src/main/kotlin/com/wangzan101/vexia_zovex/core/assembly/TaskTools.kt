package com.wangzan101.vexia_zovex.core.assembly

import com.wangzan101.vexia_zovex.core.agent.CoreSections
import com.wangzan101.vexia_zovex.core.agent.DO_STEPS_TOOL
import com.wangzan101.vexia_zovex.core.cap.phone.AppPacing
import com.wangzan101.vexia_zovex.core.cap.phone.AppTempo
import com.wangzan101.vexia_zovex.core.cap.phone.PHONE
import com.wangzan101.vexia_zovex.core.cap.phone.PhoneCapability
import com.wangzan101.vexia_zovex.core.cap.root.RootCapability
import com.wangzan101.vexia_zovex.core.cap.root.RootGroup
import com.wangzan101.vexia_zovex.core.cap.root.RootPort
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxCapability
import com.wangzan101.vexia_zovex.core.cap.sandbox.SANDBOX
import com.wangzan101.vexia_zovex.core.cap.sandbox.SANDBOX_BUDGET_MS
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxGroup
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxPort
import com.wangzan101.vexia_zovex.core.cap.devicefiles.DEVICE_FILES
import com.wangzan101.vexia_zovex.core.cap.devicefiles.DeviceFilesCapability
import com.wangzan101.vexia_zovex.core.cap.devicefiles.DeviceFilesGroup
import com.wangzan101.vexia_zovex.core.cap.web.WEB
import com.wangzan101.vexia_zovex.core.cap.web.WebCapability
import com.wangzan101.vexia_zovex.core.cap.web.WebGroup
import com.wangzan101.vexia_zovex.core.cap.web.WebPort
import com.wangzan101.vexia_zovex.core.screen.uistate.IdleScroll
import com.wangzan101.vexia_zovex.core.cap.web.PagePacing
import com.wangzan101.vexia_zovex.core.screen.uistate.PlacePace
import com.wangzan101.vexia_zovex.core.cap.mcp.McpConnection
import com.wangzan101.vexia_zovex.core.tool.PluginCapability
import com.wangzan101.vexia_zovex.core.tool.PluginScriptTool
import com.wangzan101.vexia_zovex.core.tool.PluginToolSpec
import com.wangzan101.vexia_zovex.core.tool.ScriptRunner
import com.wangzan101.vexia_zovex.core.general.GeneralGroup
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.core.run.record.RunRecords
import com.wangzan101.vexia_zovex.core.learn.memory.ProfileStore
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkills
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.LegacyNames
import com.wangzan101.vexia_zovex.core.tool.ToolConfig
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.tool.ToolIndex
import com.wangzan101.vexia_zovex.core.screen.vision.ImageOps
import com.wangzan101.vexia_zovex.core.screen.vision.VisionService
import com.wangzan101.vexia_zovex.core.workspace.WorkspacePathCheck
import com.wangzan101.vexia_zovex.core.run.RunId
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.trigger.Scheduled
import com.wangzan101.vexia_zovex.core.trigger.TriggerDefinition
import com.wangzan101.vexia_zovex.core.trigger.ScheduleAdmin
import com.wangzan101.vexia_zovex.core.run.ChildRunHost
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenSource
import java.io.File

/**
 * 一个任务的Tools:装UpPhone", "Web", "Sandbox三种Capabilities和核心Tools。这是唯一同时认识几种Capabilities的地方。
 * 没给Port的Capabilities照样装Up(Tools都不提供),按Name查声明时它们的Tools也查得到。Root command例外:没给Port就整个不装。
 */
fun toolDispatcher(
    screen: ScreenPort,
    visionEnabled: Boolean = false,
    /** Read only的知识与SkillsDirectory;为空时不提供 knowledge_search / knowledge_read / skill_search / skill_read。 */
    skills: GuideCatalog? = null,
    /** Reading the screen时另截一张画面给Run records(看不了图的Model也留画面)。 */
    recordFrames: Boolean = false,
    /** Vision model;为空(Settings里NoneCan see images的Model)时不提供视觉类Tools。 */
    vision: VisionService? = null,
    /** Built-in browser;为空时不提供任何WebTools,只有Phone界面。 */
    web: WebPort? = null,
    /** WebUp传的Workspace路径检查(规范化", "符号链接解析由 app 侧做)。 */
    workspacePath: ((String) -> WorkspacePathCheck)? = null,
    /** Web一页一页看的节奏(Use页前补足停留,见 [PagePacing]);Default不等。 */
    webPacing: () -> PagePacing = { PagePacing.Off },
    /** 网站对浏览Fast慢的要求(按主机名);Default按 [skills] 里站点知识的 pace。 */
    webPlacePace: (String) -> PlacePace = { host -> PlacePace.of(skills?.sitePace(host)) },
    /** Web停留时轻轻滚几Down页面(见 [IdleScroll]);Default不滚。 */
    webIdleScroll: () -> IdleScroll? = { null },
    /** 在 App 里一步一步Actions的节奏(Change动屏幕的动作之前补足停留,见 [AppPacing]);Default不等。 */
    appPacing: () -> AppPacing = { AppPacing.Off },
    /** App 的实际Operating pace(按Package名,见 [AppTempo]);Default按 [skills] 里 App 知识的 pace。 */
    appTempo: (String) -> AppTempo = { pkg -> AppTempo.of(skills?.appPace(pkg)) },
    /** 哪些 App 限制浏览Fast慢(按Package名,计屏数", "受Up限);Default同 [appTempo] 取 App 知识里标 careful 的。 */
    appCapped: (String) -> Boolean = { pkg -> PlacePace.of(skills?.appPace(pkg)) == PlacePace.CAREFUL },
    /** App 里New的一屏Up的停留时轻轻滚几Down(见 [IdleScroll]);Default不滚。 */
    appIdleScroll: () -> IdleScroll? = { null },
    /** 跨Reading the screen的稳定编号:Reading the screen给Model编号和 s<N>,动作前翻译回Port编号。 */
    stableRefs: Boolean = false,
    /** 写ActionsOK后等界面稳定再读一屏,把与Up一屏的差异放进结果的 screen 字段;隐含 [stableRefs]。 */
    inlineScreen: Boolean = false,
    /** 先给Model元素表；只在元素信息明显不足时Automatic附图。动作仍带回元素变化。 */
    adaptiveVision: Boolean = false,
    /** 提速开关 deepLinks:提供Open link的Tools。 */
    deepLinks: Boolean = false,
    /** Memory;和 [utterances] 都给了才提供 memory_search / memory_save / memory_edit。 */
    memory: MemoryStore? = null,
    profile: ProfileStore? = null,
    /** User本次Speak过的话,memory_save / memory_edit 的引文据此校验;AgentLoop 往里加。 */
    utterances: UserUtterances? = null,
    /** 本次任务所在的Conversations;记进Memory的出处。 */
    conversationId: String? = null,
    /** Linux Sandbox;DeviceSupported时提供SandboxTools(没准备OK时Tool calling会等它)。 */
    sandbox: SandboxPort? = null,
    /** 本次任务的Workspace(Conversations ID)。 */
    workspace: () -> String = { "default" },
    /** SandboxFrom跑一条命令orScript时(任务卡片Show「Sandbox:…」)。 */
    onSandboxCommand: (String) -> Unit = {},
    /** Sandbox里 `vexia_zovex progress` 报的进度。 */
    onSandboxProgress: (String) -> Unit = {},
    /** SandboxTools在等Runtime准备OK(任务卡片Show「Preparing」)。 */
    onSandboxPreparing: () -> Unit = {},
    /** From跑SkillsScript时;不给就按 [onSandboxCommand] 报。 */
    onSandboxScript: ((String) -> Unit)? = null,
    /** 这个任务里Sandbox命令累计最多跑多久;Default [SANDBOX_BUDGET_MS]。 */
    sandboxBudgetMs: Long = SANDBOX_BUDGET_MS,
    /** 发给Main model的图统一编码用;为空时原样发。 */
    imageOps: ImageOps? = vision?.ops,
    /** 开局约束Allow的Capabilities；旧Calls方不传时仍得到Today的Tools。 */
    runSpec: RunSpec = RunSpec(RunId("legacy"), "legacy", "legacy"),
    /** 这次任务接Up的所有外部 MCP 端点(不分Source,Calls方在一处拼OK);每个成为一个Capabilities,按 serverId 区分。 */
    mcpServers: List<McpConnection> = emptyList(),
    /** 存Next matchScheduled task,并Speak明能不能准时(见 [Scheduled])。 */
    scheduleTrigger: ((TriggerDefinition) -> Scheduled)? = null,
    scheduleAdmin: ScheduleAdmin? = null,
    childHost: ChildRunHost? = null,
    /** 这个Conversations里User发来的屏幕;给了而这次的话or之前几轮里带着屏幕时提供 view_user_screen。 */
    userScreens: UserScreenSource? = null,
    /** User的个人Skills;和 [skills]", "[utterances] 都给了才提供 skill_save(User要求时写DownorChange一份个人Skills)。 */
    personalSkills: PersonalSkills? = null,
    /** Change Vexia Zovex 自己Settings的白名单入口;为空时不提供 settings_list", "settings_set(见 [SelfConfig])。 */
    selfConfig: com.wangzan101.vexia_zovex.core.self.SelfConfig? = null,
    /** 存Down的Run records;给了", "而这个Conversations之前有记过运行的轮次时提供 history_read(查之前几轮读到的东西)。 */
    runRecords: RunRecords? = null,
    /** SoundGenerate/Save;为空时不装AudioCapabilities(没ConfiguringVoice modelorUser没Open)。 */
    audio: com.wangzan101.vexia_zovex.core.cap.audio.AudioPort? = null,
    /** UserAllow把Audio存进音乐库;Default关。 */
    audioSaveEnabled: Boolean = false,
    /** 每次Save前是否问User;Default问。 */
    audioAskBeforeSave: Boolean = true,
    /** UserAllowModel主动Talk;Default关。 */
    audioSpeakTool: Boolean = false,
    /** Video看/存;为空时不装VideoCapabilities。 */
    video: com.wangzan101.vexia_zovex.core.cap.video.VideoPort? = null,
    /** VideoGenerate;为空时不提供 video_generate。 */
    videoGeneration: com.wangzan101.vexia_zovex.core.cap.video.VideoGenerationPort? = null,
    /** 每任务最多Generate几个Video。 */
    videoMaxPerTask: Int = 1,
    /** VideoGenerate没指Scheduled的Default时长/画幅/清晰度(FromUserSettings)。 */
    videoDurationSec: Int = 5,
    videoAspect: String = "16:9",
    videoResolution: String = "720p",
    /** 固定Audio transcriptionsPort;为空且未给 [transcribeProvider] 时不装转写Capabilities。 */
    transcribe: com.wangzan101.vexia_zovex.core.cap.transcribe.TranscribePort? = null,
    /** 随Current STT Choose动态解析转写Port;Directory和执行都重New检查,不重建任务内OtherStatus。 */
    transcribeProvider: (() -> com.wangzan101.vexia_zovex.core.cap.transcribe.TranscribePort?)? = null,
    /** ImagesGenerate/Change图/存Photos;为空时不装ImagesCapabilities(没ConfiguringImage modelorUser没Open)。 */
    image: com.wangzan101.vexia_zovex.core.cap.image.ImagePort? = null,
    /** UserAllowSave image到Photos;Default关。 */
    imageSaveEnabled: Boolean = false,
    /** 每次Save前是否问User;Default问。 */
    imageAskBeforeSave: Boolean = true,
    /** 每个任务最多Generate几张;超过后ToolsRefuse,不去花Providers的钱。 */
    imageMaxPerTask: Int = 8,
    /** 以 root 跑命令(已 root 的PhoneUpUserOpen了「Allow Vexia Zovex 执行 Root command」才给);为空时 root Tools不登记。 */
    root: RootPort? = null,
    /** UserConfiguring并启用的通用Web search;为空时保持原有BrowserSearch路径。 */
    webSearch: com.wangzan101.vexia_zovex.core.search.WebSearch? = null,
    /** 不开BrowserRead web page(直接取,Web search选了 Ollama 时先经 Ollama);为空时不提供 web_fetch,只能用Browser读页面。 */
    webFetch: com.wangzan101.vexia_zovex.core.search.WebFetch? = null,
    /** 读 Vexia Zovex 自己的Status;只对PhoneUp", "有User的 UI 主任务给。 */
    self: com.wangzan101.vexia_zovex.core.self.SelfPort? = null,
    /** Actions Vexia Zovex 自己的界面/Files/Notifications/Clipboard;和 [self] 一样只对PhoneUp", "有User的 UI 主任务给。 */
    selfOperate: com.wangzan101.vexia_zovex.core.self.SelfPort? = null,
    phoneCalls: com.wangzan101.vexia_zovex.core.calls.PhoneCallPort? = null,
    /** 直接读写Phone data(短信", "通话Records", "联系人", "日历", "健康", "Settings……);为空时不登记。 */
    phoneData: com.wangzan101.vexia_zovex.core.cap.phonedata.PhoneDataPort? = null,
    /** 把Photos里找到的FilesCopy进Workspace;为空时不提供 copy_media_to_workspace。 */
    mediaImporter: com.wangzan101.vexia_zovex.core.cap.phonedata.MediaImporter? = null,
    /** 跨会话任务摘要;给了才提供 task_memory_search / task_memory_timeline / task_memory_step。 */
    taskMemory: com.wangzan101.vexia_zovex.core.learn.memory.TaskMemoryStore? = null,
    /** 这两天的Notifications原文和存着的各天", "各周", "各月的归纳(主动Capabilities攒Down的", "够格带进任务的);给了才提供 notices_read。 */
    notices: com.wangzan101.vexia_zovex.core.proactive.NoticeSource? = null,
    /** 机主任务可访问的Device files夹。 */
    deviceFiles: com.wangzan101.vexia_zovex.core.cap.devicefiles.DeviceFilesPort? = null,
    /** 把Task results投递到机主绑定渠道的出口;为空(任务没明确要发到渠道)时不提供 channel_send_owner。没绑Scheduled出口照样在,Send照实回报Unavailable。 */
    channelOwner: com.wangzan101.vexia_zovex.core.cap.channel.ChannelOwnerPort? = null,
    /** 启用的PluginsTools(Name已拼成 plugin_<id>_<name>);给了 [pluginScriptRunner] 才放进任务。 */
    pluginTools: List<PluginToolSpec> = emptyList(),
    /** 在 App 进程内跑PluginsScript的入口;为空时PluginsTools不登记。 */
    pluginScriptRunner: ScriptRunner? = null,
    /** PluginsScript参数临时Files放哪;App 用 cacheDir,JVM Test用 java.io.tmpdir。 */
    pluginArgsDir: File = File(System.getProperty("java.io.tmpdir"), "vexia_zovex-plugin-args"),
    /** Mini apps;为空(条件检查的 Run", "取不到Port)时不装 miniapp Capabilities。 */
    miniapps: com.wangzan101.vexia_zovex.core.miniapp.MiniAppPort? = null,
    /** Download别人Share的Skills;给了才提供 skill_import。 */
    skillFetch: com.wangzan101.vexia_zovex.core.learn.skills.SkillFetch? = null,
    /** Sign in了 ChatGPT Skydive 才给:提供 skydive_operate,把Phone屏Up的一段Actions交给它。 */
    skydive: com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydivePort? = null,
): ToolDispatcher {
    // DeviceFiles", "GrantDevice folders:机主自己的任务(PhoneUp", "私聊渠道", "Scheduled)都能用
    val phoneFiles = deviceFiles?.takeIf {
        runSpec.provenance.ownerTask && runSpec.provenance.origin != com.wangzan101.vexia_zovex.core.run.RunOrigin.Child &&
            !runSpec.readOnly && (runSpec.capabilities == null || DEVICE_FILES in runSpec.capabilities)
    }
    val screenshotStore = sandbox?.takeIf {
        it.status() !is com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus.Unsupported &&
            !runSpec.readOnly && runSpec.provenance.origin != com.wangzan101.vexia_zovex.core.run.RunOrigin.Child &&
            (runSpec.capabilities == null || "sandbox" in runSpec.capabilities)
    }?.let { com.wangzan101.vexia_zovex.core.cap.sandbox.WorkspaceScreenshots(it, workspace) }
    val config = ToolConfig(visionEnabled, skills, recordFrames, vision, inlineScreen, adaptiveVision, memory, profile, utterances, conversationId,
        imageOps, scheduleTrigger, scheduleAdmin, runSpec, childHost, userScreens, personalSkills, selfConfig, runRecords, webSearch, self, selfOperate,
        screenshotStore?.let { store -> { path, png -> store.save(path, png) } }, taskMemory = taskMemory, notices = notices, skillFetch = skillFetch, webFetch = webFetch)
    val providers: List<CapabilityProvider> = listOf(
        object : CapabilityProvider {
            override val id = PHONE
            override fun open(spec: RunSpec) = PhoneCapability(screen, deepLinks, appPacing(), appTempo, appCapped, appIdleScroll())
        },
        object : CapabilityProvider {
            override val id = WEB
            override fun open(spec: RunSpec) = WebCapability(web, workspacePath, webPacing(), webPlacePace, webIdleScroll())
        },
        object : CapabilityProvider {
            override val id = SANDBOX
            override fun open(spec: RunSpec) = SandboxCapability(sandbox, workspace, visionEnabled,
                onSandboxCommand, onSandboxProgress, onSandboxPreparing, onSandboxScript,
                folderAccess = phoneFiles != null,
                budgetMs = sandboxBudgetMs)
        },
        // Port为空时整个Capabilities不进装配(任务没明确要发到渠道)
        object : CapabilityProvider {
            override val id = com.wangzan101.vexia_zovex.core.cap.channel.ChannelOwnerCapability.CHANNEL_OWNER
            override fun open(spec: RunSpec) =
                channelOwner?.let { com.wangzan101.vexia_zovex.core.cap.channel.ChannelOwnerCapability(it) }
        },
    ) + listOfNotNull(video?.let { port ->
        object : CapabilityProvider {
            override val id = com.wangzan101.vexia_zovex.core.cap.video.VIDEO
            override fun open(spec: RunSpec) = com.wangzan101.vexia_zovex.core.cap.video.VideoCapability(port, videoGeneration, videoMaxPerTask, videoDurationSec, videoAspect, videoResolution)
        }
    }) + listOfNotNull(if (transcribe != null || transcribeProvider != null) {
        object : CapabilityProvider {
            override val id = com.wangzan101.vexia_zovex.core.cap.transcribe.TRANSCRIBE
            override fun open(spec: RunSpec) = com.wangzan101.vexia_zovex.core.cap.transcribe.TranscribeCapability(transcribe, transcribeProvider)
        }
    } else null) + listOfNotNull(audio?.let { port ->
        object : CapabilityProvider {
            override val id = com.wangzan101.vexia_zovex.core.cap.audio.AUDIO
            override fun open(spec: RunSpec) = com.wangzan101.vexia_zovex.core.cap.audio.AudioCapability(port, audioSaveEnabled, audioAskBeforeSave, audioSpeakTool)
        }
    }) + listOfNotNull(image?.let { port ->
        object : CapabilityProvider {
            override val id = com.wangzan101.vexia_zovex.core.cap.image.IMAGE
            override fun open(spec: RunSpec) = com.wangzan101.vexia_zovex.core.cap.image.ImageCapability(
                port, imageSaveEnabled, imageAskBeforeSave, imageMaxPerTask,
            )
        }
    }) + listOfNotNull(root?.let { port ->
        object : CapabilityProvider {
            override val id = RootCapability.KEY.name
            override fun open(spec: RunSpec) = RootCapability(port)
        }
    }, phoneCalls?.let { port ->
        object : CapabilityProvider {
            override val id = "calls"
            override fun open(spec: RunSpec) = com.wangzan101.vexia_zovex.core.calls.PhoneCallsCapability(port, spec.threadId, spec.preauthorizedCallNumber)
        }
    }, phoneData?.let { port ->
        object : CapabilityProvider {
            override val id = com.wangzan101.vexia_zovex.core.cap.phonedata.PHONE_DATA
            override fun open(spec: RunSpec) = com.wangzan101.vexia_zovex.core.cap.phonedata.PhoneDataCapability(port, mediaImporter,
                if (mediaImporter != null) listOf(CopyMediaToWorkspace) else emptyList())
        }
    }, phoneFiles?.let { port ->
        object : CapabilityProvider {
            override val id = DEVICE_FILES
            override fun open(spec: RunSpec) = DeviceFilesCapability(port, workspace)
        }
    }, miniapps?.let { port ->
        object : CapabilityProvider {
            override val id = com.wangzan101.vexia_zovex.core.miniapp.MINIAPP
            override fun open(spec: RunSpec) = com.wangzan101.vexia_zovex.core.miniapp.MiniAppCapability(port, spec) { name -> name in spec.goal }
        }
    }, pluginScriptRunner?.takeIf { pluginTools.isNotEmpty() }?.let { runner ->
        object : CapabilityProvider {
            override val id = "plugin"
            override fun open(spec: RunSpec) = PluginCapability(pluginTools.map { PluginScriptTool(it, runner, pluginArgsDir) })
        }
    }, skydive?.let { port ->
        object : CapabilityProvider {
            override val id = com.wangzan101.vexia_zovex.core.cap.phone.skydive.SKYDIVE
            override fun open(spec: RunSpec) = com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveCapability(port, screen)
        }
    }) + mcpServers.map(::McpClientProvider)
    return RunAssembler(providers).assemble(runSpec, config, stableRefs, FORMER_PREFIX, RENAMED, RETIRED, MOVED)
}

/** Rename chat前各CapabilitiesTools名的前缀:Phone的None前缀,Web的是 browser_。 */
private val FORMER_PREFIX = mapOf(PHONE to " ", WEB to "browser_")
/** 屏幕Tools第二次Rename chat时动词部分的变化(以前 → Now),Phone", "Web两套一样。 */
private val SCREEN_VERBS_MOVED = mapOf(
    "dump_elements" to "list_elements", "locate_on_screen" to "find_visually",
    "screen_description" to "describe", "check_screen" to "diagnose",
)

/** 除了前缀,其余部分也Change过的(Now的Name → 最早的Name;第二次Rename chat的屏幕Tools最早是几块屏共用的那个Name)。 */
private val RENAMED = mapOf("web_wait_for" to "browser_wait") +
    SCREEN_VERBS_MOVED.flatMap { (old, now) -> listOf(PHONE, WEB).map { "${it}_$now" to old } }

/**
 * 整个Use了Name的(以前的Name → Now的Name)。一个拆成知识", "Skills两个的列两个:Model调旧名时按参数挑(见 [LegacyNames.replacements]),
 * Text里的旧名两个都写Up。
 */
private val MOVED: Map<String, List<String>> = mapOf(
    "find_skills" to listOf("knowledge_search", "skill_search"),
    "skill_view" to listOf("knowledge_read", "skill_read"),
    "run_script" to listOf("run_bundled_script"),
    "report_barrier" to listOf("handle_obstacle"),
    "report_failure" to listOf("end_not_done"),
    "request_input" to listOf("ask_user"),
    "user_takeover" to listOf("hand_to_user"),
    "recall_screenshot" to listOf("view_past_screens"),
    "wechat_send_owner" to listOf("channel_send_owner"),
    "list_folder_files" to listOf("list_device_files"),
    "list_device_directory_hints" to listOf("list_device_files"),
) + SCREEN_VERBS_MOVED.flatMap { (old, now) -> listOf(PHONE, WEB).map { "${it}_$old" to listOf("${it}_$now") } }

/** 去掉了", "None替代Tools的(以前的Name → Now怎么做):以前用Tools交结果,NowDon’t sendCalls的Reply就是Answer。 */
private val RETIRED = mapOf(
    "finish" to "reply to the user with your answer as text, without calling any tool",
    "phone_ask_app_ai" to "read the app's own screens yourself (asking an app's built-in AI assistant is no longer available)",
)

/** Rename chat前的Tools名 → Now的Name(读旧的路线", "Run records", "个人Skills时用)。 */
fun legacyNames(): LegacyNames =
    LegacyNames(knownTools(), FORMER_PREFIX, RENAMED, retired = RETIRED, moved = MOVED)

/** 读Run records用的Tools声明:Rename chat前Remember的旧名也认成Now的Tools(动作", "Capabilities相同),旧的Records和New的评分一样。 */
fun recordedTools(): ToolIndex = legacyNames().let { legacy -> ToolIndex(allTools()) { legacy.resolve(it) } }

/** Vexia Zovex 所有可能提供的Tools,按发给Model的顺序。 */
internal fun allTools(): List<AgentTool> =
    GeneralGroup.tools + PhoneCapability.tools() + WebGroup.tools + SandboxGroup.tools + com.wangzan101.vexia_zovex.core.cap.audio.AudioGroup.tools + com.wangzan101.vexia_zovex.core.cap.transcribe.TranscribeGroup.tools + com.wangzan101.vexia_zovex.core.cap.image.ImageGroup.tools + com.wangzan101.vexia_zovex.core.cap.video.VideoGroup.tools + com.wangzan101.vexia_zovex.core.miniapp.MiniAppGroup.tools + RootGroup.tools + com.wangzan101.vexia_zovex.core.calls.callAgentTools + com.wangzan101.vexia_zovex.core.cap.phonedata.PhoneDataGroup.tools + CopyMediaToWorkspace + DeviceFilesGroup.tools + com.wangzan101.vexia_zovex.core.cap.channel.channelOwnerAgentTools + com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveGroup.tools

/** Vexia Zovex 所有可能提供的Tools的声明。 */
fun knownTools(): ToolIndex = ToolIndex(allTools())

/** Vexia Zovex 所有可能提供的Tools名(Skills文档里提到的Tools名据此校验)。 */
fun knownToolNames(): Set<String> = knownTools().names + DO_STEPS_TOOL

/** Web一页一页看的停留:Operating pace全局「Fast」时不另停(只等页面加载完);慢一些的档位照旧补足停留。网站None按Apply覆盖。 */
fun com.wangzan101.vexia_zovex.core.cap.phone.AppPacePlan.pagePacing(random: kotlin.random.Random = kotlin.random.Random.Default): PagePacing =
    if (global == com.wangzan101.vexia_zovex.core.cap.phone.OperatingPace.FAST) PagePacing.Off else PagePacing.human(random)

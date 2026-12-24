package com.wangzan101.vexia_zovex

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceEngines
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.sandbox.AndroidSandbox
import com.wangzan101.vexia_zovex.cap.sandbox.RuntimePreparer
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxOwner
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxState
import com.wangzan101.vexia_zovex.cap.sandbox.SkillsSync
import com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceKey
import com.wangzan101.vexia_zovex.cap.web.SiteRegistry
import com.wangzan101.vexia_zovex.cap.web.WebOwner
import com.wangzan101.vexia_zovex.cap.web.cdp.WebDevtools
import com.wangzan101.vexia_zovex.capsule.AppForeground
import com.wangzan101.vexia_zovex.capsule.CapsuleController
import com.wangzan101.vexia_zovex.chat.ConversationDeleter
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.ProjectDeleter
import com.wangzan101.vexia_zovex.chat.ProjectEnvStore
import com.wangzan101.vexia_zovex.chat.ProjectStore
import com.wangzan101.vexia_zovex.chat.SharedDraftStore
import com.wangzan101.vexia_zovex.chat.WorkspaceResolver
import com.wangzan101.vexia_zovex.chat.chatViewModel
import com.wangzan101.vexia_zovex.frontdesk.DeskRegistry
import com.wangzan101.vexia_zovex.task.ConfirmationNotifier
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.run.Outbox
import com.wangzan101.vexia_zovex.core.run.RunStore
import com.wangzan101.vexia_zovex.core.model.usage.UsageLedger
import com.wangzan101.vexia_zovex.core.workspace.SandboxTree
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.i18n.ResourceTexts
import com.wangzan101.vexia_zovex.i18n.UiText
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.memory.MemoryRuntime
import com.wangzan101.vexia_zovex.record.DetailedTraces
import com.wangzan101.vexia_zovex.record.RunRecordStore
import com.wangzan101.vexia_zovex.knowledge.FileRouteStore
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.proactiveTarget
import com.wangzan101.vexia_zovex.settings.proactiveTargeted
import com.wangzan101.vexia_zovex.task.FileChildRunStore
import com.wangzan101.vexia_zovex.task.FileOutboxStore
import com.wangzan101.vexia_zovex.task.FileRunStateStore
import com.wangzan101.vexia_zovex.task.LocalChannel
import com.wangzan101.vexia_zovex.task.RemoteTaskHub
import com.wangzan101.vexia_zovex.task.ResourceScheduler
import com.wangzan101.vexia_zovex.task.RunRecovery
import com.wangzan101.vexia_zovex.task.TaskCenterState
import com.wangzan101.vexia_zovex.task.TaskEnvironment
import com.wangzan101.vexia_zovex.task.TaskRecovery
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.task.TriggerOutcomes
import com.wangzan101.vexia_zovex.task.TriggerRuntime
import com.wangzan101.vexia_zovex.teach.TeachRuntime
import com.wangzan101.vexia_zovex.chat.ui.ChatViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * App 容器:进程里共用的Server都在这里建一份,经各自的 Owner API type交给安卓入口(界面", "Server", "广播", "provider),
 * 其余代码经构造参数拿到。助手进程(HelperMain", "ShellService)None这个对象,None这里的任何Server。
 */
class VexiaZovexApp : Application(), WebOwner, SandboxOwner, TaskEnvironment.Owner, PhoneServices.Owner,
    MemoryRuntime.Owner, ProviderStore.Owner, FileRouteStore.Owner, TaskRecovery.Owner,
    com.wangzan101.vexia_zovex.settings.VoiceSettings.Owner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 比页面长寿的作用域:页面销毁后仍要跑完的收尾(如通话转写写回)放这里。 */
    val appScope: CoroutineScope get() = scope

    /** PhoneCapabilities的Server:Built-in helper", "共用的 shell Connection", "Pairing", "「Set up」Notes。 */
    override val phone: PhoneServices by lazy { PhoneServices(this) }

    /** Web标签的 DevTools 会话入口:整个进程一份;连不Up时经Built-in helper代连。 */
    override val webDevtools: WebDevtools by lazy { WebDevtools(phone.hub::openDevtoolsSocket) }

    /** 各任务的标签池共用的标签总数Up限。 */
    val resources = ResourceScheduler()
    val detailedTraces by lazy { DetailedTraces(this) }

    /** Run records(`files/runs/`):整个进程一份,在跑集合和DirectoryLargeSmall缓存都记在它身Up。 */
    val runRecords: RunRecordStore by lazy { RunRecordStore(this) }

    val remoteTasks by lazy { RemoteTaskHub(this) }


    /** 通话功能：Settings页负责开关与凭证；CallRuntime 是本地Status与Realtime voice的宿主，AndroidPhoneCallPort 是交给Model的Tools入口。 */
    private val callRuntime = lazy { com.wangzan101.vexia_zovex.calls.CallRuntime(this) }
    val calls by callRuntime
    internal val runningCalls get() = if (callRuntime.isInitialized()) calls else null
    val callPort by lazy { com.wangzan101.vexia_zovex.calls.AndroidPhoneCallPort(calls) }

    /** Phone dataTools(短信", "通话Records", "联系人", "日历", "健康", "Settings……)的 App 侧实现。 */
    val phoneData by lazy {
        val phone = com.wangzan101.vexia_zovex.cap.phone.PhoneServices.of(this)
        com.wangzan101.vexia_zovex.cap.phonedata.AndroidPhoneData(this, { phone.shellManager.commandRunner }, { phone.hub.shell.value })
    }

    /** Web 控制台读的Conversations与运行Medium任务;Read only,不参与任务执行。 */
    val remoteCompanion by lazy {
        com.wangzan101.vexia_zovex.chat.RemoteConversationReader(conversations) { taskState.runs.value }
    }

    /** WeChat渠道：凭证", "监Listen和渠道适配器整个进程一份；任务仍由 TaskService 执行。 */
    val wechat by lazy {
        com.wangzan101.vexia_zovex.wechat.WechatRuntime(this,
            com.wangzan101.vexia_zovex.wechat.WechatStore(java.io.File(filesDir, "wechat"),
                com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher("vexia_zovex-wechat-account")))
    }

    /** Telegram Bot channel: encrypted token, long-polling monitor, and Channel adapter. */
    val telegram by lazy {
        com.wangzan101.vexia_zovex.telegram.TelegramRuntime(this,
            com.wangzan101.vexia_zovex.telegram.TelegramStore(java.io.File(filesDir, "telegram"),
                com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher("vexia_zovex-telegram-account")))
    }

    /** Discord 渠道：Bot Token", "Gateway 监Listen与渠道适配器；任务仍由 TaskService 执行。 */
    val discord by lazy { com.wangzan101.vexia_zovex.discord.DiscordRuntime(this) }

    /** Slack 渠道：Bot/App Token", "Socket Mode 监Listen与渠道适配器；任务仍由 TaskService 执行。 */
    val slack by lazy { com.wangzan101.vexia_zovex.slack.SlackRuntime(this) }

    /**
     * Remote渠道登记表:按 id 找渠道", "问能否解锁", "启动时拉起", "Turn off时Stop都走这里。
     * New增渠道在这里加一行(再加Settings页入口", "清单里的Server", "备份列表里的加密Files各一行)。
     */
    val channels by lazy {
        com.wangzan101.vexia_zovex.channel.RemoteChannels(listOf(
            com.wangzan101.vexia_zovex.channel.RemoteChannel(com.wangzan101.vexia_zovex.wechat.WechatChannel.ID) { wechat },
            com.wangzan101.vexia_zovex.channel.RemoteChannel(com.wangzan101.vexia_zovex.telegram.TelegramChannel.ID) { telegram },
            com.wangzan101.vexia_zovex.channel.RemoteChannel(com.wangzan101.vexia_zovex.discord.DiscordChannel.ID) { discord },
            com.wangzan101.vexia_zovex.channel.RemoteChannel(com.wangzan101.vexia_zovex.slack.SlackChannel.ID) { slack },
        ))
    }

    /** 本机Grant的主屏唤醒/解锁；Computer connection和None人Value守Scheduled task共用同一条Confirm性流程。 */
    val deviceAccess by lazy { com.wangzan101.vexia_zovex.device.AndroidDeviceAccess(this) { phone.hub.shell.value } }

    /**
     * Computer connection(MCP):开关", "Access token(和Providers的 Key 一样加密存)", "监Listen。局域网那种Default关着;
     * USB 那种由Computer经 adb Open,只到这次关机为止(开机编号和 shell 里 `settings get global boot_count` 读到的一样)。
     */
    val mcp by lazy {
        val settingsDir = java.io.File(filesDir, "settings")
        val settings = com.wangzan101.vexia_zovex.settings.McpSettings(settingsDir, com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher("vexia_zovex-mcp-token"),
            migrateTaskOwner = { remoteTasks.migrateOwner(it, com.wangzan101.vexia_zovex.core.remote.RemoteOwnership.NETWORK) })
        val history = com.wangzan101.vexia_zovex.task.PhoneHistory(conversations, runRecords, detailedTraces.store,
            live = { remoteTasks.list(100) })
        com.wangzan101.vexia_zovex.mcp.McpRuntime(this, settings,
            com.wangzan101.vexia_zovex.settings.McpUsbSettings(settingsDir,
                bootId = { android.provider.Settings.Global.getString(contentResolver, android.provider.Settings.Global.BOOT_COUNT) ?: "null" },
                infoFile = { getExternalFilesDir(null)?.let { java.io.File(it, com.wangzan101.vexia_zovex.core.mcp.McpUsb.INFO_FILE) } },
                migrateTaskOwner = { remoteTasks.migrateOwner(it, com.wangzan101.vexia_zovex.core.remote.RemoteOwnership.USB) }),
            remoteTasks, deviceAccess,
            com.wangzan101.vexia_zovex.settings.RelaySettings(settingsDir, com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher("vexia_zovex-remote-relay")),
            history, callPort, remoteCompanion,
            com.wangzan101.vexia_zovex.settings.RelayOAuthStore(settingsDir, com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher("vexia_zovex-remote-oauth")))
    }
    val childRuns by lazy { FileChildRunStore(java.io.File(filesDir, "children-v3.json")) }
    /** 询问 / 自主(Default自主);Phone control「While working」里的「Autonomous mode」经 [approvalControl] Change。 */
    val approvals: com.wangzan101.vexia_zovex.settings.ApprovalStore by lazy { com.wangzan101.vexia_zovex.settings.ApprovalStore(java.io.File(filesDir, "approvals.json")) }
    /** 全局的询问 / 自主和各任务自己的那一份。 */
    val approvalControl: com.wangzan101.vexia_zovex.settings.ApprovalControl by lazy { com.wangzan101.vexia_zovex.settings.ApprovalControl(approvals) }

    /** 外部 MCP server 的Settings(与「ConnectionComputer」的 inbound Settings分开)。 */
    val mcpServers by lazy {
        com.wangzan101.vexia_zovex.settings.McpServerStore(
            java.io.File(filesDir, "settings"),
            com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher("vexia_zovex-mcp-servers"),
            stdio = com.wangzan101.vexia_zovex.core.cap.mcp.McpStdioLauncher { workspace, argv, environment ->
                val process = AndroidSandbox(this, SandboxState.get(this)).openProcess(workspace, argv, null, environment)
                object : com.wangzan101.vexia_zovex.core.cap.mcp.McpStdioProcess {
                    override val stdin get() = process.stdin
                    override val stdout get() = process.stdout
                    override val stderr get() = process.stderr
                    override fun close() = process.close()
                }
            },
            catalog = com.wangzan101.vexia_zovex.settings.McpCatalogAssets.load(this),
            packageProvisioner = com.wangzan101.vexia_zovex.mcp.McpPackageManager(AndroidSandbox(this, SandboxState.get(this))),
        )
    }
    /** Installed的Plugins:zip 安装", "启停与Read onlySkills;任务From时给SkillsDirectory一份固定Fast照。 */
    val plugins by lazy {
        com.wangzan101.vexia_zovex.plugin.PluginRegistry(filesDir, scope,
            log = { msg, e -> VexiaZovexLog.w("VexiaZovexPlugin", msg, e) })
    }

    /** Persona:命名的CustomNotes词层,存在 settings Directory;不加密,不含密钥。 */
    val personas by lazy { com.wangzan101.vexia_zovex.settings.PersonaStore(java.io.File(filesDir, "settings")) }
    override val tabBudget get() = resources.tabBudget

    /** 任务Until后留在Background接着运行的那一页;关掉时在SourceConversations那一轮Remember原因(Conversations页那一轮Down面Show「Background page closed」)。 */
    override val pageKeeper: com.wangzan101.vexia_zovex.cap.web.PageKeeper by lazy {
        com.wangzan101.vexia_zovex.cap.web.PageKeeper(this, tabBudget).also { k ->
            k.onClosed = { p, reason ->
                p.runId?.let { runId ->
                    scope.launch(Dispatchers.IO) {
                        runCatching { conversations.updateTurn(p.conversationId, runId) { it.copy(keptPageClosed = reason.wire) } }
                            .onFailure { VexiaZovexLog.w("VexiaZovexApp", "could not note the kept page closing", it) }
                    }
                }
            }
        }
    }

    /** Memory", "个人Skills", "开关与结果卡片Notes。 */
    override val memory: MemoryRuntime by lazy { MemoryRuntime(this) }

    /** 本机的 token 用量账本:经ModelConfiguring建出的每个Model的每次Calls都记在这里。 */
    val usage: UsageLedger by lazy { UsageLedger(java.io.File(filesDir, "usage-v1.json")) }

    /** ModelConfiguring与 Key;建出的Model都套Up计量,记到 [usage]。 */
    override val providers: ProviderStore by lazy {
        ProviderStore.create(this, usage, "Vexia Zovex/${BuildConfig.VERSION_NAME}",
            proactiveUsage = usage::proactiveTokensToday,
            proactiveCalls = usage::proactiveCallsToday,
            externalConfigReferences = {
                conversations.referencedModelConfigIds() +
                    com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.referencedThinkConfigIds(this)
            },
        ).also { store ->
            voiceSettings.reconcileTtsChoice(store)
            scope.launch(Dispatchers.Main.immediate) {
                store.providers.collect { voiceSettings.reconcileTtsChoice(store) }
            }
        }
    }

    /** Speech to text的Choose:整个进程一份,Settings页Change了Input框立刻看得到(两份实例互相看不到Other party的 set)。 */
    val speech: com.wangzan101.vexia_zovex.voice.SpeechSettings by lazy { com.wangzan101.vexia_zovex.voice.SpeechSettings.get(this) }

    /** Voice input的入口,Input框和Floating capsule共用。 */
    val voice: com.wangzan101.vexia_zovex.voice.VoiceInput by lazy { com.wangzan101.vexia_zovex.voice.VoiceInput(this, speech, providers) }

    /** Sign in with ChatGPT:跑在 App 的作用域里,期间开前台Server撑住进程(见 [com.wangzan101.vexia_zovex.settings.ChatGptSignIns])。 */
    val chatGptSignIn by lazy {
        com.wangzan101.vexia_zovex.settings.ChatGptSignIns(scope,
            keepAlive = { com.wangzan101.vexia_zovex.settings.ChatGptSignInService.start(this) },
            log = { msg, e -> VexiaZovexLog.w("VexiaZovexChatGpt", msg, e) })
    }

    /** 经验路线。 */
    override val routes: FileRouteStore by lazy { FileRouteStore.create(this) }

    /** 异常退出后留Down的系统Change动的Restore;在跑的任务登记在这里。 */
    override val taskRecovery: TaskRecovery by lazy { TaskRecovery(this, phone.sharedShell) }

    /** 运行账本与送达账本:整个进程一份,任务Server和启动时的Restore共用(同一个Files不能有两份实例)。 */
    val runStore: RunStore by lazy { FileRunStateStore(java.io.File(filesDir, "runs-v3.json")) }
    // 送达账本裁剪时留着还没了结的运行善后要查的回执(见 RunRecovery.receiptsToKeep)
    val outbox: Outbox by lazy {
        Outbox(FileOutboxStore(java.io.File(filesDir, "outbox-v3.json"), kept = { RunRecovery.receiptsToKeep(runStore.all()) }))
    }

    /** 同ConversationsDown一件任务的持久队列:User明确Queue的和Steer fallback 都在这里,任务Server与界面共用。 */
    val followUpQueue: com.wangzan101.vexia_zovex.task.FollowUpQueue by lazy {
        com.wangzan101.vexia_zovex.task.FollowUpQueue(
            com.wangzan101.vexia_zovex.task.FileFollowUpQueueStore(java.io.File(filesDir, "followups-v1.json")),
        )
    }

    /** 没Until的运行的善后(标Interrupt", "补送", "告知):进程里只做一次,App 启动和任务Server启动都调它。 */
    val runRecovery: RunRecovery by lazy {
        val app = this
        val local = LocalChannel { _, delivery ->
            TaskService.ensureChannels(app)
            TaskService.notifyDelivery(app, delivery, TaskService.nextResultId())
        }
        val labels = com.wangzan101.vexia_zovex.ui.ToolLabels()
        RunRecovery(runStore, outbox, { id -> if (id == LocalChannel.ID) local else channels.channelFor(id) }, object : TriggerOutcomes {
            override fun interrupted(key: String, reason: String) = TriggerRuntime.interrupted(app, key, reason)
            override fun delivered(key: String) = TriggerRuntime.delivered(app, key)
            override fun actionFailed(key: String, reason: String) = TriggerRuntime.actionFailed(app, key, reason)
        }, conversations, scope, records = runRecords.reader(), label = labels::label,
            appLabel = { com.wangzan101.vexia_zovex.task.ConfirmationNotifier.appLabel(app, it) },
            languageTag = { com.wangzan101.vexia_zovex.i18n.AppLanguage.resolved(app).tag },
            // Up个进程里任务等User时发的「需要You」Notifications:任务已经不在,一并撤掉
            clearStaleNotices = { TaskService.clearStaleAttention(app) })
    }

    /** 站点登记表(Sign in过的网站等):Settings页和标签池共用。 */
    override val webSites: SiteRegistry by lazy { SiteRegistry(java.io.File(filesDir, "web")) }

    /** `files/sandbox/` 的树锁:安装", "Reset", "命令", "Download", "Attachments都在它的License里写。 */
    override val sandboxTree = SandboxTree()

    /** 任务从 App 拿的Model source", "评测钩子", "屏幕画面的开关。 */
    override val tasks = TaskEnvironment()

    /** SandboxStatus:安装ServerUpdate的,Settings页与 Agent 看到的是同一份。 */
    override val sandboxState: SandboxState by lazy { SandboxState(this) }

    /** ConversationsRecords:整个进程一份,任务Server", "Chat界面", "结果卡片的按钮共用。 */
    val conversations: ConversationStore by lazy { ConversationStore(this) }

    /**
     * Phone里还没回的请示:问题写进所属会话,主人在会话里orNotifications里回,先到的算数。
     * 写会话放在一条单独的 IO 线Up,问题和Answer按先后落盘。
     */
    val ownerQuestions: com.wangzan101.vexia_zovex.calls.OwnerQuestions by lazy {
        val io = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)
        com.wangzan101.vexia_zovex.calls.OwnerQuestions(
            write = { id, turn -> scope.launch(io) { runCatching { conversations.append(id, turn) } } },
            askedLine = { question, notified ->
                tr(R.string.calls_owner_ask_line, question) + if (notified) " " else "\n" + tr(R.string.calls_owner_ask_notify_off)
            },
            answeredLine = { tr(R.string.calls_owner_ask_answered) },
            withdrawnLine = { tr(R.string.calls_owner_ask_withdrawn) },
        )
    }

    /** Project定义:整个进程一份。 */
    val projects: ProjectStore by lazy { ProjectStore(this) }

    /** Project级Environment variables(加密):ProjectWorkspace里跑的命令都带Up。 */
    val projectEnv: ProjectEnvStore by lazy {
        ProjectEnvStore(
            java.io.File(filesDir, ProjectEnvStore.DIRECTORY),
            com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher(ProjectEnvStore.KEY_ALIAS),
        )
    }

    /** SandboxWorkspace [wire] 自带的Environment variables:ProjectWorkspace给Project的,Conversations自己的WorkspaceNone。 */
    fun workspaceEnv(wire: String): Map<String, String> =
        (WorkspaceKey.parse(wire) as? WorkspaceKey.Project)?.let { projectEnv.get(it.id) }.orEmpty()

    /** Conversations编号到Workspace的解析器(不依赖 [chat] 避免循环 lazy)。 */
    val workspaceResolver: WorkspaceResolver by lazy { WorkspaceResolver(conversations, projects) }

    /** 系统Share尚未Send的草稿和它的私有Attachments副本。 */
    val sharedDrafts: SharedDraftStore by lazy { SharedDraftStore(java.io.File(filesDir, "shared-drafts")) }

    /** User自己Open的Terminal(按Workspace):只从界面进,不交给任何任务,也不写Run records。 */
    val terminals: com.wangzan101.vexia_zovex.terminal.TerminalHub by lazy {
        com.wangzan101.vexia_zovex.terminal.TerminalHub(this, conversations, projects)
    }

    /** 删Project:停掉旗DownConversations的Current任务", "DeleteProject内Conversations与Project定义,并清掉共享Workspace `p-<id>`。 */
    val projectDeleter: ProjectDeleter by lazy {
        val app = this
        ProjectDeleter(
            projects, conversations, taskState.activeConversations,
            cancelTasks = { id -> taskState.runs.value.filter { it.conversationId == id }.forEach { TaskService.cancel(app, it.key) } },
            schedulesOf = { id -> TriggerRuntime.list(app).filter { it.threadId == id }.map { it.id } },
            deleteProjectWorkspace = { pid -> SandboxDirs(app).deleteWorkspace(WorkspaceKey.Project(pid)) },
            forgetRemoteTasks = { id ->
                if (com.wangzan101.vexia_zovex.core.remote.RemoteTaskService.isConversation(id)) remoteTasks.forget(id)
            },
            onDeleted = { pid, ids ->
                val imports = com.wangzan101.vexia_zovex.task.DeviceImportStore.get(app)
                imports.removeWorkspace(WorkspaceKey.Project(pid).wire)
                ids.forEach(imports::removeConversation)
                projectEnv.delete(pid)
            },
        )
    }

    private val deskRegistry = lazy { DeskRegistry(this) }

    /** 每条会话一个常驻前台:Chat页", "Voice call等入口从这里拿同一个前台", "它的Tools执行器和背景。 */
    val desks: DeskRegistry by deskRegistry

    /** 前台的一轮(回话队列", "原话核对", "存Down这一轮):Chat页和外部入口(别的 AI)共用,同一段Conversations只有一个回话队列。 */
    val deskTurns: com.wangzan101.vexia_zovex.frontdesk.DeskTurns by lazy {
        val app = this
        com.wangzan101.vexia_zovex.frontdesk.DeskTurns(
            conversations,
            { id, words -> desks.executor(id, words) },
            { id, first -> com.wangzan101.vexia_zovex.frontdesk.titleDeskConversation(app, id, first) },
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
            kotlinx.coroutines.Dispatchers.IO,
        )
    }

    /**
     * 给任务Server问的:运行 runKey 以 end 收尾时,是不是有前台正跟着这次运行", "会把结局Speak出来(见 [DeskRegistry.reportsEnding]);
     * 是的话任务不再自己发「Task done」。一个前台都还没建过时不为这一问去建。
     */
    val deskReportsEnding: (runKey: String, end: TaskState) -> Boolean =
        { runKey, end -> deskRegistry.isInitialized() && desks.reportsEnding(runKey, end) }

    /** 删Conversations(SidebarLong-pressing):停掉它的Current任务并删Workspace(同ProjectConversations保留共享Workspace),保留Scheduled task。 */
    val conversationDeleter: ConversationDeleter by lazy {
        val app = this
        ConversationDeleter(
            conversations, taskState.activeConversations,
            forgetRemoteTasks = { id ->
                if (com.wangzan101.vexia_zovex.core.remote.RemoteTaskService.isConversation(id)) remoteTasks.forget(id)
            },
            cancelTasks = { id -> taskState.runs.value.filter { it.conversationId == id }.forEach { TaskService.cancel(app, it.key) } },
            schedulesOf = { id -> TriggerRuntime.list(app).filter { it.threadId == id }.map { it.id } },
            deleteWorkspace = { id ->
                // Workspace里有Attachments", "User发来的屏幕", "任务写的Files;Sandbox里的命令碰得到这里,和命令", "Import", "Reset互斥着删
                SandboxDirs(app).deleteWorkspace(WorkspaceKey.Conversation(id))
            },
            isSharedWorkspace = { id -> workspaceResolver.isShared(id) },
            onDeleted = { id ->
                com.wangzan101.vexia_zovex.task.DeviceImportStore.get(app).removeConversation(id)
            },
        )
    }

    /** User发来的屏幕(跟着各自的Conversations存在Workspace里)。 */
    val userScreens: com.wangzan101.vexia_zovex.chat.UserScreenFiles by lazy { com.wangzan101.vexia_zovex.chat.UserScreenFiles(this) }

    /** App access(禁用了哪些 App):整个进程一份,Settings页和各任务共用。 */
    val appAccess: com.wangzan101.vexia_zovex.settings.AppAccessStore by lazy {
        com.wangzan101.vexia_zovex.settings.AppAccessStore(java.io.File(filesDir, "app-access.json"))
    }

    // 要写在 [proactive] 前面:委托在构造时按声明顺序取
    private val proactiveLazy = lazy {
        com.wangzan101.vexia_zovex.proactive.ProactiveRuntime.create(this,
            { com.wangzan101.vexia_zovex.proactive.AppGate.of(appAccess.current()) },
            appAccess.state.map { com.wangzan101.vexia_zovex.proactive.AppGate.of(it) }.distinctUntilChanged(),
            com.wangzan101.vexia_zovex.proactive.TriageHooks(
            target = { providers.proactiveTarget() }, model = { call -> providers.proactiveTargeted(call) },
            tokensToday = { usage.proactiveTokensToday() }, callsToday = { usage.proactiveCallsToday() },
            usageVersion = { usage.version }, busy = taskState.busy,
        ),
            // Mini apps的NotificationsData source开着时监Listen要一直连着(主动Capabilities关着", "锁屏时也是)
            keepBound = { com.wangzan101.vexia_zovex.miniapp.NoticeFeedListener.keepBound(this) },
        ) { phone.shellManager.commandRunner }
    }

    /** 主动Capabilities:Notifications白名单", "监Listen与本机收件箱。 */
    val proactive by proactiveLazy

    /** [proactive] 建过None。Notifications监Listen在主动Capabilities关着", "又还没建过时不为NotificationsData source把它建起来。 */
    val proactiveCreated: Boolean get() = proactiveLazy.isInitialized()

    /** 首页Recommended任务。Files还不存在时,由界面用CurrentLanguage的Built in示例初始化一次。 */
    val recommendedTasks: com.wangzan101.vexia_zovex.settings.RecommendedTaskStore by lazy {
        com.wangzan101.vexia_zovex.settings.RecommendedTaskStore(java.io.File(filesDir, com.wangzan101.vexia_zovex.settings.RecommendedTaskStore.FILE))
    }

    /** 各 Run 的队列与展示Status跟 App 进程走，Service 重建时ResumeUse同一份。 */
    val taskState: TaskCenterState by lazy {
        TaskCenterState(getSystemService(android.app.ActivityManager::class.java).isLowRamDevice)
    }

    /** Vexia Zovex 自己的界面此刻看不看得见。 */
    val foreground = AppForeground()

    /** 自身Actions的进程内 UI 请求(开 Vexia Zovex 的页/Files);任务Server发,MainActivity 处理。 */
    val selfUi = com.wangzan101.vexia_zovex.self.SelfUi()

    /** Update镜像:User可增删Change排序;Check for updates和Download都按它走,官方 GitHub 始终兜底。 */
    /** Skydive 握手报的客户端Versions;官方Address问不到时走和Check for updates同一份镜像。 */
    val skydiveVersions: com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveClientVersions by lazy {
        val prefs = getSharedPreferences("skydive_client", MODE_PRIVATE)
        val official = com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveProtocol.CLIENT_VERSION_URL
        com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveClientVersions(
            ProviderStore.shortHttp,
            urls = { (listOf(official) + com.wangzan101.vexia_zovex.about.UpdateMirrors.candidates(official, updateMirrors.snapshot())).distinct() },
            load = { prefs.getString("version", null) },
            save = { prefs.edit().putString("version", it).apply() },
        )
    }
    val updateMirrors: com.wangzan101.vexia_zovex.about.UpdateMirrorStore by lazy {
        com.wangzan101.vexia_zovex.about.UpdateMirrorStore(java.io.File(filesDir, com.wangzan101.vexia_zovex.about.UpdateMirrorStore.FILE))
    }

    /** Check for updates:查到的NewVersions跟进程走,Sidebar", "Settings首页", "关于页的红点看同一份。 */
    val updates: com.wangzan101.vexia_zovex.about.UpdateChecker by lazy {
        com.wangzan101.vexia_zovex.about.UpdateChecker(java.io.File(filesDir, "update-v1.json"), BuildConfig.VERSION_NAME,
            mirrorSettings = updateMirrors::snapshot,
            deviceAbis = com.wangzan101.vexia_zovex.device.DeviceProfiles.identity.abis)
    }

    internal val apkUpdater by lazy {
        com.wangzan101.vexia_zovex.about.ApkUpdater(this, mirrorSettings = updateMirrors::snapshot)
    }
    internal val automaticUpdates by lazy { com.wangzan101.vexia_zovex.about.AutomaticUpdates(this, apkUpdater) }

    /** 浮在别的 App Up的Floating capsule。 */
    val capsule: CapsuleController by lazy { CapsuleController(this, taskState, foreground, resources.takeoverQueue) }

    /** Vexia Zovex 自己的Read aloudPlay器:全进程一个,Chat里的「Read aloud」和Settings页的Test共用。 */
    val voicePlayer by lazy { com.wangzan101.vexia_zovex.voice.VoicePlayer(this) }
    override val voiceSettings by lazy {
        com.wangzan101.vexia_zovex.settings.VoiceSettings(getSharedPreferences(FeatureFlags.PREFS, MODE_PRIVATE))
    }

    /** Chat页在本机放的Audio", "Video", "Read aloud和Video封面。 */
    val chatMedia by lazy { com.wangzan101.vexia_zovex.media.ChatMedia(this) }

    /** 人工示范。onCreate 里建OK；在那之前的None障碍事件不采集。 */
    lateinit var teach: TeachRuntime
        private set
    val teachReady: Boolean get() = ::teach.isInitialized

    /** Conversations页的Status跟进程走:界面关了再Open,正在跑的任务的步骤还在。装配见 [chatViewModel]。 */
    val chat: ChatViewModel by lazy { chatViewModel(this) }

    /**
     * 系统内存紧张时释放本机Speech inputModel(几百 MB),Down次用到再加载。界面刚退到Background(UI_HIDDEN)不算紧张:
     * Floating capsule里的Voice input还In use。
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            OnDeviceEngines.shared.release()
            com.wangzan101.vexia_zovex.cap.phone.a11y.PhoneOcr.arabicScript?.release()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 冷启动度量:主线程Up每一步的耗时,走完记进Diagnostics(见 StartupTimer)
        val t = com.wangzan101.vexia_zovex.diag.StartupTimer()
        // 最先装Up:之后的启动工作Error也有Records;顺带补记系统Remember的Up次退出(ANR", "native 崩溃", "Low内存),数一Down是不是连着崩
        t.step("log init") { VexiaZovexLog.init(filesDir) }
        t.step("crash guard") { com.wangzan101.vexia_zovex.diag.CrashGuard.install(this) }
        // 发给Model的图一律转 JPEG:哪条路径没传编码器也用这一个(见 ModelImage.installed)
        com.wangzan101.vexia_zovex.core.screen.vision.ModelImage.installed = com.wangzan101.vexia_zovex.media.BitmapImageOps
        com.wangzan101.vexia_zovex.cap.phone.a11y.PhoneOcr.arabicScript = com.wangzan101.vexia_zovex.cap.phone.a11y.ArabicScriptOcr(this)
        // 环形日志定期落盘(NoneNew的就不写)
        scope.launch(Dispatchers.IO) {
            while (true) {
                kotlinx.coroutines.delay(LOG_FLUSH_MS)
                VexiaZovexLog.flush()
            }
        }
        // One-time legacy voice migration before any migrated consumer is initialized; a failure retains legacy behavior.
        t.step("legacy voice migration") { runCatching { migrateLegacyVoice() } }
        // 以前加密存的非秘密Data(工作流", "Memory", "人设……)一次Change写成明文,UsePhone时随系统备份带走;要在这些存储读写之前
        t.step("plain data migration") { runCatching { com.wangzan101.vexia_zovex.backup.PlainData.migrate(this) } }
        // 清Up次进程留Down的东西", "一次性Edit:Background各自跑,一件Error不影响别的(清单见 StartupChores)
        runStartupChores(scope, startupChores())
        // 界面以外的Text(Notifications", "Server", "Floating capsule)按 App Language取
        t.step("app language") { AppLanguage.applyDefaultLocale(this) }
        UiText.source = ResourceTexts { AppLanguage.resources(this) }
        // core 的任务Error", "Stop原因按Error码取CurrentLanguage的文案
        com.wangzan101.vexia_zovex.core.agent.FailureTexts.localized = { com.wangzan101.vexia_zovex.task.failureText(it) }
        com.wangzan101.vexia_zovex.i18n.ClockFormat.uses24Hour = { android.text.format.DateFormat.is24HourFormat(this) }
        t.step("teach recover") {
            teach = TeachRuntime(this, taskState)
            teach.recover()
        }
        registerActivityLifecycleCallbacks(foreground)
        val flags = t.step("feature flags") { FeatureFlags.get(this) }
        // Settings › Network proxy:Vexia Zovex 自己的Connection从第一个请求起就按它走;SOCKS 代理的AccountPassword经全进程的认证器给
        t.step("net proxy") {
            com.wangzan101.vexia_zovex.settings.NetProxyStore.get(this)
            com.wangzan101.vexia_zovex.core.net.NetProxy.shared.installSocksAuth()
        }
        // Built-in browser:设了代理才给 WebView 设Up(读Settings要解密,放到Background;没设代理不为此加载 WebView)
        scope.launch(Dispatchers.IO) { runCatching { com.wangzan101.vexia_zovex.cap.web.WebProxy.apply(this@VexiaZovexApp) } }
        // Device档案要起 getprop 读系统属性:在Background先读OK,按话筒(Speech input兼容路径)等主线程用到时None等
        scope.launch(Dispatchers.IO) { com.wangzan101.vexia_zovex.device.DeviceProfiles.current }
        t.step("capsule") { capsule.start() }
        // Built-in helper的真实现,并From看着助手(Vexia Zovex 进程起来后,还活着的助手会自己交接 Binder)
        t.step("shell manager") { phone.shellManager.start() }
        // Connection一Ready就补UpDefaultOpen的几项Capabilities
        t.step("phone recovery") { phone.recovery.start() }
        // Built-in helper每次连Up,就把Phone data的Permissions一次补齐
        scope.launch(Dispatchers.IO) {
            com.wangzan101.vexia_zovex.cap.phonedata.PhoneDataAutoGrant.watch(phone.shellControl.status) { phoneData.grantAll() }
        }
        // 告诉Built-in helper:Vexia Zovex 被杀后要不要把它拉起来(胶囊Alwaysor有任务在跑时才要)
        t.step("restore wish") {
            com.wangzan101.vexia_zovex.cap.phone.setup.RestoreWishSync(
                phone.hub, flags.capsuleModeChanges().map { it == com.wangzan101.vexia_zovex.capsule.CapsuleMode.Always }, taskState.busy, phone.recoverySettings.consent,
                phone.recovery.accessibility,
            ).start()
        }
        // Up次异常退出时留Down的Change动(App 被Mute)在这里Restore
        scope.launch { taskRecovery.recover() }
        // Up次进程被杀时没Until的运行:Now就标为Interrupt并告知,不等任务Server起来
        t.step("run recovery") { runRecovery.recover() }.let { if (it.isNotEmpty()) VexiaZovexLog.w("VexiaZovexTask", "${it.size} runs interrupted by process restart") }
        // User已绑定并Open的渠道Restore监Listen
        // 短Time里连着崩:先不Automatic拉起渠道和主动Capabilities(它们常是被拉起后又崩的那一环);User亲手Open Vexia Zovex 时再补Up(见 [resumeSkippedAutoStart])
        if (com.wangzan101.vexia_zovex.diag.CrashGuard.crashLoop) skippedAutoStart = true
        else {
            t.step("channels") { channels.ensureRunning() }
            if (flags.proactive()) t.step("proactive") { proactive.start() }
        }
        // Mini apps的NotificationsData source开着时启用监Listen", "请系统绑Up(不看主动Capabilities)
        scope.launch(Dispatchers.IO) { com.wangzan101.vexia_zovex.miniapp.NoticeFeedListener.sync(this@VexiaZovexApp) }
        // 先对一DownDeviceTime zone,再排闹钟
        scope.launch(Dispatchers.IO) { runCatching { TriggerRuntime.syncTimeZone(this@VexiaZovexApp); TriggerRuntime.rearm(this@VexiaZovexApp) } }
        // 给Computer跑的「Connect through USB」Script;顺带清掉Up次开机留Down的 USB Connection信息
        scope.launch(Dispatchers.IO) { runCatching { mcp.writeUsbScript() }.onFailure { VexiaZovexLog.w("VexiaZovexMcp", "cannot write USB script", it) } }
        // Runtime没准备OK(首次启动", "Vexia Zovex 升级后)就在Background setup,Offline", "对User不可见
        t.step("runtime preparer") { RuntimePreparer.ensure(this) }
        // ImportedSkills的Files跟打Package的Script一起同步进Sandbox
        SkillsSync.imported = { memory.skills().importedFiles() }
        // Sandbox就绪(启动时Ready,or刚装OK)就把SkillsDirectory核对一次:App Update带来的Script马Up能用
        scope.launch {
            SandboxState.get(this@VexiaZovexApp).status.first { it is SandboxStatus.Ready }
            val state = SandboxState.get(this@VexiaZovexApp)
            runCatching { SkillsSync.sync(SandboxDirs(this@VexiaZovexApp)) { state.status.value is SandboxStatus.Ready } }
        }
        val sinceProcessStart = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
        com.wangzan101.vexia_zovex.diag.StartupReport.last = t.finish(sinceProcessStart).also { android.util.Log.i("VexiaZovexStartup", it.summary()) }
    }

    /** One-time legacy voice migration; builds the read-only snapshot without initializing [calls]. */
    private fun migrateLegacyVoice() {
        val environment = com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment.get(this)
        val source = com.wangzan101.vexia_zovex.voice.model.LegacyVoiceSnapshotSource {
            val profileStore = com.wangzan101.vexia_zovex.calls.CallVoiceProfileStore.create(this)
            val activeProfileId = com.wangzan101.vexia_zovex.calls.CallSettings.create(this).state.value.activeVoiceProfileId
            com.wangzan101.vexia_zovex.voice.model.LegacyVoiceSnapshot(
                speech = speech.legacySnapshot(),
                tts = voiceSettings.legacySnapshot(),
                realtime = profileStore.legacySnapshot(activeProfileId),
            )
        }
        environment.migrateLegacy(source)
    }

    /** 这次进程起来时因为连着崩Skipped了Automatic拉起;User亲手Open Vexia Zovex 后由 [resumeSkippedAutoStart] 补Up。 */
    @Volatile private var skippedAutoStart = false

    /** User亲手Open了 Vexia Zovex:启动时因为连着崩Skipped的Automatic拉起Now补Up(渠道和Computer connection由界面自己补)。 */
    fun resumeSkippedAutoStart() {
        if (!skippedAutoStart) return
        skippedAutoStart = false
        val flags = FeatureFlags.get(this)
        if (flags.proactive()) proactive.start()
    }
}

/** 环形日志多久落一次盘。 */
private const val LOG_FLUSH_MS = 5 * 60_000L

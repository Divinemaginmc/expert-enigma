package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.safety.gate.GateTarget
import com.wangzan101.vexia_zovex.core.action.Risk as ApprovalRisk
import kotlinx.serialization.json.JsonObject

/**
 * Tools自己声明会对外部世界做什么。
 * Read:Read only(Reading the screen", "Read web page", "查Memory", "报Error一类),Read onlyCalls可以直接做;
 * Write:Change变屏幕", "页面orSandbox,只能经执行入口;
 * External:除了Change变界面,还可能按目标元素Send", "Pay", "Submit(不可逆判定要看它的目标)。
 */
enum class Risk { Read, Write, External }

/** 入口Tools:[Opens] Calls后Expand它那一组;[Alone] 单用就够(列出 App", "读一个URL的正文),Calls不Expand。 */
enum class Entry { Opens, Alone }

/** 能不能和别的Calls同时做;Default一次一个。 */
enum class Concurrency { Serial, ParallelSafe }

/**
 * Tools做的是什么动作。按动作做判断的地方(守卫", "裁剪", "路线", "批量", "Model分工……)都看它,不看Tools名;
 * 屏幕Up的动作与Reading the screen在几种界面Up各有一个同动词的Tools。
 */
enum class Verb {
    Observe, ListElements, Query, Collect, PhoneRun, DoEach, PhoneFind, PhoneExtract, PhoneDialog, PhoneEvent, PhoneGesture, PhoneCommand, Screenshot, ViewPastScreens, ViewUserScreen, Describe, FindVisually, Diagnose,
    Tap, TypeText, ClearText, Scroll, Swipe, Back, PressKey,
    ListApps, LaunchApp, OpenLink, ShareText, ShareAudio, ShareImage, ShareVideo, AppAfterTask, TakeUserApp, PresentToUser,
    SetAlarm, SetTimer, ShowAlarms, AddCalendarEvent, BulkAddCalendarEvents, SetWheel,
    Navigate, ReadPage, EvaluateJs, SiteCommand, Tabs, Downloads, Upload, SiteMode, Script, Interact, Capture, WaitFor, KeepOpen,
    RunCommand, RunBundledScript, PluginScript, ReadFile, WriteFile, SearchFiles, ShareFile, ViewImage,
    EditFile, ListFiles, JobStatus, JobOutput, JobStop,
    ListDeviceFiles, CopyDeviceFile, CopyMediaToWorkspace, SearchDeviceFiles, UpdateDeviceDirectoryDescription,
    AudioGenerate, AudioSave, AudioTranscribe, Speak,
    ImageGenerate, ImageEdit, ImageSave,
    VideoFrames, VideoInfo, VideoSave, VideoGenerate,
    MiniAppOpen, MiniAppQuery, MiniAppRun, MiniAppUndo, MiniAppSave,
    RootCommand,
    Skydive,
    CallState, CallDial, CallAnswer, CallHangup, CallTakeover,
    Wait, AskUser, RequestConfirmation, HandToUser, HandleObstacle, EndNotDone,
    KnowledgeSearch, KnowledgeRead, SkillSearch, SkillRead, SkillSave, SkillImport, MemorySearch, MemorySave, MemoryEdit, ProfileEdit, HistoryRead, NoticesRead, WebSearch, WebFetch, ChannelSendOwner,
    TaskMemorySearch, TaskMemoryTimeline, TaskMemoryStep,
    ScheduleTask,
    PhoneDataRead, PhoneDataWrite, SmsSend,
    SpawnAgent, SettingsList, SettingsSet,
    SelfStatus, SelfOpenScreen, SelfOpenFile, SelfNotify, SelfCopy,
    SelfOpenBrowser, SelfSearch, SelfSites, SelfLogin, SelfConfirmLogin, SelfFavorites, SelfUserPage,
}

/** 按Name查得到的Tools声明。 */
interface ToolInfo {
    val name: String
    val verb: Verb
    /** 所属Capabilities的 id;核心自己的Tools为 null。 */
    val capability: String?
    /** 能放进一次多步(do_steps)。 */
    val batchable: Boolean
    /** 经验路线记它", "回放它。 */
    val routable: Boolean
    /** 界面Up的Speak法;None时ShowTools名。 */
    val label: String?
    /** Sandbox里的 `vexia_zovex phone <Actions>` 能调它(PhoneCapabilities", "结果是Text);其余一律Refuse。 */
    val sandboxCallable: Boolean get() = false
}

/**
 * 按Name查Tools声明;不认识的Name为 null。[former] 把Rename chat前的Name认成Now的(读旧的Run records时用,见 LegacyNames);
 * [names] 只有Now登记的Name。
 */
class ToolIndex(tools: Collection<ToolInfo>, private val former: (String) -> String? = { null }) {
    private val byName: Map<String, ToolInfo> = tools.associateBy { it.name }

    val names: Set<String> get() = byName.keys

    operator fun get(name: String?): ToolInfo? = name?.let { byName[it] ?: former(it)?.let(byName::get) }

    fun verb(name: String?): Verb? = get(name)?.verb

    /** 做这个动作的Tools名:[capability] 给了时只找那个Capabilities的(核心的Tools为 null 的那组),没给时取先登记的。 */
    fun nameOf(verb: Verb, capability: String? = null): String? =
        byName.values.firstOrNull { it.verb == verb && (capability == null || it.capability == capability) }?.name

    /** 屏幕Capabilities [from] 那一套里做同一动作的Tools在 [to] 那一套里叫什么;None为 null。 */
    fun counterpart(name: String, to: String): String? = get(name)?.let { nameOf(it.verb, to) }
}

/**
 * 一个Tools:定义(Name", "Speak明", "参数)+ 声明的风险 + 执行。NewTools = New增一个实现并在所属Capabilities里登记,分发器不认识具体Tools。
 * Status都在 [ToolContext] 里,Tools本身NoneStatus。
 */
internal interface AgentTool : ToolInfo {
    val def: ToolDef
    override val capability: String? get() = null
    override val batchable: Boolean get() = false
    override val routable: Boolean get() = false
    override val label: String? get() = null
    /** 不动屏幕(Sandbox一类):不过锁屏关卡", "不进屏幕守卫,结果里的图是Files不是屏幕画面。 */
    val offScreen: Boolean get() = false
    val risk: Risk
    /** A read tool may have an optional write mode; that invocation must use the execution entry point. */
    fun readOnly(args: JsonObject): Boolean = readOnly
    /** 非界面Capabilities可直接声明审批风险；界面Tools仍按目标和Current观察判。 */
    val approvalRisk: ApprovalRisk? get() = null
    /** 按这次Calls的参数声明的审批风险(同一个Tools有的Calls要问", "有的None,如 Root command);Default同 [approvalRisk]。 */
    fun approvalRisk(args: JsonObject): ApprovalRisk? = approvalRisk
    val concurrency: Concurrency get() = Concurrency.Serial
    /** 不可逆判定按什么看这次Calls的目标;External 的Tools必须给,其余为 null(不判)。 */
    val gateTarget: GateTarget? get() = null
    /** 自己不动界面,里面的动作一个个经执行入口回来(页面Script):不过锁屏关卡,也不能作为Read onlyCalls。 */
    val composite: Boolean get() = false
    /**
     * 里面的动作各自经执行入口", "各有时限(页面Script", "do_each", "Sandbox命令),or者里面是另一个完整的任务循环(子代理):
     * 外层不再套单步动作总时限([com.wangzan101.vexia_zovex.core.action.OriginPolicy.actionCapMs]),否则Works的长容器会被掐断。
     */
    val boundedInside: Boolean get() = composite
    /**
     * Capabilities那一组收着时也提供的入口(见 [ToolGroups]):收着时用短Speak明(prompts/entries/<Tools名>.md),Expand后Use回全文。
     * 不是入口为 null。
     */
    val entry: Entry? get() = null
    /** 不属于哪个Capabilities", "只在有屏幕的那几组Expand时才提供的通用Tools(接管", "报障碍", "回View screen)。 */
    val withScreens: Boolean get() = false
    /**
     * 撤掉也什么都不丢的Calls(只是Wait,or只问Vision model", "不动界面):User插话一到就撤掉,
     * 结果报 [com.wangzan101.vexia_zovex.core.run.SKIPPED_FOR_NEW_MESSAGE],Model先读这句话,还要的话再调一次。
     */
    val yieldsToSteer: Boolean get() = false

    override val name: String get() = def.name
    /** 发给Model的定义;按本任务有几块屏另加参数的Tools(surface)覆盖它。 */
    fun def(ctx: ToolContext): ToolDef = def
    /** Speak明出自哪个Files(prompts/tools/<file>.md);Default同名,几个Tools共用一份模板时另写。 */
    val promptFile: String get() = name
    val description: String get() = def.description
    /** 参数的 JSON schema(发给Model的那份)。 */
    val params: String get() = def.spec().parametersJsonSchema

    /**
     * 这次Calls作用在哪块屏Up(屏幕Capabilities的 id):屏幕Tools是自己那块;Speak的是哪块屏由参数定的通用Tools看参数;其余为 null(不变)。
     * 分发器据此在Calls前Remember在Actions哪块屏。
     */
    fun aimAt(o: JsonObject): String? = capability

    /** 本任务能不能Calls(看Configuring:有NoneVision model", "SkillsDirectory", "WebPort……)。 */
    fun available(ctx: ToolContext): Boolean = true

    /** 此刻放不放进发给Model的Tools列表;Default同 [available]。 */
    fun offered(ctx: ToolContext): Boolean = available(ctx)

    suspend fun execute(a: Args, ctx: ToolContext): ToolExecution

    /** OK后结果里带动作之后的屏幕(动作自带屏幕开着时),Can see images的Main model另附一帧画面。 */
    val showsScreenAfter: Boolean get() = false

    /**
     * Change变界面的动作(点", "Input", "Clear", "Press key", "Back", "Swipe……):分发器在动作前后各看一眼屏幕(元素表 + 画面),
     * 把实际效果写进结果的 effect 字段(见界面Status一侧的 ActionEffect)。Read only屏,不另做动作。
     */
    val reportsEffect: Boolean get() = false

    /** 进动作清单(Phone", "Web", "Sandbox里会Change变什么or去到哪里的动作);[wideTarget] 时对象留长一点。 */
    val logged: Boolean get() = false
    val wideTarget: Boolean get() = false
    /** 动作清单里写的对象;要按编号写出元素的Name时从 [ctx] 取这块屏Recent一次Reading the screen。 */
    fun logTarget(o: JsonObject, r: ToolExecution, ctx: ToolContext): String? = null
    /** 动作清单里写出的Type text(只有Confirm不是Password框时)。 */
    fun logTyped(o: JsonObject, r: ToolExecution): String? = null

    /**
     * 结果里Model可能在最终Answer里Quoted", "执行时None另给的观察(Open了哪个Web", "命令的Output……);分发器把它们和结果里的
     * [ToolExecution.observations] 一起记进Check材料。[log] 里是跨Tools的少量Status(列出过的 App Name", "写过的Files)。
     */
    fun observations(o: JsonObject, r: ToolExecution, log: EvidenceLog): List<Observation> = emptyList()
}

/** 会Change变屏幕", "页面Status的Tools:要过锁屏/Pause关卡。由声明的风险推出,不动屏幕的与页面Script不在其Medium。 */
internal val AgentTool.writesScreen: Boolean get() = risk != Risk.Read && !offScreen && !composite

/** Read onlyCalls能不能做:Read only", "动屏幕(不动屏幕的另有守卫)", "不是页面Script。 */
internal val AgentTool.readOnly: Boolean get() = risk == Risk.Read && !offScreen && !composite

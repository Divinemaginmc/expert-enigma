package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.memory.Change
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.core.learn.memory.ProfileStore
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.screen.vision.ImageOps
import com.wangzan101.vexia_zovex.core.screen.vision.VisionService
import com.wangzan101.vexia_zovex.core.screen.visual.Shots
import com.wangzan101.vexia_zovex.core.capability.CapabilityKey
import com.wangzan101.vexia_zovex.core.learn.knowledge.BundledScripts
import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.trigger.Scheduled
import com.wangzan101.vexia_zovex.core.trigger.TriggerDefinition
import com.wangzan101.vexia_zovex.core.trigger.ScheduleAdmin
import com.wangzan101.vexia_zovex.core.run.ChildRunHost
import com.wangzan101.vexia_zovex.core.run.RunSpec

/** 本任务的Configuring(Model", "Skills", "Memory", "开关);Capabilities各自的Port与开关在Capabilities里。 */
internal class ToolConfig(
    val visionEnabled: Boolean,
    val skills: GuideCatalog?,
    val recordFrames: Boolean,
    val vision: VisionService?,
    val inlineScreen: Boolean,
    /** 元素优先:可读页面不把Screenshot送给Main model,读不到时Automatic补图。 */
    val adaptiveVision: Boolean,
    val memory: MemoryStore?,
    val profile: ProfileStore?,
    val utterances: UserUtterances?,
    val conversationId: String?,
    val imageOps: ImageOps?,
    /** 存Next matchScheduled task,并Speak明能不能准时(见 [Scheduled])。 */
    val scheduleTrigger: ((TriggerDefinition) -> Scheduled)? = null,
    val scheduleAdmin: ScheduleAdmin? = null,
    val runSpec: RunSpec? = null,
    val childHost: ChildRunHost? = null,
    /** 这个Conversations里User发来的屏幕;None时不提供 view_user_screen。 */
    val userScreens: com.wangzan101.vexia_zovex.core.screen.user.UserScreenSource? = null,
    /** User的个人Skills;给了(且有SkillsDirectory", "User本次Speak的话)才提供 skill_save。 */
    val personalSkills: com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkills? = null,
    /** Change Vexia Zovex 自己Settings的白名单入口;为空时不提供 settings_list", "settings_set。 */
    val selfConfig: com.wangzan101.vexia_zovex.core.self.SelfConfig? = null,
    /** 存Down的Run records;给了", "而这个Conversations之前有记过运行的轮次时提供 history_read。 */
    val runRecords: com.wangzan101.vexia_zovex.core.run.record.RunRecords? = null,
    /** UserConfiguring并启用的Web search;为空时不提供 web_search。 */
    val webSearch: com.wangzan101.vexia_zovex.core.search.WebSearch? = null,
    /** 读 Vexia Zovex 自己的Status;只对PhoneUp", "有User的 UI 主任务给。 */
    val self: com.wangzan101.vexia_zovex.core.self.SelfPort? = null,
    /** Actions Vexia Zovex 自己的界面/Files/Notifications/Clipboard;和 [self] 一样只对PhoneUp", "有User的 UI 主任务给。 */
    val selfOperate: com.wangzan101.vexia_zovex.core.self.SelfPort? = null,
    /** Save a captured PNG in this task's workspace; screen tools do not depend on the sandbox capability. */
    val saveScreenshot: (suspend (String, ByteArray) -> String)? = null,
    /** 跨会话任务摘要;给了才提供 task_memory_search / task_memory_timeline / task_memory_step。 */
    val taskMemory: com.wangzan101.vexia_zovex.core.learn.memory.TaskMemoryStore? = null,
    /** 这两天的Notifications原文和存着的各天", "各周", "各月的归纳(主动Capabilities攒Down的);给了才提供 notices_read。 */
    val notices: com.wangzan101.vexia_zovex.core.proactive.NoticeSource? = null,
    /** Download别人Share的Skills(带 Vexia Zovex 的Network proxy);给了才提供 skill_import。 */
    val skillFetch: com.wangzan101.vexia_zovex.core.learn.skills.SkillFetch? = null,
    /** 不开Browser把一页取成Text;为空时不提供 web_fetch,只能用Browser读页面。 */
    val webFetch: com.wangzan101.vexia_zovex.core.search.WebFetch? = null,
)

/** 一个任务里按规矩不收的Memory写入,到这么多条为止不计入连续Error;再多就照常计(见 [ToolContext.noteMemoryRefusal])。 */
internal const val MAX_QUIET_MEMORY_REFUSALS = 12

/**
 * Tools执行时共用的东西:Configuring", "Check材料", "Capabilities放进来的东西([get]),以及跨Tools的少量Status(被拒的Pay申报", "AllowOpen的链接……)。
 * Tools本身NoneStatus,都从这里取。有界面的Capabilities的Reading the screenStatus也是放进来的一份,由界面Status一侧取用。
 */
internal class ToolContext(
    val config: ToolConfig,
    val evidence: EvidenceLog,
    /** 本任务可能提供的AllTools的声明(页面Script按动作找Tools)。 */
    val tools: ToolIndex,
    /** 能跑SkillsScript的Capabilities;None为 null。 */
    val scripts: BundledScripts?,
    val shots: Shots,
) {
    private val parts = HashMap<CapabilityKey<*>, Any>()

    /** 同轮Read共用Port和已有Screenshot,Calls编号", "Memory候选等各存一份。 */
    fun forRead(id: String) = ToolContext(config, EvidenceLog(), tools, scripts, shots).also {
        it.parts.putAll(parts)
        it.callId = id
    }

    /** Capabilities在任务From时放进来的东西;没放为 null。 */
    @Suppress("UNCHECKED_CAST")
    operator fun <T : Any> get(key: CapabilityKey<T>): T? = parts[key] as T?

    operator fun <T : Any> set(key: CapabilityKey<T>, value: T) { parts[key] = value }

    /** Recent一次被拒的Pay申报;接管Pay时补UpModel没写的商品和金额。 */
    var refusedPay: ConfirmationRequest? = null
    /** 本次任务有NoneOKOpen过 App;None时Check器知道None屏幕可对照。 */
    var appOpened = false
    /** 本次Calls的编号;页面Script里的动作按它编号。 */
    var callId = " "
    /** 这次Calls走到了哪个外部 MCP Connection器(Configuring里的Name);只在分发进入 MCP Actions期间非空,进Run records。 */
    var mcpConnector: String? = null
    /** MCP CallsFrom时Notifications一次(界面把任务标成「正在Calls X MCP」);Back的闭Package在CallsUntil时收回。 */
    var onMcpCallStarted: ((String) -> (() -> Unit))? = null
    /** 自己不动界面的Tools(页面Script)里的动作经它回到执行入口;Read onlyCalls", "Test里不给时里面的动作一律不做。 */
    var sub: SubActions? = null
    /** 自身Tools的当次Approve;由 AgentLoop 把等UserAnswer的那条路接进来,Test里Use成假实现。 */
    var ask: AskPort? = null
    /** 本任务已经发过几条自身Notifications(每任务限 3 条)。 */
    var selfNotifies = 0
    /** 本任务已经做过几次UserBrowser动作(Open/Search/代Sign in,每任务限 5 次)。 */
    /** 本次Calls所在的轮次(循环的「第 N 步」)。 */
    var currentStep: Int
        get() = shots.step
        set(v) { shots.step = v }

    /** 参考资料里给过Model的链接;Don’t send action 的 open_link 只能开这些(uri 与Package名都要一致)。 */
    val allowedLinks = mutableSetOf<Pair<String, String?>>()

    /** 参考资料里给过Model的(Package名, 域名):这些域名Up的 https 链接可以指定由那个 App Open(见 [LinkPolicy.onSite])。 */
    val linkSites = mutableSetOf<Pair<String, String>>()

    /** Don’t send action 的链接是否在参考资料给的范围里:逐字列出的,or给过的 App 自家站点Up的Web链接。 */
    fun linkListed(uri: String?, pkg: String?): Boolean =
        (uri to pkg) in allowedLinks || LinkPolicy.onSite(uri, pkg, linkSites)

    private val saved = mutableListOf<Change>()
    val savedChanges: List<Change> get() = synchronized(saved) { saved.toList() }
    fun noteSaved(c: Change) = synchronized(saved) { saved += c }

    /** Recent一次 memory_search Back的稳定编号;null 表示本任务还没搜过,空列表表示Recent搜不到。 */
    @Volatile private var memoryCandidates: List<String>? = null
    fun noteMemorySearch(ids: List<String>) { memoryCandidates = ids }
    fun memorySearchCandidates(): List<String>? = memoryCandidates

    private val memoryRefusals = mutableSetOf<String>()
    /**
     * 记一次按规矩不收的Memory写入;Back这一次还算不算「只是答复", "不计入连续Error」:头一回不收这一条,
     * 而且本任务不收的还没超过 [MAX_QUIET_MEMORY_REFUSALS] 条。同一条被原样再提(答复里Speak了别再试)", "or者不收的攒得太多,
     * 就照常计Error,交给连续Error的守卫去停——PhoneUpDefault不限Steps,不能指望StepsUp限兜底。
     */
    fun noteMemoryRefusal(key: String): Boolean =
        synchronized(memoryRefusals) { memoryRefusals.add(key) && memoryRefusals.size <= MAX_QUIET_MEMORY_REFUSALS }

    /** 这次Calls的Tools会由分发器报实际效果(effect):「No change」由效果来Speak,这里不另Notes。 */
    var reportsEffect = false

    /** 这次Calls里Capabilities为节奏有意Stop的Time(见 [ToolExecution.waitMs]);Capabilities在Stop时往Up加,分发器每次Calls清零后交进结果。 */
    var pacedWaitMs = 0L

    /** 这次Calls里停留时轻轻滚了几Down页面(见 [com.wangzan101.vexia_zovex.core.screen.uistate.IdleScroll]);和 [pacedWaitMs] 一样每次Calls清零,只进Run records。 */
    var idleScrolls = 0
}

/** Model写的申报字段截短到界面原样Show得Down。 */
internal fun capField(s: String): String = s.trim().let { if (it.length <= CONFIRM_FIELD_MAX) it else it.takeWhole(CONFIRM_FIELD_MAX - 1) + "…" }

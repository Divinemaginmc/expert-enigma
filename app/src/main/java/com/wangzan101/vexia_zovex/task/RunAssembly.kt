package com.wangzan101.vexia_zovex.task

import android.os.IBinder
import android.util.DisplayMetrics
import com.wangzan101.vexia_zovex.browser.PageLoans
import com.wangzan101.vexia_zovex.cap.phone.a11y.LazyPhoneScreen
import com.wangzan101.vexia_zovex.cap.web.WebStack
import com.wangzan101.vexia_zovex.cap.web.WebTab
import com.wangzan101.vexia_zovex.core.device.access.AppAccessDenied
import com.wangzan101.vexia_zovex.core.agent.SpeedFlags
import com.wangzan101.vexia_zovex.core.cap.phone.AppPacePlan
import com.wangzan101.vexia_zovex.core.model.decision.DecisionModel
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeStore
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.core.learn.memory.ProfileEntry
import com.wangzan101.vexia_zovex.core.learn.memory.TaskMemoryStore
import com.wangzan101.vexia_zovex.core.learn.memory.UserUtterances
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import com.wangzan101.vexia_zovex.core.run.ResourceScope
import com.wangzan101.vexia_zovex.core.run.trace.RunTrace
import com.wangzan101.vexia_zovex.core.model.usage.RunUsageTally
import com.wangzan101.vexia_zovex.core.model.usage.RunCost
import com.wangzan101.vexia_zovex.core.run.RunSpec
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenSource
import com.wangzan101.vexia_zovex.record.DetailedTraces
import com.wangzan101.vexia_zovex.record.RunHandle
import com.wangzan101.vexia_zovex.record.RunRecordStore
import com.wangzan101.vexia_zovex.settings.MemorySwitches
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 一次运行装配过程Medium各阶段共用", "收尾时要放掉的Status。
 * 各阶段([assembleModels]", "[assemblePhone]…)把建OK东西记在这里;不经「建完再记到变量」,Cancel落在Medium间也不会漏。
 */
internal class RunAssembly(
    val traces: DetailedTraces,
    // 任务期间的旁路协程(助手ConnectionStatus", "Mute与挪走监视", "Status发布),任务Until一并Cancel
    val side: CoroutineScope,
) {
    // Virtual display", "WebShow等:建OK当场归它,收尾时一起放掉
    val resources = ResourceScope()
    val traceTicket = traces.ticket()
    // 这次运行里经计量的Model请求(含旁路Calls),收尾时记进Run records;Cost总是记,算得出价格时任务Details里写出来
    val tally = RunUsageTally(cost = RunCost())
    // Phone一侧(Built-in helper", "None障碍", "Virtual display)第一次 launch_app 时才接Up:只用Web", "Sandbox的任务不需要它们
    var connection: com.wangzan101.vexia_zovex.cap.phone.shell.ShellBinding? = null
    var watcher: DeviceStateWatcher? = null
    // 询问 / 自主:开工时取一份,Use「Autonomous mode」时跟着变;收尾时Hand back
    var approval: com.wangzan101.vexia_zovex.settings.RunApproval? = null
    var mute: AudioMute? = null
    // Model标Down的任务Until时各 App 的去留(在PhonePortUp);收尾时交给Built-in helper
    var afterTask: com.wangzan101.vexia_zovex.core.screen.uistate.AfterTaskMarks? = null
    var shellDeath: IBinder.DeathRecipient? = null
    var shellBinder: IBinder? = null
    var record: RunHandle? = null
    var runRecords: RunRecordStore? = null
    // 第一次Open URL时才建;没建过就None关
    var webStack: WebStack? = null
    // Current界面(Phone/Web)要看分发器;画Medium画的画面Source随它切Use
    var dispatcher: ToolDispatcher? = null
    var mcpEvents: AutoCloseable? = null
    var liveFeed: AutoCloseable? = null
    // App access边界:Tools和Preview画面共用一份(接PhonePort时建),窗口没变时核对结果直接沿用,Preview不必每一帧都问窗口
    var accessGuard: com.wangzan101.vexia_zovex.core.screen.uistate.AppAccessScreenPort? = null

    suspend fun previewAllowed(): Boolean {
        val guard = accessGuard ?: return false
        return try {
            guard.checkAppAccess()
            true
        } catch (e: CancellationException) { throw e }
        catch (_: AppAccessDenied) { false }
    }
}

internal class RunModels(
    val model: ChatModel,
    // User在Browser页Up对着一页问的:那一页借给这个任务当CurrentWeb标签
    val pageLoan: PageLoans.Loan<WebTab>?,
    val light: ChatModel?,
    val decision: DecisionModel?,
    val routedLight: ChatModel?,
    val vision: ChatModel?,
    val visionFallbacks: List<ChatModel>,
    val lightFallbacks: List<ChatModel>,
    val mainFallbacks: List<ChatModel>,
    val knowledge: KnowledgeStore,
    val skills: GuideCatalog,
)

internal class RunPhone(
    val appAccess: com.wangzan101.vexia_zovex.settings.AppAccessStore,
    val metrics: DisplayMetrics,
    val pace: AppPacePlan,
    val shellUp: MutableStateFlow<Boolean>,
    val states: DeviceStateWatcher,
    val phoneScreen: LazyPhoneScreen,
    val accessedPhone: com.wangzan101.vexia_zovex.core.screen.uistate.AppAccessScreenPort,
)

internal class RunRecord(val sink: RunSink, val trace: RunTrace?)

internal class RunMemory(
    val apps: List<Pair<String, String>>,
    val speed: SpeedFlags,
    val switches: MemorySwitches,
    val memory: MemoryStore?,
    val taskMemory: TaskMemoryStore?,
    val profileSnapshot: List<ProfileEntry>,
    val utterances: UserUtterances,
    val catalog: GuideCatalog,
)

internal class RunPrompt(val userScreens: UserScreenSource, val basePrompt: String, val personaLabel: String?, val runSpec: RunSpec)

internal class RunTools(val runApproval: com.wangzan101.vexia_zovex.settings.RunApproval, val promptHook: com.wangzan101.vexia_zovex.plugin.PluginPromptHook, val tools: ToolDispatcher)

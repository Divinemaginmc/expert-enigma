package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.model.takeLastWhole
import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.screen.observation.ObsForm
import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.safety.verify.EvidenceLedger
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val RECENT_READS = 3
internal const val MAX_READ_CHARS = EvidenceLedger.READ_CHARS
private const val MAX_ACTION_LOG = 30
/** User给的事实:Recent几条,每条按头尾截短。 */
private const val USER_FACTS = 6
private const val USER_FACT_CHARS = EvidenceLedger.OUTPUT_CHARS

/**
 * Done前交给Check器的材料。读到的东西都是观察([Observation]:读到的界面与Web", "SandboxOutput与读到的Files", "
 * Tools结果里的事实),由Capabilities在Tools结果里给出,分发器经 [observe] 记进证据账本 [ledger],带Up第几步", "什么时候;
 * UserSpeak的([ObsKind.UserSaid]:Memory检索结果", "对提问的Answer)另记在 [userFacts]。另有动作清单", "每次接管的结局。
 * 每个Tools自己决定读到了什么([AgentTool.observations])", "动作清单写什么([AgentTool.logTarget])。
 */
internal class EvidenceLog(private val clock: () -> Long = System::currentTimeMillis) {
    val ledger = EvidenceLedger()
    /** Now是第几步(由调度器在每次执行Tools前设OK),记进账本的来处。 */
    var step: Int = 0
    /** Recent几次读到的界面Status的Text(界面Read去重用)。 */
    val recentReads = ArrayDeque<String>()
    val actionLog = ArrayDeque<String>()
    /** User给的事实:Memory检索结果", "本次任务里对 ask_user 的Answer。 */
    val userFacts = ArrayDeque<String>()
    /** list_apps 给过的 App Name,launch_app 的事实里带Up。 */
    val appLabels = mutableMapOf<String, String>()
    /** 每次接管的结局;不限条数,不会像动作清单那样滚出去。 */
    val takeovers = mutableListOf<String>()
    /** 助手用 write_file 写过的Files:之后 read_file 读回来的是助手自己写的,不给Answer作证。 */
    val writtenPaths = mutableSetOf<String>()

    /**
     * 记一条观察:UserSpeak的进 [userFacts](按头尾截短),其余进账本(脱敏", "截短", "去掉回显,见 [EvidenceLedger.add])。
     * Back账本里Remember的那一条;没进账本(UserSpeak的", "截短后为空的)为 null。
     */
    fun observe(o: Observation): Observation? {
        if (o.kind == ObsKind.UserSaid) {
            noteUserFact(o.text)
            return null
        }
        if (o.form == ObsForm.Interface) {
            recentReads.addLast(o.text)
            while (recentReads.size > RECENT_READS) recentReads.removeFirst()
        }
        return ledger.add(o, step, clock())
    }

    /** 助手打进Input框(不是Password框)的字:Input框里的回显不能给Answer作证。 */
    fun noteTyped(text: String) = ledger.noteTyped(text)

    private fun noteUserFact(text: String) {
        userFacts.addLast(if (text.length <= USER_FACT_CHARS) text else text.takeWhole(USER_FACT_CHARS * 3 / 4) + "\n…(Medium间省略)…\n" + text.takeLastWhole(USER_FACT_CHARS / 4))
        while (userFacts.size > USER_FACTS) userFacts.removeFirst()
    }

    fun noteTakeover(line: String, handedOver: Boolean = true) {
        if (handedOver) ledger.noteTakeover()
        takeovers += line
        actionLog.addLast(line)
        while (actionLog.size > MAX_ACTION_LOG) actionLog.removeFirst()
    }

    /**
     * 动作清单的一行:[label] 是「第 N 步」,[target] 是动作的对象", "[typed] 是Input的字(都由Tools给),
     * [wide] 时对象留长一点(URL", "命令", "路径)。
     */
    fun logAction(label: String, name: String, target: String?, typed: String?, r: ToolExecution, wide: Boolean) {
        val effect = when {
            r.content["ok"] != JsonPrimitive(true) -> (r.content["error"] as? JsonPrimitive)?.content
                ?: (r.content["exitCode"] as? JsonPrimitive)?.let { "退出码 ${it.content}" } ?: "Error"
            r.changed == false -> "画面No change"
            else -> "Worked"
        }
        val what = listOfNotNull(target?.take(if (wide) 120 else 40), typed).joinToString(" ")
        actionLog.addLast("$label $name($what) $effect")
        while (actionLog.size > MAX_ACTION_LOG) actionLog.removeFirst()
    }
}

internal fun JsonObject.argStr(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
